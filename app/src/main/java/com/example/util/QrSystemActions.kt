package com.example.util

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.ContactsContract
import android.provider.MediaStore
import android.util.Patterns
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object QrSystemActions {

    fun copyToClipboard(context: Context, text: String, showToast: Boolean = true) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = ClipData.newPlainText("QR Code", text)
        clipboard.setPrimaryClip(clip)
        if (showToast) {
            Toast.makeText(context, context.getString(R.string.copied_to_clipboard), Toast.LENGTH_SHORT).show()
        }
    }

    fun readClipboardText(context: Context): String? {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
    }

    fun vibrateSuccess(context: Context) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(60L, VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(60L)
                }
            }
        }
    }

    fun shareText(context: Context, text: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(sendIntent, context.getString(R.string.action_share)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun shareQrBitmap(context: Context, bitmap: Bitmap, label: String) {
        runCatching {
            val dir = File(context.cacheDir, "qr_exports").apply { mkdirs() }
            dir.listFiles()?.forEach { old ->
                if (System.currentTimeMillis() - old.lastModified() > 86_400_000L) old.delete()
            }
            val outFile = File(dir, "thambqr_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, label)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(sendIntent, context.getString(R.string.action_share)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }.onFailure {
            shareText(context, label)
        }
    }

    fun suggestedQrImageFileName(label: String): String {
        val caption = QrCodeEngine.buildQrCaption(label).primary
        val slug = caption
            .lowercase(java.util.Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(32)
            .ifBlank { "qr" }
        return "thambqr_${slug}_${System.currentTimeMillis()}.png"
    }

    fun writeBitmapToUri(context: Context, uri: Uri, bitmap: Bitmap): Boolean {
        return runCatching {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                stream.flush()
                ok
            } ?: false
        }.getOrDefault(false)
    }

    fun hasGallerySavePermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Saves a PNG directly to Pictures/Thamb QR/ (zero permissions on API 29+; uses legacy WRITE_EXTERNAL_STORAGE on API 24-28). */
    suspend fun saveQrImageToGallery(context: Context, bitmap: Bitmap, label: String): Boolean {
        if (!hasGallerySavePermission(context)) return false
        return withContext(Dispatchers.IO) {
            val fileName = suggestedQrImageFileName(label)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Thamb QR")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext false
                val saved = writeBitmapToUri(context, uri, bitmap)
                if (saved) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } else {
                    resolver.delete(uri, null, null)
                }
                saved
            } else {
                runCatching {
                    @Suppress("DEPRECATION")
                    val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                    val outDir = File(picturesDir, "Thamb QR").apply { mkdirs() }
                    val outFile = File(outDir, fileName)
                    FileOutputStream(outFile).use { stream ->
                        val ok = bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                        stream.flush()
                        if (!ok) return@withContext false
                    }
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(outFile.absolutePath),
                        arrayOf("image/png"),
                        null
                    )
                    true
                }.getOrDefault(false)
            }
        }
    }

    fun saveContact(context: Context, name: String, phone: String) {
        val intent = Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            if (name.isNotBlank()) {
                putExtra(ContactsContract.Intents.Insert.NAME, name.trim())
            }
            if (phone.isNotBlank()) {
                putExtra(ContactsContract.Intents.Insert.PHONE, phone.trim())
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(
                context,
                context.getString(R.string.scan_save_contact_failed),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun openPayload(context: Context, raw: String) {
        val trimmed = raw.trim()
        val lower = trimmed.lowercase()
        if (lower.startsWith("begin:vcard") || lower.startsWith("mecard:")) {
            val contact = QrCodeEngine.parseContactPayload(trimmed)
            if (contact != null) {
                saveContact(context, contact.name, contact.phone)
                return
            }
        }
        val uri = when {
            lower.startsWith("http://") || lower.startsWith("https://") ||
                lower.startsWith("tel:") || lower.startsWith("mailto:") ||
                lower.startsWith("sms:") || lower.startsWith("smsto:") ||
                lower.startsWith("geo:") -> Uri.parse(trimmed)
            Patterns.WEB_URL.matcher(trimmed).matches() -> Uri.parse("https://$trimmed")
            Patterns.EMAIL_ADDRESS.matcher(trimmed).matches() -> Uri.parse("mailto:$trimmed")
            else -> Uri.parse("https://www.google.com/search?q=${Uri.encode(trimmed)}")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            if (uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            Toast.makeText(context, trimmed, Toast.LENGTH_SHORT).show()
        }
    }

    suspend fun shareAppApk(context: Context, versionName: String): Result<Boolean> {
        return runCatching {
            val isSplitInstall = !context.applicationInfo.splitSourceDirs.isNullOrEmpty()
            val safeVersion = versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val outFile = withContext(Dispatchers.IO) {
                val sourceApk = File(context.applicationInfo.sourceDir)
                val dir = File(context.cacheDir, "apk_exports").apply { mkdirs() }
                dir.listFiles()?.forEach { old -> runCatching { old.delete() } }
                val target = File(dir, "ThambQR-v$safeVersion.apk")
                sourceApk.inputStream().use { input ->
                    FileOutputStream(target).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                target
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                outFile
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("Thamb QR APK", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(sendIntent, context.getString(R.string.about_share_apk)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            isSplitInstall
        }
    }

    fun canDrawOverlays(context: Context): Boolean {
        return android.provider.Settings.canDrawOverlays(context)
    }
}
