package com.hiarcher.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ImuSampleFrame(
    val dtMs: Int,
    val axG: Float,
    val ayG: Float,
    val azG: Float,
    val gxDps: Float,
    val gyDps: Float,
    val gzDps: Float
)

data class RecordedSampleData(
    val sampleRateHz: Int,
    val baselineG: Float,
    val peakG: Float,
    val expectedFrames: Int,
    val frames: List<ImuSampleFrame>
)

data class SampleRecord(
    val id: Long,
    val timeText: String,
    val isPositive: Boolean,
    val note: String,
    val frameCount: Int,
    val sampleRateHz: Int,
    val peakG: Float,
    val baselineG: Float,
    val fileName: String
)

class SampleStorage(private val context: Context) {

    private val prefs = context.getSharedPreferences("hiarcher_samples", Context.MODE_PRIVATE)
    private val samplesDir: File
        get() = File(context.filesDir, "samples").apply { mkdirs() }
    private val exportsDir: File
        get() = File(context.cacheDir, "exports").apply { mkdirs() }

    private val displayFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    private val fileFmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    fun getRecords(): List<SampleRecord> {
        val raw = prefs.getString("records_json", "[]") ?: "[]"
        val list = mutableListOf<SampleRecord>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    SampleRecord(
                        id = obj.optLong("id"),
                        timeText = obj.optString("timeText"),
                        isPositive = obj.optBoolean("isPositive", true),
                        note = obj.optString("note", ""),
                        frameCount = obj.optInt("frameCount", 0),
                        sampleRateHz = obj.optInt("sampleRateHz", 200),
                        peakG = obj.optDouble("peakG", 0.0).toFloat(),
                        baselineG = obj.optDouble("baselineG", 1.0).toFloat(),
                        fileName = obj.optString("fileName", "")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun saveSample(
        data: RecordedSampleData,
        isPositive: Boolean,
        note: String
    ): List<SampleRecord> {
        val now = Date()
        val id = now.time
        val labelTag = if (isPositive) "pos" else "neg"
        val cleanNote = note.trim().replace("\r", " ").replace("\n", " ")
        val fileName = "sample_${fileFmt.format(now)}_${labelTag}.csv"
        val file = File(samplesDir, fileName)

        val sb = StringBuilder(data.frames.size * 52 + 256)
        sb.append("# label=").append(if (isPositive) "positive" else "negative").append('\n')
        sb.append("# note=").append(cleanNote).append('\n')
        sb.append("# created_at=").append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(now)).append('\n')
        sb.append("# sample_rate_hz=").append(data.sampleRateHz).append('\n')
        sb.append(String.format(Locale.US, "# baseline_g=%.3f\n", data.baselineG))
        sb.append(String.format(Locale.US, "# peak_g=%.3f\n", data.peakG))
        sb.append("# frame_count=").append(data.frames.size).append('\n')
        sb.append("dt_ms,ax_g,ay_g,az_g,gx_dps,gy_dps,gz_dps\n")
        for (f in data.frames) {
            sb.append(
                String.format(
                    Locale.US,
                    "%d,%.3f,%.3f,%.3f,%.1f,%.1f,%.1f\n",
                    f.dtMs, f.axG, f.ayG, f.azG, f.gxDps, f.gyDps, f.gzDps
                )
            )
        }
        file.writeText(sb.toString(), Charsets.UTF_8)

        val record = SampleRecord(
            id = id,
            timeText = displayFmt.format(now),
            isPositive = isPositive,
            note = cleanNote,
            frameCount = data.frames.size,
            sampleRateHz = data.sampleRateHz,
            peakG = data.peakG,
            baselineG = data.baselineG,
            fileName = fileName
        )

        val current = getRecords().toMutableList()
        current.add(0, record)
        persistRecords(current)
        return current
    }

    fun deleteRecord(id: Long): List<SampleRecord> {
        val current = getRecords().toMutableList()
        val target = current.firstOrNull { it.id == id }
        if (target != null) {
            File(samplesDir, target.fileName).delete()
            current.removeAll { it.id == id }
            persistRecords(current)
        }
        return current
    }

    fun getCsvFile(record: SampleRecord): File? {
        val f = File(samplesDir, record.fileName)
        return if (f.exists()) f else null
    }

    fun loadSampleData(record: SampleRecord): RecordedSampleData? {
        val f = getCsvFile(record) ?: return null
        val frames = ArrayList<ImuSampleFrame>(record.frameCount.coerceAtLeast(256))
        var rateHz = record.sampleRateHz
        var baselineG = record.baselineG
        var peakG = record.peakG
        try {
            f.forEachLine(Charsets.UTF_8) { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty()) return@forEachLine
                if (line.startsWith("#")) {
                    when {
                        line.startsWith("# sample_rate_hz=") ->
                            line.substringAfter("=").toIntOrNull()?.let { rateHz = it }
                        line.startsWith("# baseline_g=") ->
                            line.substringAfter("=").toFloatOrNull()?.let { baselineG = it }
                        line.startsWith("# peak_g=") ->
                            line.substringAfter("=").toFloatOrNull()?.let { peakG = it }
                    }
                    return@forEachLine
                }
                if (line.startsWith("dt_ms")) return@forEachLine
                val parts = line.split(",")
                if (parts.size >= 7) {
                    val dt = parts[0].toIntOrNull() ?: return@forEachLine
                    val ax = parts[1].toFloatOrNull() ?: 0f
                    val ay = parts[2].toFloatOrNull() ?: 0f
                    val az = parts[3].toFloatOrNull() ?: 0f
                    val gx = parts[4].toFloatOrNull() ?: 0f
                    val gy = parts[5].toFloatOrNull() ?: 0f
                    val gz = parts[6].toFloatOrNull() ?: 0f
                    frames.add(ImuSampleFrame(dt, ax, ay, az, gx, gy, gz))
                }
            }
        } catch (_: Exception) {
            return null
        }
        if (frames.isEmpty()) return null
        return RecordedSampleData(
            sampleRateHz = rateHz,
            baselineG = baselineG,
            peakG = peakG,
            expectedFrames = frames.size,
            frames = frames
        )
    }

    fun exportAllAsZip(): File? {
        val records = getRecords()
        if (records.isEmpty()) return null

        val zipFile = File(exportsDir, "hiarcher_samples_${fileFmt.format(Date())}.zip")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            // 1. 写入汇总索引 index.csv
            val indexSb = StringBuilder()
            indexSb.append("file_name,time,label,peak_g,baseline_g,frame_count,sample_rate_hz,note\n")
            for (r in records) {
                val safeNote = r.note.replace("\"", "\"\"")
                indexSb.append(
                    String.format(
                        Locale.US,
                        "%s,%s,%s,%.3f,%.3f,%d,%d,\"%s\"\n",
                        r.fileName,
                        r.timeText,
                        if (r.isPositive) "positive" else "negative",
                        r.peakG,
                        r.baselineG,
                        r.frameCount,
                        r.sampleRateHz,
                        safeNote
                    )
                )
            }
            zos.putNextEntry(ZipEntry("index.csv"))
            zos.write(indexSb.toString().toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            // 2. 写入每个样本 CSV
            for (r in records) {
                val f = File(samplesDir, r.fileName)
                if (f.exists()) {
                    zos.putNextEntry(ZipEntry(r.fileName))
                    zos.write(f.readBytes())
                    zos.closeEntry()
                }
            }
        }
        return zipFile
    }

    private fun persistRecords(records: List<SampleRecord>) {
        val arr = JSONArray()
        for (r in records) {
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("timeText", r.timeText)
                    put("isPositive", r.isPositive)
                    put("note", r.note)
                    put("frameCount", r.frameCount)
                    put("sampleRateHz", r.sampleRateHz)
                    put("peakG", r.peakG.toDouble())
                    put("baselineG", r.baselineG.toDouble())
                    put("fileName", r.fileName)
                }
            )
        }
        prefs.edit().putString("records_json", arr.toString()).apply()
    }
}
