package com.example.blemeshemergency.mesh

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.nio.charset.Charset
import java.util.UUID
import kotlin.random.Random

class ArcnetMeshController private constructor(
    context: Context
) : MeshDelegate {

    companion object {
        private const val TAG = "ArcnetMeshController"

        @Volatile
        private var INSTANCE: ArcnetMeshController? = null

        fun getInstance(context: Context): ArcnetMeshController {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ArcnetMeshController(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val meshService: MeshService = MeshService(appContext)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private var nickname: String = "ARCNET"

    private val _status = MutableStateFlow<MeshStatus>(MeshStatus.Idle)
    val status: StateFlow<MeshStatus> = _status

    private val _statusText = MutableStateFlow("Idle")
    val statusText: StateFlow<String> = _statusText

    private val _incomingMessages = MutableSharedFlow<MeshMessage>(
        replay = 0,
        extraBufferCapacity = 64
    )
    val incomingMessages: SharedFlow<MeshMessage> = _incomingMessages

    private val _peers = MutableStateFlow<List<String>>(emptyList())
    val peers: StateFlow<List<String>> = _peers

    init {
        meshService.delegate = this
    }

    fun setNickname(name: String) {
        nickname = name.ifBlank { "ARCNET" }
        meshService.updateLocalNickname(nickname)
    }

    fun start() {
        if (_status.value is MeshStatus.Running) return
        Log.i(TAG, "Starting ARCNET mesh")
        _status.value = MeshStatus.Starting
        _statusText.value = "Starting mesh…"
        meshService.start { text ->
            _statusText.value = text
        }
        _status.value = MeshStatus.Running
    }

    fun stop() {
        if (_status.value is MeshStatus.Stopped || _status.value is MeshStatus.Idle) return
        Log.i(TAG, "Stopping ARCNET mesh")
        _status.value = MeshStatus.Stopping
        _statusText.value = "Stopping…"
        meshService.stop()
        _status.value = MeshStatus.Stopped
        _statusText.value = "Stopped"
    }

    fun sendBroadcast(text: String) {
        if (text.isBlank()) return
        meshService.sendBroadcast(text.trim())
    }

    override fun onMessageReceived(message: MeshMessage) {
        Log.d(
            TAG,
            "onMessageReceived: id=${message.id} from=${message.senderName} content=${message.content}"
        )
        scope.launch { _incomingMessages.emit(message) }
    }

    override fun onPeerListUpdated(peers: List<String>) {
        Log.d(TAG, "onPeerListUpdated: peers=${peers.joinToString()}")
        _peers.value = peers
    }

    override fun onStatusTextChanged(text: String) {
        Log.d(TAG, "onStatusTextChanged: $text")
        _statusText.value = text
    }
}

sealed class MeshStatus {
    object Idle : MeshStatus()
    object Starting : MeshStatus()
    object Running : MeshStatus()
    object Stopping : MeshStatus()
    object Stopped : MeshStatus()
}

data class MeshMessage(
    val id: String,
    val senderName: String,
    val content: String,
    val timestamp: Long
)

interface MeshDelegate {
    fun onMessageReceived(message: MeshMessage)
    fun onPeerListUpdated(peers: List<String>)
    fun onStatusTextChanged(text: String)
}

class MeshService(private val context: Context) {

    private fun aliasForName(name: String): String =
        name.ifBlank { "User" }.take(8)

    companion object {
        private const val TAG = "MeshService"

        private val SERVICE_UUID: UUID =
            UUID.fromString("0000a1c0-0000-1000-8000-00805f9b34fb")
        private val SERVICE_PARCEL_UUID = ParcelUuid(SERVICE_UUID)

        private const val FRAGMENT_ADVERTISE_MS = 900L

        var lastScanResultAt: Long = 0L
        private const val SCAN_STUCK_TIMEOUT_MS = 30_000L
        private const val USERNAME_BEACON_MS = 10_000L
        private const val USER_TIMEOUT_MS = 40_000L
        private const val MESSAGE_TTL_MS = 60_000L
        private const val MAX_SEEN_MESSAGES = 1000
        private const val MAX_SEEN_FRAGMENTS = 4000
        private const val MAX_SERVICE_DATA_BYTES = 20
        private const val MAX_NAME_BYTES = 8
        private const val OUTGOING_FRAGMENT_REPEATS = 3
    }

    lateinit var delegate: MeshDelegate

    private var localNickname: String = "ARCNET"
    val localNodeLabel: String
        get() = localNickname

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter
    private var scanner: BluetoothLeScanner? = null

    private var currentAdvertCallback: AdvertiseCallback? = null

    private val handler = Handler(Looper.getMainLooper())

    private val usernameBeaconRunnable = object : Runnable {
        override fun run() {
            val name = localNickname.ifBlank { "User" }.take(40)

            Log.d(TAG, "usernameBeaconRunnable: sending beacon for '$name'")
            sendUsernameBeacon(name)
            cleanupStaleUsers()
            cleanupMessageState()
            restartScanningIfStuck()

            handler.postDelayed(this, USERNAME_BEACON_MS)
        }
    }

    private data class AdvertItem(val payload: ByteArray)

    private val advertQueue = ArrayDeque<AdvertItem>()
    @Volatile
    private var isAdvertising = false

    private fun enqueuePayload(payload: ByteArray, repeat: Int = 1) {
        val repeats = repeat.coerceAtLeast(1)
        synchronized(advertQueue) {
            repeat(repeats) {
                advertQueue.addLast(AdvertItem(payload))
            }
            Log.d(
                TAG,
                "enqueuePayload: size=${payload.size} repeat=$repeats queueSize=${advertQueue.size}"
            )
            if (!isAdvertising) {
                processNextAdvert()
            }
        }
    }

    private fun processNextAdvert() {
        val next: AdvertItem? = synchronized(advertQueue) {
            if (advertQueue.isEmpty()) {
                isAdvertising = false
                Log.d(TAG, "processNextAdvert: queue empty, stopping")
                return
            }
            isAdvertising = true
            advertQueue.removeFirst()
        }

        if (next == null) {
            synchronized(advertQueue) { isAdvertising = false }
            return
        }

        Log.d(
            TAG,
            "processNextAdvert: starting advert payloadLen=${next.payload.size}"
        )
        startAdvertisingPayload(next.payload)
    }

    private fun startAdvertisingPayload(payload: ByteArray) {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            Log.w(TAG, "startAdvertisingPayload: adapter null or disabled")
            onAdvertComplete()
            return
        }

        val advertiser = adapter.bluetoothLeAdvertiser
        if (advertiser == null) {
            Log.w(TAG, "startAdvertisingPayload: advertiser null")
            onAdvertComplete()
            return
        }

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .build()

        val data = buildAdvertiseData(payload)

        fun safeStop(callback: AdvertiseCallback) {
            try {
                advertiser.stopAdvertising(callback)
            } catch (e: Exception) {
                Log.w(TAG, "safeStop: error stopping advertising", e)
            }
        }

        val callback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                super.onStartSuccess(settingsInEffect)
                Log.d(
                    TAG,
                    "startAdvertisingPayload: onStartSuccess, keeping for $FRAGMENT_ADVERTISE_MS ms"
                )
                handler.postDelayed({
                    safeStop(this)
                    onAdvertComplete()
                }, FRAGMENT_ADVERTISE_MS)
            }

            override fun onStartFailure(errorCode: Int) {
                super.onStartFailure(errorCode)
                Log.w(TAG, "startAdvertisingPayload: onStartFailure code=$errorCode")
                safeStop(this)
                onAdvertComplete()
            }
        }

        currentAdvertCallback = callback

        try {
            advertiser.startAdvertising(settings, data, callback)
            Log.d(TAG, "startAdvertisingPayload: startAdvertising called")
        } catch (e: SecurityException) {
            Log.e(TAG, "startAdvertisingPayload: SecurityException", e)
            onAdvertComplete()
        }
    }

    private fun onAdvertComplete() {
        synchronized(advertQueue) {
            isAdvertising = false
        }
        Log.d(TAG, "onAdvertComplete: moving to next advert")
        processNextAdvert()
    }

    private data class ReassemblyState(
        val total: Int,
        val chunks: MutableMap<Int, String>,
        val firstSeenAt: Long
    )

    private val seenMessageIds = mutableSetOf<String>()
    private val seenFragmentIds = mutableSetOf<String>()
    private val reassemblyBuffer = mutableMapOf<String, ReassemblyState>()

    private val userLastSeen = mutableMapOf<String, Long>()
    private val discoveredUsers = mutableListOf<String>()
    private val aliasToFullName = mutableMapOf<String, String>()

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult?) {
            super.onScanResult(callbackType, result)
            if (result == null) return

            val record = result.scanRecord ?: run {
                Log.d(TAG, "onScanResult_raw: no scanRecord, rssi=${result.rssi}")
                return
            }

            lastScanResultAt = System.currentTimeMillis()

            val uuids = record.serviceUuids
            Log.d(
                TAG,
                "onScanResult_raw: rssi=${result.rssi} uuids=${
                    uuids?.joinToString { it.toString() } ?: "none"
                }"
            )

            val data = record.getServiceData(SERVICE_PARCEL_UUID)
            if (data == null) {
                Log.d(TAG, "onScanResult_raw: no serviceData for our UUID")
                return
            }
            if (data.isEmpty()) {
                Log.d(TAG, "onScanResult_raw: serviceData empty")
                return
            }

            val type = data[0].toInt() and 0xFF
            Log.d(TAG, "onScanResult: type=$type len=${data.size}")

            handleScanBytes(data)
        }
    }

    fun start(onStatusChange: (String) -> Unit) {
        delegate.onStatusTextChanged("Checking Bluetooth…")
        onStatusChange("Checking Bluetooth…")

        val adapter = bluetoothAdapter
        if (adapter == null) {
            delegate.onStatusTextChanged("Bluetooth not supported")
            onStatusChange("Bluetooth not supported")
            Log.e(TAG, "start(): bluetoothAdapter is null")
            return
        }

        if (!adapter.isEnabled) {
            delegate.onStatusTextChanged("Turn on Bluetooth")
            onStatusChange("Turn on Bluetooth")
            Log.w(TAG, "start(): adapter disabled")
            return
        }

        scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            delegate.onStatusTextChanged("BLE scan not supported")
            onStatusChange("BLE scan not supported")
            Log.e(TAG, "start(): bluetoothLeScanner is null")
            return
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        delegate.onStatusTextChanged("Scanning for messages…")
        onStatusChange("Scanning for messages…")
        try {
            scanner?.startScan(null, settings, scanCallback)
            lastScanResultAt = System.currentTimeMillis()
            Log.d(TAG, "start(): startScan called successfully (no filter)")
        } catch (e: SecurityException) {
            delegate.onStatusTextChanged("Missing Bluetooth/Location permission")
            onStatusChange("Missing Bluetooth/Location permission")
            Log.e(TAG, "start(): SecurityException on startScan", e)
            return
        } catch (e: Exception) {
            delegate.onStatusTextChanged("Scan failed")
            onStatusChange("Scan failed")
            Log.e(TAG, "start(): Exception on startScan", e)
            return
        }

        handler.removeCallbacks(usernameBeaconRunnable)
        handler.post(usernameBeaconRunnable)
    }

    fun stop() {
        Log.i(TAG, "stop(): stopping mesh")
        try {
            scanner?.stopScan(scanCallback)
            Log.d(TAG, "stop(): scan stopped")
        } catch (e: Exception) {
            Log.w(TAG, "stop(): error stopping scan", e)
        }
        scanner = null

        handler.removeCallbacks(usernameBeaconRunnable)

        bluetoothAdapter?.bluetoothLeAdvertiser?.let { advertiser ->
            currentAdvertCallback?.let { cb ->
                try {
                    advertiser.stopAdvertising(cb)
                    Log.d(TAG, "stop(): advertising stopped")
                } catch (e: Exception) {
                    Log.w(TAG, "stop(): error stopping advertising", e)
                }
            }
        }
        currentAdvertCallback = null

        synchronized(advertQueue) {
            advertQueue.clear()
            isAdvertising = false
        }
    }

    fun updateLocalNickname(name: String) {
        localNickname = name.ifBlank { "ARCNET" }
        Log.d(TAG, "updateLocalNickname: $localNickname")
    }

    private fun restartScanningIfStuck() {
        val adapter = bluetoothAdapter ?: run {
            scanner = null
            Log.w(TAG, "restartScanningIfStuck: adapter null")
            return
        }

        if (!adapter.isEnabled) {
            scanner = null
            Log.w(TAG, "restartScanningIfStuck: adapter disabled")
            return
        }

        val now = System.currentTimeMillis()
        if (lastScanResultAt != 0L && now - lastScanResultAt < SCAN_STUCK_TIMEOUT_MS) {
            return
        }

        Log.w(
            TAG,
            "restartScanningIfStuck: no scan results for ${now - lastScanResultAt} ms, restarting scan"
        )

        try {
            scanner?.stopScan(scanCallback)
        } catch (e: Exception) {
            Log.w(TAG, "restartScanningIfStuck: error stopping old scan", e)
        }

        val bleScanner = adapter.bluetoothLeScanner ?: run {
            scanner = null
            Log.e(TAG, "restartScanningIfStuck: bluetoothLeScanner null")
            return
        }

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            bleScanner.startScan(null, settings, scanCallback)
            scanner = bleScanner
            lastScanResultAt = System.currentTimeMillis()
            Log.d(TAG, "restartScanningIfStuck: startScan called successfully (no filter)")
        } catch (e: Exception) {
            Log.e(TAG, "restartScanningIfStuck: Exception on startScan", e)
        }
    }

    fun sendBroadcast(text: String) {
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) return

        val msgIdInt = generateMessageIdInt()
        val msgIdHex = msgIdInt.toUShort().toString(16).padStart(4, '0').uppercase()
        seenMessageIds.add(msgIdHex)

        val fragments = buildBinaryFragments(msgIdInt, localNickname, text)
        Log.d(TAG, "sendBroadcast: msgId=$msgIdHex fragments=${fragments.size} text='$text'")
        delegate.onStatusTextChanged("Broadcasting message…")

        sendFragmented(fragments) {
            delegate.onStatusTextChanged("Scanning for messages…")
        }
    }

    private fun generateMessageIdInt(): Int = Random.nextInt(0, 0xFFFF + 1)

    private fun buildBinaryFragments(
        msgId: Int,
        username: String,
        fullText: String
    ): List<ByteArray> {
        val alias = aliasForName(username)
        val nameBytesRaw = alias.toByteArray(Charsets.UTF_8)
        val nameBytes =
            if (nameBytesRaw.size > MAX_NAME_BYTES) nameBytesRaw.copyOf(MAX_NAME_BYTES) else nameBytesRaw
        val nameLen = nameBytes.size

        val baseHeaderSize = 6 + nameLen
        val maxChunkBytes = (MAX_SERVICE_DATA_BYTES - baseHeaderSize).coerceAtLeast(1)

        val messageBytes = fullText.toByteArray(Charsets.UTF_8)
        val chunks = messageBytes.toList().chunked(maxChunkBytes).map { it.toByteArray() }
        val total = chunks.size.coerceAtLeast(1)

        Log.d(
            TAG,
            "buildBinaryFragments: msgId=${msgId.toString(16)} alias=$alias totalFragments=$total"
        )

        return chunks.mapIndexed { index, chunkBytes ->
            val bufferSize = (baseHeaderSize + chunkBytes.size)
                .coerceAtMost(MAX_SERVICE_DATA_BYTES)
            val buf = ByteArray(bufferSize)

            buf[0] = 0x02
            buf[1] = ((msgId shr 8) and 0xFF).toByte()
            buf[2] = (msgId and 0xFF).toByte()
            buf[3] = index.toByte()
            buf[4] = total.toByte()
            buf[5] = nameLen.toByte()

            var offset = 6
            for (b in nameBytes) {
                if (offset >= bufferSize) break
                buf[offset++] = b
            }

            var ci = 0
            while (offset < bufferSize && ci < chunkBytes.size) {
                buf[offset++] = chunkBytes[ci++]
            }

            buf
        }
    }

    private fun sendUsernameBeacon(name: String) {
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        val maxPayload = MAX_SERVICE_DATA_BYTES - 1
        val truncated = if (nameBytes.size > maxPayload) {
            nameBytes.copyOf(maxPayload)
        } else {
            nameBytes
        }
        val payload = ByteArray(truncated.size + 1)
        payload[0] = 0x01
        System.arraycopy(truncated, 0, payload, 1, truncated.size)

        Log.d(TAG, "sendUsernameBeacon: len=${payload.size} name='$name'")
        enqueuePayload(payload, repeat = 1)
    }

    private fun sendFragmented(
        fragments: List<ByteArray>,
        onAllDone: () -> Unit
    ) {
        if (fragments.isEmpty()) {
            onAllDone()
            return
        }

        fragments.forEach { payload ->
            enqueuePayload(payload, repeat = OUTGOING_FRAGMENT_REPEATS)
        }

        onAllDone()
    }

    private fun buildAdvertiseData(payload: ByteArray): AdvertiseData {
        val truncated = if (payload.size > MAX_SERVICE_DATA_BYTES) {
            payload.copyOf(MAX_SERVICE_DATA_BYTES)
        } else {
            payload
        }

        return AdvertiseData.Builder()
            .addServiceUuid(SERVICE_PARCEL_UUID)
            .addServiceData(SERVICE_PARCEL_UUID, truncated)
            .setIncludeDeviceName(false)
            .build()
    }

    private fun handleScanBytes(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val type = bytes[0].toInt() and 0xFF

        when (type) {
            0x01 -> {
                if (bytes.size <= 1) return
                val name = bytes.copyOfRange(1, bytes.size)
                    .toString(Charset.forName("UTF-8"))
                    .trimEnd('\u0000')
                Log.d(TAG, "handleScanBytes: username beacon from '$name'")
                handleUsernameBeacon(name)
            }

            0x02 -> {
                Log.d(TAG, "handleScanBytes: message fragment len=${bytes.size}")
                handleMessageFragment(bytes)
            }
        }
    }

    private fun handleMessageFragment(bytes: ByteArray) {
        if (bytes.size < 7) return

        var offset = 1
        val msgId =
            ((bytes[offset++].toInt() and 0xFF) shl 8) or (bytes[offset++].toInt() and 0xFF)
        val seq = bytes[offset++].toInt() and 0xFF
        val total = bytes[offset++].toInt() and 0xFF
        val nameLen = bytes[offset++].toInt() and 0xFF

        if (total <= 0 || total > 99) return
        if (seq < 0 || seq >= total) return
        if (nameLen <= 0) return
        if (offset + nameLen > bytes.size) return

        val nameBytes = bytes.copyOfRange(offset, offset + nameLen)
        offset += nameLen
        val alias = nameBytes.toString(Charsets.UTF_8)
        val chunkBytes =
            if (offset < bytes.size) bytes.copyOfRange(offset, bytes.size) else ByteArray(0)
        val chunkText = chunkBytes.toString(Charsets.UTF_8)

        val msgIdHex = msgId.toUShort().toString(16).padStart(4, '0').uppercase()

        Log.d(
            TAG,
            "handleMessageFragment: msgId=$msgIdHex seq=$seq/$total alias='$alias' chunkLen=${chunkBytes.size}"
        )

        if (seenMessageIds.contains(msgIdHex)) {
            Log.d(TAG, "handleMessageFragment: msgId=$msgIdHex already seen, ignoring")
            return
        }

        val fragmentKey = "$msgIdHex:$seq"
        if (seenFragmentIds.contains(fragmentKey)) {
            Log.d(TAG, "handleMessageFragment: fragment $fragmentKey already seen, ignoring")
            return
        }
        seenFragmentIds.add(fragmentKey)

        val now = System.currentTimeMillis()

        val state = reassemblyBuffer[msgIdHex] ?: ReassemblyState(
            total = total,
            chunks = mutableMapOf(),
            firstSeenAt = now
        ).also { reassemblyBuffer[msgIdHex] = it }

        state.chunks[seq] = chunkText

        forwardFragment(bytes)

        if (state.chunks.size == state.total) {
            val fullText = (0 until state.total).joinToString("") { index ->
                state.chunks[index] ?: ""
            }

            Log.d(TAG, "handleMessageFragment: FULL MESSAGE msgId=$msgIdHex text='$fullText'")

            seenMessageIds.add(msgIdHex)
            reassemblyBuffer.remove(msgIdHex)

            val fullName = aliasToFullName[alias] ?: alias.ifBlank { "Unknown" }

            userLastSeen[fullName] = now
            if (discoveredUsers.none { it.equals(fullName, ignoreCase = true) }) {
                discoveredUsers.add(fullName)
            }
            delegate.onPeerListUpdated(discoveredUsers.toList())

            val msg = MeshMessage(
                id = msgIdHex,
                senderName = fullName,
                content = fullText,
                timestamp = now
            )
            delegate.onMessageReceived(msg)
        }
    }

    private fun forwardFragment(payload: ByteArray) {
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled) return
        if (payload.isEmpty()) return

        val jitterMs = (50..150).random().toLong()
        Log.d(
            TAG,
            "forwardFragment: scheduling forward in ${jitterMs}ms, payloadLen=${payload.size}"
        )

        handler.postDelayed({
            enqueuePayload(payload, repeat = 2)
        }, jitterMs)
    }

    private fun handleUsernameBeacon(fullName: String) {
        val raw = fullName.trim()
        if (raw.isBlank()) return

        val alias = aliasForName(raw)

        aliasToFullName[alias] = raw

        val now = System.currentTimeMillis()
        userLastSeen[raw] = now

        val toRemove = discoveredUsers.filter { it.equals(alias, ignoreCase = true) }
        if (toRemove.isNotEmpty()) {
            discoveredUsers.removeAll(toRemove)
        }

        if (discoveredUsers.none { it.equals(raw, ignoreCase = true) }) {
            discoveredUsers.add(raw)
        }

        Log.d(TAG, "handleUsernameBeacon: peers=${discoveredUsers.joinToString()}")
        delegate.onPeerListUpdated(discoveredUsers.toList())
    }

    private fun cleanupMessageState() {
        val now = System.currentTimeMillis()

        val it = reassemblyBuffer.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            if (now - entry.value.firstSeenAt > MESSAGE_TTL_MS) {
                Log.d(TAG, "cleanupMessageState: dropping stale msgId=${entry.key}")
                it.remove()
            }
        }

        if (seenMessageIds.size > MAX_SEEN_MESSAGES) {
            val toTrim = seenMessageIds.size - MAX_SEEN_MESSAGES
            val iter = seenMessageIds.iterator()
            var removed = 0
            while (iter.hasNext() && removed < toTrim) {
                iter.next()
                iter.remove()
                removed++
            }
            Log.d(TAG, "cleanupMessageState: trimmed seenMessageIds, removed=$removed")
        }

        if (seenFragmentIds.size > MAX_SEEN_FRAGMENTS) {
            val toTrim = seenFragmentIds.size - MAX_SEEN_FRAGMENTS
            val iter = seenFragmentIds.iterator()
            var removed = 0
            while (iter.hasNext() && removed < toTrim) {
                iter.next()
                iter.remove()
                removed++
            }
            Log.d(TAG, "cleanupMessageState: trimmed seenFragmentIds, removed=$removed")
        }
    }

    private fun cleanupStaleUsers() {
        val now = System.currentTimeMillis()
        val toRemove = mutableListOf<String>()

        val iter = userLastSeen.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (now - entry.value > USER_TIMEOUT_MS) {
                toRemove.add(entry.key)
                iter.remove()
            }
        }

        if (toRemove.isNotEmpty()) {
            discoveredUsers.removeAll { it in toRemove }
            aliasToFullName.entries.removeIf { it.value in toRemove }
            Log.d(
                TAG,
                "cleanupStaleUsers: removed=$toRemove, remaining=${discoveredUsers.joinToString()}"
            )
            delegate.onPeerListUpdated(discoveredUsers.toList())
        }
    }
}
