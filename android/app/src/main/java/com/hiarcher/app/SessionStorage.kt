package com.hiarcher.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TrainingSession(
    val id: String,
    val createdAt: Long,
    val timeText: String,
    val totalArrows: Int,
    val groupCount: Int,
    val maxPeakG: String
)

class SessionStorage(context: Context) {

    companion object {
        private const val PREFS_NAME = "hiarcher_prefs"
        private const val KEY_SESSIONS = "hiarcher_sessions_v1"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    fun getSessions(): List<TrainingSession> {
        val raw = prefs.getString(KEY_SESSIONS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        TrainingSession(
                            id = obj.optString("id"),
                            createdAt = obj.optLong("createdAt"),
                            timeText = obj.optString("timeText"),
                            totalArrows = obj.optInt("totalArrows"),
                            groupCount = obj.optInt("groupCount", 1),
                            maxPeakG = obj.optString("maxPeakG", "0.0")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addSession(totalArrows: Int, groupCount: Int, maxPeakG: Float): List<TrainingSession> {
        val now = System.currentTimeMillis()
        val record = TrainingSession(
            id = now.toString(),
            createdAt = now,
            timeText = dateFormat.format(Date(now)),
            totalArrows = totalArrows,
            groupCount = groupCount,
            maxPeakG = String.format(Locale.US, "%.1f", maxPeakG)
        )
        val updated = listOf(record) + getSessions()
        saveAll(updated)
        return updated
    }

    fun deleteSession(id: String): List<TrainingSession> {
        val updated = getSessions().filterNot { it.id == id }
        saveAll(updated)
        return updated
    }

    private fun saveAll(list: List<TrainingSession>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("createdAt", s.createdAt)
                    put("timeText", s.timeText)
                    put("totalArrows", s.totalArrows)
                    put("groupCount", s.groupCount)
                    put("maxPeakG", s.maxPeakG)
                }
            )
        }
        prefs.edit().putString(KEY_SESSIONS, arr.toString()).apply()
    }
}
