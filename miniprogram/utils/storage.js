const STORAGE_KEY = 'hiarcher_sessions_v1';

function formatTime(ts) {
  const d = new Date(ts);
  const pad = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function getSessions() {
  try {
    const list = wx.getStorageSync(STORAGE_KEY);
    return Array.isArray(list) ? list : [];
  } catch (e) {
    return [];
  }
}

function addSession({ totalArrows, groupCount, maxPeakG }) {
  const list = getSessions();
  const now = Date.now();
  const record = {
    id: String(now),
    createdAt: now,
    timeText: formatTime(now),
    totalArrows: Number(totalArrows) || 0,
    groupCount: Number(groupCount) || 1,
    maxPeakG: Number(maxPeakG || 0).toFixed(1)
  };
  list.unshift(record);
  wx.setStorageSync(STORAGE_KEY, list);
  return record;
}

function deleteSession(id) {
  const list = getSessions().filter((item) => item.id !== id);
  wx.setStorageSync(STORAGE_KEY, list);
  return list;
}

module.exports = {
  getSessions,
  addSession,
  deleteSession
};
