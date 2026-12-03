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
    val batteryPct: Int = -1
)

data class BleUiState(
    val connectionState: BleConnectionState = BleConnectionState.IDLE,
    val statusMsg: String = "点击右侧按钮搜索 HiArcher",
    val archer: ArcherStatus = ArcherStatus()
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
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? get() = bluetoothManager.adapter
    private val mainHandler = Handler(Looper.getMainLooper())

    private var gatt: BluetoothGatt? = null
    private var cmdCharacteristic: BluetoothGattCharacteristic? = null
    private var statusCharacteristic: BluetoothGattCharacteristic? = null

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
                Log.d(TAG, "GATT connected, requesting MTU 128")
                updateState(BleConnectionState.CONNECTING, "已连接，正在发现服务...")
                if (!gatt.requestMtu(128)) {
                    gatt.discoverServices()
                }
            } else {
                Log.d(TAG, "GATT disconnected (status=$status, newState=$newState)")
                cleanupGatt()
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

            val stChar = statusCharacteristic
            if (stChar == null || cmdCharacteristic == null) {
                disconnect()
                updateState(BleConnectionState.IDLE, "蓝牙特征不完整")
                return
            }

            gatt.setCharacteristicNotification(stChar, true)
            val descriptor = stChar.getDescriptor(CCCD_UUID)
            if (descriptor != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    gatt.writeDescriptor(descriptor)
                }
            } else {
                updateState(BleConnectionState.CONNECTED, "已连接 HiArcher")
                sendCommand("SYNC")
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            if (descriptor.uuid == CCCD_UUID) {
                Log.d(TAG, "Notify enabled (status=$status)")
                updateState(BleConnectionState.CONNECTED, "已连接 HiArcher")
                mainHandler.postDelayed({ sendCommand("SYNC") }, 200)
            }
        }

        // Android 13+
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (characteristic.uuid == STATUS_CHAR_UUID) {
                handleStatusPayload(value.toString(Charsets.UTF_8))
            }
        }

        // Android 12 及以下
        @Suppress("DEPRECATION")
        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                characteristic.uuid == STATUS_CHAR_UUID
            ) {
                val bytes = characteristic.value ?: return
                handleStatusPayload(bytes.toString(Charsets.UTF_8))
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
                batteryPct = b
            )
        )
    }

    private fun updateState(state: BleConnectionState, msg: String) {
        _uiState.value = _uiState.value.copy(connectionState = state, statusMsg = msg)
    }

    fun release() {
        disconnect()
    }
}
