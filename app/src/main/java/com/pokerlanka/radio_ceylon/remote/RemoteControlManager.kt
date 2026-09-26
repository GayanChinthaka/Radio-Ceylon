package com.pokerlanka.radio_ceylon.remote

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pokerlanka.radio_ceylon.data.model.Channel
import com.pokerlanka.radio_ceylon.data.repository.dataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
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
    /** The host's PlaybackStatus name: IDLE, BUFFERING, PLAYING or ERROR. */
    val remotePlaybackStatus: String = "IDLE",
    val remoteVolume: Float = 1.0f
)

/** A host this phone has controlled before, so it can be reconnected without the code. */
data class SavedPairing(val code: String, val hostName: String?)

class RemoteControlManager(
    private val context: Context,
    private val onExecuteHostCommand: (action: String, channelId: String?, volume: Float?) -> Unit,
    private val getHostChannels: () -> List<Channel>,
    private val getHostCurrentChannelId: () -> String?,
    private val getHostPlaybackStatus: () -> String,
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
        // Set by an explicit Disconnect: keep the pairing, but only reconnect when asked.
        private val KEY_SESSION_PAUSED = booleanPreferencesKey("remote_session_paused")
    }

    private val scope = CoroutineScope(Dispatchers.IO + Job())

    private val _state = MutableStateFlow(RemoteState())
    val state: StateFlow<RemoteState> = _state.asStateFlow()

    /** The host this phone last controlled successfully, for a one-tap reconnect. */
    val savedPairing: Flow<SavedPairing?> = context.dataStore.data.map { preferences ->
        val code = preferences[KEY_SESSION_CODE]
        if (preferences[KEY_SESSION_ROLE] == RemoteRole.CONTROLLER.name && code != null) {
            SavedPairing(code, preferences[KEY_SESSION_PEER])
        } else {
            null
        }
    }

    private var lastConnectedHostIp: String? = null
    private var reconnectJob: Job? = null

    // Host resources
    private var hostUdpSocket: DatagramSocket? = null
    private var hostWsServer: WebSocketServer? = null
    @Volatile private var authenticatedHostClient: org.java_websocket.WebSocket? = null
    private var hostJob: Job? = null
    private var hostServiceStarted = false

    // Controller resources
    @Volatile private var controllerWebSocket: WebSocket? = null
    /** The attempt still waiting for auth_ok; anything else that authenticates is stale. */
    @Volatile private var pendingControllerSocket: WebSocket? = null
    private var controllerJob: Job? = null
    private var restoreJob: Job? = null
    private val okHttpClient = OkHttpClient.Builder()
        .readTimeout(15, TimeUnit.SECONDS)
        .pingInterval(10, TimeUnit.SECONDS)
        .build()

    private var multicastLock: WifiManager.MulticastLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private fun acquireHostLocks() {
        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            if (wifi != null) {
                if (multicastLock == null) {
                    multicastLock = wifi.createMulticastLock("RadioCeylonUDP").apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                } else if (multicastLock?.isHeld == false) {
                    multicastLock?.acquire()
                }

                if (wifiLock == null) {
                    @Suppress("DEPRECATION")
                    wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "RadioCeylonHostWifi").apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                } else if (wifiLock?.isHeld == false) {
                    wifiLock?.acquire()
                }
            }
            val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm != null) {
                if (wakeLock == null) {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RadioCeylon:RemoteHostWakeLock").apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                } else if (wakeLock?.isHeld == false) {
                    wakeLock?.acquire()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire host locks: ${e.message}")
        }
    }

    private fun releaseHostLocks() {
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
            multicastLock = null
        } catch (_: Exception) {}
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
            wifiLock = null
        } catch (_: Exception) {}
        try {
            wakeLock?.let { if (it.isHeld) it.release() }
            wakeLock = null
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
        acquireHostLocks()
        RemoteHostService.start(context)
        hostServiceStarted = true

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
                        val reply = """{"type":"discover_ack","port":$CONTROL_PORT,"deviceName":"${Build.MODEL}"}"""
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
                    val authCode = root["code"]?.jsonPrimitive?.content
                    val peerName = root["deviceName"]?.jsonPrimitive?.content ?: "Remote Controller"
                    if (authCode == _state.value.pairingCode) {
                        if (authenticatedHostClient != null && authenticatedHostClient != conn) {
                            Log.d(TAG, "Replacing existing host client with new reconnecting client")
                            try {
                                authenticatedHostClient?.close(1000, "Replaced by new controller session")
                            } catch (_: Exception) {}
                        }
                        authenticatedHostClient = conn
                        scope.launch(Dispatchers.Main) {
                            _state.value = _state.value.copy(
                                isConnected = true,
                                isConnecting = false,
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
        // Gated on the socket rather than on isConnected: that flag is set on the main thread a
        // moment after auth, which used to swallow the first sync a new controller depends on.
        val client = authenticatedHostClient ?: return
        if (_state.value.role != RemoteRole.HOST) return
        try {
            val channels = getHostChannels()
            val currentChannelId = getHostCurrentChannelId()
            val status = getHostPlaybackStatus()
            val volume = getHostVolume()

            val channelJsonArray = channels.joinToString(",", "[", "]") { ch ->
                """{"id":"${ch.id}","name":${json.encodeToString(ch.name)},"url":${json.encodeToString(ch.url)},"logo":${json.encodeToString(ch.logo)},"isBookmarked":${ch.isBookmarked}}"""
            }

            // isPlaying stays for controllers that predate "status".
            val syncMsg = """{"type":"sync","currentChannelId":${json.encodeToString(currentChannelId)},"isPlaying":${status == "PLAYING"},"status":"$status","volume":$volume,"channels":$channelJsonArray}"""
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
        acquireHostLocks()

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
                    val directSuccess = connectControllerWebSocket(knownIp, CONTROL_PORT, code, timeoutMs = 3000)
                    if (directSuccess) {
                        connectedDirectly = true
                    }
                }

                if (!connectedDirectly) {
                    // 2. Discover Host via 4-burst UDP broadcast loop
                    val hostInfo = discoverHostViaUdp(code)
                    if (hostInfo == null) {
                        if (silent) {
                            scheduleAutoReconnect(code)
                        } else {
                            scope.launch(Dispatchers.Main) {
                                _state.value = _state.value.copy(
                                    isConnecting = false,
                                    errorMessage = "Could not find host device on Wi-Fi. Check the 6-digit code and make sure both phones are on the same Wi-Fi network."
                                )
                            }
                            scheduleAutoReconnect(code)
                        }
                        return@launch
                    }

                    // 3. Connect via WebSocket
                    lastConnectedHostIp = hostInfo.first
                    if (!connectControllerWebSocket(hostInfo.first, hostInfo.second, code, timeoutMs = 5000)) {
                        scheduleAutoReconnect(code)
                    }
                }
            } catch (e: CancellationException) {
                // Replaced by a newer attempt, or stopped on purpose. Retrying from here used to
                // cut the newer attempt's discovery short.
                throw e
            } catch (e: Exception) {
                if (silent) {
                    scheduleAutoReconnect(code)
                } else {
                    scope.launch(Dispatchers.Main) {
                        _state.value = _state.value.copy(
                            isConnecting = false,
                            errorMessage = "Connection error: ${e.message}"
                        )
                    }
                    scheduleAutoReconnect(code)
                }
            }
        }
    }

    private fun scheduleAutoReconnect(code: String) {
        if (_state.value.role != RemoteRole.CONTROLLER) return
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            kotlinx.coroutines.delay(2500)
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
                if (!isActive) break
                for (bcastAddr in broadcastAddresses) {
                    try {
                        val packet = DatagramPacket(payload, payload.size, bcastAddr, DISCOVERY_PORT)
                        socket.send(packet)
                    } catch (_: Exception) {}
                }

                val attemptStart = System.currentTimeMillis()
                while (isActive && System.currentTimeMillis() - attemptStart < 600) {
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

    private suspend fun connectControllerWebSocket(
        hostIp: String,
        port: Int,
        code: String,
        timeoutMs: Long = 5000
    ): Boolean = withContext(Dispatchers.IO) {
        val authCompleter = CompletableDeferred<Boolean>()
        lastConnectedHostIp = hostIp

        val request = Request.Builder()
            .url("ws://$hostIp:$port")
            .build()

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
                        if (pendingControllerSocket !== webSocket) {
                            // An attempt we already gave up on got through late. Keeping it
                            // would leave two connections, and the host drops one of them.
                            webSocket.cancel()
                            return
                        }
                        controllerWebSocket = webSocket
                        authCompleter.complete(true)
                    } else if (type == "auth_fail") {
                        authCompleter.complete(false)
                    }
                } catch (_: Exception) {
                    authCompleter.complete(false)
                }
                handleControllerIncomingMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                // Answer the host's close at once, so a host that hung up is noticed now rather
                // than at the next missed ping.
                webSocket.close(1000, null)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "Controller WS connection failed: ${t.message}")
                authCompleter.complete(false)
                onControllerSocketGone(webSocket)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "Controller WS closed: $reason (code=$code)")
                authCompleter.complete(false)
                onControllerSocketGone(webSocket)
            }
        })
        pendingControllerSocket = ws

        var success = false
        try {
            success = kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                authCompleter.await()
            } ?: false
        } finally {
            if (pendingControllerSocket === ws) pendingControllerSocket = null
            // Also when this attempt is cancelled: left running, it could still connect later.
            if (!success) ws.cancel()
        }
        success
    }

    /**
     * Only the live connection going away means the host was lost. A failed attempt is handled by
     * the connect flow that made it, and a replaced or abandoned socket is noise. Treating those
     * as a drop used to tear down a healthy connection about 20 s after it was made.
     */
    private fun onControllerSocketGone(webSocket: WebSocket) {
        val wasLive = synchronized(this) {
            (controllerWebSocket === webSocket).also { if (it) controllerWebSocket = null }
        }
        if (!wasLive) return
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
                    // Older hosts only send isPlaying, which reports buffering as stopped.
                    val status = root["status"]?.jsonPrimitive?.contentOrNull
                        ?: if (isPlaying) "PLAYING" else "IDLE"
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
                            remoteCurrentChannelId = if (status == "IDLE") null else curId,
                            remotePlaybackStatus = status,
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
        val sent = controllerWebSocket?.send(msg) ?: false
        if (!sent) {
            handleSendFailure()
            return
        }
        // Show the tap straight away, as local playback does. The host always answers a play
        // with a sync, which replaces this with what it is actually doing.
        _state.value = _state.value.copy(
            remoteCurrentChannelId = channelId,
            remotePlaybackStatus = "BUFFERING"
        )
    }

    fun sendRemoteStop() {
        val msg = """{"type":"cmd","action":"stop"}"""
        val sent = controllerWebSocket?.send(msg) ?: false
        if (!sent) handleSendFailure()
    }

    fun sendRemoteVolume(vol: Float) {
        val msg = """{"type":"cmd","action":"setVolume","value":$vol}"""
        val sent = controllerWebSocket?.send(msg) ?: false
        if (!sent) handleSendFailure()
    }

    private fun handleSendFailure() {
        Log.w(TAG, "Failed to send command over WebSocket. Scheduling reconnect.")
        controllerWebSocket = null
        scope.launch(Dispatchers.Main) {
            if (_state.value.role == RemoteRole.CONTROLLER) {
                _state.value = _state.value.copy(isConnecting = true, isConnected = false)
                _state.value.pairingCode?.let { scheduleAutoReconnect(it) }
            }
        }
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
                    preferences.remove(KEY_SESSION_PAUSED)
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
                    preferences.remove(KEY_SESSION_PAUSED)
                }
            } catch (_: Exception) {}
        }
    }

    fun restoreSession() {
        if (_state.value.role != RemoteRole.NONE) return
        // The ViewModel's init and the first resume both land here. Two restores in flight
        // opened two connections, and the host dropped one of them.
        if (restoreJob?.isActive == true) return

        restoreJob = scope.launch {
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
                    // Disconnected on purpose: the Remote Control screen offers Reconnect instead.
                    if (preferences[KEY_SESSION_PAUSED] == true) return@launch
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

    /** Ends the connection but keeps the pairing, so the user can reconnect without the code. */
    fun disconnect() {
        scope.launch {
            try {
                context.dataStore.edit { preferences -> preferences[KEY_SESSION_PAUSED] = true }
            } catch (_: Exception) {}
        }
        stopAll()
    }

    fun stopAll(keepRoleState: Boolean = false) {
        reconnectJob?.cancel()
        reconnectJob = null

        releaseHostLocks()
        if (hostServiceStarted) {
            RemoteHostService.stop(context)
            hostServiceStarted = false
        }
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
        pendingControllerSocket?.cancel()
        pendingControllerSocket = null

        if (!keepRoleState) {
            _state.value = RemoteState()
        }
    }
}
