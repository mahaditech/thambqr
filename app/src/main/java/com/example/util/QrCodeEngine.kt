package com.example.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.Patterns
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.EnumMap

object QrCodeEngine {

    private val fastQrHints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(DecodeHintType.POSSIBLE_FORMATS, listOf(BarcodeFormat.QR_CODE))
        put(DecodeHintType.CHARACTER_SET, "UTF-8")
    }

    private val staticDecodeHints = EnumMap<DecodeHintType, Any>(DecodeHintType::class.java).apply {
        put(
            DecodeHintType.POSSIBLE_FORMATS,
            listOf(BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC)
        )
        put(DecodeHintType.TRY_HARDER, true)
    }

    // Dedicated fast QR-only reader for live camera frames (no TRY_HARDER overhead)
    private val fastQrReader = QRCodeReader()

    // Multi-format thorough reader for static gallery photos
    private val staticReader = MultiFormatReader().apply {
        setHints(staticDecodeHints)
    }

    // Reusable buffers to eliminate per-frame GC allocations during live scanning
    private var reusableYBuffer: ByteArray = ByteArray(0)
    private var reusableRowBuffer: ByteArray = ByteArray(0)
    private var frameCounter: Int = 0

    fun generateQrBitmap(
        content: String,
        sizePx: Int = 640,
        margin: Int = 2,
        foregroundColor: Int = Color.BLACK,
        backgroundColor: Int = Color.WHITE
    ): Bitmap? {
        val text = content.trim()
        if (text.isEmpty() || sizePx <= 0) return null
        return runCatching {
            val hints = EnumMap<EncodeHintType, Any>(EncodeHintType::class.java).apply {
                put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M)
                put(EncodeHintType.CHARACTER_SET, "UTF-8")
                put(EncodeHintType.MARGIN, margin)
            }
            val bitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = bitMatrix.width
            val height = bitMatrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val rowOffset = y * width
                for (x in 0 until width) {
                    pixels[rowOffset + x] = if (bitMatrix.get(x, y)) foregroundColor else backgroundColor
                }
            }
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, width, 0, 0, width, height)
            }
        }.getOrNull()
    }

    data class QrCaption(
        val primary: String,
        val secondary: String? = null
    )

    fun buildQrCaption(raw: String): QrCaption {
        val trimmed = raw.trim()
        val contact = parseContactPayload(trimmed)
        if (contact != null) {
            return when {
                contact.name.isNotBlank() && contact.phone.isNotBlank() ->
                    QrCaption(primary = contact.name.trim(), secondary = contact.phone.trim())
                contact.phone.isNotBlank() ->
                    QrCaption(primary = contact.phone.trim())
                else ->
                    QrCaption(primary = contact.name.trim())
            }
        }
        val cleanText = trimmed.replace(Regex("\\s+"), " ")
        return QrCaption(primary = cleanText)
    }

    fun generateLabeledQrBitmap(
        content: String,
        qrSizePx: Int = 840
    ): Bitmap? {
        val trimmed = content.trim()
        if (trimmed.isEmpty() || qrSizePx <= 0) return null
        val qrBitmap = generateQrBitmap(trimmed, sizePx = qrSizePx, margin = 2) ?: return null
        val caption = buildQrCaption(trimmed)
        val isContact = parseContactPayload(trimmed) != null

        val sidePad = (qrSizePx * 0.08f).toInt()
        val topPad = sidePad
        val gapAfterQr = (qrSizePx * 0.045f).toInt()
        val bottomPad = (qrSizePx * 0.075f).toInt()
        val canvasWidth = qrSizePx + sidePad * 2
        val textMaxWidth = (canvasWidth - sidePad * 2).coerceAtLeast(100)

        val primaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = if (isContact) qrSizePx * 0.056f else qrSizePx * 0.042f
            typeface = if (isContact) {
                Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            } else {
                Typeface.MONOSPACE
            }
        }

        val secondaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(51, 65, 85)
            textSize = qrSizePx * 0.046f
            typeface = Typeface.MONOSPACE
        }

        val primaryLayout = StaticLayout.Builder
            .obtain(caption.primary, 0, caption.primary.length, primaryPaint, textMaxWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setMaxLines(if (isContact) 2 else 3)
            .setIncludePad(false)
            .build()

        val secondaryLayout = caption.secondary?.takeIf { it.isNotBlank() }?.let { sec ->
            StaticLayout.Builder
                .obtain(sec, 0, sec.length, secondaryPaint, textMaxWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setMaxLines(2)
                .setIncludePad(false)
                .build()
        }

        val lineGap = if (secondaryLayout != null) (qrSizePx * 0.018f).toInt() else 0
        val captionHeight = primaryLayout.height + lineGap + (secondaryLayout?.height ?: 0)
        val canvasHeight = topPad + qrSizePx + gapAfterQr + captionHeight + bottomPad

        val out = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        // Subtle crisp divider between QR and caption
        canvas.drawBitmap(qrBitmap, sidePad.toFloat(), topPad.toFloat(), null)
        qrBitmap.recycle()

        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            strokeWidth = 2f
        }
        val dividerY = (topPad + qrSizePx + gapAfterQr / 2f)
        canvas.drawLine(sidePad.toFloat(), dividerY, (canvasWidth - sidePad).toFloat(), dividerY, dividerPaint)

        canvas.save()
        canvas.translate(sidePad.toFloat(), (topPad + qrSizePx + gapAfterQr).toFloat())
        primaryLayout.draw(canvas)
        if (secondaryLayout != null) {
            canvas.translate(0f, (primaryLayout.height + lineGap).toFloat())
            secondaryLayout.draw(canvas)
        }
        canvas.restore()

        return out
    }

    fun decodeImageProxy(imageProxy: ImageProxy): String? {
        val plane = imageProxy.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val width = imageProxy.width
        val height = imageProxy.height
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride

        val requiredY = width * height
        if (reusableYBuffer.size < requiredY) {
            reusableYBuffer = ByteArray(requiredY)
        }
        val yData = reusableYBuffer

        if (pixelStride == 1 && rowStride == width) {
            buffer.rewind()
            buffer.get(yData, 0, requiredY.coerceAtMost(buffer.remaining()))
        } else {
            if (reusableRowBuffer.size < rowStride) {
                reusableRowBuffer = ByteArray(rowStride)
            }
            val rowBuffer = reusableRowBuffer
            var outIndex = 0
            for (row in 0 until height) {
                val rowPos = row * rowStride
                if (rowPos >= buffer.limit()) break
                buffer.position(rowPos)
                val toRead = rowStride.coerceAtMost(buffer.remaining())
                buffer.get(rowBuffer, 0, toRead)
                var col = 0
                while (col < width) {
                    val srcIndex = col * pixelStride
                    yData[outIndex++] = if (srcIndex < toRead) rowBuffer[srcIndex] else 0
                    col++
                }
            }
        }

        val currentFrame = ++frameCounter

        // Pass 1: Fast centered square crop matching the on-screen viewfinder (minimal pixels to analyze)
        val roiSize = (minOf(width, height) * 0.76f).toInt().coerceAtLeast(1)
        val roiLeft = (width - roiSize) / 2
        val roiTop = (height - roiSize) / 2
        val roiSource = PlanarYUVLuminanceSource(
            yData,
            width,
            height,
            roiLeft,
            roiTop,
            roiSize,
            roiSize,
            false
        )

        decodeFastQr(roiSource, useGlobalFirst = true)?.let { return it }

        // Pass 2: Full frame every 2nd frame so off-center QR codes also scan quickly
        if (currentFrame % 2 == 0) {
            val fullSource = PlanarYUVLuminanceSource(
                yData,
                width,
                height,
                0,
                0,
                width,
                height,
                false
            )
            decodeFastQr(fullSource, useGlobalFirst = false)?.let { return it }
        }

        // Pass 3: Inverted QR pass every 4th frame for light-on-dark QR codes
        if (currentFrame % 4 == 0) {
            decodeFastQr(roiSource.invert(), useGlobalFirst = false)?.let { return it }
        }

        return null
    }

    private fun decodeFastQr(source: LuminanceSource, useGlobalFirst: Boolean): String? {
        synchronized(fastQrReader) {
            if (useGlobalFirst) {
                try {
                    return fastQrReader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), fastQrHints).text
                } catch (_: Exception) {
                    fastQrReader.reset()
                }
            }
            try {
                return fastQrReader.decode(BinaryBitmap(HybridBinarizer(source)), fastQrHints).text
            } catch (_: Exception) {
                return null
            } finally {
                fastQrReader.reset()
            }
        }
    }

    fun decodeBitmap(bitmap: Bitmap): String? {
        val scaled = scaleDownIfNeeded(bitmap, maxDim = 1280)
        val width = scaled.width
        val height = scaled.height
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = RGBLuminanceSource(width, height, pixels)
        return decodeStaticWithFallback(source)
    }

    private fun decodeStaticWithFallback(source: LuminanceSource): String? {
        synchronized(staticReader) {
            try {
                val bitmap = BinaryBitmap(HybridBinarizer(source))
                return staticReader.decodeWithState(bitmap).text
            } catch (_: NotFoundException) {
                try {
                    val inverted = BinaryBitmap(HybridBinarizer(source.invert()))
                    return staticReader.decodeWithState(inverted).text
                } catch (_: Exception) {
                    return null
                }
            } catch (_: Exception) {
                return null
            } finally {
                staticReader.reset()
            }
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    data class ParsedContact(
        val name: String,
        val phone: String
    )

    fun buildVCardPayload(name: String, phone: String): String {
        val cleanName = name.trim()
        val cleanPhone = phone.trim()
        if (cleanName.isEmpty() && cleanPhone.isEmpty()) return ""
        return buildString {
            append("BEGIN:VCARD\n")
            append("VERSION:3.0\n")
            if (cleanName.isNotEmpty()) {
                val escapedName = escapeVCardValue(cleanName)
                append("FN:").append(escapedName).append('\n')
                append("N:;").append(escapedName).append(";;;\n")
            }
            if (cleanPhone.isNotEmpty()) {
                append("TEL:").append(cleanPhone.replace(Regex("[\\r\\n]+"), "")).append('\n')
            }
            append("END:VCARD")
        }
    }

    fun parseContactPayload(raw: String): ParsedContact? {
        val value = raw.trim()
        val lower = value.lowercase()
        return when {
            lower.startsWith("begin:vcard") -> {
                var fullName = ""
                var structuredName = ""
                var phone = ""
                val unfolded = value
                    .replace("\r\n", "\n")
                    .replace("\r", "\n")
                    .replace(Regex("\n[ \t]"), "")
                for (line in unfolded.split('\n')) {
                    val colonIdx = line.indexOf(':')
                    if (colonIdx <= 0) continue
                    val key = line.substring(0, colonIdx).uppercase()
                    val fieldValue = line.substring(colonIdx + 1).trim()
                    if (fieldValue.isEmpty()) continue
                    when {
                        key == "FN" || key.startsWith("FN;") -> {
                            if (fullName.isEmpty()) fullName = unescapeVCardValue(fieldValue)
                        }
                        key == "N" || key.startsWith("N;") -> {
                            if (structuredName.isEmpty()) {
                                val parts = fieldValue.split(';').map { unescapeVCardValue(it).trim() }
                                val family = parts.getOrNull(0).orEmpty()
                                val given = parts.getOrNull(1).orEmpty()
                                structuredName = listOf(given, family).filter { it.isNotEmpty() }.joinToString(" ")
                            }
                        }
                        key == "TEL" || key.startsWith("TEL;") -> {
                            if (phone.isEmpty()) {
                                phone = fieldValue.removePrefix("tel:").removePrefix("TEL:").trim()
                            }
                        }
                    }
                }
                val resolvedName = fullName.ifEmpty { structuredName }
                if (resolvedName.isEmpty() && phone.isEmpty()) null else ParsedContact(resolvedName, phone)
            }
            lower.startsWith("mecard:") -> {
                val body = value.substringAfter(':').removeSuffix(";;")
                var name = ""
                var phone = ""
                for (part in body.split(';')) {
                    val idx = part.indexOf(':')
                    if (idx <= 0) continue
                    val k = part.substring(0, idx).uppercase()
                    val v = part.substring(idx + 1).trim()
                    if (k == "N" && name.isEmpty()) name = v.replace(',', ' ').trim()
                    if (k == "TEL" && phone.isEmpty()) phone = v
                }
                if (name.isEmpty() && phone.isEmpty()) null else ParsedContact(name, phone)
            }
            lower.startsWith("tel:") -> {
                val phone = value.substring(4).trim()
                if (phone.isEmpty()) null else ParsedContact(name = "", phone = phone)
            }
            else -> null
        }
    }

    private fun escapeVCardValue(value: String): String {
        return value
            .replace("\\", "\\\\")
            .replace("\r\n", " ")
            .replace("\n", " ")
            .replace("\r", " ")
            .replace(";", "\\;")
            .replace(",", "\\,")
    }

    private fun unescapeVCardValue(value: String): String {
        return value
            .replace("\\;", ";")
            .replace("\\,", ",")
            .replace("\\n", " ")
            .replace("\\N", " ")
            .replace("\\\\", "\\")
    }

    fun detectPayloadType(raw: String): String {
        val value = raw.trim()
        val lower = value.lowercase()
        return when {
            lower.startsWith("begin:vcard") || lower.startsWith("mecard:") -> "CONTACT"
            lower.startsWith("http://") || lower.startsWith("https://") -> "URL"
            Patterns.WEB_URL.matcher(value).matches() -> "URL"
            lower.startsWith("wifi:") -> "WIFI"
            lower.startsWith("tel:") -> "PHONE"
            lower.startsWith("mailto:") || Patterns.EMAIL_ADDRESS.matcher(value).matches() -> "EMAIL"
            lower.startsWith("smsto:") || lower.startsWith("sms:") -> "SMS"
            lower.startsWith("geo:") -> "GEO"
            else -> "TEXT"
        }
    }
}
