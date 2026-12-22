package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.R
import com.example.data.QrEntryEntity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class HistoryExportFormat(
    val extension: String,
    val mimeType: String,
    val displayLabel: String
) {
    CSV("csv", "text/csv", "CSV"),
    JSON("json", "application/json", "JSON")
}

object HistoryExporter {

    private fun isoTimestamp(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(epochMs))
    }

    fun suggestedFileName(format: HistoryExportFormat): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "thambqr_history_$stamp.${format.extension}"
    }

    fun suggestedBatchFileName(batchTitle: String?, format: HistoryExportFormat): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val slug = when {
            batchTitle == null -> "all_batches"
            batchTitle.isBlank() -> "untitled"
            else -> batchTitle.trim()
                .lowercase(Locale.US)
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .take(36)
                .ifBlank { "batch" }
        }
        return "thambqr_batch_${slug}_$stamp.${format.extension}"
    }

    fun formatCsv(entries: List<QrEntryEntity>): String {
        val sb = StringBuilder()
        // UTF-8 BOM helps Excel/Sheets detect UTF-8 characters properly
        sb.append('\uFEFF')
        sb.append("id,type,format,batch_title,pinned,timestamp_ms,timestamp_iso,content\r\n")
        for (entry in entries) {
            sb.append(entry.id).append(',')
            sb.append(escapeCsv(entry.entryType)).append(',')
            sb.append(escapeCsv(entry.payloadFormat)).append(',')
            sb.append(escapeCsv(entry.batchTitle)).append(',')
            sb.append(entry.isPinned).append(',')
            sb.append(entry.timestamp).append(',')
            sb.append(escapeCsv(isoTimestamp(entry.timestamp))).append(',')
            sb.append(escapeCsv(entry.content)).append("\r\n")
        }
        return sb.toString()
    }

    fun formatJson(entries: List<QrEntryEntity>, author: String, appVersion: String): String {
        val root = JSONObject().apply {
            put("app", "Thamb QR")
            put("author", author)
            put("github", "https://github.com/mahaditech")
            put("version", appVersion)
            put("exportedAt", isoTimestamp(System.currentTimeMillis()))
            put("count", entries.size)
            val arr = JSONArray()
            for (entry in entries) {
                arr.put(
                    JSONObject().apply {
                        put("id", entry.id)
                        put("type", entry.entryType)
                        put("format", entry.payloadFormat)
                        put("batchTitle", entry.batchTitle)
                        put("pinned", entry.isPinned)
                        put("timestampMs", entry.timestamp)
                        put("timestampIso", isoTimestamp(entry.timestamp))
                        put("content", entry.content)
                    }
                )
            }
            put("entries", arr)
        }
        return root.toString(2)
    }

    fun serialize(
        entries: List<QrEntryEntity>,
        format: HistoryExportFormat,
        author: String,
        appVersion: String
    ): String {
        return when (format) {
            HistoryExportFormat.CSV -> formatCsv(entries)
            HistoryExportFormat.JSON -> formatJson(entries, author, appVersion)
        }
    }

    fun writeToUri(context: Context, uri: Uri, content: String): Boolean {
        return runCatching {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(content.toByteArray(Charsets.UTF_8))
                stream.flush()
            } ?: return false
            true
        }.getOrDefault(false)
    }

    fun shareExportFile(
        context: Context,
        entries: List<QrEntryEntity>,
        format: HistoryExportFormat,
        author: String,
        appVersion: String,
        fileNameOverride: String? = null
    ) {
        if (entries.isEmpty()) {
            Toast.makeText(context, context.getString(R.string.history_export_empty), Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val payload = serialize(entries, format, author, appVersion)
            val dir = File(context.cacheDir, "history_exports").apply { mkdirs() }
            // Remove stale export temp files to keep cache tidy
            dir.listFiles()?.forEach { old ->
                if (System.currentTimeMillis() - old.lastModified() > 86_400_000L) old.delete()
            }
            val fileName = fileNameOverride ?: suggestedFileName(format)
            val file = File(dir, fileName)
            file.writeText(payload, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = format.mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Thamb QR History (${format.displayLabel})")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, context.getString(R.string.history_export_title)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }.onFailure {
            Toast.makeText(context, context.getString(R.string.history_export_failed), Toast.LENGTH_SHORT).show()
        }
    }

    private fun escapeCsv(value: String): String {
        val neutralized = if (value.isNotEmpty() && value[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$value"
        } else {
            value
        }
        val needsQuotes = neutralized.contains(',') ||
            neutralized.contains('"') ||
            neutralized.contains('\n') ||
            neutralized.contains('\r')
        if (!needsQuotes) return neutralized
        return "\"" + neutralized.replace("\"", "\"\"") + "\""
    }
}
