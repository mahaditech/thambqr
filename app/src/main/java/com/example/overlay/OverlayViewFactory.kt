package com.example.overlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.camera.view.PreviewView
import com.example.R
import com.example.util.QrCodeEngine
import com.example.util.QrSystemActions

internal object OverlayTheme {
    const val SURFACE_DARK = 0xF50E1B19.toInt()
    const val CARD_DARK = 0xFF152623.toInt()
    const val TEAL_PRIMARY = 0xFF00897B.toInt()
    const val TEAL_BRIGHT = 0xFF2DD4BF.toInt()
    const val TEAL_DARK = 0xFF06322D.toInt()
    const val TEXT_PRIMARY = 0xFFEAF5F3.toInt()
    const val TEXT_SECONDARY = 0xFF9CB8B3.toInt()
    const val STROKE_SUBTLE = 0xFF26423D.toInt()
    const val BACKDROP_DIM = 0x99030A09.toInt()
    const val DANGER = 0xFFEF4444.toInt()

    fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    fun roundedBg(fill: Int, radiusDp: Int, context: Context, strokeColor: Int = Color.TRANSPARENT, strokeDp: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(context, radiusDp).toFloat()
            setColor(fill)
            if (strokeDp > 0) {
                setStroke(dp(context, strokeDp), strokeColor)
            }
        }
    }
}

internal data class ScannerOverlayRefs(
    val root: View,
    val previewView: PreviewView,
    val flashButton: View,
    val flashIcon: ImageView
)

internal class ViewfinderCornersView(context: Context) : View(context) {
    private val strokePx = OverlayTheme.dp(context, 4).toFloat()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = OverlayTheme.TEAL_BRIGHT
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val size = minOf(w, h) * 0.68f
        val left = (w - size) / 2f
        val top = (h - size) / 2f
        val right = left + size
        val bottom = top + size
        val corner = size * 0.18f

        // Top-left
        canvas.drawLine(left, top, left + corner, top, paint)
        canvas.drawLine(left, top, left, top + corner, paint)
        // Top-right
        canvas.drawLine(right - corner, top, right, top, paint)
        canvas.drawLine(right, top, right, top + corner, paint)
        // Bottom-left
        canvas.drawLine(left, bottom - corner, left, bottom, paint)
        canvas.drawLine(left, bottom, left + corner, bottom, paint)
        // Bottom-right
        canvas.drawLine(right - corner, bottom, right, bottom, paint)
        canvas.drawLine(right, bottom - corner, right, bottom, paint)
    }
}

internal object OverlayViewFactory {

    fun createBubbleView(context: Context): View {
        val size = OverlayTheme.dp(context, 56)
        return FrameLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                colors = intArrayOf(0xFF0F766E.toInt(), 0xFF00A995.toInt())
                orientation = GradientDrawable.Orientation.TL_BR
                setStroke(OverlayTheme.dp(context, 2), OverlayTheme.TEAL_BRIGHT)
            }
            elevation = OverlayTheme.dp(context, 10).toFloat()
            contentDescription = context.getString(R.string.app_name)

            val icon = ImageView(context).apply {
                setImageResource(R.drawable.ic_overlay_qr)
                setColorFilter(Color.WHITE)
                layoutParams = FrameLayout.LayoutParams(
                    OverlayTheme.dp(context, 26),
                    OverlayTheme.dp(context, 26),
                    Gravity.CENTER
                )
            }
            addView(icon)
        }
    }

    fun createMenuOverlayView(
        context: Context,
        onScanClick: () -> Unit,
        onCreateClick: () -> Unit,
        onOpenAppClick: () -> Unit,
        onStopOverlayClick: () -> Unit,
        onDismiss: () -> Unit
    ): View {
        val root = FrameLayout(context).apply {
            setBackgroundColor(OverlayTheme.BACKDROP_DIM)
            setOnClickListener { onDismiss() }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = OverlayTheme.roundedBg(
                OverlayTheme.SURFACE_DARK,
                24,
                context,
                OverlayTheme.STROKE_SUBTLE,
                1
            )
            elevation = OverlayTheme.dp(context, 16).toFloat()
            val pad = OverlayTheme.dp(context, 20)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            isFocusable = true
        }

        // Header row
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = context.getString(R.string.overlay_menu_title)
            setTextColor(OverlayTheme.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = createIconActionButton(context, R.drawable.ic_overlay_close, context.getString(R.string.action_close), onDismiss)
        header.addView(title)
        header.addView(closeBtn)
        card.addView(header)

        val subtitle = TextView(context).apply {
            text = context.getString(R.string.overlay_subtitle)
            setTextColor(OverlayTheme.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = OverlayTheme.dp(context, 16)
            }
        }
        card.addView(subtitle)

        // Primary action buttons side by side
        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val scanTile = createBigActionTile(
            context = context,
            iconRes = R.drawable.ic_overlay_scan,
            label = context.getString(R.string.overlay_menu_scan),
            subLabel = "Right here",
            fillColor = OverlayTheme.TEAL_PRIMARY,
            onClick = onScanClick
        )
        val createTile = createBigActionTile(
            context = context,
            iconRes = R.drawable.ic_overlay_qr,
            label = context.getString(R.string.overlay_menu_create),
            subLabel = "Instant QR",
            fillColor = OverlayTheme.CARD_DARK,
            strokeColor = OverlayTheme.TEAL_BRIGHT,
            onClick = onCreateClick
        )

        actionRow.addView(scanTile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = OverlayTheme.dp(context, 8)
        })
        actionRow.addView(createTile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = OverlayTheme.dp(context, 8)
        })
        card.addView(actionRow)

        // Footer row
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = OverlayTheme.dp(context, 14)
            }
        }
        val openAppBtn = createPillTextButton(context, context.getString(R.string.overlay_menu_open_app), OverlayTheme.TEXT_PRIMARY, OverlayTheme.CARD_DARK, onOpenAppClick)
        val hideBtn = createPillTextButton(context, context.getString(R.string.overlay_menu_hide), OverlayTheme.DANGER, 0x26EF4444, onStopOverlayClick)
        footer.addView(openAppBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f).apply {
            marginEnd = OverlayTheme.dp(context, 6)
        })
        footer.addView(hideBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f).apply {
            marginStart = OverlayTheme.dp(context, 6)
        })
        card.addView(footer)

        val cardParams = FrameLayout.LayoutParams(
            OverlayTheme.dp(context, 320).coerceAtMost(context.resources.displayMetrics.widthPixels - OverlayTheme.dp(context, 32)),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER
        )
        root.addView(card, cardParams)
        return root
    }

    fun createInstantGeneratorView(
        context: Context,
        initialText: String,
        onBackToMenu: () -> Unit,
        onShowLargeQr: (String) -> Unit,
        onSaveToHistory: (String) -> Unit,
        onSaveAsImage: (String) -> Unit,
        onDismiss: () -> Unit
    ): Pair<View, EditText> {
        val root = FrameLayout(context).apply {
            setBackgroundColor(OverlayTheme.BACKDROP_DIM)
            setOnClickListener { onDismiss() }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = OverlayTheme.roundedBg(
                OverlayTheme.SURFACE_DARK,
                24,
                context,
                OverlayTheme.STROKE_SUBTLE,
                1
            )
            elevation = OverlayTheme.dp(context, 16).toFloat()
            val pad = OverlayTheme.dp(context, 18)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            isFocusable = true
        }

        // Header
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = context.getString(R.string.overlay_create_title)
            setTextColor(OverlayTheme.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val closeBtn = createIconActionButton(context, R.drawable.ic_overlay_close, context.getString(R.string.action_close), onDismiss)
        header.addView(title)
        header.addView(closeBtn)
        card.addView(header)

        // Input textbox
        val editText = EditText(context).apply {
            hint = context.getString(R.string.overlay_create_hint)
            setText(initialText)
            setTextColor(OverlayTheme.TEXT_PRIMARY)
            setHintTextColor(OverlayTheme.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            background = OverlayTheme.roundedBg(OverlayTheme.CARD_DARK, 14, context, OverlayTheme.STROKE_SUBTLE, 1)
            val hp = OverlayTheme.dp(context, 14)
            val vp = OverlayTheme.dp(context, 12)
            setPadding(hp, vp, hp, vp)
            minLines = 2
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            isFocusableInTouchMode = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = OverlayTheme.dp(context, 10)
            }
        }
        card.addView(editText)

        // Utility row: Paste & Clear
        val utilityRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = OverlayTheme.dp(context, 8)
            }
        }
        val pasteBtn = createPillTextButton(context, context.getString(R.string.action_paste), OverlayTheme.TEAL_BRIGHT, OverlayTheme.TEAL_DARK) {
            QrSystemActions.readClipboardText(context)?.let { clip ->
                editText.setText(clip)
                editText.setSelection(clip.length)
            }
        }
        val clearBtn = createPillTextButton(context, context.getString(R.string.action_clear), OverlayTheme.TEXT_SECONDARY, OverlayTheme.CARD_DARK) {
            editText.setText("")
        }
        utilityRow.addView(pasteBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, OverlayTheme.dp(context, 48)).apply {
            marginEnd = OverlayTheme.dp(context, 8)
        })
        utilityRow.addView(clearBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, OverlayTheme.dp(context, 48)))
        card.addView(utilityRow)

        // Live QR Preview container
        val qrFrame = FrameLayout(context).apply {
            background = OverlayTheme.roundedBg(Color.WHITE, 18, context)
            val frameSize = OverlayTheme.dp(context, 188)
            layoutParams = LinearLayout.LayoutParams(frameSize, frameSize).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = OverlayTheme.dp(context, 12)
                bottomMargin = OverlayTheme.dp(context, 12)
            }
            val pad = OverlayTheme.dp(context, 10)
            setPadding(pad, pad, pad, pad)
        }
        val qrImageView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = context.getString(R.string.create_title)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val emptyHint = TextView(context).apply {
            text = context.getString(R.string.create_empty_preview)
            setTextColor(0xFF475569.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        }
        qrFrame.addView(qrImageView)
        qrFrame.addView(emptyHint)
        card.addView(qrFrame)

        fun updateQr(value: String) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) {
                qrImageView.setImageBitmap(null)
                qrImageView.visibility = View.GONE
                emptyHint.visibility = View.VISIBLE
            } else {
                val bmp: Bitmap? = QrCodeEngine.generateQrBitmap(trimmed, sizePx = 480, margin = 1)
                qrImageView.setImageBitmap(bmp)
                qrImageView.visibility = View.VISIBLE
                emptyHint.visibility = View.GONE
            }
        }

        updateQr(initialText)

        editText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                updateQr(s?.toString().orEmpty())
            }
        })

        // Action row 1: Save to History & Save as Image
        val saveActionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = OverlayTheme.dp(context, 8)
            }
        }
        val saveBtn = createPillTextButton(
            context,
            context.getString(R.string.action_save),
            OverlayTheme.TEAL_BRIGHT,
            OverlayTheme.TEAL_DARK
        ) {
            val text = editText.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                onSaveToHistory(text)
                Toast.makeText(context, context.getString(R.string.create_saved_toast), Toast.LENGTH_SHORT).show()
            }
        }
        val saveImageBtn = createPillTextButton(
            context,
            context.getString(R.string.action_save_as_image),
            OverlayTheme.TEXT_PRIMARY,
            OverlayTheme.CARD_DARK
        ) {
            val text = editText.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                onSaveAsImage(text)
            }
        }
        saveActionRow.addView(saveBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 0.9f).apply {
            marginEnd = OverlayTheme.dp(context, 8)
        })
        saveActionRow.addView(saveImageBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1.3f))
        card.addView(saveActionRow)

        // Action row 2: Copy & Full Screen Overlay
        val bottomActionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val copyBtn = createPillTextButton(
            context,
            context.getString(R.string.action_copy),
            OverlayTheme.TEXT_PRIMARY,
            OverlayTheme.CARD_DARK
        ) {
            val text = editText.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                QrSystemActions.copyToClipboard(context, text)
            } else {
                onBackToMenu()
            }
        }
        val showBtn = createPillTextButton(
            context,
            context.getString(R.string.overlay_show_large),
            Color.WHITE,
            OverlayTheme.TEAL_PRIMARY
        ) {
            val text = editText.text?.toString()?.trim().orEmpty()
            if (text.isNotEmpty()) {
                onSaveToHistory(text)
                onShowLargeQr(text)
            }
        }
        bottomActionRow.addView(copyBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 0.85f).apply {
            marginEnd = OverlayTheme.dp(context, 8)
        })
        bottomActionRow.addView(showBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1.45f))
        card.addView(bottomActionRow)

        val width = OverlayTheme.dp(context, 340).coerceAtMost(context.resources.displayMetrics.widthPixels - OverlayTheme.dp(context, 24))
        val cardParams = FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        root.addView(card, cardParams)
        return root to editText
    }

    fun createFullscreenQrCardView(
        context: Context,
        qrContent: String,
        onEditClick: () -> Unit,
        onSaveAsImage: (String) -> Unit,
        onDoneClick: () -> Unit
    ): View {
        val root = FrameLayout(context).apply {
            setBackgroundColor(0xD9050E0C.toInt())
            setOnClickListener { onDoneClick() }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = OverlayTheme.roundedBg(Color.WHITE, 28, context)
            elevation = OverlayTheme.dp(context, 20).toFloat()
            val pad = OverlayTheme.dp(context, 22)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            isFocusable = true
        }

        val badge = TextView(context).apply {
            text = "Thamb QR Overlay"
            setTextColor(OverlayTheme.TEAL_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = OverlayTheme.dp(context, 12)
            }
        }
        card.addView(badge)

        val qrSize = OverlayTheme.dp(context, 256).coerceAtMost(context.resources.displayMetrics.widthPixels - OverlayTheme.dp(context, 96))
        val bitmap = QrCodeEngine.generateQrBitmap(qrContent, sizePx = 720, margin = 2)
        val qrImage = ImageView(context).apply {
            setImageBitmap(bitmap)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = qrContent
            layoutParams = LinearLayout.LayoutParams(qrSize, qrSize)
        }
        card.addView(qrImage)

        val caption = QrCodeEngine.buildQrCaption(qrContent)
        val displayCaption = if (caption.secondary != null) {
            "${caption.primary}\n${caption.secondary}"
        } else {
            caption.primary
        }
        val payloadLabel = TextView(context).apply {
            text = displayCaption
            setTextColor(0xFF0F172A.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (caption.secondary != null) 14f else 13f)
            typeface = if (caption.secondary != null) Typeface.DEFAULT_BOLD else Typeface.MONOSPACE
            gravity = Gravity.CENTER
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = OverlayTheme.dp(context, 14)
                bottomMargin = OverlayTheme.dp(context, 18)
            }
        }
        card.addView(payloadLabel)

        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val editBtn = createPillTextButton(context, "Edit", 0xFF0F172A.toInt(), 0xFFE2F2EF.toInt(), onEditClick)
        val copyBtn = createPillTextButton(context, context.getString(R.string.action_copy), 0xFF0F172A.toInt(), 0xFFE2F2EF.toInt()) {
            QrSystemActions.copyToClipboard(context, qrContent)
        }
        val shareBtn = createPillTextButton(context, context.getString(R.string.action_share), Color.WHITE, OverlayTheme.TEAL_PRIMARY) {
            val labeled = QrCodeEngine.generateLabeledQrBitmap(qrContent) ?: bitmap
            if (labeled != null) {
                QrSystemActions.shareQrBitmap(context, labeled, qrContent)
            } else {
                QrSystemActions.shareText(context, qrContent)
            }
        }
        buttons.addView(editBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f).apply { marginEnd = OverlayTheme.dp(context, 6) })
        buttons.addView(copyBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f).apply { marginEnd = OverlayTheme.dp(context, 6) })
        buttons.addView(shareBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1.1f))
        card.addView(buttons)

        val footerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = OverlayTheme.dp(context, 10)
            }
        }
        val saveImgBtn = createPillTextButton(context, context.getString(R.string.action_save_as_image), 0xFF0F172A.toInt(), 0xFFE2F2EF.toInt()) {
            onSaveAsImage(qrContent)
        }
        val doneBtn = createPillTextButton(context, context.getString(R.string.action_close), OverlayTheme.TEXT_PRIMARY, OverlayTheme.SURFACE_DARK, onDoneClick)
        footerRow.addView(saveImgBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1.35f).apply { marginEnd = OverlayTheme.dp(context, 6) })
        footerRow.addView(doneBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 0.9f))
        card.addView(footerRow)

        val cardWidth = OverlayTheme.dp(context, 336).coerceAtMost(context.resources.displayMetrics.widthPixels - OverlayTheme.dp(context, 32))
        root.addView(card, FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        return root
    }

    fun createScannerOverlayView(
        context: Context,
        onToggleFlash: () -> Unit,
        onBackToMenu: () -> Unit,
        onDismiss: () -> Unit
    ): ScannerOverlayRefs {
        val root = FrameLayout(context).apply {
            setBackgroundColor(OverlayTheme.BACKDROP_DIM)
            setOnClickListener { onDismiss() }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = OverlayTheme.roundedBg(
                OverlayTheme.SURFACE_DARK,
                26,
                context,
                OverlayTheme.STROKE_SUBTLE,
                1
            )
            elevation = OverlayTheme.dp(context, 18).toFloat()
            val pad = OverlayTheme.dp(context, 18)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            isFocusable = true
        }

        // Header with title, Flash button, and Close button
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = OverlayTheme.dp(context, 12)
            }
        }
        val title = TextView(context).apply {
            text = context.getString(R.string.overlay_scan_title)
            setTextColor(OverlayTheme.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val flashTouchSize = OverlayTheme.dp(context, 48)
        val flashIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_overlay_flash_off)
            setColorFilter(OverlayTheme.TEXT_PRIMARY)
            layoutParams = FrameLayout.LayoutParams(
                OverlayTheme.dp(context, 22),
                OverlayTheme.dp(context, 22),
                Gravity.CENTER
            )
        }
        val flashButton = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(flashTouchSize, flashTouchSize).apply {
                marginEnd = OverlayTheme.dp(context, 4)
            }
            background = OverlayTheme.roundedBg(OverlayTheme.CARD_DARK, 24, context, OverlayTheme.STROKE_SUBTLE, 1)
            contentDescription = context.getString(R.string.scan_flash_off)
            isClickable = true
            isFocusable = true
            setOnClickListener { onToggleFlash() }
            addView(flashIcon)
        }

        val closeBtn = createIconActionButton(
            context,
            R.drawable.ic_overlay_close,
            context.getString(R.string.action_close),
            onDismiss
        )
        header.addView(title)
        header.addView(flashButton)
        header.addView(closeBtn)
        card.addView(header)

        // Rounded live CameraX Preview container (COMPATIBLE mode renders reliably inside overlay windows)
        val previewSide = OverlayTheme.dp(context, 276)
            .coerceAtMost(context.resources.displayMetrics.widthPixels - OverlayTheme.dp(context, 68))
        val cornerRadiusPx = OverlayTheme.dp(context, 20).toFloat()
        val previewContainer = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(previewSide, previewSide).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            background = OverlayTheme.roundedBg(0xFF050C0B.toInt(), 20, context)
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                }
            }
            clipToOutline = true
        }

        val previewView = PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val viewfinder = ViewfinderCornersView(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        previewContainer.addView(previewView)
        previewContainer.addView(viewfinder)
        card.addView(previewContainer)

        val hint = TextView(context).apply {
            text = context.getString(R.string.overlay_scan_hint)
            setTextColor(OverlayTheme.TEXT_SECONDARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = OverlayTheme.dp(context, 12)
                bottomMargin = OverlayTheme.dp(context, 12)
            }
        }
        card.addView(hint)

        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val menuBtn = createPillTextButton(context, "Menu", OverlayTheme.TEXT_PRIMARY, OverlayTheme.CARD_DARK, onBackToMenu)
        val closePill = createPillTextButton(context, context.getString(R.string.action_close), Color.WHITE, OverlayTheme.TEAL_PRIMARY, onDismiss)
        footer.addView(menuBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f).apply { marginEnd = OverlayTheme.dp(context, 6) })
        footer.addView(closePill, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f).apply { marginStart = OverlayTheme.dp(context, 6) })
        card.addView(footer)

        val cardWidth = OverlayTheme.dp(context, 320).coerceAtMost(context.resources.displayMetrics.widthPixels - OverlayTheme.dp(context, 28))
        root.addView(card, FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        return ScannerOverlayRefs(root, previewView, flashButton, flashIcon)
    }

    fun createScanResultOverlayView(
        context: Context,
        content: String,
        format: String,
        autoCopied: Boolean,
        onScanAgain: () -> Unit,
        onShowQr: (String) -> Unit,
        onDone: () -> Unit
    ): View {
        val root = FrameLayout(context).apply {
            setBackgroundColor(OverlayTheme.BACKDROP_DIM)
            setOnClickListener { onDone() }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = OverlayTheme.roundedBg(
                OverlayTheme.SURFACE_DARK,
                26,
                context,
                OverlayTheme.STROKE_SUBTLE,
                1
            )
            elevation = OverlayTheme.dp(context, 18).toFloat()
            val pad = OverlayTheme.dp(context, 20)
            setPadding(pad, pad, pad, pad)
            isClickable = true
            isFocusable = true
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = context.getString(R.string.scan_result_title)
            setTextColor(OverlayTheme.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val formatBadge = TextView(context).apply {
            text = format
            setTextColor(OverlayTheme.TEAL_BRIGHT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            background = OverlayTheme.roundedBg(OverlayTheme.TEAL_DARK, 8, context)
            setPadding(OverlayTheme.dp(context, 8), OverlayTheme.dp(context, 4), OverlayTheme.dp(context, 8), OverlayTheme.dp(context, 4))
        }
        header.addView(title)
        header.addView(formatBadge)
        card.addView(header)

        if (autoCopied) {
            val copiedBadge = TextView(context).apply {
                text = "✓ ${context.getString(R.string.scan_copied_badge)}"
                setTextColor(0xFF34D399.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT_BOLD
                background = OverlayTheme.roundedBg(0x2210B981, 50, context)
                setPadding(OverlayTheme.dp(context, 12), OverlayTheme.dp(context, 5), OverlayTheme.dp(context, 12), OverlayTheme.dp(context, 5))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = OverlayTheme.dp(context, 10)
                }
            }
            card.addView(copiedBadge)
        }

        val scanCaption = QrCodeEngine.buildQrCaption(content)
        val scanDisplay = if (scanCaption.secondary != null) {
            "${scanCaption.primary}\n${scanCaption.secondary}"
        } else {
            content
        }
        val payloadBox = TextView(context).apply {
            text = scanDisplay
            setTextColor(OverlayTheme.TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = if (scanCaption.secondary != null) Typeface.DEFAULT_BOLD else Typeface.MONOSPACE
            maxLines = 5
            ellipsize = TextUtils.TruncateAt.END
            background = OverlayTheme.roundedBg(OverlayTheme.CARD_DARK, 14, context, OverlayTheme.STROKE_SUBTLE, 1)
            val p = OverlayTheme.dp(context, 14)
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = OverlayTheme.dp(context, 14)
                bottomMargin = OverlayTheme.dp(context, 14)
            }
        }
        card.addView(payloadBox)

        val primaryRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        val openBtn = createPillTextButton(context, context.getString(R.string.action_open), Color.WHITE, OverlayTheme.TEAL_PRIMARY) {
            onDone()
            QrSystemActions.openPayload(context, content)
        }
        val copyBtn = createPillTextButton(context, context.getString(R.string.action_copy), OverlayTheme.TEAL_BRIGHT, OverlayTheme.CARD_DARK) {
            QrSystemActions.copyToClipboard(context, content)
        }
        val shareBtn = createPillTextButton(context, context.getString(R.string.action_share), OverlayTheme.TEXT_PRIMARY, OverlayTheme.CARD_DARK) {
            onDone()
            QrSystemActions.shareText(context, content)
        }
        primaryRow.addView(openBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f).apply { marginEnd = OverlayTheme.dp(context, 6) })
        primaryRow.addView(copyBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f).apply { marginEnd = OverlayTheme.dp(context, 6) })
        primaryRow.addView(shareBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f))
        card.addView(primaryRow)

        val secondaryRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = OverlayTheme.dp(context, 10)
            }
        }
        val scanAgainBtn = createPillTextButton(context, context.getString(R.string.action_scan_again), OverlayTheme.TEXT_PRIMARY, OverlayTheme.CARD_DARK, onScanAgain)
        val showQrBtn = createPillTextButton(context, "Show QR", OverlayTheme.TEAL_BRIGHT, OverlayTheme.TEAL_DARK) { onShowQr(content) }
        val doneBtn = createPillTextButton(context, context.getString(R.string.action_close), OverlayTheme.TEXT_SECONDARY, 0xFF101D1B.toInt(), onDone)
        secondaryRow.addView(scanAgainBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1.1f).apply { marginEnd = OverlayTheme.dp(context, 6) })
        secondaryRow.addView(showQrBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 1f).apply { marginEnd = OverlayTheme.dp(context, 6) })
        secondaryRow.addView(doneBtn, LinearLayout.LayoutParams(0, OverlayTheme.dp(context, 48), 0.9f))
        card.addView(secondaryRow)

        val cardWidth = OverlayTheme.dp(context, 336).coerceAtMost(context.resources.displayMetrics.widthPixels - OverlayTheme.dp(context, 28))
        root.addView(card, FrameLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        return root
    }

    private fun createBigActionTile(
        context: Context,
        iconRes: Int,
        label: String,
        subLabel: String,
        fillColor: Int,
        strokeColor: Int = Color.TRANSPARENT,
        onClick: () -> Unit
    ): View {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = OverlayTheme.roundedBg(
                fill = fillColor,
                radiusDp = 18,
                context = context,
                strokeColor = strokeColor,
                strokeDp = if (strokeColor != Color.TRANSPARENT) 1 else 0
            )
            val padV = OverlayTheme.dp(context, 18)
            val padH = OverlayTheme.dp(context, 12)
            setPadding(padH, padV, padH, padV)
            minimumHeight = OverlayTheme.dp(context, 110)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }

            val icon = ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(OverlayTheme.dp(context, 30), OverlayTheme.dp(context, 30)).apply {
                    bottomMargin = OverlayTheme.dp(context, 8)
                }
            }
            val titleView = TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
            }
            val subView = TextView(context).apply {
                text = subLabel
                setTextColor(0xFFD5EFEA.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            addView(icon)
            addView(titleView)
            addView(subView)
        }
    }

    private fun createPillTextButton(
        context: Context,
        label: String,
        textColor: Int,
        bgColor: Int,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = OverlayTheme.roundedBg(bgColor, 14, context)
            val ph = OverlayTheme.dp(context, 16)
            setPadding(ph, 0, ph, 0)
            minHeight = OverlayTheme.dp(context, 48)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun createIconActionButton(
        context: Context,
        iconRes: Int,
        contentDesc: String,
        onClick: () -> Unit
    ): View {
        val touchSize = OverlayTheme.dp(context, 48)
        return FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(touchSize, touchSize)
            contentDescription = contentDesc
            isClickable = true
            isFocusable = true
            background = OverlayTheme.roundedBg(0x00000000, 24, context)
            setOnClickListener { onClick() }

            val icon = ImageView(context).apply {
                setImageResource(iconRes)
                setColorFilter(OverlayTheme.TEXT_SECONDARY)
                layoutParams = FrameLayout.LayoutParams(
                    OverlayTheme.dp(context, 22),
                    OverlayTheme.dp(context, 22),
                    Gravity.CENTER
                )
            }
            addView(icon)
        }
    }
}
