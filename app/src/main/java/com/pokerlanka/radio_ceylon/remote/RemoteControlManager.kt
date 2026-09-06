package com.pokerlanka.radio_ceylon.remote

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pokerlanka.radio_ceylon.data.model.Channel
import com.pokerlanka.radio_ceylon.data.repository.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.random.Random

enum class RemoteRole {
    NONE, HOST, CONTROLLER
}

data class RemoteState(
    val role: RemoteRole = RemoteRole.NONE,
    val isConnecting: Boolean = false,
    val isConnected: Boolean = false,
    val pairingCode: String? = null,
    val peerDeviceName: String? = null,
    val errorMessage: String? = null,
    // Controller-mirrored state:
    val remoteChannels: List<Channel> = emptyList(),
    val remoteCurrentChannelId: String? = null,
    val remoteIsPlaying: Boolean = false,
    val remoteVolume: Float = 1.0f
)

class RemoteControlManager(
    private val context: Context,
    private val onExecuteHostCommand: (action: String, channelId: String?, volume: Float?) -> Unit,
    private val getHostChannels: () -> List<Channel>,
    private val getHostCurrentChannelId: () -> String?,
    private val isHostPlaying: () -> Boolean,
    private val getHostVolume: () -> Float
) {
    companion object {
        const val DISCOVERY_PORT = 47530
        const val CONTROL_PORT = 47531
        private const val TAG = "RemoteControlManager"
        private val json = Json { ignoreUnknownKeys = true }

        private val KEY_SESSION_ROLE = stringPreferencesKey("remote_session_role")
        private val KEY_SESSION_CODE = stringPreferencesKey("remote_session_code")
        private val KEY_SESSION_PEER = stringPreferencesKey("remote_session_peer")
    }

    private val scope = CoroutineScope(Dispatchers.IO + Job())

    private val _state = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = _state.asStateFlow()

    // Host resources
    private var hostUdpSocket: DatagramSocket? = null
    private var hostTcpServer: ServerSocket? = null
    private var hostClientSocket: Socket? = null
    private var hostClientWriter: ((String) -> Unit)? = null
    private var hostJob: Job? = null

    // Controller resources
    private var controllerWebSocket: WebSocket? = null
    private var controllerRawSocket: Socket? = null
    private var controllerRawWriter: java.io.PrintWriter? = null
    private var controllerJob: Job? = null
    private val okHttpClient = OkHttpClient.Builder()
        .readTimeout(15, TimeUnit.SECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build()

    private var multicastLock: WifiManager.MulticastLock? = null

    private fun acquireMulticastLock() {
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifi != null) {
                multicastLock = wifi.createMulticastLock("RadioCeylonUDP").apply {
                    setReferenceCounted(true)
                    acquire()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire MulticastLock: ${e.message}")
        }
    }

    private fun releaseMulticastLock() {
        try {
            multicastLock?.let {
                if (it.isHeld) it.release()
            }
            multicastLock = null
        } catch (_: Exception) {}
    }

    // =========================================================================
    // HOST IMPLEMENTATION
    // =========================================================================

    /**
     * [reuseCode] lets a restored session come back up on the pairing code the other device
     * already knows, instead of forcing the pair to be set up again.
     */
    fun startHosting(reuseCode: String? = null) {
        stopAll()
        acquireMulticastLock()

        val code = reuseCode ?: String.format("%06d", Random.nextInt(100000, 1000000))
        _state.value = RemoteState(
            role = RemoteRole.HOST,
            pairingCode = code,
            isConnecting = false,
            isConnected = false
        )

        hostJob = scope.launch {
            launch { runHostUdpDiscovery(code) }
            launch { runHostTcpServer(code) }
        }
    }

    fun refreshHostCode() {
        if (_state.value.role != RemoteRole.HOST) return
        val newCode = String.format("%06d", Random.nextInt(100000, 1000000))
        _state.value = _state.value.copy(pairingCode = newCode)
    }

    private suspend fun runHostUdpDiscovery(code: String) = withContext(Dispatchers.IO) {
        try {
            val socket = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(DISCOVERY_PORT))
                broadcast = true
            }
            hostUdpSocket = socket
            val buffer = ByteArray(2048)

            while (isActive && !socket.isClosed) {
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)

                val msgStr = String(packet.data, packet.offset, packet.length, StandardCharsets.UTF_8)
                try {
                    val root = json.parseToJsonElement(msgStr).jsonObject
                    val type = root["type"]?.jsonPrimitive?.content
                    val reqCode = root["code"]?.jsonPrimitive?.content

                    if (type == "discover" && reqCode == _state.value.pairingCode) {
                        val isBusy = _state.value.isConnected
                        val reply = if (isBusy) {
                            """{"type":"discover_busy"}"""
                        } else {
                            """{"type":"discover_ack","port":$CONTROL_PORT,"deviceName":"${Build.MODEL}"}"""
                        }
                        val replyBytes = reply.toByteArray(StandardCharsets.UTF_8)
                        val replyPacket = DatagramPacket(replyBytes, replyBytes.size, packet.address, packet.port)
                        socket.send(replyPacket)
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Error parsing discovery packet: ${e.message}")
                }
            }
        } catch (e: Exception) {
            if (isActive) Log.w(TAG, "Host UDP discovery stopped: ${e.message}")
        }
    }

    private suspend fun runHostTcpServer(code: String) = withContext(Dispatchers.IO) {
        try {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(CONTROL_PORT))
            }
            hostTcpServer = server

            while (isActive && !server.isClosed) {
                val socket = server.accept()
                if (_state.value.isConnected) {
                    // Already have a client
                    try {
                        socket.close()
                    } catch (_: Exception) {}
                    continue
                }
                handleIncomingHostSocket(socket)
            }
        } catch (e: Exception) {
            if (isActive) Log.w(TAG, "Host TCP server stopped: ${e.message}")
        }
    }

    private fun handleIncomingHostSocket(socket: Socket) {
        scope.launch(Dispatchers.IO) {
            try {
                hostClientSocket = socket
                val inStream = socket.getInputStream()
                val outStream = socket.getOutputStream()

                // Peek/Read initial line to determine if it's HTTP/WebSocket upgrade or plain JSON
                val reader = BufferedReader(InputStreamReader(inStream, StandardCharsets.UTF_8))
                val firstLine = reader.readLine() ?: return@launch

                val isWebSocket = firstLine.startsWith("GET ")
                var wsKey: String? = null

                if (isWebSocket) {
                    var line = firstLine
                    while (line.isNotEmpty()) {
                        line = reader.readLine() ?: break
                        if (line.lowercase().startsWith("sec-websocket-key:")) {
                            wsKey = line.substringAfter(":").trim()
                        }
                    }

                    if (wsKey != null) {
                        val accept = computeWebSocketAccept(wsKey)
                        val response = "HTTP/1.1 101 Switching Protocols\r\n" +
                                "Upgrade: websocket\r\n" +
                                "Connection: Upgrade\r\n" +
                                "Sec-WebSocket-Accept: $accept\r\n\r\n"
                        outStream.write(response.toByteArray(StandardCharsets.UTF_8))
                        outStream.flush()
                    }

                    hostClientWriter = { message ->
                        try {
                            sendWsFrame(outStream, message)
                        } catch (e: Exception) {
                            Log.e(TAG, "Error sending WS frame: ${e.message}")
                        }
                    }

                    // Read WS frames
                    while (isActive && !socket.isClosed) {
                        val frame = readWsFrame(inStream) ?: break
                        handleHostIncomingMessage(frame)
                    }
                } else {
                    // Raw TCP JSON stream
                    val writer = java.io.PrintWriter(java.io.OutputStreamWriter(outStream, StandardCharsets.UTF_8), true)
                    hostClientWriter = { message -> writer.println(message) }

                    handleHostIncomingMessage(firstLine)
                    var line: String?
                    while (isActive && !socket.isClosed) {
                        line = reader.readLine() ?: break
                        handleHostIncomingMessage(line)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Host client disconnected: ${e.message}")
            } finally {
                onHostClientDisconnected()
            }
        }
    }

    private fun handleHostIncomingMessage(msgStr: String) {
        try {
            val root = json.parseToJsonElement(msgStr).jsonObject
            when (root["type"]?.jsonPrimitive?.content) {
                "auth" -> {
                    val authCode = root["code"]?.jsonPrimitive?.content
                    val peerName = root["deviceName"]?.jsonPrimitive?.content ?: "Remote Controller"
                    if (authCode == _state.value.pairingCode) {
                        _state.value = _state.value.copy(
                            isConnected = true,
                            peerDeviceName = peerName
                        )
                        val token = UUID.randomUUID().toString()
                        hostClientWriter?.invoke(
                            """{"type":"auth_ok","token":"$token","deviceName":"${Build.MODEL}"}"""
                        )
                        // Only a pairing that actually happened is worth restoring later.
                        _state.value.pairingCode?.let {
                            persistSession(RemoteRole.HOST, it, peerName)
                        }
                        broadcastHostSync()
                    } else {
                        hostClientWriter?.invoke("""{"type":"auth_fail","reason":"invalid_code"}""")
                        hostClientSocket?.close()
                    }
                }
                "cmd" -> {
                    val action = root["action"]?.jsonPrimitive?.content ?: return
                    val channelId = root["channelId"]?.jsonPrimitive?.content
                    val vol = root["value"]?.jsonPrimitive?.doubleOrNull?.toFloat()
                    onExecuteHostCommand(action, channelId, vol)
                }
                "unpair" -> {
                    onHostClientDisconnected()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse host message: ${e.message}")
        }
    }

    private fun onHostClientDisconnected() {
        try {
            hostClientSocket?.close()
        } catch (_: Exception) {}
        hostClientSocket = null
        hostClientWriter = null
        if (_state.value.role == RemoteRole.HOST) {
            _state.value = _state.value.copy(
                isConnected = false,
                peerDeviceName = null
            )
        }
    }

    fun broadcastHostSync() {
        if (_state.value.role != RemoteRole.HOST || !_state.value.isConnected) return
        try {
            val channels = getHostChannels()
            val currentChannelId = getHostCurrentChannelId()
            val isPlaying = isHostPlaying()
            val volume = getHostVolume()

            val channelJsonArray = channels.joinToString(",", "[", "]") { ch ->
                """{"id":"${ch.id}","name":${json.encodeToString(ch.name)},"url":${json.encodeToString(ch.url)},"logo":${json.encodeToString(ch.logo)},"isBookmarked":${ch.isBookmarked}}"""
            }

            val syncMsg = """{"type":"sync","currentChannelId":${json.encodeToString(currentChannelId)},"isPlaying":$isPlaying,"volume":$volume,"channels":$channelJsonArray}"""
            hostClientWriter?.invoke(syncMsg)
        } catch (e: Exception) {
            Log.e(TAG, "Error broadcasting host sync: ${e.message}")
        }
    }

    // =========================================================================
    // CONTROLLER IMPLEMENTATION
    // =========================================================================

    /**
     * [silent] is used by session restore: a background reconnect that cannot find the host should
     * leave the screen clean rather than greet the user with an error they did not ask for.
     */
    fun connectToHost(code: String, silent: Boolean = false) {
        stopAll()
        acquireMulticastLock()

        _state.value = RemoteState(
            role = RemoteRole.CONTROLLER,
            isConnecting = true,
            pairingCode = code,
            errorMessage = null
        )

        controllerJob = scope.launch(Dispatchers.IO) {
            try {
                // 1. Discover Host via UDP broadcast
                val hostInfo = discoverHostViaUdp(code)
                if (hostInfo == null) {
                    if (silent) {
                        _state.value = RemoteState()
                    } else {
                        _state.value = _state.value.copy(
                            isConnecting = false,
                            errorMessage = "Could not find host device on Wi-Fi. Check the 6-digit code and make sure both phones are on the same Wi-Fi."
                        )
                    }
                    return@launch
                }

                // 2. Connect via WebSocket (using OkHttp)
                connectControllerWebSocket(hostInfo.first, hostInfo.second, code)
            } catch (e: Exception) {
                _state.value = if (silent) {
                    RemoteState()
                } else {
                    _state.value.copy(
                        isConnecting = false,
                        errorMessage = "Connection error: ${e.message}"
                    )
                }
            }
        }
    }

    // =========================================================================
    // SESSION PERSISTENCE
    // =========================================================================

    private fun persistSession(role: RemoteRole, code: String, peerName: String? = null) {
        scope.launch {
            try {
                context.dataStore.edit { preferences ->
                    preferences[KEY_SESSION_ROLE] = role.name
                    preferences[KEY_SESSION_CODE] = code
                    if (peerName != null) preferences[KEY_SESSION_PEER] = peerName
                }
            } catch (_: Exception) {}
        }
    }

    private fun clearPersistedSession() {
        scope.launch {
            try {
                context.dataStore.edit { preferences ->
                    preferences.remove(KEY_SESSION_ROLE)
                    preferences.remove(KEY_SESSION_CODE)
                    preferences.remove(KEY_SESSION_PEER)
                }
            } catch (_: Exception) {}
        }
    }

    /**
     * Silently brings a previous pairing back up on launch, so the 6-digit code only ever has to
     * be typed once. Does nothing when there is no stored session or one is already live.
     */
    fun restoreSession() {
        if (_state.value.role != RemoteRole.NONE) return

        scope.launch {
            val preferences = try {
                context.dataStore.data.first()
            } catch (_: Exception) {
                return@launch
            }

            val code = preferences[KEY_SESSION_CODE] ?: return@launch
            when (preferences[KEY_SESSION_ROLE]) {
                RemoteRole.HOST.name -> startHosting(reuseCode = code)
                RemoteRole.CONTROLLER.name -> connectToHost(code, silent = true)
            }
        }
    }

    /**
     * A pairing can drop while the screen is off without anything noticing until the app comes
     * back to the foreground — pick it up again here.
     */
    fun onAppResumed() {
        val current = _state.value
        if (current.role == RemoteRole.NONE) {
            restoreSession()
        } else if (current.role == RemoteRole.CONTROLLER && !current.isConnected && !current.isConnecting) {
            current.pairingCode?.let { connectToHost(it, silent = true) }
        }
    }

    private suspend fun discoverHostViaUdp(code: String): Pair<String, Int>? = withContext(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 4000
            }

            val payload = """{"type":"discover","code":"$code"}""".toByteArray(StandardCharsets.UTF_8)

            // Broadcast to 255.255.255.255
            val broadcastPacket = DatagramPacket(payload, payload.size, InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT)
            socket.send(broadcastPacket)

            // Also broadcast on all local subnet broadcast addresses
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (iface.isLoopback || !iface.isUp) continue
                for (ifaceAddr in iface.interfaceAddresses) {
                    val bcast = ifaceAddr.broadcast
                    if (bcast != null) {
                        try {
                            val p = DatagramPacket(payload, payload.size, bcast, DISCOVERY_PORT)
                            socket.send(p)
                        } catch (_: Exception) {}
                    }
                }
            }

            val buf = ByteArray(2048)
            val replyPacket = DatagramPacket(buf, buf.size)
            socket.receive(replyPacket)

            val replyStr = String(replyPacket.data, replyPacket.offset, replyPacket.length, StandardCharsets.UTF_8)
            val root = json.parseToJsonElement(replyStr).jsonObject
            val type = root["type"]?.jsonPrimitive?.content

            if (type == "discover_ack") {
                val port = root["port"]?.jsonPrimitive?.content?.toIntOrNull() ?: CONTROL_PORT
                val hostIp = replyPacket.address.hostAddress ?: "127.0.0.1"
                return@withContext Pair(hostIp, port)
            } else if (type == "discover_busy") {
                withContext(Dispatchers.Main) {
                    _state.value = _state.value.copy(errorMessage = "Host is already busy with another controller.")
                }
            }
            null
        } catch (e: Exception) {
            Log.w(TAG, "Discovery timed out or failed: ${e.message}")
            null
        } finally {
            socket?.close()
        }
    }

    private fun connectControllerWebSocket(hostIp: String, port: Int, code: String) {
        val request = Request.Builder()
            .url("ws://$hostIp:$port")
            .build()

        controllerWebSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                // Send auth
                val authPayload = """{"type":"auth","code":"$code","deviceName":"${Build.MODEL}"}"""
                webSocket.send(authPayload)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleControllerIncomingMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "Controller WS failed: ${t.message}")
                _state.value = _state.value.copy(
                    isConnecting = false,
                    isConnected = false,
                    errorMessage = "Disconnected from host: ${t.message}"
                )
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                _state.value = _state.value.copy(
                    isConnecting = false,
                    isConnected = false,
                    errorMessage = "Host closed session"
                )
            }
        })
    }

    private fun handleControllerIncomingMessage(msgStr: String) {
        try {
            val root = json.parseToJsonElement(msgStr).jsonObject
            when (root["type"]?.jsonPrimitive?.content) {
                "auth_ok" -> {
                    val peerName = root["deviceName"]?.jsonPrimitive?.content ?: "Radio Ceylon Host"
                    _state.value = _state.value.copy(
                        isConnecting = false,
                        isConnected = true,
                        peerDeviceName = peerName,
                        errorMessage = null
                    )
                    // Only a code that actually authenticated is worth restoring later.
                    _state.value.pairingCode?.let {
                        persistSession(RemoteRole.CONTROLLER, it, peerName)
                    }
                }
                "auth_fail" -> {
                    val reason = root["reason"]?.jsonPrimitive?.content ?: "Authentication failed"
                    _state.value = _state.value.copy(
                        isConnecting = false,
                        isConnected = false,
                        errorMessage = reason
                    )
                }
                "sync" -> {
                    val curId = root["currentChannelId"]?.jsonPrimitive?.content
                    val isPlaying = root["isPlaying"]?.jsonPrimitive?.booleanOrNull ?: false
                    val vol = root["volume"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 1.0f

                    val chList = mutableListOf<Channel>()
                    val rawArray = root["channels"]?.jsonArray
                    rawArray?.forEach { el ->
                        val obj = el.jsonObject
                        val id = obj["id"]?.jsonPrimitive?.content ?: ""
                        val name = obj["name"]?.jsonPrimitive?.content ?: ""
                        val url = obj["url"]?.jsonPrimitive?.content ?: ""
                        val logo = obj["logo"]?.jsonPrimitive?.content
                        val isBookmarked = obj["isBookmarked"]?.jsonPrimitive?.booleanOrNull ?: false
                        if (id.isNotEmpty() && name.isNotEmpty()) {
                            chList.add(Channel(id, name, url, logo, isBookmarked))
                        }
                    }

                    _state.value = _state.value.copy(
                        remoteChannels = if (chList.isNotEmpty()) chList else _state.value.remoteChannels,
                        remoteCurrentChannelId = curId,
                        remoteIsPlaying = isPlaying,
                        remoteVolume = vol
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Controller message parse error: ${e.message}")
        }
    }

    fun sendRemotePlay(channelId: String) {
        val msg = """{"type":"cmd","action":"play","channelId":"$channelId"}"""
        controllerWebSocket?.send(msg)
    }

    fun sendRemoteStop() {
        val msg = """{"type":"cmd","action":"stop"}"""
        controllerWebSocket?.send(msg)
    }

    fun sendRemoteVolume(vol: Float) {
        val msg = """{"type":"cmd","action":"setVolume","value":$vol}"""
        controllerWebSocket?.send(msg)
    }

    // =========================================================================
    // CLEANUP
    // =========================================================================

    /**
     * Tears the pairing down *and* forgets it, so it will not silently come back on next launch.
     * This is what the user's "Disconnect" action means; plain [stopAll] is internal teardown.
     */
    fun stopAndForget() {
        clearPersistedSession()
        stopAll()
    }

    fun stopAll() {
        releaseMulticastLock()
        hostJob?.cancel()
        hostJob = null
        controllerJob?.cancel()
        controllerJob = null

        try {
            hostUdpSocket?.close()
        } catch (_: Exception) {}
        hostUdpSocket = null

        try {
            hostTcpServer?.close()
        } catch (_: Exception) {}
        hostTcpServer = null

        try {
            hostClientSocket?.close()
        } catch (_: Exception) {}
        hostClientSocket = null
        hostClientWriter = null

        try {
            controllerWebSocket?.close(1000, "Leaving")
        } catch (_: Exception) {}
        controllerWebSocket = null

        _state.value = RemoteState()
    }

    // =========================================================================
    // RFC 6455 WEBSOCKET HELPERS
    // =========================================================================

    private fun computeWebSocketAccept(key: String): String {
        val magic = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        val md = MessageDigest.getInstance("SHA-1")
        val hash = md.digest((key + magic).toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(hash, Base64.NO_WRAP)
    }

    private fun sendWsFrame(output: OutputStream, message: String) {
        val bytes = message.toByteArray(StandardCharsets.UTF_8)
        output.write(0x81) // FIN + text opcode

        when {
            bytes.size <= 125 -> {
                output.write(bytes.size)
            }
            bytes.size <= 65535 -> {
                output.write(126)
                output.write((bytes.size shr 8) and 0xFF)
                output.write(bytes.size and 0xFF)
            }
            else -> {
                output.write(127)
                val len = bytes.size.toLong()
                for (i in 7 downTo 0) {
                    output.write(((len shr (i * 8)) and 0xFF).toInt())
                }
            }
        }

        output.write(bytes)
        output.flush()
    }

    private fun readWsFrame(input: InputStream): String? {
        val b1 = input.read()
        if (b1 == -1) return null
        val opcode = b1 and 0x0F
        if (opcode == 0x8) return null // Close frame

        val b2 = input.read()
        if (b2 == -1) return null
        val masked = (b2 and 0x80) != 0
        var len = (b2 and 0x7F).toLong()

        if (len == 126L) {
            val byte1 = input.read()
            val byte2 = input.read()
            if (byte1 == -1 || byte2 == -1) return null
            len = ((byte1 shl 8) or byte2).toLong()
        } else if (len == 127L) {
            var fullLen = 0L
            for (i in 0 until 8) {
                val b = input.read()
                if (b == -1) return null
                fullLen = (fullLen shl 8) or b.toLong()
            }
            len = fullLen
        }

        val mask = ByteArray(4)
        if (masked) {
            var read = 0
            while (read < 4) {
                val r = input.read(mask, read, 4 - read)
                if (r == -1) return null
                read += r
            }
        }

        val payload = ByteArray(len.toInt())
        var totalRead = 0
        while (totalRead < len) {
            val r = input.read(payload, totalRead, (len - totalRead).toInt())
            if (r == -1) return null
            totalRead += r
        }

        if (masked) {
            for (i in payload.indices) {
                payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
            }
        }

        return String(payload, StandardCharsets.UTF_8)
    }
}
