const ble = require('../../utils/ble');
const storage = require('../../utils/storage');

Page({
  data: {
    bleState: 'idle', // 'idle' | 'scanning' | 'connecting' | 'connected'
    statusMsg: '点击右侧按钮搜索附近设备',
    totalArrows: 0,
    groupIndex: 1,
    groupArrows: 0,
    lastPeakG: '0.0',
    maxPeakG: '0.0',
    thresholdG: 2.5,
    groupTarget: 6,
    muted: false,
    targetOptions: [
      { label: '关闭', val: 0 },
      { label: '3箭', val: 3 },
      { label: '6箭', val: 6 },
      { label: '12箭', val: 12 }
    ]
  },

  onLoad() {
    ble.onStateChange = (state, msg) => {
      this.setData({
        bleState: state,
        statusMsg: msg || ''
      });
    };

    ble.onStatusData = (payload) => {
      const pk = Number(payload.pk || 0);
      const prevMax = Number(this.data.maxPeakG || 0);
      const nextMax = payload.t === 0 ? 0 : Math.max(prevMax, pk);

      this.setData({
        totalArrows: Number(payload.t || 0),
        groupIndex: Number(payload.g || 1),
        groupArrows: Number(payload.ga || 0),
        lastPeakG: pk.toFixed(1),
        maxPeakG: nextMax.toFixed(1),
        thresholdG: Number(payload.th || this.data.thresholdG),
        groupTarget: payload.gt !== undefined ? Number(payload.gt) : this.data.groupTarget,
        muted: payload.m !== undefined ? Boolean(payload.m) : this.data.muted
      });
    };
  },

  onToggleConnect() {
    if (this.data.bleState === 'connected') {
      ble.disconnect();
    } else if (this.data.bleState === 'idle') {
      ble.startScanAndConnect();
    }
  },

  onNextGroup() {
    ble.sendCommand('NEXT').catch(() => {
      wx.showToast({ title: '指令发送失败', icon: 'none' });
    });
  },

  onResetAll() {
    wx.showModal({
      title: '确认清零',
      content: '将清空 ESP32 上的本组与累计箭数，是否继续？',
      confirmColor: '#ef4444',
      success: (res) => {
        if (!res.confirm) return;
        ble.sendCommand('RESET').then(() => {
          this.setData({ maxPeakG: '0.0' });
          wx.showToast({ title: '已清零', icon: 'success' });
        }).catch(() => {
          wx.showToast({ title: '清零失败', icon: 'none' });
        });
      }
    });
  },

  onSaveSession() {
    if (this.data.totalArrows <= 0) return;

    storage.addSession({
      totalArrows: this.data.totalArrows,
      groupCount: this.data.groupIndex,
      maxPeakG: Math.max(Number(this.data.maxPeakG), Number(this.data.lastPeakG))
    });

    wx.showModal({
      title: '训练已保存',
      content: `已保存本次 ${this.data.totalArrows} 箭（共 ${this.data.groupIndex} 组）。是否顺便将设备计数清零？`,
      confirmText: '清零设备',
      cancelText: '保留计数',
      success: (res) => {
        if (res.confirm && this.data.bleState === 'connected') {
          ble.sendCommand('RESET').then(() => {
            this.setData({ maxPeakG: '0.0' });
          }).catch(() => {});
        }
      }
    });
  },

  onThresholdChanging(e) {
    this.setData({ thresholdG: Number(e.detail.value) });
  },

  onThresholdChange(e) {
    const val = Number(e.detail.value).toFixed(1);
    this.setData({ thresholdG: Number(val) });
    ble.sendCommand(`TH:${val}`).then(() => {
      wx.showToast({ title: `阈值已设为 ${val}G`, icon: 'none' });
    }).catch(() => {
      wx.showToast({ title: '阈值同步失败', icon: 'none' });
    });
  },

  onMuteChange(e) {
    const muted = Boolean(e.detail.value);
    ble.sendCommand(`MUTE:${muted ? 1 : 0}`).then(() => {
      wx.showToast({ title: muted ? '已开启静音' : '已开启声音', icon: 'none' });
    }).catch(() => {
      wx.showToast({ title: '静音切换失败', icon: 'none' });
    });
  },

  onSelectGroupTarget(e) {
    const val = Number(e.currentTarget.dataset.val);
    this.setData({ groupTarget: val });
    ble.sendCommand(`GT:${val}`).then(() => {
      wx.showToast({ title: val === 0 ? '已关闭满组提醒' : `满组设为 ${val} 箭`, icon: 'none' });
    }).catch(() => {
      wx.showToast({ title: '设置同步失败', icon: 'none' });
    });
  }
});
