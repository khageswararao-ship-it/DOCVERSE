package com.docverse.app.core.connect

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.core.content.ContextCompat
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID

enum class NearbyTransport(val label: String) {
    WIFI_LOCAL("Local Wi-Fi / Hotspot (Fast)"),
    BLUETOOTH("Bluetooth Direct (Zero Network)")
}

data class DiscoveredNearbyPeer(
    val id: String,
    val name: String,
    val transport: NearbyTransport,
    val host: String? = null,
    val port: Int = 0,
    val bluetoothAddress: String? = null
)

data class PendingNearbyApproval(
    val senderDeviceName: String,
    val transport: NearbyTransport,
    val messageText: String,
    val files: List<ConnectFileItem>,
    val totalBytes: Long,
    val decisionDeferred: CompletableDeferred<Boolean>
)

data class NearbyUiState(
    val isListeningWifi: Boolean = false,
    val isListeningBluetooth: Boolean = false,
    val listeningHostPort: String = "",
    val isDiscovering: Boolean = false,
    val peers: List<DiscoveredNearbyPeer> = emptyList(),
    val pendingApproval: PendingNearbyApproval? = null,
    val progress: Float = 0f,
    val statusText: String = "",
    val isTransferring: Boolean = false
)

class NearbyTransferManager(
    context: Context,
    private val vaultRepo: VaultRepository,
    private val connectDb: ConnectDb
) {
    private val appContext = context.applicationContext
    private val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
    private val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val btAdapter: BluetoothAdapter? get() = btManager?.adapter
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val nearbyTmpDir = File(appContext.cacheDir, "nearby_tmp").apply { mkdirs() }

    private val _state = MutableStateFlow(NearbyUiState())
    val state: StateFlow<NearbyUiState> = _state.asStateFlow()

    private var wifiServerSocket: ServerSocket? = null
    private var wifiRegListener: NsdManager.RegistrationListener? = null
    private var wifiDiscListener: NsdManager.DiscoveryListener? = null
    private var btServerSocket: BluetoothServerSocket? = null
    private var btReceiverRegistered = false

    private val btDiscoveryReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            if (intent.action == BluetoothDevice.ACTION_FOUND) {
                val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                if (dev != null) {
                    val label = runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: dev.address
                    addOrUpdatePeer(
                        DiscoveredNearbyPeer(
                            id = "bt_${dev.address}",
                            name = "$label (BT)",
                            transport = NearbyTransport.BLUETOOTH,
                            bluetoothAddress = dev.address
                        )
                    )
                }
            }
        }
    }

    fun requiredBluetoothPermissions(): Array<String> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(
            android.Manifest.permission.BLUETOOTH_SCAN,
            android.Manifest.permission.BLUETOOTH_CONNECT,
            android.Manifest.permission.BLUETOOTH_ADVERTISE
        )
    } else {
        arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
    }

    fun hasBluetoothPermissions(): Boolean = requiredBluetoothPermissions().all {
        ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
    }

    fun isBluetoothAvailableAndOn(): Boolean = btAdapter?.isEnabled == true

    fun startWifiListener(scope: CoroutineScope) {
        if (wifiServerSocket != null) return
        scope.launch(Dispatchers.IO) {
            runCatching {
                val srv = ServerSocket(0)
                wifiServerSocket = srv
                val port = srv.localPort
                val localIp = findLocalIpv4() ?: "Wi-Fi Local"
                _state.update {
                    it.copy(
                        isListeningWifi = true,
                        listeningHostPort = "$localIp:$port",
                        statusText = "Listening on Local Wi-Fi ($localIp:$port)"
                    )
                }
                registerNsdService(port)

                while (!srv.isClosed) {
                    val clientSock = srv.accept()
                    handleIncomingSocket(
                        input = clientSock.getInputStream(),
                        output = clientSock.getOutputStream(),
                        transport = NearbyTransport.WIFI_LOCAL
                    ) { clientSock.close() }
                }
            }.onFailure { err ->
                _state.update { it.copy(isListeningWifi = false, statusText = "Wi-Fi listener stopped: ${err.message}") }
            }
        }
    }

    fun stopWifiListener() {
        runCatching { wifiRegListener?.let { nsdManager?.unregisterService(it) } }
        wifiRegListener = null
        runCatching { wifiServerSocket?.close() }
        wifiServerSocket = null
        _state.update { it.copy(isListeningWifi = false, listeningHostPort = "") }
    }

    @SuppressLint("MissingPermission")
    fun startBluetoothListener(scope: CoroutineScope) {
        if (!hasBluetoothPermissions() || !isBluetoothAvailableAndOn()) {
            _state.update { it.copy(statusText = "Enable Bluetooth and grant Nearby permissions first.") }
            return
        }
        if (btServerSocket != null) return

        scope.launch(Dispatchers.IO) {
            runCatching {
                val adapter = btAdapter ?: throw IllegalStateException("Bluetooth unavailable")
                val srv = adapter.listenUsingInsecureRfcommWithServiceRecord("DOCVERSE_NEARBY", DOCVERSE_BT_UUID)
                btServerSocket = srv
                _state.update { it.copy(isListeningBluetooth = true, statusText = "Listening via Bluetooth RFCOMM (Offline)") }

                while (btServerSocket != null) {
                    val sock: BluetoothSocket = srv.accept()
                    handleIncomingSocket(
                        input = sock.inputStream,
                        output = sock.outputStream,
                        transport = NearbyTransport.BLUETOOTH
                    ) { sock.close() }
                }
            }.onFailure { err ->
                _state.update { it.copy(isListeningBluetooth = false, statusText = "Bluetooth listener closed: ${err.message}") }
            }
        }
    }

    fun stopBluetoothListener() {
        runCatching { btServerSocket?.close() }
        btServerSocket = null
        _state.update { it.copy(isListeningBluetooth = false) }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        _state.update { it.copy(isDiscovering = true, peers = emptyList(), statusText = "Scanning Wi-Fi mDNS & Bluetooth devices...") }
        startNsdDiscovery()

        if (hasBluetoothPermissions() && isBluetoothAvailableAndOn()) {
            val adapter = btAdapter
            if (adapter != null) {
                runCatching {
                    adapter.bondedDevices?.forEach { dev ->
                        val label = runCatching { dev.name }.getOrNull()?.takeIf { it.isNotBlank() } ?: dev.address
                        addOrUpdatePeer(
                            DiscoveredNearbyPeer(
                                id = "bt_${dev.address}",
                                name = "$label (Paired BT)",
                                transport = NearbyTransport.BLUETOOTH,
                                bluetoothAddress = dev.address
                            )
                        )
                    }
                    if (!btReceiverRegistered) {
                        val filter = IntentFilter(BluetoothDevice.ACTION_FOUND)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            appContext.registerReceiver(btDiscoveryReceiver, filter, Context.RECEIVER_EXPORTED)
                        } else {
                            appContext.registerReceiver(btDiscoveryReceiver, filter)
                        }
                        btReceiverRegistered = true
                    }
                    if (adapter.isDiscovering) adapter.cancelDiscovery()
                    adapter.startDiscovery()
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun stopDiscovery() {
        runCatching { wifiDiscListener?.let { nsdManager?.stopServiceDiscovery(it) } }
        wifiDiscListener = null
        if (hasBluetoothPermissions()) {
            runCatching { btAdapter?.cancelDiscovery() }
        }
        if (btReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(btDiscoveryReceiver) }
            btReceiverRegistered = false
        }
        _state.update { it.copy(isDiscovering = false) }
    }

    fun respondToPendingApproval(accept: Boolean) {
        val pending = _state.value.pendingApproval ?: return
        pending.decisionDeferred.complete(accept)
        _state.update { it.copy(pendingApproval = null) }
    }

    @SuppressLint("MissingPermission")
    suspend fun sendToPeer(
        peer: DiscoveredNearbyPeer,
        docs: List<VaultDocument>,
        optionalMessage: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(docs.isNotEmpty()) { "Select files to send" }
            stopDiscovery()
            _state.update { it.copy(isTransferring = true, progress = 0f, statusText = "Connecting to ${peer.name}...") }

            if (peer.transport == NearbyTransport.WIFI_LOCAL) {
                val host = peer.host ?: throw IllegalArgumentException("Missing peer IP")
                Socket(host, peer.port).use { sock ->
                    sock.soTimeout = 90_000
                    runSenderWireProtocol(
                        input = sock.getInputStream(),
                        output = sock.getOutputStream(),
                        peerName = peer.name,
                        transport = NearbyTransport.WIFI_LOCAL,
                        docs = docs,
                        optionalMessage = optionalMessage
                    )
                }
            } else {
                require(hasBluetoothPermissions() && isBluetoothAvailableAndOn()) { "Bluetooth unavailable" }
                val addr = peer.bluetoothAddress ?: throw IllegalArgumentException("Missing BT address")
                val dev = btAdapter!!.getRemoteDevice(addr)
                val btSock = dev.createInsecureRfcommSocketToServiceRecord(DOCVERSE_BT_UUID)
                btSock.use { sock ->
                    sock.connect()
                    runSenderWireProtocol(
                        input = sock.inputStream,
                        output = sock.outputStream,
                        peerName = peer.name,
                        transport = NearbyTransport.BLUETOOTH,
                        docs = docs,
                        optionalMessage = optionalMessage
                    )
                }
            }
        }.also { res ->
            res.onFailure { err ->
                _state.update { it.copy(isTransferring = false, statusText = "Nearby send failed: ${err.message}") }
            }
            res.onSuccess {
                _state.update { it.copy(isTransferring = false, progress = 1f, statusText = "Delivered offline to ${peer.name}!") }
            }
        }
    }

    private suspend fun runSenderWireProtocol(
        input: InputStream,
        output: OutputStream,
        peerName: String,
        transport: NearbyTransport,
        docs: List<VaultDocument>,
        optionalMessage: String
    ) {
        val dis = DataInputStream(input)
        val dos = DataOutputStream(output)
        val sessionId = UUID.randomUUID().toString().take(8).uppercase()

        val hello = JSONObject(readFrameText(dis))
        val recPubB64 = hello.getString("pubkey_b64")
        val recName = hello.optString("device_name", peerName)

        val senderKp = ConnectCrypto.generateEphemeralKeyPair()
        val sessionKey = ConnectCrypto.deriveSharedSessionKey(senderKp, recPubB64, sessionId)
        val totalBytes = docs.sumOf { it.sizeBytes }

        try {
            val encMsg = ConnectCrypto.encryptMessage(sessionKey, optionalMessage, sessionId)
            val filesArr = JSONArray()
            docs.forEachIndexed { i, d ->
                filesArr.put(
                    JSONObject().apply {
                        put("file_id", "nb_$i")
                        put("filename", d.originalFilename)
                        put("mime_type", d.mimeType)
                        put("size_bytes", d.sizeBytes)
                        put("sha256_hash", d.sha256Hash)
                    }
                )
            }
            val manifest = JSONObject().apply {
                put("session_id", sessionId)
                put("device_name", deviceName)
                put("pubkey_b64", ConnectCrypto.encodePublicKeyB64(senderKp))
                put("message_ciphertext_b64", encMsg)
                put("total_bytes", totalBytes)
                put("files", filesArr)
            }
            writeFrameText(dos, manifest.toString())

            _state.update { it.copy(statusText = "Waiting for $recName to accept offline transfer...") }
            val resp = JSONObject(readFrameText(dis))
            if (!resp.optBoolean("accepted", false)) {
                connectDb.recordTransfer("send", transport.name.lowercase(), recName, docs.size, totalBytes, optionalMessage, "rejected")
                throw IllegalStateException("Receiver rejected nearby transfer")
            }

            nearbyTmpDir.mkdirs()
            docs.forEachIndexed { idx, doc ->
                _state.update { it.copy(statusText = "Sending ${doc.originalFilename} (${idx + 1}/${docs.size})...") }
                val plainTmp = vaultRepo.decryptForViewing(doc).getOrThrow()
                val encTmp = File(nearbyTmpDir, "nb_up_${UUID.randomUUID()}.enc")
                try {
                    plainTmp.inputStream().buffered().use { fi ->
                        encTmp.outputStream().buffered().use { fo ->
                            ConnectCrypto.encryptStreamWithSessionKey(sessionKey, fi, fo)
                        }
                    }
                    dos.writeLong(encTmp.length())
                    encTmp.inputStream().buffered().use { it.copyTo(dos) }
                    dos.flush()
                    _state.update { it.copy(progress = (idx + 1).toFloat() / docs.size.toFloat()) }
                } finally {
                    plainTmp.delete()
                    encTmp.delete()
                }
            }

            val finalAck = JSONObject(readFrameText(dis))
            require(finalAck.optBoolean("ok", false)) { "Receiver failed integrity verification" }
            connectDb.recordTransfer("send", transport.name.lowercase(), recName, docs.size, totalBytes, optionalMessage, "delivered")
        } finally {
            sessionKey.fill(0)
        }
    }

    private suspend fun handleIncomingSocket(
        input: InputStream,
        output: OutputStream,
        transport: NearbyTransport,
        closeSocket: () -> Unit
    ) {
        try {
            val dis = DataInputStream(input)
            val dos = DataOutputStream(output)
            val recKp = ConnectCrypto.generateEphemeralKeyPair()

            writeFrameText(
                dos,
                JSONObject()
                    .put("device_name", deviceName)
                    .put("pubkey_b64", ConnectCrypto.encodePublicKeyB64(recKp))
                    .toString()
            )

            val manifest = JSONObject(readFrameText(dis))
            val sessionId = manifest.getString("session_id")
            val senderName = manifest.optString("device_name", "Nearby Sender")
            val senderPub = manifest.getString("pubkey_b64")
            val msgCipher = manifest.optString("message_ciphertext_b64", "")
            val totalBytes = manifest.optLong("total_bytes", 0L)

            val files = mutableListOf<ConnectFileItem>()
            val arr = manifest.getJSONArray("files")
            for (i in 0 until arr.length()) {
                val f = arr.getJSONObject(i)
                files.add(
                    ConnectFileItem(
                        fileId = f.getString("file_id"),
                        filename = f.getString("filename"),
                        mimeType = f.optString("mime_type", "application/octet-stream"),
                        sizeBytes = f.optLong("size_bytes", 0L),
                        sha256Hash = f.optString("sha256_hash", "")
                    )
                )
            }

            val sessionKey = ConnectCrypto.deriveSharedSessionKey(recKp, senderPub, sessionId)
            try {
                val plainMsg = ConnectCrypto.decryptMessage(sessionKey, msgCipher, sessionId)
                val deferred = CompletableDeferred<Boolean>()
                _state.update {
                    it.copy(
                        pendingApproval = PendingNearbyApproval(
                            senderDeviceName = senderName,
                            transport = transport,
                            messageText = plainMsg,
                            files = files,
                            totalBytes = totalBytes,
                            decisionDeferred = deferred
                        ),
                        statusText = "Incoming nearby transfer from $senderName"
                    )
                }

                val accepted = deferred.await()
                writeFrameText(dos, JSONObject().put("accepted", accepted).toString())
                if (!accepted) {
                    connectDb.recordTransfer("receive", transport.name.lowercase(), senderName, files.size, totalBytes, plainMsg, "rejected")
                    _state.update { it.copy(statusText = "Rejected nearby transfer.") }
                    return
                }

                _state.update { it.copy(isTransferring = true, progress = 0f) }
                nearbyTmpDir.mkdirs()
                val recFolderId = ensureReceivedFolderId()

                files.forEachIndexed { idx, fileItem ->
                    _state.update { it.copy(statusText = "Receiving ${fileItem.filename} (${idx + 1}/${files.size})...") }
                    val encLen = dis.readLong()
                    require(encLen in 1L..(500L * 1024L * 1024L)) { "Invalid nearby payload length" }
                    val encTmp = File(nearbyTmpDir, "nb_dl_${UUID.randomUUID()}.enc")
                    val plainTmp = File(nearbyTmpDir, "nb_plain_${UUID.randomUUID()}_${fileItem.filename}")
                    try {
                        encTmp.outputStream().buffered().use { out ->
                            copyExactBytes(dis, out, encLen)
                        }
                        encTmp.inputStream().buffered().use { fi ->
                            plainTmp.outputStream().buffered().use { fo ->
                                ConnectCrypto.decryptStreamWithSessionKey(sessionKey, fi, fo)
                            }
                        }
                        val sha = sha256File(plainTmp)
                        if (fileItem.sha256Hash.isNotBlank() && sha != fileItem.sha256Hash) {
                            throw SecurityException("SHA-256 checksum mismatch for ${fileItem.filename}")
                        }
                        vaultRepo.importLocalFile(
                            file = plainTmp,
                            displayFilename = fileItem.filename,
                            targetFolderId = recFolderId,
                            auditEvent = "NEARBY_RECEIVE"
                        ).getOrThrow()
                        _state.update { it.copy(progress = (idx + 1).toFloat() / files.size.toFloat()) }
                    } finally {
                        encTmp.delete()
                        plainTmp.delete()
                    }
                }

                writeFrameText(dos, JSONObject().put("ok", true).toString())
                connectDb.recordTransfer("receive", transport.name.lowercase(), senderName, files.size, totalBytes, plainMsg, "received")
                _state.update { it.copy(isTransferring = false, progress = 1f, statusText = "Received ${files.size} file(s) offline into Vault!") }
            } finally {
                sessionKey.fill(0)
            }
        } catch (e: Exception) {
            _state.update { it.copy(isTransferring = false, pendingApproval = null, statusText = "Nearby error: ${e.message}") }
        } finally {
            runCatching { closeSocket() }
        }
    }

    private fun registerNsdService(port: Int) {
        val info = NsdServiceInfo().apply {
            serviceName = "DOCVERSE_${deviceName.take(12)}"
            serviceType = NSD_SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(nsdServiceInfo: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(arg0: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        wifiRegListener = listener
        runCatching { nsdManager?.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }
    }

    private fun startNsdDiscovery() {
        val mgr = nsdManager ?: return
        runCatching { wifiDiscListener?.let { mgr.stopServiceDiscovery(it) } }
        val discListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("docverse", ignoreCase = true)) {
                    @Suppress("DEPRECATION")
                    mgr.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(resolved: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val hostAddr = resolved.host?.hostAddress ?: return
                            addOrUpdatePeer(
                                DiscoveredNearbyPeer(
                                    id = "wifi_${hostAddr}_${resolved.port}",
                                    name = "${resolved.serviceName} (Wi-Fi)",
                                    transport = NearbyTransport.WIFI_LOCAL,
                                    host = hostAddr,
                                    port = resolved.port
                                )
                            )
                        }
                    })
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        wifiDiscListener = discListener
        runCatching { mgr.discoverServices(NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discListener) }
    }

    private fun addOrUpdatePeer(peer: DiscoveredNearbyPeer) {
        _state.update { st ->
            val filtered = st.peers.filterNot { it.id == peer.id }
            st.copy(peers = filtered + peer)
        }
    }

    private fun ensureReceivedFolderId(): String? {
        val current = vaultRepo.state.value.folders
            .firstOrNull { it.parentId == null && it.name.equals("Received", ignoreCase = true) }
        if (current != null) return current.id
        vaultRepo.createFolder("Received", null)
        return vaultRepo.state.value.folders
            .firstOrNull { it.parentId == null && it.name.equals("Received", ignoreCase = true) }?.id
    }

    private fun findLocalIpv4(): String? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address }
            ?.hostAddress
    }.getOrNull()

    private fun writeFrameText(dos: DataOutputStream, jsonText: String) {
        val b = jsonText.toByteArray(Charsets.UTF_8)
        dos.writeInt(b.size)
        dos.write(b)
        dos.flush()
    }

    private fun readFrameText(dis: DataInputStream): String {
        val len = dis.readInt()
        require(len in 1..(4 * 1024 * 1024)) { "Invalid control frame size" }
        val buf = ByteArray(len)
        dis.readFully(buf)
        return String(buf, Charsets.UTF_8)
    }

    private fun copyExactBytes(dis: DataInputStream, out: OutputStream, total: Long) {
        val buf = ByteArray(64 * 1024)
        var remaining = total
        while (remaining > 0) {
            val toRead = minOf(buf.size.toLong(), remaining).toInt()
            val n = dis.read(buf, 0, toRead)
            if (n <= 0) throw java.io.EOFException("Unexpected stream EOF")
            out.write(buf, 0, n)
            remaining -= n
        }
        out.flush()
    }

    private fun sha256File(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val NSD_SERVICE_TYPE = "_docverse._tcp."
        val DOCVERSE_BT_UUID: UUID = UUID.fromString("8e7c9b10-5c41-4a38-b55a-112233445566")
    }
}
