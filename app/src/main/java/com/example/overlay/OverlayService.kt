package com.example.overlay

import android.Manifest
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.example.MainActivity
import com.example.R
import com.example.data.QrPreferencesRepository
import com.example.data.QrRepository
import com.example.util.QrCodeEngine
import com.example.util.QrSystemActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private class OverlayLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = registry

    fun start() {
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var repository: QrRepository
    private lateinit var preferencesRepo: QrPreferencesRepository
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var currentView: View? = null
    private var currentMode: OverlayMode = OverlayMode.NONE
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var lastDraftText: String = ""

    // Active in-overlay CameraX state
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var activeCamera: Camera? = null
    private var analyzerExecutor: ExecutorService? = null
    private var isTorchOn: Boolean = false
    private var hasHandledScan: Boolean = false

    private enum class OverlayMode { NONE, BUBBLE, MENU, SCAN_QR, SCAN_RESULT, CREATE_QR, SHOW_QR }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        repository = QrRepository.from(this)
        preferencesRepo = QrPreferencesRepository(this)
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_BUBBLE

        if (action == ACTION_STOP) {
            stopOverlayService()
            return START_NOT_STICKY
        }

        if (!QrSystemActions.canDrawOverlays(this)) {
            Toast.makeText(this, getString(R.string.overlay_permission_needed_toast), Toast.LENGTH_SHORT).show()
            stopOverlayService()
            return START_NOT_STICKY
        }

        startForegroundCompat(includeCamera = false)
        OverlayStateHolder.setRunning(true)

        when (action) {
            ACTION_OPEN_MENU -> showMenu()
            ACTION_OPEN_SCAN -> openOverlayScanner()
            ACTION_OPEN_CREATE -> {
                val prefill = intent?.getStringExtra(EXTRA_QR_TEXT)
                if (!prefill.isNullOrEmpty()) lastDraftText = prefill
                showCreateGenerator(lastDraftText)
            }
            ACTION_SHOW_QR -> {
                val text = intent?.getStringExtra(EXTRA_QR_TEXT).orEmpty().trim()
                if (text.isNotEmpty()) {
                    lastDraftText = text
                    showLargeQr(text)
                } else {
                    showBubble()
                }
            }
            else -> showBubble()
        }

        return START_STICKY
    }

    private fun startForegroundCompat(includeCamera: Boolean) {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val type = if (includeCamera && hasCameraPermission()) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
            runCatching {
                startForeground(NOTIF_ID, notification, type)
            }.onFailure {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            }
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun hasCameraPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val scanPending = PendingIntent.getService(
            this,
            101,
            Intent(this, OverlayService::class.java).apply { action = ACTION_OPEN_SCAN },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val createPending = PendingIntent.getService(
            this,
            102,
            Intent(this, OverlayService::class.java).apply { action = ACTION_OPEN_CREATE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this,
            103,
            Intent(this, OverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_overlay_qr)
            .setContentTitle(getString(R.string.overlay_notification_title))
            .setContentText(getString(R.string.overlay_notification_text))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.overlay_menu_scan), scanPending)
            .addAction(0, getString(R.string.overlay_menu_create), createPending)
            .addAction(0, getString(R.string.action_close), stopPending)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.overlay_notification_text)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun stopOverlayScanner() {
        runCatching {
            if (isTorchOn) {
                activeCamera?.cameraControl?.enableTorch(false)
            }
        }
        isTorchOn = false
        activeCamera = null
        runCatching { cameraProvider?.unbindAll() }
        cameraProvider = null
        analyzerExecutor?.shutdownNow()
        analyzerExecutor = null
        overlayLifecycleOwner?.destroy()
        overlayLifecycleOwner = null
        hasHandledScan = false
    }

    private fun removeCurrentView(downgradeForeground: Boolean = true) {
        if (currentMode == OverlayMode.SCAN_QR) {
            stopOverlayScanner()
            if (downgradeForeground) {
                startForegroundCompat(includeCamera = false)
            }
        }
        currentView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        currentView = null
        currentMode = OverlayMode.NONE
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        removeCurrentView()
        val size = OverlayTheme.dp(this, 56)
        val margin = OverlayTheme.dp(this, 10)
        val metrics = resources.displayMetrics
        val defaultX = (metrics.widthPixels - size - margin).coerceAtLeast(margin)
        val defaultY = (metrics.heightPixels * 0.34f).toInt()

        val params = bubbleParams ?: WindowManager.LayoutParams(
            size,
            size,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = defaultX
            y = defaultY
        }
        params.x = params.x.coerceIn(margin, (metrics.widthPixels - size - margin).coerceAtLeast(margin))
        bubbleParams = params

        val bubbleView = OverlayViewFactory.createBubbleView(this)
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var isDragging = false

        bubbleView.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val dm = resources.displayMetrics
                        params.x = (startX + dx).coerceIn(margin, (dm.widthPixels - size - margin).coerceAtLeast(margin))
                        params.y = (startY + dy).coerceIn(
                            OverlayTheme.dp(this, 24),
                            (dm.heightPixels - size - OverlayTheme.dp(this, 56)).coerceAtLeast(0)
                        )
                        runCatching { windowManager.updateViewLayout(v, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        showMenu()
                    } else {
                        snapBubbleToEdge(v, params, size)
                    }
                    true
                }
                else -> false
            }
        }

        if (runCatching { windowManager.addView(bubbleView, params) }.isSuccess) {
            currentView = bubbleView
            currentMode = OverlayMode.BUBBLE
        }
    }

    private fun snapBubbleToEdge(view: View, params: WindowManager.LayoutParams, size: Int) {
        val dm = resources.displayMetrics
        val margin = OverlayTheme.dp(this, 10)
        val targetX = if (params.x + size / 2 < dm.widthPixels / 2) {
            margin
        } else {
            (dm.widthPixels - size - margin).coerceAtLeast(margin)
        }
        val animator = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 180L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                if (currentMode == OverlayMode.BUBBLE && currentView === view) {
                    runCatching { windowManager.updateViewLayout(view, params) }
                }
            }
        }
        animator.start()
    }

    private fun showMenu() {
        removeCurrentView()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        val view = OverlayViewFactory.createMenuOverlayView(
            context = this,
            onScanClick = { openOverlayScanner() },
            onCreateClick = { showCreateGenerator(lastDraftText) },
            onOpenAppClick = {
                showBubble()
                launchMainActivity(MainActivity.DEST_HOME)
            },
            onStopOverlayClick = { stopOverlayService() },
            onDismiss = { showBubble() }
        )
        if (runCatching { windowManager.addView(view, params) }.isSuccess) {
            currentView = view
            currentMode = OverlayMode.MENU
        }
    }

    private fun openOverlayScanner() {
        if (!hasCameraPermission()) {
            Toast.makeText(
                this,
                getString(R.string.overlay_camera_needed_toast),
                Toast.LENGTH_LONG
            ).show()
            showBubble()
            launchMainActivity(MainActivity.DEST_SCAN)
            return
        }

        removeCurrentView()
        startForegroundCompat(includeCamera = true)
        hasHandledScan = false
        isTorchOn = false

        var refsHolder: ScannerOverlayRefs? = null
        val refs = OverlayViewFactory.createScannerOverlayView(
            context = this,
            onToggleFlash = {
                val cam = activeCamera ?: return@createScannerOverlayView
                if (!cam.cameraInfo.hasFlashUnit()) return@createScannerOverlayView
                isTorchOn = !isTorchOn
                cam.cameraControl.enableTorch(isTorchOn)
                refsHolder?.let { r ->
                    if (isTorchOn) {
                        r.flashButton.background = OverlayTheme.roundedBg(0xFFF59E0B.toInt(), 24, this)
                        r.flashIcon.setImageResource(R.drawable.ic_overlay_flash_on)
                        r.flashIcon.setColorFilter(0xFF2B1700.toInt())
                        r.flashButton.contentDescription = getString(R.string.scan_flash_on)
                    } else {
                        r.flashButton.background = OverlayTheme.roundedBg(OverlayTheme.CARD_DARK, 24, this, OverlayTheme.STROKE_SUBTLE, 1)
                        r.flashIcon.setImageResource(R.drawable.ic_overlay_flash_off)
                        r.flashIcon.setColorFilter(Color.WHITE)
                        r.flashButton.contentDescription = getString(R.string.scan_flash_off)
                    }
                }
            },
            onBackToMenu = { showMenu() },
            onDismiss = { showBubble() }
        )
        refsHolder = refs

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            PixelFormat.TRANSLUCENT
        )

        if (runCatching { windowManager.addView(refs.root, params) }.isSuccess) {
            currentView = refs.root
            currentMode = OverlayMode.SCAN_QR
            bindOverlayCamera(refs)
        } else {
            startForegroundCompat(includeCamera = false)
            showBubble()
        }
    }

    private fun bindOverlayCamera(refs: ScannerOverlayRefs) {
        val lifecycleOwner = OverlayLifecycleOwner().also { it.start() }
        overlayLifecycleOwner = lifecycleOwner
        val executor = Executors.newSingleThreadExecutor()
        analyzerExecutor = executor

        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (currentMode != OverlayMode.SCAN_QR || overlayLifecycleOwner !== lifecycleOwner) {
                return@addListener
            }
            runCatching {
                val provider = providerFuture.get()
                cameraProvider = provider

                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = refs.previewView.surfaceProvider
                }
                val resolutionSelector = ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(960, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
                val analyzer = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                analyzer.setAnalyzer(executor) { imageProxy ->
                    try {
                        if (!hasHandledScan) {
                            val decoded = QrCodeEngine.decodeImageProxy(imageProxy)
                            if (!decoded.isNullOrBlank()) {
                                hasHandledScan = true
                                ContextCompat.getMainExecutor(this).execute {
                                    handleOverlayQrScanned(decoded)
                                }
                            }
                        }
                    } finally {
                        imageProxy.close()
                    }
                }

                provider.unbindAll()
                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analyzer
                )
                activeCamera = camera
                refs.flashButton.visibility = if (camera.cameraInfo.hasFlashUnit()) View.VISIBLE else View.GONE

                // Continuous center auto-focus for instant QR lock
                refs.previewView.post {
                    if (refs.previewView.width > 0 && refs.previewView.height > 0) {
                        val center = refs.previewView.meteringPointFactory.createPoint(
                            refs.previewView.width / 2f,
                            refs.previewView.height / 2f
                        )
                        val action = FocusMeteringAction.Builder(
                            center,
                            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                        ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                        runCatching { camera.cameraControl.startFocusAndMetering(action) }
                    }
                }
            }.onFailure {
                Toast.makeText(this, "Unable to start camera overlay", Toast.LENGTH_SHORT).show()
                showBubble()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun handleOverlayQrScanned(rawContent: String) {
        val text = rawContent.trim()
        if (text.isEmpty() || currentMode != OverlayMode.SCAN_QR) return

        serviceScope.launch {
            val prefs = runCatching { preferencesRepo.preferencesFlow.first() }.getOrNull()
            val autoCopy = prefs?.autoCopyOnScan ?: true
            val vibrate = prefs?.vibrateOnScan ?: true
            repository.recordScanned(text)

            withContext(Dispatchers.Main) {
                if (vibrate) {
                    QrSystemActions.vibrateSuccess(this@OverlayService)
                }
                if (autoCopy) {
                    QrSystemActions.copyToClipboard(this@OverlayService, text, showToast = false)
                }
                showScanResultOverlay(
                    content = text,
                    format = QrCodeEngine.detectPayloadType(text),
                    autoCopied = autoCopy
                )
            }
        }
    }

    private fun showScanResultOverlay(content: String, format: String, autoCopied: Boolean) {
        removeCurrentView()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        val view = OverlayViewFactory.createScanResultOverlayView(
            context = this,
            content = content,
            format = format,
            autoCopied = autoCopied,
            onScanAgain = { openOverlayScanner() },
            onShowQr = { text -> showLargeQr(text) },
            onDone = { showBubble() }
        )
        if (runCatching { windowManager.addView(view, params) }.isSuccess) {
            currentView = view
            currentMode = OverlayMode.SCAN_RESULT
        }
    }

    private fun showCreateGenerator(initialText: String) {
        removeCurrentView()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            dimAmount = 0.25f
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
        }

        var editTextRef: android.widget.EditText? = null
        val (view, editText) = OverlayViewFactory.createInstantGeneratorView(
            context = this,
            initialText = initialText,
            onBackToMenu = { showMenu() },
            onShowLargeQr = { qrText ->
                lastDraftText = qrText
                editTextRef?.let { hideKeyboard(it) }
                showLargeQr(qrText)
            },
            onSaveToHistory = { qrText ->
                serviceScope.launch {
                    repository.recordCreated(qrText)
                }
            },
            onSaveAsImage = { qrText ->
                saveQrImageFromOverlay(qrText)
            },
            onDismiss = {
                lastDraftText = editTextRef?.text?.toString().orEmpty()
                editTextRef?.let { hideKeyboard(it) }
                showBubble()
            }
        )
        editTextRef = editText

        if (runCatching { windowManager.addView(view, params) }.isSuccess) {
            currentView = view
            currentMode = OverlayMode.CREATE_QR
            editText.postDelayed({
                editText.requestFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(editText, InputMethodManager.SHOW_IMPLICIT)
            }, 150L)
        }
    }

    private fun saveQrImageFromOverlay(qrText: String) {
        val trimmed = qrText.trim()
        if (trimmed.isEmpty()) return
        if (!QrSystemActions.hasGallerySavePermission(this)) {
            Toast.makeText(
                this,
                getString(R.string.overlay_storage_needed_toast),
                Toast.LENGTH_LONG
            ).show()
            showBubble()
            launchMainActivity(MainActivity.DEST_HOME)
            return
        }
        serviceScope.launch {
            val labeled = withContext(Dispatchers.Default) {
                QrCodeEngine.generateLabeledQrBitmap(trimmed)
            }
            val saved = if (labeled != null) {
                QrSystemActions.saveQrImageToGallery(this@OverlayService, labeled, trimmed)
            } else {
                false
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    this@OverlayService,
                    getString(if (saved) R.string.qr_image_saved else R.string.qr_image_save_failed),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showLargeQr(qrContent: String) {
        removeCurrentView()
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        val view = OverlayViewFactory.createFullscreenQrCardView(
            context = this,
            qrContent = qrContent,
            onEditClick = { showCreateGenerator(qrContent) },
            onSaveAsImage = { saveQrImageFromOverlay(it) },
            onDoneClick = { showBubble() }
        )
        if (runCatching { windowManager.addView(view, params) }.isSuccess) {
            currentView = view
            currentMode = OverlayMode.SHOW_QR
        }
    }

    private fun hideKeyboard(view: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(view.windowToken, 0)
    }

    private fun launchMainActivity(destination: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_START_DESTINATION, destination)
        }
        startActivity(intent)
    }

    private fun stopOverlayService() {
        removeCurrentView(downgradeForeground = false)
        OverlayStateHolder.setRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        removeCurrentView(downgradeForeground = false)
        OverlayStateHolder.setRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "thambqr_overlay_channel"
        private const val NOTIF_ID = 4401

        const val ACTION_START_BUBBLE = "com.example.overlay.ACTION_START_BUBBLE"
        const val ACTION_OPEN_MENU = "com.example.overlay.ACTION_OPEN_MENU"
        const val ACTION_OPEN_SCAN = "com.example.overlay.ACTION_OPEN_SCAN"
        const val ACTION_OPEN_CREATE = "com.example.overlay.ACTION_OPEN_CREATE"
        const val ACTION_SHOW_QR = "com.example.overlay.ACTION_SHOW_QR"
        const val ACTION_STOP = "com.example.overlay.ACTION_STOP"
        const val EXTRA_QR_TEXT = "extra_qr_text"

        fun startBubble(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply {
                action = ACTION_START_BUBBLE
            }
            startCompat(context, intent)
        }

        fun showQrOverlay(context: Context, text: String) {
            val intent = Intent(context, OverlayService::class.java).apply {
                action = ACTION_SHOW_QR
                putExtra(EXTRA_QR_TEXT, text)
            }
            startCompat(context, intent)
        }

        fun openInstantCreator(context: Context, initialText: String = "") {
            val intent = Intent(context, OverlayService::class.java).apply {
                action = ACTION_OPEN_CREATE
                putExtra(EXTRA_QR_TEXT, initialText)
            }
            startCompat(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        private fun startCompat(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
