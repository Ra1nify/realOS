package io.github.ra1nify.realos.mydevices

import io.github.ra1nify.realos.util.RealOSLog as Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class HaServerInfo(
    val version: String,
    val locationName: String,
)

sealed interface HaResult<out T> {
    data class Success<T>(val data: T) : HaResult<T>
    data class Failure(
        val stage: HaConnectionStage,
        val message: String,
        val httpCode: Int = 0,
    ) : HaResult<Nothing>
}

internal data class WsFrame(
    val fin: Boolean,
    val opcode: Int,
    val payload: ByteArray,
)

/**
 * Dependency-free Home Assistant REST and WebSocket client.
 *
 * All connections stay strictly inside the realOS app process and obey [MyDevicesConfig.validateServerUrl].
 */
class HaRestWsClient {

    companion object {
        private const val TAG = "RealOS-HaClient"
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val READ_TIMEOUT_MS = 10_000
        private const val WS_READ_TIMEOUT_MS = 45_000
        private const val MAX_HTTP_BYTES = 1_048_576
        private const val MAX_WS_FRAME_BYTES = 2 * 1024 * 1024
        private const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

        private val random = SecureRandom()

        fun computeWebSocketAccept(secKey: String): String {
            val sha1 = MessageDigest.getInstance("SHA-1")
                .digest((secKey + WS_GUID).toByteArray(Charsets.US_ASCII))
            return Base64.getEncoder().encodeToString(sha1)
        }

        internal fun encodeMaskedFrame(opcode: Int, payload: ByteArray): ByteArray {
            val maskKey = ByteArray(4).also { random.nextBytes(it) }
            val len = payload.size
            val out = ByteArrayOutputStream(len + 14)
            out.write(0x80 or (opcode and 0x0F))
            when {
                len < 126 -> out.write(0x80 or len)
                len <= 65535 -> {
                    out.write(0x80 or 126)
                    out.write((len ushr 8) and 0xFF)
                    out.write(len and 0xFF)
                }
                else -> {
                    out.write(0x80 or 127)
                    val lenLong = len.toLong()
                    for (shift in 56 downTo 0 step 8) {
                        out.write(((lenLong ushr shift) and 0xFFL).toInt())
                    }
                }
            }
            out.write(maskKey)
            for (i in payload.indices) {
                out.write(payload[i].toInt() xor maskKey[i and 3].toInt())
            }
            return out.toByteArray()
        }

        internal fun readFrame(input: DataInputStream): WsFrame {
            val b0 = input.readUnsignedByte()
            val b1 = input.readUnsignedByte()
            val fin = (b0 and 0x80) != 0
            val opcode = b0 and 0x0F
            val masked = (b1 and 0x80) != 0
            val lenIndicator = b1 and 0x7F
            val payloadLenLong: Long = when (lenIndicator) {
                126 -> input.readUnsignedShort().toLong()
                127 -> input.readLong()
                else -> lenIndicator.toLong()
            }
            if (payloadLenLong < 0L || payloadLenLong > MAX_WS_FRAME_BYTES) {
                throw IOException("WebSocket frame length out of bounds: $payloadLenLong")
            }
            val payloadLen = payloadLenLong.toInt()
            val maskKey = if (masked) ByteArray(4).also { input.readFully(it) } else null
            val data = ByteArray(payloadLen)
            input.readFully(data)
            if (maskKey != null) {
                for (i in data.indices) {
                    data[i] = (data[i].toInt() xor maskKey[i and 3].toInt()).toByte()
                }
            }
            return WsFrame(fin = fin, opcode = opcode, payload = data)
        }
    }

    suspend fun fetchConfig(
        rawUrl: String,
        token: String,
        allowLanCleartext: Boolean,
    ): HaResult<HaServerInfo> = withContext(Dispatchers.IO) {
        val valid = validateOrFail(rawUrl, token, allowLanCleartext)
            ?: return@withContext buildValidationFailure(rawUrl, token, allowLanCleartext)

        when (val res = executeHttp("GET", "${valid.normalizedHttpUrl}/api/config", token, null)) {
            is HaResult.Failure -> res
            is HaResult.Success -> runCatching {
                val json = JSONObject(res.data)
                HaResult.Success(
                    HaServerInfo(
                        version = json.optString("version").trim(),
                        locationName = json.optString("location_name").trim(),
                    )
                )
            }.getOrElse {
                HaResult.Failure(HaConnectionStage.NETWORK_ERROR, "Invalid config response: ${it.message}")
            }
        }
    }

    suspend fun fetchStates(
        rawUrl: String,
        token: String,
        allowLanCleartext: Boolean,
    ): HaResult<List<SmartDevice>> = withContext(Dispatchers.IO) {
        val valid = validateOrFail(rawUrl, token, allowLanCleartext)
            ?: return@withContext buildValidationFailure(rawUrl, token, allowLanCleartext)

        when (val res = executeHttp("GET", "${valid.normalizedHttpUrl}/api/states", token, null)) {
            is HaResult.Failure -> res
            is HaResult.Success -> runCatching {
                val array = JSONArray(res.data)
                val now = System.currentTimeMillis()
                val limit = minOf(array.length(), MyDevicesContract.MAX_AVAILABLE_ENTITIES * 4)
                val devices = ArrayList<SmartDevice>()
                for (i in 0 until limit) {
                    val item = array.optJSONObject(i) ?: continue
                    val device = SmartDevice.fromHaStateJson(item, now) ?: continue
                    devices.add(device)
                    if (devices.size >= MyDevicesContract.MAX_AVAILABLE_ENTITIES) break
                }
                HaResult.Success(devices)
            }.getOrElse {
                HaResult.Failure(HaConnectionStage.NETWORK_ERROR, "Invalid states response: ${it.message}")
            }
        }
    }

    suspend fun callService(
        rawUrl: String,
        token: String,
        allowLanCleartext: Boolean,
        device: SmartDevice,
        action: SmartActionType,
        value: String? = null,
        mode: String? = null,
        activeWs: ActiveWebSocketSession? = null,
    ): HaResult<Unit> {
        val command = mapServiceCall(device, action, value, mode)
            ?: return HaResult.Failure(HaConnectionStage.NETWORK_ERROR, "Unsupported action ${action.wireName} for ${device.domain.wireName}")

        if (activeWs != null && activeWs.sendCallService(command.domain, command.service, command.data)) {
            return HaResult.Success(Unit)
        }

        return withContext(Dispatchers.IO) {
            val valid = validateOrFail(rawUrl, token, allowLanCleartext)
                ?: return@withContext buildValidationFailure(rawUrl, token, allowLanCleartext)
            val endpoint = "${valid.normalizedHttpUrl}/api/services/${command.domain}/${command.service}"
            when (val res = executeHttp("POST", endpoint, token, command.data.toString())) {
                is HaResult.Failure -> res
                is HaResult.Success -> HaResult.Success(Unit)
            }
        }
    }

    internal data class HaServiceCommand(
        val domain: String,
        val service: String,
        val data: JSONObject,
    )

    internal fun mapServiceCall(
        device: SmartDevice,
        action: SmartActionType,
        value: String?,
        mode: String?,
    ): HaServiceCommand? {
        val entityId = device.entityId
        val payload = JSONObject().put("entity_id", entityId)
        val service = when (device.domain) {
            SmartDeviceDomain.LIGHT -> when (action) {
                SmartActionType.TOGGLE -> "toggle"
                SmartActionType.TURN_ON -> "turn_on"
                SmartActionType.TURN_OFF -> "turn_off"
                SmartActionType.SET_BRIGHTNESS -> {
                    val pct = value?.toIntOrNull()?.coerceIn(0, 100) ?: return null
                    if (pct <= 0) "turn_off" else {
                        payload.put("brightness_pct", pct)
                        "turn_on"
                    }
                }
                else -> return null
            }

            SmartDeviceDomain.SWITCH -> when (action) {
                SmartActionType.TOGGLE -> "toggle"
                SmartActionType.TURN_ON -> "turn_on"
                SmartActionType.TURN_OFF -> "turn_off"
                else -> return null
            }

            SmartDeviceDomain.CLIMATE -> when (action) {
                SmartActionType.TURN_ON -> {
                    val nextMode = mode?.takeIf { it.isNotBlank() && it != "off" }
                        ?: device.hvacModes.firstOrNull { it != "off" }
                    if (nextMode != null) {
                        payload.put("hvac_mode", nextMode)
                        "set_hvac_mode"
                    } else {
                        "turn_on"
                    }
                }
                SmartActionType.TURN_OFF -> "turn_off"
                SmartActionType.TOGGLE -> if (device.isActive) "turn_off" else {
                    val nextMode = device.hvacModes.firstOrNull { it != "off" } ?: "cool"
                    payload.put("hvac_mode", nextMode)
                    "set_hvac_mode"
                }
                SmartActionType.SET_TEMPERATURE -> {
                    val temp = value?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
                    payload.put("temperature", temp)
                    "set_temperature"
                }
                SmartActionType.SET_HVAC_MODE -> {
                    val nextMode = mode?.trim()?.takeIf { it.isNotEmpty() } ?: return null
                    payload.put("hvac_mode", nextMode)
                    "set_hvac_mode"
                }
                else -> return null
            }

            SmartDeviceDomain.COVER -> when (action) {
                SmartActionType.TOGGLE -> if (device.isActive) "close_cover" else "open_cover"
                SmartActionType.OPEN_COVER, SmartActionType.TURN_ON -> "open_cover"
                SmartActionType.CLOSE_COVER, SmartActionType.TURN_OFF -> "close_cover"
                SmartActionType.STOP_COVER -> "stop_cover"
                SmartActionType.SET_POSITION -> {
                    val pos = value?.toIntOrNull()?.coerceIn(0, 100) ?: return null
                    payload.put("position", pos)
                    "set_cover_position"
                }
                else -> return null
            }

            SmartDeviceDomain.LOCK -> when (action) {
                SmartActionType.TOGGLE -> if (device.isActive) "lock" else "unlock"
                SmartActionType.LOCK, SmartActionType.TURN_ON -> "lock"
                SmartActionType.UNLOCK, SmartActionType.TURN_OFF -> "unlock"
                else -> return null
            }

            SmartDeviceDomain.SENSOR -> return null
        }
        return HaServiceCommand(device.domain.haDomain, service, payload)
    }

    interface WebSocketListener {
        fun onAuthenticated(session: ActiveWebSocketSession)
        fun onFullStates(devices: List<SmartDevice>)
        fun onStateChanged(device: SmartDevice)
        fun onAuthFailed(message: String)
    }

    /** Blocking RFC 6455 session loop meant to run inside a cancellable IO coroutine. */
    fun openWebSocketBlocking(
        rawUrl: String,
        token: String,
        allowLanCleartext: Boolean,
        listener: WebSocketListener,
    ): HaResult<Unit> {
        val valid = validateOrFail(rawUrl, token, allowLanCleartext)
            ?: return buildValidationFailure(rawUrl, token, allowLanCleartext)

        val uri = URI(valid.normalizedHttpUrl)
        val isTls = uri.scheme.equals("https", ignoreCase = true)
        val host = uri.host
        val port = if (uri.port != -1) uri.port else if (isTls) 443 else 80
        val basePath = uri.rawPath?.trimEnd('/') ?: ""
        val wsPath = "$basePath/api/websocket"

        var socket: Socket? = null
        var session: ActiveWebSocketSession? = null
        return try {
            val rawSocket = Socket()
            rawSocket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            rawSocket.soTimeout = WS_READ_TIMEOUT_MS
            socket = if (isTls) {
                val sslSocket = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                    .createSocket(rawSocket, host, port, true) as SSLSocket
                sslSocket.startHandshake()
                sslSocket
            } else {
                rawSocket
            }

            val output = BufferedOutputStream(socket.getOutputStream())
            val rawInput = BufferedInputStream(socket.getInputStream())
            val secKeyBytes = ByteArray(16).also { random.nextBytes(it) }
            val secKey = Base64.getEncoder().encodeToString(secKeyBytes)
            val hostHeader = if ((isTls && port == 443) || (!isTls && port == 80)) host else "$host:$port"

            val handshake = buildString {
                append("GET ").append(wsPath).append(" HTTP/1.1\r\n")
                append("Host: ").append(hostHeader).append("\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: ").append(secKey).append("\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                append("\r\n")
            }
            output.write(handshake.toByteArray(Charsets.US_ASCII))
            output.flush()

            val headers = readHttpResponseHeaders(rawInput)
            if (!headers.statusLine.contains(" 101 ")) {
                Log.w(TAG, "WS handshake rejected for $host:$port$wsPath: ${headers.statusLine}")
                return HaResult.Failure(HaConnectionStage.NETWORK_ERROR, "WebSocket handshake rejected: ${headers.statusLine}")
            }
            val expectedAccept = computeWebSocketAccept(secKey)
            val actualAccept = headers.headers["sec-websocket-accept"]
            if (actualAccept != expectedAccept) {
                Log.w(TAG, "WS invalid Sec-WebSocket-Accept from $host:$port")
                return HaResult.Failure(HaConnectionStage.NETWORK_ERROR, "Invalid Sec-WebSocket-Accept header")
            }
            Log.i(TAG, "WS connected to $host:$port$wsPath (tls=$isTls)")

            val active = ActiveWebSocketSession(socket, output)
            session = active
            val dataIn = DataInputStream(rawInput)
            val fragmentBuffer = ByteArrayOutputStream()
            var fragmentOpcode = 0

            while (active.isOpen) {
                val frame = readFrame(dataIn)
                when (frame.opcode) {
                    0x8 -> {
                        active.close()
                        break
                    }
                    0x9 -> active.sendControlFrame(0xA, frame.payload) // Pong
                    0xA -> Unit // Pong ignored
                    0x0, 0x1, 0x2 -> {
                        if (frame.opcode != 0x0) {
                            fragmentOpcode = frame.opcode
                            fragmentBuffer.reset()
                        }
                        if (fragmentBuffer.size() + frame.payload.size > MAX_WS_FRAME_BYTES) {
                            throw IOException("Fragmented WebSocket message exceeded limit")
                        }
                        fragmentBuffer.write(frame.payload)
                        if (frame.fin && (fragmentOpcode == 0x1 || frame.opcode == 0x1)) {
                            val text = fragmentBuffer.toString(Charsets.UTF_8.name())
                            fragmentBuffer.reset()
                            val keepRunning = handleWsMessage(text, token, active, listener)
                            if (!keepRunning) {
                                active.close()
                                return HaResult.Failure(HaConnectionStage.AUTH_ERROR, "Authentication failed")
                            }
                        }
                    }
                }
            }
            HaResult.Success(Unit)
        } catch (_: EOFException) {
            Log.w(TAG, "WS EOF from $host:$port")
            HaResult.Failure(HaConnectionStage.NETWORK_ERROR, "WebSocket closed by peer")
        } catch (t: Throwable) {
            Log.w(TAG, "WS error on $host:$port: ${t.javaClass.simpleName}: ${t.message}")
            HaResult.Failure(HaConnectionStage.NETWORK_ERROR, t.message ?: t.javaClass.simpleName)
        } finally {
            session?.close()
            runCatching { socket?.close() }
        }
    }

    private fun handleWsMessage(
        text: String,
        token: String,
        session: ActiveWebSocketSession,
        listener: WebSocketListener,
    ): Boolean {
        val msg = runCatching { JSONObject(text) }.getOrNull() ?: return true
        when (msg.optString("type")) {
            "auth_required" -> {
                Log.d(TAG, "WS auth_required received; sending token")
                session.sendText(JSONObject().put("type", "auth").put("access_token", token).toString())
            }
            "auth_ok" -> {
                Log.i(TAG, "WS auth_ok; requesting states and subscribing")
                listener.onAuthenticated(session)
                session.sendRequest(JSONObject().put("type", "get_states"))
                session.sendRequest(
                    JSONObject()
                        .put("type", "subscribe_events")
                        .put("event_type", "state_changed")
                )
            }
            "auth_invalid" -> {
                val errMsg = msg.optString("message").ifEmpty { "Invalid access token" }
                Log.w(TAG, "WS auth_invalid: $errMsg")
                listener.onAuthFailed(errMsg)
                return false
            }
            "result" -> {
                if (msg.optBoolean("success", false)) {
                    val resultArray = msg.optJSONArray("result")
                    if (resultArray != null) {
                        val now = System.currentTimeMillis()
                        val limit = minOf(resultArray.length(), MyDevicesContract.MAX_AVAILABLE_ENTITIES * 4)
                        val devices = ArrayList<SmartDevice>()
                        for (i in 0 until limit) {
                            val obj = resultArray.optJSONObject(i) ?: continue
                            val device = SmartDevice.fromHaStateJson(obj, now) ?: continue
                            devices.add(device)
                            if (devices.size >= MyDevicesContract.MAX_AVAILABLE_ENTITIES) break
                        }
                        listener.onFullStates(devices)
                    }
                }
            }
            "event" -> {
                val eventObj = msg.optJSONObject("event") ?: return true
                if (eventObj.optString("event_type") == "state_changed") {
                    val newState = eventObj.optJSONObject("data")?.optJSONObject("new_state") ?: return true
                    val device = SmartDevice.fromHaStateJson(newState) ?: return true
                    listener.onStateChanged(device)
                }
            }
        }
        return true
    }

    private fun validateOrFail(rawUrl: String, token: String, allowLanCleartext: Boolean): UrlCheckResult.Valid? {
        if (token.isBlank()) return null
        return MyDevicesConfig.validateServerUrl(rawUrl, allowLanCleartext) as? UrlCheckResult.Valid
    }

    private fun <T> buildValidationFailure(
        rawUrl: String,
        token: String,
        allowLanCleartext: Boolean,
    ): HaResult<T> {
        if (token.isBlank()) {
            return HaResult.Failure(HaConnectionStage.AUTH_ERROR, "Access token is empty")
        }
        return when (val check = MyDevicesConfig.validateServerUrl(rawUrl, allowLanCleartext)) {
            is UrlCheckResult.Invalid -> when (check.error) {
                UrlValidationError.CLEARTEXT_DISABLED -> HaResult.Failure(
                    HaConnectionStage.CLEARTEXT_BLOCKED,
                    "LAN HTTP/WS is disabled; enable the temporary LAN cleartext switch or use HTTPS",
                )
                UrlValidationError.CLEARTEXT_PUBLIC_BLOCKED -> HaResult.Failure(
                    HaConnectionStage.CLEARTEXT_BLOCKED,
                    "Cleartext HTTP/WS is only permitted for LAN addresses",
                )
                UrlValidationError.EMPTY -> HaResult.Failure(HaConnectionStage.IDLE, "Server URL is empty")
                UrlValidationError.INVALID_URL, UrlValidationError.UNSUPPORTED_SCHEME -> HaResult.Failure(
                    HaConnectionStage.NETWORK_ERROR,
                    "Invalid Home Assistant URL",
                )
            }
            is UrlCheckResult.Valid -> HaResult.Failure(HaConnectionStage.NETWORK_ERROR, "Unknown error")
        }
    }

    private fun executeHttp(
        method: String,
        urlString: String,
        token: String,
        bodyJson: String?,
    ): HaResult<String> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
                if (bodyJson != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            if (bodyJson != null) {
                conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.let { readBoundedUtf8(it) }.orEmpty()
            Log.d(TAG, "HTTP $method $urlString -> $code (${text.length} bytes)")
            if (code == 401 || code == 403) {
                Log.w(TAG, "HTTP $method $urlString unauthorized ($code)")
                HaResult.Failure(HaConnectionStage.AUTH_ERROR, "HTTP $code: unauthorized", code)
            } else if (code !in 200..299) {
                Log.w(TAG, "HTTP $method $urlString failed with status $code")
                HaResult.Failure(HaConnectionStage.NETWORK_ERROR, "HTTP $code", code)
            } else {
                HaResult.Success(text)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "HTTP $method $urlString exception: ${t.javaClass.simpleName}: ${t.message}")
            HaResult.Failure(HaConnectionStage.NETWORK_ERROR, t.message ?: t.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    private fun readBoundedUtf8(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            val allowed = minOf(n, MAX_HTTP_BYTES - total)
            if (allowed > 0) {
                out.write(buf, 0, allowed)
                total += allowed
            }
            if (total >= MAX_HTTP_BYTES) break
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private data class HandshakeHeaders(
        val statusLine: String,
        val headers: Map<String, String>,
    )

    private fun readHttpResponseHeaders(input: InputStream): HandshakeHeaders {
        val raw = ByteArrayOutputStream()
        var matched = 0
        while (raw.size() < 16_384) {
            val b = input.read()
            if (b < 0) throw EOFException("Unexpected EOF during WebSocket handshake")
            raw.write(b)
            matched = when {
                (matched == 0 || matched == 2) && b == '\r'.code -> matched + 1
                (matched == 1 || matched == 3) && b == '\n'.code -> matched + 1
                else -> 0
            }
            if (matched == 4) break
        }
        val text = raw.toString(Charsets.US_ASCII.name())
        val lines = text.split("\r\n").filter { it.isNotEmpty() }
        val status = lines.firstOrNull().orEmpty()
        val map = HashMap<String, String>()
        for (i in 1 until lines.size) {
            val idx = lines[i].indexOf(':')
            if (idx > 0) {
                val key = lines[i].substring(0, idx).trim().lowercase(Locale.US)
                val value = lines[i].substring(idx + 1).trim()
                map[key] = value
            }
        }
        return HandshakeHeaders(status, map)
    }

    class ActiveWebSocketSession(
        private val socket: Socket,
        private val output: OutputStream,
    ) {
        private val writeLock = Any()
        private var nextMsgId = 1

        @Volatile
        var isOpen: Boolean = true
            private set

        fun sendRequest(payload: JSONObject): Boolean {
            val frame = synchronized(writeLock) {
                if (!isOpen) return false
                payload.put("id", nextMsgId++)
                encodeMaskedFrame(0x1, payload.toString().toByteArray(Charsets.UTF_8))
            }
            return writeRaw(frame)
        }

        fun sendCallService(domain: String, service: String, serviceData: JSONObject): Boolean {
            val msg = JSONObject()
                .put("type", "call_service")
                .put("domain", domain)
                .put("service", service)
                .put("service_data", serviceData)
            return sendRequest(msg)
        }

        fun sendText(text: String): Boolean {
            if (!isOpen) return false
            return writeRaw(encodeMaskedFrame(0x1, text.toByteArray(Charsets.UTF_8)))
        }

        fun sendControlFrame(opcode: Int, payload: ByteArray): Boolean {
            if (!isOpen) return false
            return writeRaw(encodeMaskedFrame(opcode, payload))
        }

        private fun writeRaw(bytes: ByteArray): Boolean = synchronized(writeLock) {
            if (!isOpen) return false
            runCatching {
                output.write(bytes)
                output.flush()
                true
            }.getOrElse {
                isOpen = false
                false
            }
        }

        fun close() {
            synchronized(writeLock) {
                if (!isOpen) return
                isOpen = false
                runCatching {
                    output.write(encodeMaskedFrame(0x8, ByteArray(0)))
                    output.flush()
                }
                runCatching { socket.close() }
            }
        }
    }
}
