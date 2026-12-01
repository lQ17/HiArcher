// 与 docs/ble-protocol.md 保持严格一致（统一大写便于兼容 iOS / Android）
const DEVICE_NAME = 'HiArcher';
const SERVICE_UUID = '4FAFC201-1FB5-459E-8FCC-C5C9C331914B';
const STATUS_UUID  = 'BEB5483E-36E1-4688-B7F5-EA07361B26A8';
const CMD_UUID     = '1C95D5E3-D8F7-413A-BF3D-7A2E5D7BE87E';

function strToArrayBuffer(str) {
  const buf = new ArrayBuffer(str.length);
  const view = new Uint8Array(buf);
  for (let i = 0; i < str.length; i++) {
    view[i] = str.charCodeAt(i) & 0xff;
  }
  return buf;
}

function arrayBufferToStr(buf) {
  const view = new Uint8Array(buf);
  let out = '';
  for (let i = 0; i < view.length; i++) {
    out += String.fromCharCode(view[i]);
  }
  return out;
}

class ArcherBleClient {
  constructor() {
    this.deviceId = '';
    this.serviceId = '';
    this.statusCharId = '';
    this.cmdCharId = '';
    this.connected = false;
    this.scanning = false;
    this.scanTimer = null;

    this.onStateChange = null;  // (state: 'idle'|'scanning'|'connecting'|'connected', msg?: string)
    this.onStatusData = null;   // ({ t, g, ga, pk, th })
  }

  _emitState(state, msg = '') {
    if (typeof this.onStateChange === 'function') {
      this.onStateChange(state, msg);
    }
  }

  _clearScanTimer() {
    if (this.scanTimer) {
      clearTimeout(this.scanTimer);
      this.scanTimer = null;
    }
  }

  _bindGlobalListeners() {
    if (this._listenersBound) return;
    this._listenersBound = true;

    wx.onBLEConnectionStateChange((res) => {
      if (res.deviceId === this.deviceId && !res.connected) {
        this.connected = false;
        this._emitState('idle', '蓝牙连接已断开');
      }
    });

    wx.onBLECharacteristicValueChange((res) => {
      if (res.characteristicId.toUpperCase() !== STATUS_UUID) return;
      const text = arrayBufferToStr(res.value).trim();
      const data = this._parseStatusPayload(text);
      if (data && typeof this.onStatusData === 'function') {
        this.onStatusData(data);
      }
    });
  }

  _parseStatusPayload(text) {
    if (!text) return null;
    // 优先解析紧凑 CSV 格式: "t,g,ga,pk,th,gt,m"
    if (!text.startsWith('{')) {
      const parts = text.split(',');
      if (parts.length >= 5) {
        return {
          t: Number(parts[0]) || 0,
          g: Number(parts[1]) || 1,
          ga: Number(parts[2]) || 0,
          pk: Number(parts[3]) || 0,
          th: Number(parts[4]) || 2.5,
          gt: parts.length >= 6 ? Number(parts[5]) : 6,
          m: parts.length >= 7 ? Number(parts[6]) === 1 : false
        };
      }
      console.warn('[BLE] CSV 解析失败:', text);
      return null;
    }
    // 兼容 JSON 格式
    try {
      return JSON.parse(text);
    } catch (e) {
      console.warn('[BLE] JSON 解析失败:', text, e);
      return null;
    }
  }

  startScanAndConnect() {
    if (this.connected) {
      this._emitState('connected', '已连接');
      return;
    }
    if (this.scanning) return;

    this._bindGlobalListeners();
    this._emitState('scanning', '正在初始化蓝牙...');

    wx.openBluetoothAdapter({
      success: () => {
        this._startDiscovery();
      },
      fail: (err) => {
        console.error('[BLE] openBluetoothAdapter fail:', err);
        const msg = err.errCode === 10001 ? '请先打开手机蓝牙' : '蓝牙初始化失败，请检查权限';
        this._emitState('idle', msg);
      }
    });
  }

  _startDiscovery() {
    this.scanning = true;
    this._emitState('scanning', '正在搜索 HiArcher...');

    wx.onBluetoothDeviceFound((res) => {
      if (!this.scanning) return;
      for (const dev of res.devices) {
        const name = (dev.name || dev.localName || '').trim();
        const uuids = (dev.advertisServiceUUIDs || []).map((u) => u.toUpperCase());
        const matched = name === DEVICE_NAME || uuids.includes(SERVICE_UUID);
        if (matched) {
          this.stopScan();
          this._connectDevice(dev.deviceId);
          return;
        }
      }
    });

    wx.startBluetoothDevicesDiscovery({
      allowDuplicatesKey: false,
      success: () => {
        this._clearScanTimer();
        this.scanTimer = setTimeout(() => {
          if (this.scanning) {
            this.stopScan();
            this._emitState('idle', '未找到 HiArcher，请确认设备已开机');
          }
        }, 10000);
      },
      fail: (err) => {
        console.error('[BLE] startDiscovery fail:', err);
        this.scanning = false;
        this._emitState('idle', '搜索失败，请检查蓝牙与定位权限');
      }
    });
  }

  stopScan() {
    this._clearScanTimer();
    if (!this.scanning) return;
    this.scanning = false;
    wx.stopBluetoothDevicesDiscovery({ fail: () => {} });
  }

  _connectDevice(deviceId) {
    this.deviceId = deviceId;
    this._emitState('connecting', '正在连接 HiArcher...');

    wx.createBLEConnection({
      deviceId,
      timeout: 8000,
      success: () => {
        // Android 端尝试放大 MTU，防止长数据被 20 字节截断（iOS 会自动忽略）
        if (typeof wx.setBLEMTU === 'function') {
          wx.setBLEMTU({ deviceId, mtu: 128, fail: () => {} });
        }
        this._discoverServices(deviceId);
      },
      fail: (err) => {
        console.error('[BLE] createBLEConnection fail:', err);
        this._emitState('idle', '连接失败，请重试');
      }
    });
  }

  _discoverServices(deviceId) {
    wx.getBLEDeviceServices({
      deviceId,
      success: (res) => {
        const svc = res.services.find((s) => s.uuid.toUpperCase() === SERVICE_UUID);
        if (!svc) {
          this.disconnect();
          this._emitState('idle', '未找到 HiArcher 服务');
          return;
        }
        this.serviceId = svc.uuid;
        this._discoverCharacteristics(deviceId, svc.uuid);
      },
      fail: () => {
        this.disconnect();
        this._emitState('idle', '获取蓝牙服务失败');
      }
    });
  }

  _discoverCharacteristics(deviceId, serviceId) {
    wx.getBLEDeviceCharacteristics({
      deviceId,
      serviceId,
      success: (res) => {
        const statusChar = res.characteristics.find((c) => c.uuid.toUpperCase() === STATUS_UUID);
        const cmdChar = res.characteristics.find((c) => c.uuid.toUpperCase() === CMD_UUID);
        if (!statusChar || !cmdChar) {
          this.disconnect();
          this._emitState('idle', '特征值不完整');
          return;
        }
        this.statusCharId = statusChar.uuid;
        this.cmdCharId = cmdChar.uuid;
        this._enableNotify(deviceId, serviceId, statusChar.uuid);
      },
      fail: () => {
        this.disconnect();
        this._emitState('idle', '获取特征值失败');
      }
    });
  }

  _enableNotify(deviceId, serviceId, characteristicId) {
    wx.notifyBLECharacteristicValueChange({
      deviceId,
      serviceId,
      characteristicId,
      state: true,
      success: () => {
        this.connected = true;
        this._emitState('connected', '已连接 HiArcher');
        // 连接稳定后主动同步一次 ESP32 端最新状态
        setTimeout(() => {
          this.sendCommand('SYNC');
        }, 200);
      },
      fail: (err) => {
        console.error('[BLE] notify fail:', err);
        this.disconnect();
        this._emitState('idle', '开启数据订阅失败');
      }
    });
  }

  sendCommand(cmd) {
    return new Promise((resolve, reject) => {
      if (!this.connected || !this.deviceId || !this.serviceId || !this.cmdCharId) {
        reject(new Error('设备未连接'));
        return;
      }
      wx.writeBLECharacteristicValue({
        deviceId: this.deviceId,
        serviceId: this.serviceId,
        characteristicId: this.cmdCharId,
        value: strToArrayBuffer(cmd),
        success: () => resolve(),
        fail: (err) => {
          console.error('[BLE] sendCommand fail:', cmd, err);
          reject(err);
        }
      });
    });
  }

  disconnect() {
    this.stopScan();
    if (this.deviceId) {
      const id = this.deviceId;
      this.deviceId = '';
      this.connected = false;
      wx.closeBLEConnection({ deviceId: id, fail: () => {} });
    }
    this._emitState('idle', '已断开连接');
  }
}

module.exports = new ArcherBleClient();
