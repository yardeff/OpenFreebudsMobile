package pw.yardev.ofbmobile.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import pw.yardev.ofbmobile.FastPairPopupActivity
import pw.yardev.ofbmobile.R
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

enum class PopupStyle(val key: String, val label: String, val description: String) {
    BOTTOM_CARD("bottom_card", "Bottom card", "Fast Pair sheet"),
    TOP_PILL("top_pill", "Top pill", "Top banner")
}

class FreeBudsManager(private val context: Context) {
    companion object {
        private const val TAG = "FreeBudsManager"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val DEFAULT_RFCOMM_PORT = 16
    }

    private val coroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _batteryState = MutableStateFlow(BatteryState())
    val batteryState: StateFlow<BatteryState> = _batteryState.asStateFlow()

    private val _deviceInfo = MutableStateFlow(DeviceInfo())
    val deviceInfo: StateFlow<DeviceInfo> = _deviceInfo.asStateFlow()

    private val _deviceColor = MutableStateFlow(DeviceColor.ISLE_BLUE)
    val deviceColor: StateFlow<DeviceColor> = _deviceColor.asStateFlow()

    private val _ancState = MutableStateFlow(AncState())
    val ancState: StateFlow<AncState> = _ancState.asStateFlow()

    private val _dualConnectState = MutableStateFlow(DualConnectState())
    val dualConnectState: StateFlow<DualConnectState> = _dualConnectState.asStateFlow()

    private val _autoPauseState = MutableStateFlow(true)
    val autoPauseState: StateFlow<Boolean> = _autoPauseState.asStateFlow()

    private val _lowLatencyState = MutableStateFlow(false)
    val lowLatencyState: StateFlow<Boolean> = _lowLatencyState.asStateFlow()

    private val _gesturesState = MutableStateFlow(GesturesState())
    val gesturesState: StateFlow<GesturesState> = _gesturesState.asStateFlow()

    private val _soundState = MutableStateFlow(SoundState())
    val soundState: StateFlow<SoundState> = _soundState.asStateFlow()

    private val _voiceLanguageOptions = MutableStateFlow(listOf("en-GB", "zh-CN"))
    val voiceLanguageOptions: StateFlow<List<String>> = _voiceLanguageOptions.asStateFlow()

    private val pendingDualConnectDevices = mutableMapOf<Int, DualConnectDevice>()
    private var dualConnectExpectedCount = 0

    private val _pairedDevices = MutableStateFlow<List<PairedBudDevice>>(emptyList())
    val pairedDevices: StateFlow<List<PairedBudDevice>> = _pairedDevices.asStateFlow()

    private val prefs = context.getSharedPreferences("ofb_prefs", Context.MODE_PRIVATE)
    private val _fastPairPopupEnabled = MutableStateFlow(prefs.getBoolean("fast_pair_popup", true))
    val fastPairPopupEnabled: StateFlow<Boolean> = _fastPairPopupEnabled.asStateFlow()

    private val _popupStyle = MutableStateFlow(
        PopupStyle.entries.find { it.key == prefs.getString("popup_style", PopupStyle.BOTTOM_CARD.key) }
            ?: PopupStyle.BOTTOM_CARD
    )
    val popupStyle: StateFlow<PopupStyle> = _popupStyle.asStateFlow()

    private val _bottomCardDurationSec = MutableStateFlow(
        prefs.getFloat("popup_duration_bottom_sec", 4.0f).coerceIn(1.0f, 10.0f)
    )
    val bottomCardDurationSec: StateFlow<Float> = _bottomCardDurationSec.asStateFlow()

    private val _topPillDurationSec = MutableStateFlow(
        prefs.getFloat("popup_duration_pill_sec", 2.0f).coerceIn(1.0f, 10.0f)
    )
    val topPillDurationSec: StateFlow<Float> = _topPillDurationSec.asStateFlow()

    var isMainAppForeground: Boolean = false
    private var hasShownPopupForSession: Boolean = false

    fun setFastPairPopupEnabled(enabled: Boolean) {
        _fastPairPopupEnabled.value = enabled
        prefs.edit().putBoolean("fast_pair_popup", enabled).apply()
    }

    fun setPopupStyle(style: PopupStyle) {
        _popupStyle.value = style
        prefs.edit().putString("popup_style", style.key).apply()
    }

    fun setBottomCardDurationSec(seconds: Float) {
        val clamped = (kotlin.math.round(seconds * 2f) / 2f).coerceIn(1.0f, 10.0f)
        _bottomCardDurationSec.value = clamped
        prefs.edit().putFloat("popup_duration_bottom_sec", clamped).apply()
    }

    fun setTopPillDurationSec(seconds: Float) {
        val clamped = (kotlin.math.round(seconds * 2f) / 2f).coerceIn(1.0f, 10.0f)
        _topPillDurationSec.value = clamped
        prefs.edit().putFloat("popup_duration_pill_sec", clamped).apply()
    }

    private var activeSocket: BluetoothSocket? = null
    private var outputStream: OutputStream? = null
    private val writeLock = Any()
    private var connectionJob: Job? = null
    private var pollingJob: Job? = null

    private fun writePacket(bytes: ByteArray): Boolean {
        synchronized(writeLock) {
            val os = outputStream
            if (os == null || activeSocket?.isConnected != true) {
                Log.w(TAG, "Cannot write packet: SPP socket not connected")
                return false
            }
            os.write(bytes)
            os.flush()
            return true
        }
    }

    private fun isISeries(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val lower = name.lowercase()
        return lower.contains("4i") || lower.contains("5i") || lower.contains("6i")
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val device = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }

            if (isISeries(device?.name)) {
                when (action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        Log.d(TAG, "ACL connected for ${device?.name}, connecting SPP...")
                        refreshPairedDevices()
                        connect(device)
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        Log.d(TAG, "ACL disconnected for ${device?.name}")
                        disconnect()
                        refreshPairedDevices()
                    }
                    BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                        refreshPairedDevices()
                    }
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
        }
        context.registerReceiver(bluetoothReceiver, filter)
        refreshPairedDevices()
    }

    @SuppressLint("MissingPermission")
    fun isDeviceConnected(device: BluetoothDevice): Boolean {
        // 1. If active SPP connection is established to this device
        val s = _connectionState.value
        if (s is ConnectionState.Connected && s.address.equals(device.address, ignoreCase = true)) {
            return true
        }

        // 2. Reflection check on isConnected()
        try {
            val method = device.javaClass.getMethod("isConnected")
            val connected = method.invoke(device) as? Boolean
            if (connected == true) return true
        } catch (_: Exception) {}

        return false
    }

    @SuppressLint("MissingPermission")
    fun refreshPairedDevices() {
        val adapter = bluetoothAdapter ?: return
        val bonded = adapter.bondedDevices ?: return

        val supported = bonded.filter { dev ->
            isISeries(dev.name)
        }

        val list = supported.map { dev ->
            val rawName = dev.name ?: "HUAWEI FreeBuds"
            val displayName = rawName.replace("HUAWEI ", "", ignoreCase = true).trim()
            val connected = isDeviceConnected(dev)

            val caseRes = _deviceColor.value.caseRes

            PairedBudDevice(
                device = dev,
                displayName = displayName,
                modelKey = rawName,
                isConnected = connected,
                caseRes = caseRes
            )
        }

        _pairedDevices.value = list
        Log.d(TAG, "Refreshed paired FreeBuds i-Series: ${list.size} devices found (${list.count { it.isConnected }} connected)")
    }

    @SuppressLint("MissingPermission")
    fun findTargetDevice(): BluetoothDevice? {
        val adapter = bluetoothAdapter ?: return null
        val bonded = adapter.bondedDevices ?: return null

        bonded.find { isISeries(it.name) && isDeviceConnected(it) }?.let { return it }
        bonded.find { it.name?.contains("5i", ignoreCase = true) == true }?.let { return it }
        bonded.find { isISeries(it.name) }?.let { return it }

        return null
    }

    @SuppressLint("MissingPermission")
    fun connect(targetDevice: BluetoothDevice? = null) {
        val device = targetDevice ?: findTargetDevice()
        if (device == null) {
            _connectionState.value = ConnectionState.Error("No paired FreeBuds found")
            refreshPairedDevices()
            return
        }

        val current = _connectionState.value
        if (current is ConnectionState.Connected && current.address.equals(device.address, ignoreCase = true)) {
            // Already connected to this device, keep active session
            Log.d(TAG, "Already connected to ${device.name} (${device.address})")
            return
        }

        if (_connectionState.value is ConnectionState.Connecting) return
        disconnectInternal(keepInfo = false)

        connectionJob = coroutineScope.launch {
            _connectionState.value = ConnectionState.Connecting
            Log.d(TAG, "Connecting to ${device.name} (${device.address})...")

            bluetoothAdapter?.cancelDiscovery()

            var socket: BluetoothSocket? = null
            var lastError: Exception? = null

            val methods = listOf<() -> BluetoothSocket>(
                {
                    Log.d(TAG, "Attempt 1: createRfcommSocketToServiceRecord")
                    device.createRfcommSocketToServiceRecord(SPP_UUID)
                },
                {
                    Log.d(TAG, "Attempt 2: createInsecureRfcommSocketToServiceRecord")
                    device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
                },
                {
                    Log.d(TAG, "Attempt 3: reflection createRfcommSocket(port=$DEFAULT_RFCOMM_PORT)")
                    val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
                    m.invoke(device, DEFAULT_RFCOMM_PORT) as BluetoothSocket
                },
                {
                    Log.d(TAG, "Attempt 4: reflection createInsecureRfcommSocket(port=$DEFAULT_RFCOMM_PORT)")
                    val m = device.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType)
                    m.invoke(device, DEFAULT_RFCOMM_PORT) as BluetoothSocket
                }
            )

            for (createSocket in methods) {
                try {
                    socket = createSocket()
                    socket.connect()
                    Log.d(TAG, "Successfully connected via SPP!")
                    break
                } catch (e: Exception) {
                    lastError = e
                    Log.w(TAG, "Socket connection attempt failed: ${e.message}")
                    try {
                        socket?.close()
                    } catch (_: Exception) {}
                    socket = null
                    delay(250)
                }
            }

            if (socket == null || !socket.isConnected) {
                _connectionState.value = ConnectionState.Error(lastError?.message ?: "Connection failed")
                refreshPairedDevices()
                return@launch
            }

            activeSocket = socket
            outputStream = socket.outputStream
            val inputStream = socket.inputStream

            val deviceName = device.name ?: "HUAWEI FreeBuds 5i"
            _connectionState.value = ConnectionState.Connected(deviceName, device.address)
            refreshPairedDevices()

            // Request initial Info & Battery & ANC & DualConnect & AutoPause & Gestures & Sound
            queryDeviceInfo()
            queryBattery()
            queryAnc()
            queryDualConnect()
            queryAutoPause()
            queryLowLatency()
            queryGestures()
            querySoundSettings()
            queryVoiceLanguage()

            // Start background polling to keep battery state live
            startPolling()

            // Receive Loop
            try {
                processIncomingStream(inputStream)
            } catch (e: Exception) {
                Log.w(TAG, "Stream reading finished or error: ${e.message}")
            } finally {
                disconnect()
            }
        }
    }

    private fun startPolling() {
        pollingJob?.cancel()
        pollingJob = coroutineScope.launch {
            while (isActive && activeSocket?.isConnected == true) {
                delay(6000)
                queryBattery()
            }
        }
    }

    fun queryDeviceInfo() {
        sendReadRequest(HuaweiSppProtocol.CMD_INFO, (0..31).toList())
    }

    fun queryBattery() {
        sendReadRequest(HuaweiSppProtocol.CMD_BATTERY_READ, listOf(1, 2, 3))
    }

    fun queryAnc() {
        sendReadRequest(HuaweiSppProtocol.CMD_ANC_READ, listOf(1, 2))
    }

    fun setAncMode(mode: Int) {
        val modeByte = mode.toByte()
        val secondByte = if (mode == 0) 0x00.toByte() else 0xFF.toByte()
        val data = byteArrayOf(modeByte, secondByte)
        coroutineScope.launch {
            try {
                val pkg = HuaweiSppProtocol.buildPackage(HuaweiSppProtocol.CMD_ANC_SET, listOf(Pair(1, data)))
                if (!writePacket(pkg)) return@launch
                _ancState.update { it.copy(mode = mode) }
                Log.d(TAG, "Sent ANC mode $mode")
                delay(300)
                queryAnc()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set ANC mode: ${e.message}")
            }
        }
    }

    fun setAncLevel(level: Int) {
        val modeByte = _ancState.value.mode.toByte()
        val levelByte = level.toByte()
        val data = byteArrayOf(modeByte, levelByte)
        coroutineScope.launch {
            try {
                val pkg = HuaweiSppProtocol.buildPackage(HuaweiSppProtocol.CMD_ANC_SET, listOf(Pair(1, data)))
                if (!writePacket(pkg)) return@launch
                _ancState.update { it.copy(level = level) }
                Log.d(TAG, "Sent ANC level $level")
                delay(300)
                queryAnc()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set ANC level: ${e.message}")
            }
        }
    }

    fun queryAutoPause() {
        sendReadRequest(HuaweiSppProtocol.CMD_AUTO_PAUSE_READ, listOf(1))
    }

    fun setAutoPause(enabled: Boolean) {
        coroutineScope.launch {
            try {
                val data = byteArrayOf(if (enabled) 1 else 0)
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_AUTO_PAUSE_WRITE,
                    listOf(Pair(1, data))
                )
                if (!writePacket(pkg)) return@launch
                _autoPauseState.value = enabled
                Log.d(TAG, "TX AutoPause write: $enabled")
                delay(300)
                queryAutoPause()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set auto-pause: ${e.message}")
            }
        }
    }

    fun queryLowLatency() {
        sendReadRequest(HuaweiSppProtocol.CMD_LOW_LATENCY, listOf(2))
    }

    fun setLowLatency(enabled: Boolean) {
        coroutineScope.launch {
            try {
                val data = byteArrayOf(if (enabled) 1 else 0)
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_LOW_LATENCY,
                    listOf(Pair(1, data))
                )
                if (!writePacket(pkg)) return@launch
                _lowLatencyState.value = enabled
                Log.d(TAG, "TX LowLatency write: $enabled")
                delay(300)
                queryLowLatency()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set low latency: ${e.message}")
            }
        }
    }

    fun queryGestures() {
        sendReadRequest(HuaweiSppProtocol.CMD_DUAL_TAP_READ, listOf(1, 2, 4))
        sendReadRequest(HuaweiSppProtocol.CMD_TRIPLE_TAP_READ, listOf(1, 2))
        sendReadRequest(HuaweiSppProtocol.CMD_LONG_TAP_SPLIT_READ_BASE, listOf(1, 2, 4))
        sendReadRequest(HuaweiSppProtocol.CMD_LONG_TAP_SPLIT_READ_ANC, listOf(1, 2))
        sendReadRequest(HuaweiSppProtocol.CMD_SWIPE_READ, listOf(1, 2))
    }

    fun setDoubleTap(isLeft: Boolean, code: Int) {
        coroutineScope.launch {
            try {
                val param = if (isLeft) 1 else 2
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_DUAL_TAP_WRITE,
                    listOf(Pair(param, byteArrayOf(code.toByte())))
                )
                if (!writePacket(pkg)) return@launch
                _gesturesState.update {
                    if (isLeft) it.copy(doubleTapLeft = code) else it.copy(doubleTapRight = code)
                }
                delay(200)
                sendReadRequest(HuaweiSppProtocol.CMD_DUAL_TAP_READ, listOf(param))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set double tap: ${e.message}")
            }
        }
    }

    fun setTripleTap(isLeft: Boolean, code: Int) {
        coroutineScope.launch {
            try {
                val param = if (isLeft) 1 else 2
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_TRIPLE_TAP_WRITE,
                    listOf(Pair(param, byteArrayOf(code.toByte())))
                )
                if (!writePacket(pkg)) return@launch
                _gesturesState.update {
                    if (isLeft) it.copy(tripleTapLeft = code) else it.copy(tripleTapRight = code)
                }
                delay(200)
                sendReadRequest(HuaweiSppProtocol.CMD_TRIPLE_TAP_READ, listOf(param))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set triple tap: ${e.message}")
            }
        }
    }

    fun setLongTap(isLeft: Boolean, code: Int) {
        coroutineScope.launch {
            try {
                val param = if (isLeft) 1 else 2
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_LONG_TAP_SPLIT_WRITE_BASE,
                    listOf(Pair(param, byteArrayOf(code.toByte())))
                )
                if (!writePacket(pkg)) return@launch
                _gesturesState.update {
                    if (isLeft) it.copy(longTapLeft = code) else it.copy(longTapRight = code)
                }
                delay(200)
                sendReadRequest(HuaweiSppProtocol.CMD_LONG_TAP_SPLIT_READ_BASE, listOf(param))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set long tap: ${e.message}")
            }
        }
    }

    fun setAncCycleCode(code: Int) {
        coroutineScope.launch {
            try {
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_LONG_TAP_SPLIT_WRITE_ANC,
                    listOf(Pair(1, byteArrayOf(code.toByte())), Pair(2, byteArrayOf(code.toByte())))
                )
                if (!writePacket(pkg)) return@launch
                _gesturesState.update { it.copy(ancCycleCode = code) }
                delay(200)
                sendReadRequest(HuaweiSppProtocol.CMD_LONG_TAP_SPLIT_READ_ANC, listOf(1, 2))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set ANC cycle code: ${e.message}")
            }
        }
    }

    fun setSwipe(enabled: Boolean) {
        coroutineScope.launch {
            try {
                val code = if (enabled) 0.toByte() else (-1).toByte()
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_SWIPE_WRITE,
                    listOf(Pair(1, byteArrayOf(code)), Pair(2, byteArrayOf(code)))
                )
                if (!writePacket(pkg)) return@launch
                _gesturesState.update { it.copy(swipeGesture = if (enabled) 0 else -1) }
                delay(200)
                sendReadRequest(HuaweiSppProtocol.CMD_SWIPE_READ, listOf(1, 2))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set swipe: ${e.message}")
            }
        }
    }

    fun querySoundSettings() {
        sendReadRequest(HuaweiSppProtocol.CMD_EQ_READ, listOf(1, 2, 3))
        sendReadRequest(HuaweiSppProtocol.CMD_SOUND_QUALITY_READ, listOf(1))
    }

    fun setEqPreset(preset: EqPreset) {
        coroutineScope.launch {
            try {
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_EQ_WRITE,
                    listOf(Pair(1, byteArrayOf(preset.id.toByte())))
                )
                if (!writePacket(pkg)) return@launch
                _soundState.update { it.copy(eqPreset = preset) }
                Log.d(TAG, "TX EQ Preset write: ${preset.title} (${preset.id})")
                delay(200)
                sendReadRequest(HuaweiSppProtocol.CMD_EQ_READ, listOf(1, 2, 3))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set EQ preset: ${e.message}")
            }
        }
    }

    fun setSoundQualityPreference(pref: SoundQualityPreference) {
        coroutineScope.launch {
            try {
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_SOUND_QUALITY_WRITE,
                    listOf(Pair(1, byteArrayOf(pref.id.toByte())))
                )
                if (!writePacket(pkg)) return@launch
                _soundState.update { it.copy(qualityPreference = pref) }
                Log.d(TAG, "TX Sound Quality Preference write: ${pref.title} (${pref.id})")
                delay(200)
                sendReadRequest(HuaweiSppProtocol.CMD_SOUND_QUALITY_READ, listOf(1))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set sound quality preference: ${e.message}")
            }
        }
    }

    fun queryDualConnect() {
        // Read global enabled toggle
        sendReadRequest(HuaweiSppProtocol.CMD_DUAL_CONNECT_ENABLED_READ, listOf(1))

        // Read devices enumeration
        coroutineScope.launch {
            try {
                pendingDualConnectDevices.clear()
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_DUAL_CONNECT_ENUMERATE,
                    listOf(Pair(1, ByteArray(0)))
                )
                if (!writePacket(pkg)) return@launch
                Log.d(TAG, "TX DualConnect enumerate")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send DualConnect enumerate: ${e.message}")
            }
        }
    }

    private fun parseDualConnectEnabled(pkg: HuaweiPackage) {
        val p1 = pkg.parameters[1] ?: return
        if (p1.isNotEmpty()) {
            val enabled = (p1[0].toInt() and 0xFF) == 1
            _dualConnectState.update { it.copy(isEnabled = enabled, isSupported = true) }
            Log.d(TAG, "Parsed DualConnect enabled: $enabled")
        }
    }

    private fun parseDualConnectDeviceRow(pkg: HuaweiPackage) {
        val p4 = pkg.parameters[4] ?: return // MAC address bytes
        if (p4.size < 6) return
        val mac = p4.joinToString("") { "%02X".format(it) }

        val p2 = pkg.parameters[2] // Total count
        if (p2 != null && p2.isNotEmpty()) {
            dualConnectExpectedCount = ((p2[0].toInt() and 0xFF) shl 8) or (if (p2.size > 1) p2[1].toInt() and 0xFF else 0)
            if (dualConnectExpectedCount == 0 && p2.isNotEmpty()) {
                dualConnectExpectedCount = p2[0].toInt() and 0xFF
            }
        }

        val p3 = pkg.parameters[3] // Device index
        val devIndex = if (p3 != null && p3.isNotEmpty()) p3[0].toInt() and 0xFF else pendingDualConnectDevices.size

        val name = pkg.parameters[9]?.let { String(it, Charsets.UTF_8).trim() } ?: "Device $devIndex"
        val isPreferred = pkg.parameters[7]?.let { it.isNotEmpty() && (it[0].toInt() and 0xFF) == 1 } ?: false
        val connState = pkg.parameters[5]?.let { if (it.isNotEmpty()) it[0].toInt() and 0xFF else 0 } ?: 0
        val isConnected = connState > 0
        val isPlaying = connState == 9
        val autoConnect = pkg.parameters[8]?.let { it.isNotEmpty() && (it[0].toInt() and 0xFF) == 1 }

        val row = DualConnectDevice(
            mac = mac,
            name = name,
            isConnected = isConnected,
            isPlaying = isPlaying,
            isPreferred = isPreferred,
            autoConnect = autoConnect
        )
        pendingDualConnectDevices[devIndex] = row

        val devList = pendingDualConnectDevices.values.toList()
        val preferred = devList.find { it.isPreferred }?.mac ?: ""
        _dualConnectState.update {
            it.copy(
                isSupported = true,
                devices = devList,
                preferredMac = preferred
            )
        }
        Log.d(TAG, "Parsed DualConnect row: index=$devIndex, name=$name, mac=$mac, connected=$isConnected, playing=$isPlaying, preferred=$isPreferred")
    }

    fun setDualConnectEnabled(enabled: Boolean) {
        coroutineScope.launch {
            try {
                val data = byteArrayOf(if (enabled) 1 else 0)
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_DUAL_CONNECT_ENABLED_WRITE,
                    listOf(Pair(1, data))
                )
                if (!writePacket(pkg)) return@launch
                _dualConnectState.update { it.copy(isEnabled = enabled) }
                delay(300)
                queryDualConnect()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to toggle DualConnect enabled: ${e.message}")
            }
        }
    }

    fun connectDualConnectDevice(macHex: String) {
        execDualConnectCommand(cmdId = 1, macHex = macHex)
    }

    fun disconnectDualConnectDevice(macHex: String) {
        execDualConnectCommand(cmdId = 2, macHex = macHex)
    }

    fun unpairDualConnectDevice(macHex: String) {
        execDualConnectCommand(cmdId = 3, macHex = macHex)
    }

    fun setAutoConnectDualConnectDevice(macHex: String, enabled: Boolean) {
        execDualConnectCommand(cmdId = if (enabled) 4 else 5, macHex = macHex)
    }

    fun queryVoiceLanguage() {
        sendReadRequest(HuaweiSppProtocol.CMD_VOICE_LANGUAGE_READ, listOf(1, 2))
    }

    fun setVoiceLanguage(locale: String) {
        coroutineScope.launch {
            try {
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_VOICE_LANGUAGE_WRITE,
                    listOf(
                        Pair(1, locale.toByteArray(Charsets.UTF_8)),
                        Pair(2, byteArrayOf(1))
                    )
                )
                if (!writePacket(pkg)) return@launch
                Log.d(TAG, "TX VoiceLanguage write: $locale")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set voice language: ${e.message}")
            }
        }
    }

    fun setPreferredDualConnectDevice(macHex: String) {
        coroutineScope.launch {
            try {
                val macBytes = hexToBytes(macHex)
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_DUAL_CONNECT_PREFERRED_WRITE,
                    listOf(Pair(1, macBytes))
                )
                if (!writePacket(pkg)) return@launch
                delay(300)
                queryDualConnect()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to set preferred device: ${e.message}")
            }
        }
    }

    private fun execDualConnectCommand(cmdId: Int, macHex: String) {
        coroutineScope.launch {
            try {
                val macBytes = hexToBytes(macHex)
                val pkg = HuaweiSppProtocol.buildPackage(
                    HuaweiSppProtocol.CMD_DUAL_CONNECT_EXECUTE,
                    listOf(Pair(cmdId, macBytes))
                )
                if (!writePacket(pkg)) return@launch
                delay(500)
                queryDualConnect()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to execute DC command $cmdId for $macHex: ${e.message}")
            }
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(":", "").replace("-", "").trim()
        val len = clean.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(clean[i], 16) shl 4) + Character.digit(clean[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }

    private fun sendReadRequest(cmd: ByteArray, paramIds: List<Int>) {
        coroutineScope.launch {
            try {
                val data = HuaweiSppProtocol.buildReadRequest(cmd, paramIds)
                if (!writePacket(data)) return@launch
                Log.d(TAG, "TX Read -> ${data.joinToString(" ") { "%02X".format(it) }}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send read request: ${e.message}")
            }
        }
    }

    private fun processIncomingStream(inputStream: InputStream) {
        while (coroutineScope.isActive && activeSocket?.isConnected == true) {
            val b = inputStream.read()
            if (b == -1) throw IOException("End of stream reached")

            if (b == 0x5A) { // 'Z' packet start
                val lenBuf = ByteArray(2)
                readExact(inputStream, lenBuf, 0, 2)
                val length = ((lenBuf[0].toInt() and 0xFF) shl 8) or (lenBuf[1].toInt() and 0xFF)
                if (length < 1 || length > 4096) continue

                val rest = ByteArray(length + 2) // 1 service byte + body + 2 CRC bytes
                readExact(inputStream, rest, 0, length + 2)

                val fullPacket = ByteArray(3 + length + 2)
                fullPacket[0] = 0x5A.toByte()
                fullPacket[1] = lenBuf[0]
                fullPacket[2] = lenBuf[1]
                System.arraycopy(rest, 0, fullPacket, 3, rest.size)

                val pkg = HuaweiSppProtocol.parsePackage(fullPacket)
                if (pkg != null) {
                    handleIncomingPackage(pkg)
                } else {
                    Log.w(TAG, "Received packet checksum or framing mismatch: ${fullPacket.joinToString("") { "%02x".format(it) }}")
                }
            }
        }
    }

    private fun handleIncomingPackage(pkg: HuaweiPackage) {
        val cmdHex = pkg.commandId.joinToString("") { "%02x".format(it) }
        Log.d(TAG, "RX pkg cmd=$cmdHex, params=${pkg.parameters.keys}")

        when {
            // Battery Response or Notification
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_BATTERY_READ) ||
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_BATTERY_NOTIFY) -> {
                parseBattery(pkg)
            }
            // Device Info Response
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_INFO) -> {
                parseDeviceInfo(pkg)
            }
            // ANC Response or Notification
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_ANC_READ) -> {
                parseAnc(pkg)
            }
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_ANC_NOTIFY) -> {
                queryAnc()
            }
            // Dual Connect Responses & Events
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_DUAL_CONNECT_ENABLED_READ) -> {
                parseDualConnectEnabled(pkg)
            }
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_DUAL_CONNECT_ENUMERATE) -> {
                parseDualConnectDeviceRow(pkg)
            }
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_DUAL_CONNECT_CHANGE_EVENT) -> {
                Log.d(TAG, "DualConnect change event received, refreshing...")
                queryDualConnect()
            }
            // Auto-pause (In-ear detection)
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_AUTO_PAUSE_READ) -> {
                val p1 = pkg.parameters[1]
                if (p1 != null && p1.isNotEmpty()) {
                    val enabled = (p1[0].toInt() and 0xFF) == 1
                    _autoPauseState.value = enabled
                    Log.d(TAG, "Parsed AutoPause: $enabled")
                }
            }
            // Low-latency mode
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_LOW_LATENCY) -> {
                val p = pkg.parameters[2] ?: pkg.parameters[1]
                if (p != null && p.isNotEmpty()) {
                    val enabled = (p[0].toInt() and 0xFF) == 1
                    _lowLatencyState.value = enabled
                    Log.d(TAG, "Parsed LowLatency: $enabled")
                }
            }
            // Gestures
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_DUAL_TAP_READ) -> {
                val p1 = pkg.parameters[1]
                val p2 = pkg.parameters[2]
                val p4 = pkg.parameters[4]
                _gesturesState.update { cur ->
                    cur.copy(
                        doubleTapLeft = p1?.getOrNull(0)?.toInt() ?: cur.doubleTapLeft,
                        doubleTapRight = p2?.getOrNull(0)?.toInt() ?: cur.doubleTapRight,
                        doubleTapInCall = p4?.getOrNull(0)?.toInt() ?: cur.doubleTapInCall
                    )
                }
                Log.d(TAG, "Parsed DualTap: L=${_gesturesState.value.doubleTapLeft}, R=${_gesturesState.value.doubleTapRight}")
            }
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_TRIPLE_TAP_READ) -> {
                val p1 = pkg.parameters[1]
                val p2 = pkg.parameters[2]
                _gesturesState.update { cur ->
                    cur.copy(
                        tripleTapLeft = p1?.getOrNull(0)?.toInt() ?: cur.tripleTapLeft,
                        tripleTapRight = p2?.getOrNull(0)?.toInt() ?: cur.tripleTapRight
                    )
                }
                Log.d(TAG, "Parsed TripleTap: L=${_gesturesState.value.tripleTapLeft}, R=${_gesturesState.value.tripleTapRight}")
            }
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_LONG_TAP_SPLIT_READ_BASE) -> {
                val p1 = pkg.parameters[1]
                val p2 = pkg.parameters[2]
                val p4 = pkg.parameters[4]
                _gesturesState.update { cur ->
                    cur.copy(
                        longTapLeft = p1?.getOrNull(0)?.toInt() ?: cur.longTapLeft,
                        longTapRight = p2?.getOrNull(0)?.toInt() ?: cur.longTapRight,
                        longTapInCall = p4?.getOrNull(0)?.toInt() ?: cur.longTapInCall
                    )
                }
                Log.d(TAG, "Parsed LongTapBase: L=${_gesturesState.value.longTapLeft}, R=${_gesturesState.value.longTapRight}")
            }
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_LONG_TAP_SPLIT_READ_ANC) -> {
                val p = pkg.parameters[1] ?: pkg.parameters[2]
                if (p != null && p.isNotEmpty()) {
                    val code = p[0].toInt() and 0xFF
                    _gesturesState.update { it.copy(ancCycleCode = code) }
                    Log.d(TAG, "Parsed LongTapANC cycle code: $code")
                }
            }
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_SWIPE_READ) -> {
                val p = pkg.parameters[1] ?: pkg.parameters[2]
                if (p != null && p.isNotEmpty()) {
                    val code = p[0].toInt()
                    _gesturesState.update { it.copy(swipeGesture = code) }
                    Log.d(TAG, "Parsed Swipe: $code")
                }
            }
            // Equalizer & Sound Quality
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_EQ_READ) -> {
                val p = pkg.parameters[2] ?: pkg.parameters[1]
                if (p != null && p.isNotEmpty()) {
                    val modeId = p[0].toInt()
                    _soundState.update { it.copy(eqPreset = EqPreset.fromId(modeId)) }
                    Log.d(TAG, "Parsed EQ preset: $modeId (${_soundState.value.eqPreset.title})")
                }
            }
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_SOUND_QUALITY_READ) -> {
                val p = pkg.parameters[2] ?: pkg.parameters[1]
                if (p != null && p.isNotEmpty()) {
                    val prefId = p[0].toInt()
                    _soundState.update { it.copy(qualityPreference = SoundQualityPreference.fromId(prefId)) }
                    Log.d(TAG, "Parsed Sound Quality Preference: $prefId (${_soundState.value.qualityPreference.title})")
                }
            }
            pkg.commandId.contentEquals(HuaweiSppProtocol.CMD_VOICE_LANGUAGE_READ) -> {
                val p3 = pkg.parameters[3]
                if (p3 != null && p3.size > 1) {
                    val locales = String(p3, Charsets.UTF_8)
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    if (locales.isNotEmpty()) {
                        _voiceLanguageOptions.value = locales
                        Log.d(TAG, "Parsed VoiceLanguage options: $locales")
                    }
                }
            }
        }
    }

    private fun parseAnc(pkg: HuaweiPackage) {
        val p1 = pkg.parameters[1] ?: return
        if (p1.size >= 2) {
            val level = p1[0].toInt() and 0xFF
            val mode = p1[1].toInt() and 0xFF
            _ancState.value = AncState(mode = mode, level = level)
            Log.d(TAG, "Parsed ANC state: mode=$mode, level=$level")
        }
    }

    private fun parseBattery(pkg: HuaweiPackage) {
        var global: Int? = null
        var left: Int? = null
        var right: Int? = null
        var case: Int? = null
        var isLeftCharging = false
        var isRightCharging = false
        var isCaseCharging = false

        // Param 1: global battery level
        pkg.parameters[1]?.let { p1 ->
            if (p1.isNotEmpty()) {
                val lvl = p1[0].toInt() and 0xFF
                if (lvl <= 100) global = lvl
            }
        }

        // Param 2: left, right, case levels (3 bytes)
        pkg.parameters[2]?.let { p2 ->
            if (p2.size >= 3) {
                val l = p2[0].toInt() and 0xFF
                val r = p2[1].toInt() and 0xFF
                val c = p2[2].toInt() and 0xFF
                left = if (l <= 100) l else null
                right = if (r <= 100) r else null
                case = if (c <= 100) c else null
            }
        }

        // Param 3: charging state flags
        pkg.parameters[3]?.let { p3 ->
            if (p3.size >= 3) {
                isLeftCharging = (p3[0].toInt() and 0xFF) == 1
                isRightCharging = (p3[1].toInt() and 0xFF) == 1
                isCaseCharging = (p3[2].toInt() and 0xFF) == 1
            } else if (p3.isNotEmpty()) {
                val chargingAny = p3.any { it.toInt() == 1 }
                isLeftCharging = chargingAny
                isRightCharging = chargingAny
                isCaseCharging = chargingAny
            }
        }

        _batteryState.update { current ->
            current.copy(
                leftLevel = left ?: current.leftLevel,
                rightLevel = right ?: current.rightLevel,
                caseLevel = case ?: current.caseLevel,
                leftCharging = isLeftCharging,
                rightCharging = isRightCharging,
                caseCharging = isCaseCharging,
                globalLevel = global ?: current.globalLevel
            )
        }
        Log.d(TAG, "Updated battery: L=$left% (chg=$isLeftCharging), R=$right% (chg=$isRightCharging), Case=$case% (chg=$isCaseCharging)")

        if (!hasShownPopupForSession && (left != null || right != null || case != null)) {
            hasShownPopupForSession = true
            if (_fastPairPopupEnabled.value && !isMainAppForeground && Settings.canDrawOverlays(context)) {
                try {
                    val popupIntent = Intent(context, FastPairPopupActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(popupIntent)
                    Log.d(TAG, "Launched FastPairPopupActivity")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to launch FastPairPopupActivity: ${e.message}")
                }
            }
        }
    }

    private fun parseDeviceInfo(pkg: HuaweiPackage) {
        val hwVer = pkg.getParamString(3)
        val swVer = pkg.getParamString(7)
        val sn = pkg.getParamString(9)
        val submodel = pkg.getParamString(10)
        val model = pkg.getParamString(15)

        // Param 24: per-earphone serial numbers (e.g. "L-xxxx,R-yyyy")
        var leftSn = ""
        var rightSn = ""
        pkg.getParamString(24)?.let { pair ->
            val parts = pair.split(",")
            for (p in parts) {
                val trimmed = p.trim()
                if (trimmed.startsWith("L-")) leftSn = trimmed.substring(2)
                if (trimmed.startsWith("R-")) rightSn = trimmed.substring(2)
            }
        }

        val color = DeviceColor.fromSubmodel(submodel)
        _deviceColor.value = color

        val mac = findTargetDevice()?.address ?: ""

        _deviceInfo.value = DeviceInfo(
            isLoaded = true,
            modelName = "HUAWEI FreeBuds 5i",
            modelCode = model ?: "",
            submodelCode = submodel ?: "",
            colorName = color.colorName,
            firmwareVersion = swVer ?: "",
            hardwareVersion = hwVer ?: "",
            serialNumber = sn ?: "",
            leftSerial = leftSn,
            rightSerial = rightSn,
            macAddress = mac
        )
        refreshPairedDevices()
        Log.d(TAG, "Updated device info: model=$model, submodel=$submodel (${color.colorName}), fw=$swVer, hw=$hwVer, sn=$sn")
    }

    private fun readExact(inputStream: InputStream, buffer: ByteArray, offset: Int, length: Int) {
        var totalRead = 0
        while (totalRead < length) {
            val read = inputStream.read(buffer, offset + totalRead, length - totalRead)
            if (read == -1) throw IOException("End of stream while reading payload")
            totalRead += read
        }
    }

    private fun disconnectInternal(keepInfo: Boolean = false) {
        pollingJob?.cancel()
        pollingJob = null
        connectionJob?.cancel()
        connectionJob = null

        try {
            outputStream?.close()
        } catch (_: Exception) {}
        outputStream = null

        try {
            activeSocket?.close()
        } catch (_: Exception) {}
        activeSocket = null

        if (!keepInfo) {
            _batteryState.value = BatteryState()
            _deviceInfo.value = DeviceInfo(isLoaded = false)
            _lowLatencyState.value = false
            hasShownPopupForSession = false
        }
        _connectionState.value = ConnectionState.Disconnected
        refreshPairedDevices()
        Log.d(TAG, "Disconnected (keepInfo=$keepInfo)")
    }

    fun disconnect() {
        disconnectInternal(keepInfo = false)
    }

    fun release() {
        try {
            context.unregisterReceiver(bluetoothReceiver)
        } catch (_: Exception) {}
        disconnect()
        coroutineScope.cancel()
    }
}
