package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.ThemeModes
import com.example.overlay.OverlayService
import com.example.ui.QrViewModel
import com.example.ui.components.QrFullscreenModal
import com.example.ui.screens.BatchScreen
import com.example.ui.screens.CreateScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.OverlayScreen
import com.example.ui.screens.ScanScreen
import com.example.ui.theme.QuickQRTheme
import com.example.util.QrSystemActions

enum class AppTab(
    val labelRes: Int,
    val iconRes: Int,
    val testTag: String
) {
    SCAN(R.string.nav_scan, R.drawable.ic_overlay_scan, "nav_scan"),
    BATCH(R.string.nav_batch, R.drawable.ic_batch, "nav_batch"),
    CREATE(R.string.nav_create, R.drawable.ic_overlay_qr, "nav_create"),
    HISTORY(R.string.nav_history, R.drawable.ic_history, "nav_history"),
    OVERLAY(R.string.nav_overlay, R.drawable.ic_layers, "nav_overlay")
}

class MainActivity : ComponentActivity() {

    private val viewModel: QrViewModel by viewModels()
    private val pendingDestination = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingDestination.value = intent?.getStringExtra(EXTRA_START_DESTINATION)

        setContent {
            val prefs by viewModel.preferences.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (prefs.themeMode) {
                ThemeModes.DARK -> true
                ThemeModes.LIGHT -> false
                else -> systemDark
            }
            QuickQRTheme(darkTheme = useDarkTheme) {
                QuickQrApp(
                    viewModel = viewModel,
                    pendingDest = pendingDestination.value,
                    onConsumeDest = { pendingDestination.value = null },
                    onToggleOverlayService = { toggleOverlayBubble() },
                    onShowSystemQrOverlay = { text -> showSystemQrOverlayOrFallback(text) },
                    onOpenOverlayTextbox = { draft -> openOverlayTextboxOrFallback(draft) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDestination.value = intent.getStringExtra(EXTRA_START_DESTINATION)
    }

    private fun toggleOverlayBubble() {
        if (viewModel.isOverlayRunning.value) {
            OverlayService.stop(this)
        } else {
            if (!QrSystemActions.canDrawOverlays(this)) {
                Toast.makeText(
                    this,
                    getString(R.string.overlay_permission_needed_toast),
                    Toast.LENGTH_LONG
                ).show()
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            } else {
                OverlayService.startBubble(this)
            }
        }
    }

    private fun showSystemQrOverlayOrFallback(text: String) {
        if (QrSystemActions.canDrawOverlays(this)) {
            OverlayService.showQrOverlay(this, text)
        } else {
            viewModel.showInAppQrOverlay(text)
        }
    }

    private fun openOverlayTextboxOrFallback(draft: String) {
        if (QrSystemActions.canDrawOverlays(this)) {
            OverlayService.openInstantCreator(this, draft)
        } else {
            Toast.makeText(
                this,
                getString(R.string.overlay_permission_needed_toast),
                Toast.LENGTH_LONG
            ).show()
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }

    companion object {
        const val EXTRA_START_DESTINATION = "extra_start_destination"
        const val DEST_SCAN = "scan"
        const val DEST_HOME = "home"
    }
}

@Composable
private fun QuickQrApp(
    viewModel: QrViewModel,
    pendingDest: String?,
    onConsumeDest: () -> Unit,
    onToggleOverlayService: () -> Unit,
    onShowSystemQrOverlay: (String) -> Unit,
    onOpenOverlayTextbox: (String) -> Unit
) {
    var activeTab by rememberSaveable { mutableStateOf(AppTab.SCAN) }

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val isOverlayRunning by viewModel.isOverlayRunning.collectAsStateWithLifecycle()
    val latestScan by viewModel.latestScan.collectAsStateWithLifecycle()
    val createDraft by viewModel.createDraft.collectAsStateWithLifecycle()
    val historyEntries by viewModel.filteredHistory.collectAsStateWithLifecycle()
    val totalHistoryCount by viewModel.totalHistoryCount.collectAsStateWithLifecycle()
    val historyFilter by viewModel.historyFilter.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val inAppOverlayQrText by viewModel.inAppOverlayQrText.collectAsStateWithLifecycle()
    val batchItems by viewModel.batchItems.collectAsStateWithLifecycle()
    val batchActive by viewModel.batchActive.collectAsStateWithLifecycle()
    val webhookTestState by viewModel.webhookTestState.collectAsStateWithLifecycle()
    val duplicateNotice by viewModel.duplicateNotice.collectAsStateWithLifecycle()
    val webhookSubmittedPopup by viewModel.webhookSubmittedPopup.collectAsStateWithLifecycle()
    val scannedEntries by viewModel.scannedEntries.collectAsStateWithLifecycle()

    LaunchedEffect(pendingDest) {
        if (pendingDest == MainActivity.DEST_SCAN) {
            activeTab = AppTab.SCAN
            onConsumeDest()
        } else if (pendingDest == MainActivity.DEST_HOME) {
            onConsumeDest()
        }
    }

    BackHandler(enabled = activeTab != AppTab.SCAN) {
        activeTab = AppTab.SCAN
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        AppTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        painter = painterResource(tab.iconRes),
                                        contentDescription = stringResource(tab.labelRes),
                                        modifier = Modifier.size(22.dp)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = innerPadding.calculateBottomPadding())
            ) {
                if (useRail) {
                    NavigationRail {
                        AppTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        painter = painterResource(tab.iconRes),
                                        contentDescription = stringResource(tab.labelRes),
                                        modifier = Modifier.size(22.dp)
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (activeTab) {
                        AppTab.SCAN -> ScanScreen(
                            autoCopyEnabled = preferences.autoCopyOnScan,
                            isOverlayRunning = isOverlayRunning,
                            latestScan = latestScan,
                            onQrDecoded = { text, force -> viewModel.onQrScanned(text, force) },
                            onDismissScan = { viewModel.dismissScanResult() },
                            onToggleAutoCopy = { viewModel.setAutoCopyEnabled(it) },
                            onToggleOverlay = onToggleOverlayService,
                            onShowQrOverlay = onShowSystemQrOverlay
                        )

                        AppTab.BATCH -> BatchScreen(
                            items = batchItems,
                            savedScannedEntries = scannedEntries,
                            isActive = batchActive,
                            preferences = preferences,
                            webhookTestState = webhookTestState,
                            duplicateNotice = duplicateNotice,
                            submittedPopup = webhookSubmittedPopup,
                            onBatchQrDecoded = { text -> viewModel.onBatchQrScanned(text) },
                            onToggleActive = { viewModel.toggleBatchActive() },
                            onClearSession = { viewModel.clearBatchSession() },
                            onClearDuplicateNotice = { viewModel.clearDuplicateNotice() },
                            onClearSubmittedPopup = { viewModel.clearWebhookSubmittedPopup() },
                            onSaveBatchTitle = { title -> viewModel.setBatchTitle(title) },
                            onRetryWebhook = { item -> viewModel.retryBatchWebhook(item) },
                            onSaveWebhookConfig = { enabled, tpl -> viewModel.saveWebhookConfig(enabled, tpl) },
                            onTestWebhook = { tpl -> viewModel.testWebhook(tpl) },
                            onClearTestState = { viewModel.clearWebhookTestState() }
                        )

                        AppTab.CREATE -> CreateScreen(
                            draftText = createDraft,
                            onDraftChange = { viewModel.updateCreateDraft(it) },
                            onSaveToHistory = { viewModel.saveCreatedToHistory(it) },
                            onShowQrOverlay = onShowSystemQrOverlay,
                            onOpenOverlayTextbox = onOpenOverlayTextbox
                        )

                        AppTab.HISTORY -> HistoryScreen(
                            entries = historyEntries,
                            totalCount = totalHistoryCount,
                            activeFilter = historyFilter,
                            searchQuery = searchQuery,
                            onFilterChange = { viewModel.setHistoryFilter(it) },
                            onSearchChange = { viewModel.updateSearchQuery(it) },
                            onTogglePin = { viewModel.togglePin(it) },
                            onDeleteEntry = { viewModel.deleteEntry(it) },
                            onClearAll = { viewModel.clearAllHistory() },
                            onShowQrOverlay = onShowSystemQrOverlay
                        )

                        AppTab.OVERLAY -> OverlayScreen(
                            isOverlayRunning = isOverlayRunning,
                            preferences = preferences,
                            onToggleOverlay = onToggleOverlayService,
                            onOpenInstantCreator = { onOpenOverlayTextbox(createDraft) },
                            onAutoCopyChange = { viewModel.setAutoCopyEnabled(it) },
                            onVibrateChange = { viewModel.setVibrateEnabled(it) },
                            onThemeModeChange = { mode -> viewModel.setThemeMode(mode) }
                        )
                    }
                }
            }
        }
    }

    inAppOverlayQrText?.let { text ->
        QrFullscreenModal(
            content = text,
            onDismiss = { viewModel.dismissInAppQrOverlay() },
            onShowSystemOverlay = { onOpenOverlayTextbox(text) }
        )
    }
}
