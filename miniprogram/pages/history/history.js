const storage = require('../../utils/storage');

Page({
  data: {
    sessions: [],
    careerArrows: 0
  },

  onShow() {
    this.loadData();
  },

  loadData() {
    const sessions = storage.getSessions();
    const careerArrows = sessions.reduce((sum, s) => sum + (Number(s.totalArrows) || 0), 0);
    this.setData({ sessions, careerArrows });
  },

  onDelete(e) {
    const id = e.currentTarget.dataset.id;
    wx.showModal({
      title: '删除记录',
      content: '确定删除这条训练记录吗？',
      confirmColor: '#ef4444',
      success: (res) => {
        if (!res.confirm) return;
        storage.deleteSession(id);
        this.loadData();
      }
    });
  }
});
