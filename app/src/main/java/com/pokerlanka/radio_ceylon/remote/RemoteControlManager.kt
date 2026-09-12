package com.pokerlanka.radio_ceylon.remote

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pokerlanka.radio_ceylon.data.model.Channel
import com.pokerlanka.radio_ceylon.data.repository.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets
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
        private val KEY_SESSION_HOST_IP = stringPreferencesKey("remote_session_host_ip")
    }

    private val scope = CoroutineScope(Dispatchers.IO + Job())

    private val _state = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = _state.asStateFlow()

    private var lastConnectedHostIp: String? = null
    private var reconnectJob: Job? = null

    // Host resources
    private var hostUdpSocket: DatagramSocket? = null
    private var hostWsServer: WebSocketServer? = null
    private var authenticatedHostClient: org.java_websocket.WebSocket? = null
    private var hostJob: Job? = null

    // Controller resources
    private var controllerWebSocket: WebSocket? = null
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
            launch { startHostWebSocketServer(code) }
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

    private fun startHostWebSocketServer(code: String) {
        try {
            val server = object : WebSocketServer(InetSocketAddress(CONTROL_PORT)) {
                override fun onOpen(conn: org.java_websocket.WebSocket, handshake: ClientHandshake) {
                    Log.d(TAG, "Host WS incoming connection from ${conn.remoteSocketAddress}")
                    if (authenticatedHostClient != null && authenticatedHostClient != conn) {
                        conn.send("""{"type":"auth_fail","reason":"busy"}""")
                        conn.close(1000, "Host is busy with another controller")
                    }
                }

                override fun onClose(conn: org.java_websocket.WebSocket, code: Int, reason: String, remote: Boolean) {
                    Log.d(TAG, "Host WS connection closed: $reason (remote=$remote)")
                    if (conn == authenticatedHostClient) {
                        authenticatedHostClient = null
                        scope.launch(Dispatchers.Main) {
                            if (_state.value.role == RemoteRole.HOST) {
                                _state.value = _state.value.copy(
                                    isConnected = false,
                                    peerDeviceName = null
                                )
                            }
                        }
                    }
                }

                override fun onMessage(conn: org.java_websocket.WebSocket, message: String) {
                    handleHostIncomingMessage(conn, message)
                }

                override fun onError(conn: org.java_websocket.WebSocket?, ex: Exception) {
                    Log.w(TAG, "Host WS server error: ${ex.message}")
                }

                override fun onStart() {
                    Log.d(TAG, "Host WS Server successfully bound and started on port $CONTROL_PORT")
                }
            }

            server.isReuseAddr = true
            server.connectionLostTimeout = 20
            server.start()
            hostWsServer = server
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start Host WebSocket server: ${e.message}")
        }
    }

    private fun handleHostIncomingMessage(conn: org.java_websocket.WebSocket, msgStr: String) {
        try {
            val root = json.parseToJsonElement(msgStr).jsonObject
            when (root["type"]?.jsonPrimitive?.content) {
                "auth" -> {
                    if (authenticatedHostClient != null && authenticatedHostClient != conn) {
                        conn.send("""{"type":"auth_fail","reason":"busy"}""")
                        conn.close(1000, "Busy")
                        return
                    }
                    val authCode = root["code"]?.jsonPrimitive?.content
                    val peerName = root["deviceName"]?.jsonPrimitive?.content ?: "Remote Controller"
                    if (authCode == _state.value.pairingCode) {
                        authenticatedHostClient = conn
                        scope.launch(Dispatchers.Main) {
                            _state.value = _state.value.copy(
                                isConnected = true,
                                peerDeviceName = peerName
                            )
                        }
                        val token = UUID.randomUUID().toString()
                        conn.send(
                            """{"type":"auth_ok","token":"$token","deviceName":"${Build.MODEL}"}"""
                        )
                        _state.value.pairingCode?.let {
                            persistSession(RemoteRole.HOST, it, peerName)
                        }
                        broadcastHostSync()
                    } else {
                        conn.send("""{"type":"auth_fail","reason":"invalid_code"}""")
                        conn.close(1000, "Invalid code")
                    }
                }
                "cmd" -> {
                    if (conn == authenticatedHostClient) {
                        val action = root["action"]?.jsonPrimitive?.content ?: return
                        val channelId = root["channelId"]?.jsonPrimitive?.content
                        val vol = root["value"]?.jsonPrimitive?.doubleOrNull?.toFloat()
                        scope.launch(Dispatchers.Main) {
                            onExecuteHostCommand(action, channelId, vol)
                        }
                    }
                }
                "unpair" -> {
                    if (conn == authenticatedHostClient) {
                        authenticatedHostClient = null
                        conn.close(1000, "Unpaired")
                        scope.launch(Dispatchers.Main) {
                            _state.value = _state.value.copy(
                                isConnected = false,
                                peerDeviceName = null
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse host message: ${e.message}")
        }
    }

    fun broadcastHostSync() {
        val client = authenticatedHostClient ?: return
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
            client.send(syncMsg)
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
    /**
     * [silent] is used by session restore: a background reconnect that cannot find the host should
     * leave the screen clean rather than greet the user with an error they did not ask for.
     */
    fun connectToHost(code: String, silent: Boolean = false) {
        reconnectJob?.cancel()
        reconnectJob = null

        stopAll(keepRoleState = true)
        acquireMulticastLock()

        val previousPeer = _state.value.peerDeviceName
        _state.value = RemoteState(
            role = RemoteRole.CONTROLLER,
            isConnecting = true,
            pairingCode = code,
            peerDeviceName = previousPeer,
            errorMessage = null
        )

        controllerJob = scope.launch(Dispatchers.IO) {
            try {
                // 1. Try direct connect to last known IP if available (fast unicast)
                var connectedDirectly = false
                val knownIp = lastConnectedHostIp ?: try {
                    context.dataStore.data.first()[KEY_SESSION_HOST_IP]
                } catch (_: Exception) { null }

                if (!knownIp.isNullOrBlank()) {
                    Log.d(TAG, "Attempting direct unicast connection to $knownIp:$CONTROL_PORT")
                    val directSuccess = tryDirectConnect(knownIp, CONTROL_PORT, code)
                    if (directSuccess) {
                        connectedDirectly = true
                    }
                }

                if (!connectedDirectly) {
                    // 2. Discover Host via 4-burst UDP broadcast loop (matching Flutter)
                    val hostInfo = discoverHostViaUdp(code)
                    if (hostInfo == null) {
                        if (silent) {
                            scheduleAutoReconnect(code)
                        } else {
                            _state.value = _state.value.copy(
                                isConnecting = false,
                                errorMessage = "Could not find host device on Wi-Fi. Check the 6-digit code and make sure both phones are on the same Wi-Fi network."
                            )
                        }
                        return@launch
                    }

                    // 3. Connect via WebSocket (OkHttp client to RFC-6455 host server)
                    lastConnectedHostIp = hostInfo.first
                    connectControllerWebSocket(hostInfo.first, hostInfo.second, code)
                }
            } catch (e: Exception) {
                if (silent) {
                    scheduleAutoReconnect(code)
                } else {
                    _state.value = _state.value.copy(
                        isConnecting = false,
                        errorMessage = "Connection error: ${e.message}"
                    )
                }
            }
        }
    }

    private suspend fun tryDirectConnect(hostIp: String, port: Int, code: String): Boolean = withContext(Dispatchers.IO) {
        val authCompleter = kotlinx.coroutines.CompletableDeferred<Boolean>()
        try {
            val request = Request.Builder().url("ws://$hostIp:$port").build()
            val ws = okHttpClient.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val authPayload = """{"type":"auth","code":"$code","deviceName":${json.encodeToString(Build.MODEL)}}"""
                    webSocket.send(authPayload)
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    try {
                        val root = json.parseToJsonElement(text).jsonObject
                        val type = root["type"]?.jsonPrimitive?.content
                        if (type == "auth_ok") {
                            controllerWebSocket = webSocket
                            lastConnectedHostIp = hostIp
                            authCompleter.complete(true)
                            handleControllerIncomingMessage(text)
                        } else if (type == "auth_fail") {
                            authCompleter.complete(false)
                            handleControllerIncomingMessage(text)
                        } else {
                            handleControllerIncomingMessage(text)
                        }
                    } catch (_: Exception) {
                        authCompleter.complete(false)
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    authCompleter.complete(false)
                }
            })

            val connected = kotlinx.coroutines.withTimeoutOrNull(2000) {
                authCompleter.await()
            } ?: false

            if (!connected) {
                ws.cancel()
            }
            connected
        } catch (_: Exception) {
            false
        }
    }

    private fun scheduleAutoReconnect(code: String) {
        if (_state.value.role != RemoteRole.CONTROLLER) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            kotlinx.coroutines.delay(3500)
            if (_state.value.role == RemoteRole.CONTROLLER && !_state.value.isConnected) {
                Log.d(TAG, "Executing auto-reconnect to host...")
                connectToHost(code, silent = true)
            }
        }
    }

    private suspend fun discoverHostViaUdp(code: String): Pair<String, Int>? = withContext(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = 800
            }

            val payload = """{"type":"discover","code":"$code","deviceName":${json.encodeToString(Build.MODEL)}}""".toByteArray(StandardCharsets.UTF_8)

            // Gather all broadcast addresses
            val broadcastAddresses = mutableSetOf<InetAddress>()
            try {
                broadcastAddresses.add(InetAddress.getByName("255.255.255.255"))
            } catch (_: Exception) {}

            try {
                val interfaces = NetworkInterface.getNetworkInterfaces()
                while (interfaces.hasMoreElements()) {
                    val iface = interfaces.nextElement()
                    if (iface.isLoopback || !iface.isUp) continue
                    for (ifaceAddr in iface.interfaceAddresses) {
                        val bcast = ifaceAddr.broadcast
                        if (bcast != null) broadcastAddresses.add(bcast)
                        val addr = ifaceAddr.address
                        if (addr is java.net.Inet4Address) {
                            val hostAddress = addr.hostAddress
                            val parts = hostAddress?.split(".")
                            if (parts?.size == 4) {
                                try {
                                    broadcastAddresses.add(InetAddress.getByName("${parts[0]}.${parts[1]}.${parts[2]}.255"))
                                } catch (_: Exception) {}
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not enumerate network interfaces: ${e.message}")
            }

            val buf = ByteArray(2048)

            // 4 broadcast attempts 600ms apart (matching Flutter)
            for (attempt in 0 until 4) {
                for (bcastAddr in broadcastAddresses) {
                    try {
                        val packet = DatagramPacket(payload, payload.size, bcastAddr, DISCOVERY_PORT)
                        socket.send(packet)
                    } catch (_: Exception) {}
                }

                val attemptStart = System.currentTimeMillis()
                while (System.currentTimeMillis() - attemptStart < 600) {
                    try {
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
                            return@withContext null
                        }
                    } catch (_: java.net.SocketTimeoutException) {
                        // Keep listening until the 600ms attempt slot completes
                    } catch (e: Exception) {
                        Log.w(TAG, "Discovery receive error: ${e.message}")
                    }
                }
            }
            null
        } catch (e: Exception) {
            Log.w(TAG, "Discovery failed: ${e.message}")
            null
        } finally {
            socket?.close()
        }
    }

    private fun connectControllerWebSocket(hostIp: String, port: Int, code: String) {
        lastConnectedHostIp = hostIp
        val request = Request.Builder()
            .url("ws://$hostIp:$port")
            .build()

        controllerWebSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val authPayload = """{"type":"auth","code":"$code","deviceName":${json.encodeToString(Build.MODEL)}}"""
                webSocket.send(authPayload)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleControllerIncomingMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "Controller WS connection failed: ${t.message}")
                scope.launch(Dispatchers.Main) {
                    if (_state.value.role == RemoteRole.CONTROLLER) {
                        _state.value = _state.value.copy(
                            isConnecting = true,
                            isConnected = false
                        )
                        _state.value.pairingCode?.let { scheduleAutoReconnect(it) }
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                scope.launch(Dispatchers.Main) {
                    if (_state.value.role == RemoteRole.CONTROLLER) {
                        _state.value = _state.value.copy(
                            isConnecting = true,
                            isConnected = false
                        )
                        _state.value.pairingCode?.let { scheduleAutoReconnect(it) }
                    }
                }
            }
        })
    }

    private fun handleControllerIncomingMessage(msgStr: String) {
        try {
            val root = json.parseToJsonElement(msgStr).jsonObject
            when (root["type"]?.jsonPrimitive?.content) {
                "auth_ok" -> {
                    reconnectJob?.cancel()
                    reconnectJob = null
                    val peerName = root["deviceName"]?.jsonPrimitive?.content ?: "Radio Ceylon Host"
                    scope.launch(Dispatchers.Main) {
                        _state.value = _state.value.copy(
                            isConnecting = false,
                            isConnected = true,
                            peerDeviceName = peerName,
                            errorMessage = null
                        )
                    }
                    val code = _state.value.pairingCode
                    if (code != null) {
                        persistSession(RemoteRole.CONTROLLER, code, peerName, lastConnectedHostIp)
                    }
                }
                "auth_fail" -> {
                    val reason = root["reason"]?.jsonPrimitive?.content ?: "Authentication failed"
                    scope.launch(Dispatchers.Main) {
                        _state.value = _state.value.copy(
                            isConnecting = false,
                            isConnected = false,
                            errorMessage = if (reason == "invalid_code") "Invalid 6-digit pairing code." else reason
                        )
                    }
                }
                "sync" -> {
                    val rawCurId = root["currentChannelId"]
                    val curId = if (rawCurId == null || rawCurId is kotlinx.serialization.json.JsonNull) {
                        null
                    } else {
                        rawCurId.jsonPrimitive.content
                    }
                    val isPlaying = root["isPlaying"]?.jsonPrimitive?.booleanOrNull ?: false
                    val vol = root["volume"]?.jsonPrimitive?.doubleOrNull?.toFloat() ?: 1.0f

                    val chList = mutableListOf<Channel>()
                    val rawArray = root["channels"]?.jsonArray
                    rawArray?.forEach { el ->
                        val obj = el.jsonObject
                        val id = obj["id"]?.jsonPrimitive?.content ?: ""
                        val name = obj["name"]?.jsonPrimitive?.content ?: ""
                        val url = obj["url"]?.jsonPrimitive?.content ?: ""
                        val rawLogo = obj["logo"]
                        val logo = if (rawLogo == null || rawLogo is kotlinx.serialization.json.JsonNull) {
                            null
                        } else {
                            rawLogo.jsonPrimitive.content
                        }
                        val isBookmarked = obj["isBookmarked"]?.jsonPrimitive?.booleanOrNull ?: false
                        if (id.isNotEmpty() && name.isNotEmpty()) {
                            chList.add(Channel(id, name, url, logo, isBookmarked))
                        }
                    }

                    scope.launch(Dispatchers.Main) {
                        _state.value = _state.value.copy(
                            remoteChannels = if (chList.isNotEmpty()) chList else _state.value.remoteChannels,
                            remoteCurrentChannelId = if (isPlaying) curId else null,
                            remoteIsPlaying = isPlaying,
                            remoteVolume = vol
                        )
                    }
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
    // SESSION PERSISTENCE
    // =========================================================================

    private fun persistSession(role: RemoteRole, code: String, peerName: String? = null, hostIp: String? = null) {
        scope.launch {
            try {
                context.dataStore.edit { preferences ->
                    preferences[KEY_SESSION_ROLE] = role.name
                    preferences[KEY_SESSION_CODE] = code
                    if (peerName != null) preferences[KEY_SESSION_PEER] = peerName
                    if (hostIp != null) preferences[KEY_SESSION_HOST_IP] = hostIp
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
                    preferences.remove(KEY_SESSION_HOST_IP)
                }
            } catch (_: Exception) {}
        }
    }

    fun restoreSession() {
        if (_state.value.role != RemoteRole.NONE) return

        scope.launch {
            val preferences = try {
                context.dataStore.data.first()
            } catch (_: Exception) {
                return@launch
            }

            val code = preferences[KEY_SESSION_CODE] ?: return@launch
            val peer = preferences[KEY_SESSION_PEER]
            val hostIp = preferences[KEY_SESSION_HOST_IP]
            lastConnectedHostIp = hostIp

            when (preferences[KEY_SESSION_ROLE]) {
                RemoteRole.HOST.name -> {
                    startHosting(reuseCode = code)
                    if (peer != null) {
                        _state.value = _state.value.copy(peerDeviceName = peer)
                    }
                }
                RemoteRole.CONTROLLER.name -> {
                    if (peer != null) {
                        _state.value = _state.value.copy(peerDeviceName = peer)
                    }
                    connectToHost(code, silent = true)
                }
            }
        }
    }

    fun onAppResumed() {
        val current = _state.value
        if (current.role == RemoteRole.NONE) {
            restoreSession()
        } else if (current.role == RemoteRole.CONTROLLER && !current.isConnected && !current.isConnecting) {
            current.pairingCode?.let { connectToHost(it, silent = true) }
        }
    }

    // =========================================================================
    // CLEANUP
    // =========================================================================

    fun stopAndForget() {
        clearPersistedSession()
        stopAll()
    }

    fun stopAll(keepRoleState: Boolean = false) {
        reconnectJob?.cancel()
        reconnectJob = null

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
            hostWsServer?.stop(1000)
        } catch (_: Exception) {}
        hostWsServer = null
        authenticatedHostClient = null

        try {
            controllerWebSocket?.close(1000, "Leaving")
        } catch (_: Exception) {}
        controllerWebSocket = null

        if (!keepRoleState) {
            _state.value = RemoteState()
        }
    }
}
