package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.QrEntryEntity
import com.example.data.QrEntryType
import com.example.data.QrPreferencesRepository
import com.example.data.QrRepository
import com.example.data.QrUserPreferences
import com.example.overlay.OverlayStateHolder
import com.example.util.QrCodeEngine
import com.example.util.QrSystemActions
import com.example.util.WebhookEngine
import com.example.util.WebhookPayloadContext
import com.example.util.WebhookResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class HistoryFilter { ALL, SCANNED, CREATED }

data class ScanResultState(
    val content: String,
    val format: String,
    val autoCopied: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)

sealed class BatchWebhookState {
    data object Idle : BatchWebhookState()
    data object Sending : BatchWebhookState()
    data class Done(val result: WebhookResult) : BatchWebhookState()
}

data class WebhookSubmittedPopup(
    val eventId: Long,
    val data: String,
    val statusLabel: String
)

data class BatchScanItem(
    val id: Long,
    val sequenceNumber: Int,
    val content: String,
    val format: String,
    val title: String,
    val timestamp: Long,
    val webhookState: BatchWebhookState = BatchWebhookState.Idle
)

class QrViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = QrRepository.from(application)
    private val preferencesRepo = QrPreferencesRepository(application)

    val preferences: StateFlow<QrUserPreferences> = preferencesRepo.preferencesFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = QrUserPreferences()
        )

    val isOverlayRunning: StateFlow<Boolean> = OverlayStateHolder.isRunning

    private val _historyFilter = MutableStateFlow(HistoryFilter.ALL)
    val historyFilter: StateFlow<HistoryFilter> = _historyFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val filteredHistory: StateFlow<List<QrEntryEntity>> = combine(
        repository.allEntries,
        _historyFilter,
        _searchQuery
    ) { entries, filter, query ->
        val trimmedQuery = query.trim().lowercase()
        entries.filter { entry ->
            val matchesFilter = when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.SCANNED -> entry.entryType == QrEntryType.SCANNED
                HistoryFilter.CREATED -> entry.entryType == QrEntryType.CREATED
            }
            val matchesQuery = trimmedQuery.isEmpty() ||
                entry.content.lowercase().contains(trimmedQuery) ||
                entry.payloadFormat.lowercase().contains(trimmedQuery)
            matchesFilter && matchesQuery
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val totalHistoryCount: StateFlow<Int> = repository.allEntries
        .combine(MutableStateFlow(Unit)) { entries, _ -> entries.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val scannedEntries: StateFlow<List<QrEntryEntity>> = repository.allEntries
        .combine(MutableStateFlow(Unit)) { entries, _ ->
            entries.filter { it.entryType == QrEntryType.SCANNED }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _latestScan = MutableStateFlow<ScanResultState?>(null)
    val latestScan: StateFlow<ScanResultState?> = _latestScan.asStateFlow()

    private val _createDraft = MutableStateFlow("")
    val createDraft: StateFlow<String> = _createDraft.asStateFlow()

    private val _inAppOverlayQrText = MutableStateFlow<String?>(null)
    val inAppOverlayQrText: StateFlow<String?> = _inAppOverlayQrText.asStateFlow()

    // Dedicated Batch Scan + Webhook state
    private val _batchItems = MutableStateFlow<List<BatchScanItem>>(emptyList())
    val batchItems: StateFlow<List<BatchScanItem>> = _batchItems.asStateFlow()

    private val _batchActive = MutableStateFlow(true)
    val batchActive: StateFlow<Boolean> = _batchActive.asStateFlow()

    private val _webhookTestState = MutableStateFlow<BatchWebhookState>(BatchWebhookState.Idle)
    val webhookTestState: StateFlow<BatchWebhookState> = _webhookTestState.asStateFlow()

    private val _duplicateNotice = MutableStateFlow<String?>(null)
    val duplicateNotice: StateFlow<String?> = _duplicateNotice.asStateFlow()

    private val _webhookSubmittedPopup = MutableStateFlow<WebhookSubmittedPopup?>(null)
    val webhookSubmittedPopup: StateFlow<WebhookSubmittedPopup?> = _webhookSubmittedPopup.asStateFlow()

    private var lastScannedContent: String = ""
    private var lastScannedTimeMs: Long = 0L

    private var batchNextId: Long = 1L
    private var batchSequence: Int = 0
    private val batchRecentTimestamps = HashMap<String, Long>()
    private var lastDupNoticeText: String = ""
    private var lastDupNoticeTimeMs: Long = 0L

    companion object {
        const val BATCH_DUPLICATE_WINDOW_MS = 10 * 60 * 1000L // 10 minutes
    }

    fun onQrScanned(rawContent: String, forceShow: Boolean = false) {
        val text = rawContent.trim()
        if (text.isEmpty()) return
        val now = System.currentTimeMillis()
        if (!forceShow && text == lastScannedContent && (now - lastScannedTimeMs) < 2500L) {
            return
        }
        lastScannedContent = text
        lastScannedTimeMs = now

        val prefs = preferences.value
        val app = getApplication<Application>()
        if (prefs.vibrateOnScan) {
            QrSystemActions.vibrateSuccess(app)
        }
        if (prefs.autoCopyOnScan) {
            QrSystemActions.copyToClipboard(app, text, showToast = false)
        }

        _latestScan.value = ScanResultState(
            content = text,
            format = QrCodeEngine.detectPayloadType(text),
            autoCopied = prefs.autoCopyOnScan,
            timestamp = now
        )

        viewModelScope.launch {
            repository.recordScanned(text)
        }
    }

    fun onBatchQrScanned(rawContent: String) {
        if (!_batchActive.value) return
        val text = rawContent.trim()
        if (text.isEmpty()) return

        val now = System.currentTimeMillis()
        // Prune entries older than 10 minutes
        batchRecentTimestamps.entries.removeAll { now - it.value >= BATCH_DUPLICATE_WINDOW_MS }

        val lastForCode = batchRecentTimestamps[text]
        if (lastForCode != null && (now - lastForCode) < BATCH_DUPLICATE_WINDOW_MS) {
            if (text != lastDupNoticeText || (now - lastDupNoticeTimeMs) > 3000L) {
                lastDupNoticeText = text
                lastDupNoticeTimeMs = now
                _duplicateNotice.value = "Duplicate skipped (10 min limit)"
            }
            return
        }
        batchRecentTimestamps[text] = now

        val prefs = preferences.value
        val batchTitle = prefs.batchTitle.trim()
        val app = getApplication<Application>()
        if (prefs.vibrateOnScan) {
            QrSystemActions.vibrateSuccess(app)
        }
        if (prefs.autoCopyOnScan) {
            QrSystemActions.copyToClipboard(app, text, showToast = false)
        }

        val format = QrCodeEngine.detectPayloadType(text)
        val seq = ++batchSequence
        val itemId = batchNextId++
        val shouldFireWebhook = prefs.webhookEnabled && prefs.webhookTemplate.isNotBlank()

        val newItem = BatchScanItem(
            id = itemId,
            sequenceNumber = seq,
            content = text,
            format = format,
            title = batchTitle,
            timestamp = now,
            webhookState = if (shouldFireWebhook) BatchWebhookState.Sending else BatchWebhookState.Idle
        )
        _batchItems.update { listOf(newItem) + it }

        viewModelScope.launch {
            repository.recordScanned(text, batchTitle)
        }

        if (shouldFireWebhook) {
            dispatchWebhook(
                itemId = itemId,
                template = prefs.webhookTemplate,
                payload = WebhookPayloadContext(
                    data = text,
                    format = format,
                    count = seq,
                    title = batchTitle,
                    timestampMs = now
                )
            )
        }
    }

    fun clearDuplicateNotice() {
        _duplicateNotice.value = null
    }

    fun retryBatchWebhook(item: BatchScanItem) {
        val template = preferences.value.webhookTemplate
        if (template.isBlank()) return
        updateBatchWebhookState(item.id, BatchWebhookState.Sending)
        dispatchWebhook(
            itemId = item.id,
            template = template,
            payload = WebhookPayloadContext(
                data = item.content,
                format = item.format,
                count = item.sequenceNumber,
                title = item.title,
                timestampMs = item.timestamp
            )
        )
    }

    private fun dispatchWebhook(itemId: Long, template: String, payload: WebhookPayloadContext) {
        viewModelScope.launch {
            val result = WebhookEngine.execute(template, payload)
            updateBatchWebhookState(itemId, BatchWebhookState.Done(result))
            if (result.statusCode == 200) {
                _webhookSubmittedPopup.value = WebhookSubmittedPopup(
                    eventId = System.nanoTime(),
                    data = payload.data,
                    statusLabel = result.displayStatus
                )
            }
        }
    }

    fun clearWebhookSubmittedPopup() {
        _webhookSubmittedPopup.value = null
    }

    private fun updateBatchWebhookState(itemId: Long, state: BatchWebhookState) {
        _batchItems.update { list ->
            list.map { if (it.id == itemId) it.copy(webhookState = state) else it }
        }
    }

    fun toggleBatchActive() {
        _batchActive.update { !it }
    }

    fun clearBatchSession() {
        _batchItems.value = emptyList()
        batchRecentTimestamps.clear()
        batchSequence = 0
        lastDupNoticeText = ""
        lastDupNoticeTimeMs = 0L
        _duplicateNotice.value = null
    }

    fun saveWebhookConfig(enabled: Boolean, template: String) {
        viewModelScope.launch {
            preferencesRepo.setWebhookConfig(enabled, template)
        }
    }

    fun setBatchTitle(title: String) {
        viewModelScope.launch {
            preferencesRepo.setBatchTitle(title)
        }
    }

    fun setThemeMode(mode: String) {
        viewModelScope.launch {
            preferencesRepo.setThemeMode(mode)
        }
    }

    fun testWebhook(template: String) {
        _webhookTestState.value = BatchWebhookState.Sending
        val batchTitle = preferences.value.batchTitle.trim().ifBlank { "Sample Batch" }
        viewModelScope.launch {
            val result = WebhookEngine.execute(
                template,
                WebhookPayloadContext(
                    data = "THAMBQR_TEST",
                    format = "TEXT",
                    count = (_batchItems.value.size + 1),
                    title = batchTitle
                )
            )
            _webhookTestState.value = BatchWebhookState.Done(result)
        }
    }

    fun clearWebhookTestState() {
        _webhookTestState.value = BatchWebhookState.Idle
    }

    fun dismissScanResult() {
        _latestScan.value = null
        lastScannedTimeMs = System.currentTimeMillis() - 1000L
    }

    fun updateCreateDraft(value: String) {
        _createDraft.value = value
    }

    fun saveCreatedToHistory(content: String) {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.recordCreated(trimmed)
        }
    }

    fun setHistoryFilter(filter: HistoryFilter) {
        _historyFilter.value = filter
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun togglePin(entry: QrEntryEntity) {
        viewModelScope.launch {
            repository.togglePin(entry.id, entry.isPinned)
        }
    }

    fun deleteEntry(id: Long) {
        viewModelScope.launch {
            repository.deleteById(id)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            repository.clearAll()
        }
    }

    fun setAutoCopyEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.setAutoCopyOnScan(enabled)
        }
    }

    fun setVibrateEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.setVibrateOnScan(enabled)
        }
    }

    fun showInAppQrOverlay(text: String) {
        if (text.isNotBlank()) {
            _inAppOverlayQrText.value = text.trim()
        }
    }

    fun dismissInAppQrOverlay() {
        _inAppOverlayQrText.value = null
    }

    suspend fun generateQrAsync(content: String, sizePx: Int = 720): Bitmap? {
        return withContext(Dispatchers.Default) {
            QrCodeEngine.generateQrBitmap(content, sizePx = sizePx, margin = 2)
        }
    }
}
