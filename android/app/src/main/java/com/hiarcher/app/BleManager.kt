package com.hiarcher.app

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

enum class BleConnectionState {
    IDLE,
    SCANNING,
    CONNECTING,
    CONNECTED
}

data class ArcherStatus(
    val totalArrows: Int = 0,
    val groupIndex: Int = 1,
    val groupArrows: Int = 0,
    val lastPeakG: Float = 0f,
    val maxPeakG: Float = 0f,
    val thresholdG: Float = 2.5f,
    val groupTarget: Int = 6,
    val muted: Boolean = false,
    val batteryPct: Int = -1,
    val recCountdownSec: Int = 5,
    val recDurationSec: Int = 10
)

enum class RecordingStage {
    IDLE,
    COUNTDOWN,
    RECORDING,
    UPLOADING
}

data class RecordingUiState(
    val stage: RecordingStage = RecordingStage.IDLE,
    val countdownRemSec: Int = 0,
    val targetDurationSec: Int = 10,
    val receivedFrames: Int = 0,
    val expectedFrames: Int = 0,
    val message: String = "",
    val pendingSample: RecordedSampleData? = null
)

data class BleUiState(
    val connectionState: BleConnectionState = BleConnectionState.IDLE,
    val statusMsg: String = "点击右侧按钮搜索 HiArcher",
    val archer: ArcherStatus = ArcherStatus(),
    val recording: RecordingUiState = RecordingUiState()
)

@SuppressLint("MissingPermission")
class BleManager(private val context: Context) {

    companion object {
        private const val TAG = "HiArcherBLE"
        private const val DEVICE_NAME = "HiArcher"
        private const val SCAN_TIMEOUT_MS = 10_000L

        val SERVICE_UUID: UUID = UUID.fromString("4fafc201-1fb5-459e-8fcc-c5c9c331914b")
        val STATUS_CHAR_UUID: UUID = UUID.fromString("beb5483e-36e1-4688-b7f5-ea07361b26a8")
        val CMD_CHAR_UUID: UUID = UUID.fromString("1c95d5e3-d8f7-413a-bf3d-7a2e5d7be87e")
        val SAMPLE_CHAR_UUID: UUID = UUID.fromString("d49f6c3a-51b2-4e77-9a81-3f2c8b0e5d10")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private const val PKT_TYPE_CTRL = 0x01
        private const val PKT_TYPE_DATA = 0x02
        private const val CTRL_EVT_COUNTDOWN = 0x01
        private const val CTRL_EVT_RECORDING = 0x02
        private const val CTRL_EVT_UPLOAD_START = 0x03
        private const val CTRL_EVT_UPLOAD_DONE = 0x04
        private const val CTRL_EVT_ABORTED = 0x05
    }

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager.adapter
    private val mainHandler = Handler(Looper.getMainLooper())

    private var gatt: BluetoothGatt? = null
    private var cmdCharacteristic: BluetoothGattCharacteristic? = null
    private var statusCharacteristic: BluetoothGattCharacteristic? = null
    private var sampleCharacteristic: BluetoothGattCharacteristic? = null

    // 样本接收缓存（单线程 BLE 回调写入）
    private var rxFrames: Array<ImuSampleFrame?> = emptyArray()
    private var rxExpectedFrames: Int = 0
    private var rxReceivedCount: Int = 0
    private var rxSampleRateHz: Int = 200
    private var rxBaselineG: Float = 1.0f

    private val _uiState = MutableStateFlow(BleUiState())
    val uiState: StateFlow<BleUiState> = _uiState.asStateFlow()

    private val stopScanRunnable = Runnable {
        if (_uiState.value.connectionState == BleConnectionState.SCANNING) {
            stopScanInternal()
            updateState(BleConnectionState.IDLE, "未发现 HiArcher，请确认设备已开机")
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val name = result.scanRecord?.deviceName ?: device.name
            val hasService = result.scanRecord?.serviceUuids?.any { it.uuid == SERVICE_UUID } == true
            if (name == DEVICE_NAME || hasService) {
                Log.d(TAG, "Found HiArcher: ${device.address} ($name)")
                stopScanInternal()
                connectToDevice(device)
            }
        }

        override fun onScanFailed(errorCode: Int) {
            Log.e(TAG, "Scan failed: $errorCode")
            stopScanInternal()
            updateState(BleConnectionState.IDLE, "蓝牙扫描失败 (code=$errorCode)")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                Log.d(TAG, "GATT connected, requesting MTU 247")
                updateState(BleConnectionState.CONNECTING, "已连接，正在发现服务...")
                if (!gatt.requestMtu(247)) {
                    gatt.discoverServices()
                }
            } else {
                Log.d(TAG, "GATT disconnected (status=$status, newState=$newState)")
                cleanupGatt()
                resetRecordingOnDisconnect()
                updateState(BleConnectionState.IDLE, "设备已断开连接")
            }
        }

        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            Log.d(TAG, "MTU changed to $mtu (status=$status)")
            gatt.discoverServices()
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                Log.e(TAG, "Service discovery failed: $status")
                disconnect()
                updateState(BleConnectionState.IDLE, "服务发现失败")
                return
            }

            val service = gatt.getService(SERVICE_UUID)
            if (service == null) {
                Log.e(TAG, "HiArcher service not found")
                disconnect()
                updateState(BleConnectionState.IDLE, "未找到 HiArcher 蓝牙服务")
                return
            }

            statusCharacteristic = service.getCharacteristic(STATUS_CHAR_UUID)
            cmdCharacteristic = service.getCharacteristic(CMD_CHAR_UUID)
            sampleCharacteristic = service.getCharacteristic(SAMPLE_CHAR_UUID)

            val stChar = statusCharacteristic
            if (stChar == null || cmdCharacteristic == null) {
                disconnect()
                updateState(BleConnectionState.IDLE, "蓝牙特征不完整")
                return
            }

            if (!enableNotification(gatt, stChar)) {
                val spChar = sampleCharacteristic
                if (spChar == null || !enableNotification(gatt, spChar)) {
                    finishConnectionSetup()
                }
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid != CCCD_UUID) return
            val charUuid = descriptor.characteristic?.uuid
            Log.d(TAG, "Notify enabled for $charUuid (status=$status)")

            if (charUuid == STATUS_CHAR_UUID) {
                val spChar = sampleCharacteristic
                if (spChar != null && enableNotification(gatt, spChar)) {
                    return
                }
            }
            finishConnectionSetup()
        }

        // Android 13+
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            when (characteristic.uuid) {
                STATUS_CHAR_UUID -> handleStatusPayload(value.toString(Charsets.UTF_8))
                SAMPLE_CHAR_UUID -> handleSamplePayload(value)
            }
        }

        // Android 12 及以下
        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                val bytes = characteristic.value ?: return
                when (characteristic.uuid) {
                    STATUS_CHAR_UUID -> handleStatusPayload(bytes.toString(Charsets.UTF_8))
                    SAMPLE_CHAR_UUID -> handleSamplePayload(bytes)
                }
            }
        }
    }

    fun startScanAndConnect() {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            updateState(BleConnectionState.IDLE, "请先打开手机蓝牙")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            updateState(BleConnectionState.IDLE, "无法获取蓝牙扫描器")
            return
        }

        cleanupGatt()
        updateState(BleConnectionState.SCANNING, "正在搜索 HiArcher...")

        val filters = listOf(
            ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE_UUID)).build(),
            ScanFilter.Builder().setDeviceName(DEVICE_NAME).build()
        )
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            scanner.startScan(filters, settings, scanCallback)
            mainHandler.removeCallbacks(stopScanRunnable)
            mainHandler.postDelayed(stopScanRunnable, SCAN_TIMEOUT_MS)
        } catch (e: Exception) {
            Log.e(TAG, "startScan error", e)
            updateState(BleConnectionState.IDLE, "启动扫描失败: ${e.message}")
        }
    }

    private fun stopScanInternal() {
        mainHandler.removeCallbacks(stopScanRunnable)
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
    }

    private fun connectToDevice(device: BluetoothDevice) {
        updateState(BleConnectionState.CONNECTING, "正在连接 ${device.name ?: DEVICE_NAME}...")
        gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        stopScanInternal()
        cleanupGatt()
        updateState(BleConnectionState.IDLE, "已断开连接")
    }

    private fun cleanupGatt() {
        try {
            gatt?.disconnect()
            gatt?.close()
        } catch (_: Exception) {
        }
        gatt = null
        cmdCharacteristic = null
        statusCharacteristic = null
        sampleCharacteristic = null
    }

    private fun enableNotification(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic
    ): Boolean {
        gatt.setCharacteristicNotification(characteristic, true)
        val descriptor = characteristic.getDescriptor(CCCD_UUID) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            @Suppress("DEPRECATION")
            gatt.writeDescriptor(descriptor)
        }
    }

    private fun finishConnectionSetup() {
        updateState(BleConnectionState.CONNECTED, "已连接 HiArcher")
        mainHandler.postDelayed({ sendCommand("SYNC") }, 200)
    }

    private fun resetRecordingOnDisconnect() {
        val curRec = _uiState.value.recording
        if (curRec.stage != RecordingStage.IDLE) {
            _uiState.value = _uiState.value.copy(
                recording = curRec.copy(
                    stage = RecordingStage.IDLE,
                    message = "蓝牙已断开，录制中止"
                )
            )
        }
    }

    fun sendRecConfig(countdownSec: Int, durationSec: Int): Boolean {
        return sendCommand("RECCFG:$countdownSec,$durationSec")
    }

    fun startRecording(countdownSec: Int, durationSec: Int): Boolean {
        return sendCommand("REC:$countdownSec,$durationSec")
    }

    fun stopRecording(): Boolean {
        return sendCommand("RECSTOP")
    }

    fun clearPendingSample() {
        val cur = _uiState.value
        _uiState.value = cur.copy(
            recording = cur.recording.copy(pendingSample = null, message = "")
        )
    }

    fun sendCommand(cmd: String): Boolean {
        val currentGatt = gatt ?: return false
        val char = cmdCharacteristic ?: return false
        val payload = cmd.trim().toByteArray(Charsets.UTF_8)
        Log.d(TAG, "Send CMD: $cmd")

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                currentGatt.writeCharacteristic(
                    char,
                    payload,
                    BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                ) == BluetoothGatt.GATT_SUCCESS || true
            } else {
                @Suppress("DEPRECATION")
                char.value = payload
                @Suppress("DEPRECATION")
                char.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                @Suppress("DEPRECATION")
                currentGatt.writeCharacteristic(char)
            }
        } catch (e: Exception) {
            Log.e(TAG, "sendCommand failed", e)
            false
        }
    }

    fun resetLocalMaxPeak() {
        val cur = _uiState.value
        _uiState.value = cur.copy(archer = cur.archer.copy(maxPeakG = 0f))
    }

    private fun handleStatusPayload(raw: String) {
        val text = raw.trim()
        Log.d(TAG, "Status payload: $text")
        val parts = text.split(",")
        if (parts.size < 5) return

        val prev = _uiState.value.archer
        val t = parts.getOrNull(0)?.toIntOrNull() ?: prev.totalArrows
        val g = parts.getOrNull(1)?.toIntOrNull() ?: prev.groupIndex
        val ga = parts.getOrNull(2)?.toIntOrNull() ?: prev.groupArrows
        val pk = parts.getOrNull(3)?.toFloatOrNull() ?: prev.lastPeakG
        val th = parts.getOrNull(4)?.toFloatOrNull() ?: prev.thresholdG
        val gt = parts.getOrNull(5)?.toIntOrNull() ?: prev.groupTarget
        val m = parts.getOrNull(6)?.toIntOrNull()?.let { it != 0 } ?: prev.muted
        val b = parts.getOrNull(7)?.toIntOrNull() ?: prev.batteryPct
        val rc = parts.getOrNull(8)?.toIntOrNull() ?: prev.recCountdownSec
        val rd = parts.getOrNull(9)?.toIntOrNull() ?: prev.recDurationSec

        val nextMax = if (t == 0) 0f else maxOf(prev.maxPeakG, pk)

        _uiState.value = _uiState.value.copy(
            archer = ArcherStatus(
                totalArrows = t,
                groupIndex = g,
                groupArrows = ga,
                lastPeakG = pk,
                maxPeakG = nextMax,
                thresholdG = th,
                groupTarget = gt,
                muted = m,
                batteryPct = b,
                recCountdownSec = rc.coerceIn(0, 15),
                recDurationSec = rd.coerceIn(3, 15)
            )
        )
    }

    private fun readUInt16LE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readInt16LE(bytes: ByteArray, offset: Int): Int {
        return (((bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8))).toShort().toInt()
    }

    private fun handleSamplePayload(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val type = bytes[0].toInt() and 0xFF

        if (type == PKT_TYPE_CTRL && bytes.size >= 2) {
            val evt = bytes[1].toInt() and 0xFF
            when (evt) {
                CTRL_EVT_COUNTDOWN -> {
                    val rem = if (bytes.size >= 3) bytes[2].toInt() and 0xFF else 0
                    val dur = if (bytes.size >= 4) bytes[3].toInt() and 0xFF else 10
                    _uiState.value = _uiState.value.copy(
                        recording = _uiState.value.recording.copy(
                            stage = RecordingStage.COUNTDOWN,
                            countdownRemSec = rem,
                            targetDurationSec = dur,
                            message = "倒计时 ${rem} 秒，请准备动作..."
                        )
                    )
                }

                CTRL_EVT_RECORDING -> {
                    val dur = if (bytes.size >= 3) bytes[2].toInt() and 0xFF else 10
                    _uiState.value = _uiState.value.copy(
                        recording = _uiState.value.recording.copy(
                            stage = RecordingStage.RECORDING,
                            countdownRemSec = 0,
                            targetDurationSec = dur,
                            receivedFrames = 0,
                            expectedFrames = dur * 200,
                            message = "正在以 200Hz 录制 ${dur} 秒六轴数据..."
                        )
                    )
                }

                CTRL_EVT_UPLOAD_START -> {
                    if (bytes.size >= 8) {
                        rxExpectedFrames = readUInt16LE(bytes, 2)
                        rxSampleRateHz = readUInt16LE(bytes, 4)
                        rxBaselineG = readUInt16LE(bytes, 6) / 1000.0f
                        rxFrames = arrayOfNulls(rxExpectedFrames.coerceAtLeast(1))
                        rxReceivedCount = 0
                        Log.d(TAG, "UPLOAD_START: expected=$rxExpectedFrames, rate=$rxSampleRateHz, base=$rxBaselineG")
                        _uiState.value = _uiState.value.copy(
                            recording = _uiState.value.recording.copy(
                                stage = RecordingStage.UPLOADING,
                                receivedFrames = 0,
                                expectedFrames = rxExpectedFrames,
                                message = "录制完成，正在回传数据 (0/$rxExpectedFrames)..."
                            )
                        )
                    }
                }

                CTRL_EVT_UPLOAD_DONE -> {
                    val total = if (bytes.size >= 4) readUInt16LE(bytes, 2) else rxExpectedFrames
                    val peakG = if (bytes.size >= 6) readUInt16LE(bytes, 4) / 1000.0f else 0f
                    val list = rxFrames.filterNotNull()
                    Log.d(TAG, "UPLOAD_DONE: got ${list.size}/$total frames, peak=${peakG}G")
                    val recorded = RecordedSampleData(
                        sampleRateHz = rxSampleRateHz,
                        baselineG = rxBaselineG,
                        peakG = peakG,
                        expectedFrames = total,
                        frames = list
                    )
                    _uiState.value = _uiState.value.copy(
                        recording = RecordingUiState(
                            stage = RecordingStage.IDLE,
                            receivedFrames = list.size,
                            expectedFrames = total,
                            message = "已接收 ${list.size} 帧（峰值 ${String.format(Locale.US, "%.2f", peakG)}G）",
                            pendingSample = recorded
                        )
                    )
                }

                CTRL_EVT_ABORTED -> {
                    val reason = if (bytes.size >= 3) bytes[2].toInt() and 0xFF else 0
                    val msg = if (reason == 1) "蓝牙连接异常，录制中止" else "录制已取消"
                    _uiState.value = _uiState.value.copy(
                        recording = _uiState.value.recording.copy(
                            stage = RecordingStage.IDLE,
                            message = msg
                        )
                    )
                }
            }
            return
        }

        if (type == PKT_TYPE_DATA && bytes.size >= 4) {
            val startIdx = readUInt16LE(bytes, 1)
            val count = bytes[3].toInt() and 0xFF
            var offset = 4
            for (i in 0 until count) {
                if (offset + 14 > bytes.size) break
                val idx = startIdx + i
                if (idx in rxFrames.indices) {
                    if (rxFrames[idx] == null) {
                        rxReceivedCount++
                    }
                    rxFrames[idx] = ImuSampleFrame(
                        dtMs = readUInt16LE(bytes, offset),
                        axG = readInt16LE(bytes, offset + 2) / 1000.0f,
                        ayG = readInt16LE(bytes, offset + 4) / 1000.0f,
                        azG = readInt16LE(bytes, offset + 6) / 1000.0f,
                        gxDps = readInt16LE(bytes, offset + 8) / 10.0f,
                        gyDps = readInt16LE(bytes, offset + 10) / 10.0f,
                        gzDps = readInt16LE(bytes, offset + 12) / 10.0f
                    )
                }
                offset += 14
            }

            _uiState.value = _uiState.value.copy(
                recording = _uiState.value.recording.copy(
                    stage = RecordingStage.UPLOADING,
                    receivedFrames = rxReceivedCount,
                    expectedFrames = rxExpectedFrames,
                    message = "正在回传数据 ($rxReceivedCount/$rxExpectedFrames)..."
                )
            )
        }
    }

    private fun updateState(state: BleConnectionState, msg: String) {
        _uiState.value = _uiState.value.copy(connectionState = state, statusMsg = msg)
    }

    fun release() {
        disconnect()
    }
}
