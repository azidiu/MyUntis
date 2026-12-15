package com.myuntis.app.ui.screens.messages

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.myuntis.app.R
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.repository.CacheKeys
import com.myuntis.app.data.repository.DataCache
import com.myuntis.app.data.repository.MessagesRepository
import com.myuntis.app.data.repository.SessionManager
import com.myuntis.app.domain.model.Message
import com.myuntis.app.domain.model.MessageAttachment
import com.myuntis.app.ui.components.InAppAttachmentViewer
import com.myuntis.app.ui.components.LoadedPreviewFile
import com.myuntis.app.ui.components.PreviewItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

// =============================================================
// VIEW MODEL
// =============================================================
enum class MessageFilter(val label: String) {
    ALL("Alle"),
    UNREAD("Ungelesen"),
    WITH_ATTACHMENTS("Mit Anhang")
}

sealed interface MessageScreenEvent {
    data class OpenInAppViewer(
        val messageId: Int,
        val items: List<PreviewItem>,
        val startIndex: Int,
        val attachmentsByKey: Map<String, MessageAttachment>
    ) : MessageScreenEvent

    data class OpenExternalFile(val file: File, val mime: String) : MessageScreenEvent
    data class OpenBrowserUrl(val url: String) : MessageScreenEvent
}

data class MessagesUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val messages: List<Message> = emptyList(),
    val selectedMessageId: Int? = null,
    val isLoadingDetail: Boolean = false,
    val detailError: String? = null,
    val filter: MessageFilter = MessageFilter.ALL,
    val searchQuery: String = "",
    val error: String? = null,
    val busyAttachmentKey: String? = null,
    val snackbarMessage: String? = null
) {
    val unreadCount: Int get() = messages.count { !it.isRead }
    val selectedMessage: Message? get() = messages.firstOrNull { it.id == selectedMessageId }

    val filteredMessages: List<Message>
        get() {
            val q = searchQuery.trim().lowercase()
            return messages.filter { msg ->
                val matchesFilter = when (filter) {
                    MessageFilter.ALL -> true
                    MessageFilter.UNREAD -> !msg.isRead
                    MessageFilter.WITH_ATTACHMENTS -> msg.hasAttachments
                }
                val matchesQuery = q.isEmpty() ||
                    msg.subject.lowercase().contains(q) ||
                    msg.sender.lowercase().contains(q) ||
                    msg.preview.lowercase().contains(q) ||
                    msg.body.lowercase().contains(q)
                matchesFilter && matchesQuery
            }
        }
}

@HiltViewModel
class MessagesViewModel @Inject constructor(
    private val repo: MessagesRepository,
    private val cache: DataCache,
    private val sessionManager: SessionManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(MessagesUiState())
    val uiState: StateFlow<MessagesUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<MessageScreenEvent>(extraBufferCapacity = 1)
    val events: SharedFlow<MessageScreenEvent> = _events.asSharedFlow()

    private val loadedCache = ConcurrentHashMap<String, LoadedPreviewFile>()

    init {
        val cached = cache.get<List<Message>>(CacheKeys.MESSAGES)
        if (cached != null) {
            _uiState.update { it.copy(isLoading = false, messages = cached) }
        }
        viewModelScope.launch {
            cache.flow<List<Message>>(CacheKeys.MESSAGES).collect { list ->
                if (list != null) {
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            messages = mergeDetails(list, state.messages)
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            messages = emptyList(),
                            selectedMessageId = null,
                            detailError = null
                        )
                    }
                }
            }
        }
        viewModelScope.launch {
            sessionManager.sessionRenewed.collect { load(force = true) }
        }
        load(force = cached == null)
    }

    fun load(force: Boolean = false) {
        viewModelScope.launch {
            val hasData = _uiState.value.messages.isNotEmpty()
            _uiState.update {
                it.copy(
                    isLoading = !hasData,
                    isRefreshing = hasData && force,
                    error = null
                )
            }
            val result = cache.load(CacheKeys.MESSAGES, CacheKeys.MAX_AGE_MS, force) {
                repo.getMessages()
            }
            when (result) {
                is NetworkResult.Success -> _uiState.update { state ->
                    val merged = mergeDetails(result.data, state.messages)
                    state.copy(
                        isLoading = false,
                        isRefreshing = false,
                        messages = merged,
                        error = null
                    )
                }
                is NetworkResult.Error -> _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = result.message
                    )
                }
                is NetworkResult.Loading -> {}
            }
        }
    }

    fun refresh() = load(force = true)

    fun setFilter(filter: MessageFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun setSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun clearSelection() {
        _uiState.update {
            it.copy(selectedMessageId = null, isLoadingDetail = false, detailError = null)
        }
    }

    fun selectMessage(messageId: Int) {
        val existing = _uiState.value.messages.firstOrNull { it.id == messageId } ?: return
        val updatedOptimistic = _uiState.value.messages.map {
            if (it.id == messageId) it.copy(isRead = true) else it
        }
        cache.put(CacheKeys.MESSAGES, updatedOptimistic)

        _uiState.update {
            it.copy(
                messages = updatedOptimistic,
                selectedMessageId = messageId,
                isLoadingDetail = !existing.isDetailLoaded,
                detailError = null
            )
        }

        if (existing.isDetailLoaded && existing.body.isNotBlank()) return

        viewModelScope.launch {
            when (val res = repo.getMessageDetail(messageId)) {
                is NetworkResult.Success -> {
                    val detail = res.data
                    _uiState.update { state ->
                        val nextList = state.messages.map { item ->
                            if (item.id == messageId) {
                                detail.copy(
                                    preview = detail.preview.ifBlank { item.preview },
                                    isRead = true,
                                    requiresConfirmation = item.requiresConfirmation || detail.requiresConfirmation,
                                    hasAttachments = item.hasAttachments || detail.hasAttachments,
                                    isDetailLoaded = true
                                )
                            } else item
                        }
                        cache.put(CacheKeys.MESSAGES, nextList)
                        state.copy(
                            messages = nextList,
                            isLoadingDetail = if (state.selectedMessageId == messageId) false else state.isLoadingDetail,
                            detailError = null
                        )
                    }
                }
                is NetworkResult.Error -> {
                    if (_uiState.value.selectedMessageId == messageId) {
                        _uiState.update {
                            it.copy(isLoadingDetail = false, detailError = res.message)
                        }
                    }
                }
                is NetworkResult.Loading -> {}
            }
        }
    }

    fun snackbarShown() = _uiState.update { it.copy(snackbarMessage = null) }
    fun showSnackbar(text: String) = _uiState.update { it.copy(snackbarMessage = text) }

    fun openWebUntisInBrowser() {
        viewModelScope.launch {
            _events.emit(MessageScreenEvent.OpenBrowserUrl(repo.getWebUntisMessagesUrl()))
        }
    }

    suspend fun loadAttachmentFile(messageId: Int, att: MessageAttachment): LoadedPreviewFile? {
        val cacheKey = "${messageId}_${att.effectiveKey}"
        loadedCache[cacheKey]?.takeIf { it.file.exists() && it.file.length() > 0 }?.let { return it }
        return when (val res = repo.downloadAttachment(messageId, att)) {
            is NetworkResult.Success -> {
                val loaded = LoadedPreviewFile(res.data.file, res.data.mime, res.data.name)
                loadedCache[cacheKey] = loaded
                loaded
            }
            is NetworkResult.Error -> {
                _uiState.update { it.copy(snackbarMessage = res.message) }
                null
            }
            else -> null
        }
    }

    fun openAttachment(message: Message, att: MessageAttachment) {
        if (att.isExternalWebLink && !att.downloadUrl.isNullOrBlank()) {
            _events.tryEmit(MessageScreenEvent.OpenBrowserUrl(att.downloadUrl))
            return
        }
        if (_uiState.value.busyAttachmentKey != null) return

        viewModelScope.launch {
            _uiState.update { it.copy(busyAttachmentKey = att.effectiveKey) }
            val loaded = loadAttachmentFile(message.id, att)
            _uiState.update { it.copy(busyAttachmentKey = null) }
            if (loaded != null) {
                val canPreview = loaded.resolvedMime.startsWith("image/", ignoreCase = true) ||
                    loaded.resolvedMime.equals("application/pdf", ignoreCase = true)
                if (canPreview) {
                    val fileAtts = message.attachments.filter { !it.isExternalWebLink }
                    val items = fileAtts.map { a ->
                        val mime = if (a.effectiveKey == att.effectiveKey) loaded.resolvedMime else a.resolvedMime
                        PreviewItem(a.effectiveKey, a.name, mime)
                    }
                    val startIndex = fileAtts.indexOfFirst { it.effectiveKey == att.effectiveKey }
                        .coerceAtLeast(0)
                    _events.emit(
                        MessageScreenEvent.OpenInAppViewer(
                            messageId = message.id,
                            items = items,
                            startIndex = startIndex,
                            attachmentsByKey = fileAtts.associateBy { it.effectiveKey }
                        )
                    )
                } else {
                    _events.emit(MessageScreenEvent.OpenExternalFile(loaded.file, loaded.resolvedMime))
                }
            }
        }
    }

    fun openAttachmentExternally(messageId: Int, att: MessageAttachment, preloaded: LoadedPreviewFile? = null) {
        if (att.isExternalWebLink && !att.downloadUrl.isNullOrBlank()) {
            _events.tryEmit(MessageScreenEvent.OpenBrowserUrl(att.downloadUrl))
            return
        }
        if (_uiState.value.busyAttachmentKey != null && preloaded == null) return

        viewModelScope.launch {
            if (preloaded == null) _uiState.update { it.copy(busyAttachmentKey = att.effectiveKey) }
            val loaded = preloaded ?: loadAttachmentFile(messageId, att)
            _uiState.update { it.copy(busyAttachmentKey = null) }
            if (loaded != null) {
                _events.emit(MessageScreenEvent.OpenExternalFile(loaded.file, loaded.resolvedMime))
            }
        }
    }

    fun saveAttachment(messageId: Int, att: MessageAttachment, preloaded: LoadedPreviewFile? = null) {
        if (_uiState.value.busyAttachmentKey != null && preloaded == null) return
        viewModelScope.launch {
            if (preloaded == null) _uiState.update { it.copy(busyAttachmentKey = att.effectiveKey) }
            val loaded = preloaded ?: loadAttachmentFile(messageId, att)
            _uiState.update { it.copy(busyAttachmentKey = null) }
            if (loaded != null) {
                val err = repo.saveAttachment(
                    file = loaded.file,
                    name = loaded.resolvedName.ifBlank { att.name },
                    mime = loaded.resolvedMime
                )
                _uiState.update { it.copy(snackbarMessage = err ?: "Gespeichert in Downloads/MyUntis") }
            }
        }
    }

    private fun mergeDetails(fresh: List<Message>, current: List<Message>): List<Message> {
        val currentById = current.associateBy { it.id }
        return fresh.map { msg ->
            val old = currentById[msg.id]
            if (old != null && old.isDetailLoaded) {
                msg.copy(
                    body = old.body,
                    isRead = msg.isRead || old.isRead,
                    attachments = old.attachments.ifEmpty { msg.attachments },
                    replyHistory = old.replyHistory.ifEmpty { msg.replyHistory },
                    isDetailLoaded = true
                )
            } else msg
        }
    }
}

// =============================================================
// SCREEN
// =============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(
    onBack: (() -> Unit)? = null,
    viewModel: MessagesViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    var activeViewer by remember { mutableStateOf<MessageScreenEvent.OpenInAppViewer?>(null) }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.snackbarShown()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is MessageScreenEvent.OpenInAppViewer -> activeViewer = event
                is MessageScreenEvent.OpenBrowserUrl -> {
                    runCatching { uriHandler.openUri(event.url) }
                        .onFailure { viewModel.showSnackbar("Link konnte nicht geöffnet werden.") }
                }
                is MessageScreenEvent.OpenExternalFile -> {
                    runCatching {
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            event.file
                        )
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, event.mime)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(intent)
                    }.onFailure { err ->
                        val msg = if (err is ActivityNotFoundException) {
                            "Keine App zum Öffnen gefunden."
                        } else {
                            "Datei konnte nicht geöffnet werden."
                        }
                        viewModel.showSnackbar(msg)
                    }
                }
            }
        }
    }

    activeViewer?.let { v ->
        InAppAttachmentViewer(
            items = v.items,
            startIndex = v.startIndex,
            loadFile = { p ->
                val att = v.attachmentsByKey[p.id] ?: return@InAppAttachmentViewer null
                viewModel.loadAttachmentFile(v.messageId, att)
            },
            onOpenExternal = { p, loaded ->
                v.attachmentsByKey[p.id]?.let { att ->
                    viewModel.openAttachmentExternally(v.messageId, att, loaded)
                }
            },
            onSave = { p, loaded ->
                v.attachmentsByKey[p.id]?.let { att ->
                    viewModel.saveAttachment(v.messageId, att, loaded)
                }
            },
            onDismiss = { activeViewer = null }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTablet = maxWidth >= 600.dp

        if (isTablet) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("Nachrichten", fontWeight = FontWeight.Bold)
                                if (uiState.unreadCount > 0) {
                                    UnreadCountBadge(uiState.unreadCount)
                                }
                            }
                        },
                        navigationIcon = {
                            if (onBack != null) {
                                IconButton(
                                    onClick = onBack,
                                    modifier = Modifier.testTag("messages_back_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück")
                                }
                            }
                        }
                    )
                }
            ) { padding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    Box(modifier = Modifier.weight(0.42f).fillMaxHeight()) {
                        MessageListPane(
                            uiState = uiState,
                            onRefresh = viewModel::refresh,
                            onRetry = { viewModel.load(force = true) },
                            onSelectFilter = viewModel::setFilter,
                            onSearchChange = viewModel::setSearchQuery,
                            onSelectMessage = viewModel::selectMessage
                        )
                    }

                    VerticalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )

                    Box(modifier = Modifier.weight(0.58f).fillMaxHeight()) {
                        val selected = uiState.selectedMessage
                        if (selected != null) {
                            MessageDetailPane(
                                message = selected,
                                isLoadingDetail = uiState.isLoadingDetail,
                                detailError = uiState.detailError,
                                busyAttachmentKey = uiState.busyAttachmentKey,
                                onRetryDetail = { viewModel.selectMessage(selected.id) },
                                onOpenAttachment = { att -> viewModel.openAttachment(selected, att) },
                                onSaveAttachment = { att -> viewModel.saveAttachment(selected.id, att) },
                                onOpenWebUntis = viewModel::openWebUntisInBrowser
                            )
                        } else {
                            SelectPromptPane()
                        }
                    }
                }
            }
        } else {
            val selected = uiState.selectedMessage
            if (selected != null) {
                BackHandler { viewModel.clearSelection() }
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            title = {
                                Text(
                                    selected.sender,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            navigationIcon = {
                                IconButton(
                                    onClick = viewModel::clearSelection,
                                    modifier = Modifier.testTag("messages_detail_back_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück zur Liste")
                                }
                            }
                        )
                    }
                ) { padding ->
                    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                        MessageDetailPane(
                            message = selected,
                            isLoadingDetail = uiState.isLoadingDetail,
                            detailError = uiState.detailError,
                            busyAttachmentKey = uiState.busyAttachmentKey,
                            onRetryDetail = { viewModel.selectMessage(selected.id) },
                            onOpenAttachment = { att -> viewModel.openAttachment(selected, att) },
                            onSaveAttachment = { att -> viewModel.saveAttachment(selected.id, att) },
                            onOpenWebUntis = viewModel::openWebUntisInBrowser
                        )
                    }
                }
            } else {
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    topBar = {
                        TopAppBar(
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Nachrichten", fontWeight = FontWeight.Bold)
                                    if (uiState.unreadCount > 0) {
                                        UnreadCountBadge(uiState.unreadCount)
                                    }
                                }
                            },
                            navigationIcon = {
                                if (onBack != null) {
                                    IconButton(
                                        onClick = onBack,
                                        modifier = Modifier.testTag("messages_back_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück")
                                    }
                                }
                            }
                        )
                    }
                ) { padding ->
                    Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                        MessageListPane(
                            uiState = uiState,
                            onRefresh = viewModel::refresh,
                            onRetry = { viewModel.load(force = true) },
                            onSelectFilter = viewModel::setFilter,
                            onSearchChange = viewModel::setSearchQuery,
                            onSelectMessage = viewModel::selectMessage
                        )
                    }
                }
            }
        }
    }
}

// =============================================================
// LIST PANE
// =============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MessageListPane(
    uiState: MessagesUiState,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onSelectFilter: (MessageFilter) -> Unit,
    onSearchChange: (String) -> Unit,
    onSelectMessage: (Int) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (uiState.messages.isNotEmpty()) {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Nachrichten durchsuchen") },
                leadingIcon = {
                    Icon(Icons.Outlined.Search, contentDescription = null)
                },
                trailingIcon = {
                    if (uiState.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Suche leeren")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("messages_search_input")
            )

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(MessageFilter.entries) { filter ->
                    val count = when (filter) {
                        MessageFilter.ALL -> uiState.messages.size
                        MessageFilter.UNREAD -> uiState.unreadCount
                        MessageFilter.WITH_ATTACHMENTS -> uiState.messages.count { it.hasAttachments }
                    }
                    FilterChip(
                        selected = uiState.filter == filter,
                        onClick = { onSelectFilter(filter) },
                        modifier = Modifier.testTag("messages_filter_${filter.name.lowercase()}"),
                        label = {
                            Text(if (count > 0) "${filter.label} ($count)" else filter.label)
                        }
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }

        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f).fillMaxWidth()
        ) {
            when {
                uiState.isLoading && uiState.messages.isEmpty() -> MessagesLoadingShimmer()
                uiState.error != null && uiState.messages.isEmpty() -> {
                    MessagesErrorState(message = uiState.error, onRetry = onRetry)
                }
                uiState.messages.isEmpty() -> {
                    MessagesEmptyState(
                        useIllustration = true,
                        icon = null,
                        title = "Keine Nachrichten",
                        message = "Mitteilungen von Schule, Direktion oder Lehrpersonen erscheinen hier."
                    )
                }
                uiState.filteredMessages.isEmpty() -> {
                    MessagesEmptyState(
                        useIllustration = false,
                        icon = Icons.Outlined.SearchOff,
                        title = "Keine Treffer",
                        message = "Für diesen Filter oder Suchbegriff gibt es keine Nachrichten."
                    )
                }
                else -> {
                    val itemsList = uiState.filteredMessages
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(itemsList, key = { it.id }) { msg ->
                            MessageCard(
                                message = msg,
                                isSelected = uiState.selectedMessageId == msg.id,
                                onClick = { onSelectMessage(msg.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageCard(
    message: Message,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val containerColor = when {
        isSelected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        !message.isRead -> MaterialTheme.colorScheme.surface
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("message_card_${message.id}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = if (!message.isRead) 2.dp else 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            SenderAvatar(name = message.sender, unread = !message.isRead)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!message.isRead) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        Text(
                            text = formatSenderDisplay(message.sender),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (!message.isRead) FontWeight.Bold else FontWeight.Medium,
                            color = if (!message.isRead) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatRelativeDateTime(message.sentDateTime),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = message.subject,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (!message.isRead) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val previewLine = message.preview.ifBlank {
                    message.body.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
                }
                if (previewLine.isNotBlank()) {
                    Text(
                        text = previewLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (message.hasAttachments || message.requiresConfirmation) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        if (message.hasAttachments) {
                            MetaBadge(
                                icon = Icons.Outlined.AttachFile,
                                label = "Anhang"
                            )
                        }
                        if (message.requiresConfirmation) {
                            MetaBadge(
                                icon = Icons.Outlined.MarkEmailRead,
                                label = "Lesebestätigung"
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================
// DETAIL PANE
// =============================================================
@Composable
private fun MessageDetailPane(
    message: Message,
    isLoadingDetail: Boolean,
    detailError: String?,
    busyAttachmentKey: String?,
    onRetryDetail: () -> Unit,
    onOpenAttachment: (MessageAttachment) -> Unit,
    onSaveAttachment: (MessageAttachment) -> Unit,
    onOpenWebUntis: () -> Unit
) {
    val fullDateFmt = remember { DateTimeFormatter.ofPattern("EEEE, dd. MMMM yyyy · HH:mm", Locale.GERMAN) }
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // ── Subject ──────────────────────────────────────────
        Text(
            text = message.subject,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // ── Sender & Timestamp Card ──────────────────────────
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SenderAvatar(name = message.sender, unread = false, size = 44)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = formatSenderDisplay(message.sender),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (message.senderClass.isNotBlank()) {
                        Text(
                            text = "Klasse ${message.senderClass}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = message.sentDateTime.format(fullDateFmt)
                            .replaceFirstChar { it.uppercaseChar() },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (isLoadingDetail) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
            )
        }

        if (detailError != null && message.body.isBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = detailError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRetryDetail) {
                        Text("Erneut laden")
                    }
                }
            }
        }

        // ── Message Body ─────────────────────────────────────
        val displayBody = message.body.ifBlank { message.preview }
        if (displayBody.isNotBlank()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
            ) {
                SelectionContainer {
                    LinkifiedMessageText(
                        text = displayBody,
                        onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp)
                    )
                }
            }
        } else if (!isLoadingDetail) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Text(
                    text = "Diese Nachricht enthält keinen Textinhalt.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }

        // ── Attachments ──────────────────────────────────────
        if (message.attachments.isNotEmpty() || message.hasAttachments) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Outlined.AttachFile,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Anhänge",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (message.attachments.isEmpty()) {
                        if (!isLoadingDetail) {
                            Text(
                                text = "Dieser Anhang kann direkt im WebUntis-Browser geöffnet werden.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(
                                onClick = onOpenWebUntis,
                                modifier = Modifier.testTag("message_open_webuntis_button")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("In WebUntis öffnen")
                            }
                        }
                    } else {
                        message.attachments.forEach { att ->
                            val isBusy = busyAttachmentKey == att.effectiveKey
                            val icon = when {
                                att.isExternalWebLink -> Icons.Outlined.Link
                                att.isPdf -> Icons.Outlined.PictureAsPdf
                                att.isImage -> Icons.Outlined.Image
                                else -> Icons.Outlined.Description
                            }
                            val subtitle = when {
                                att.isExternalWebLink -> "Weblink · Im Browser öffnen"
                                att.canPreviewInApp -> buildAttachmentSubtitle(att, "In App öffnen")
                                else -> buildAttachmentSubtitle(att, "Öffnen")
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("message_attachment_${att.effectiveKey}")
                                    .clickable(enabled = !isBusy) { onOpenAttachment(att) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = att.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (isBusy) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else if (att.isExternalWebLink) {
                                        Icon(
                                            Icons.AutoMirrored.Outlined.OpenInNew,
                                            contentDescription = "Im Browser öffnen",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    } else {
                                        IconButton(
                                            onClick = { onSaveAttachment(att) },
                                            modifier = Modifier.size(36.dp)
                                        ) {
                                            Icon(
                                                Icons.Outlined.Download,
                                                contentDescription = "In Downloads speichern",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Icon(
                                            if (att.canPreviewInApp) Icons.Outlined.Visibility else Icons.AutoMirrored.Outlined.OpenInNew,
                                            contentDescription = "Öffnen",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── Reply History ────────────────────────────────────
        if (message.replyHistory.isNotEmpty()) {
            Text(
                text = "Verlauf (${message.replyHistory.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            message.replyHistory.forEach { reply ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatSenderDisplay(reply.sender),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = formatRelativeDateTime(reply.sentDateTime),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (reply.body.isNotBlank()) {
                            LinkifiedMessageText(
                                text = reply.body,
                                onOpenUrl = { url -> runCatching { uriHandler.openUri(url) } }
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================
// HELPERS & STATES
// =============================================================
@Composable
private fun LinkifiedMessageText(
    text: String,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated = remember(text, linkColor) {
        val urlRegex = Regex("""https?://[^\s<>"]+""")
        buildAnnotatedString {
            append(text)
            urlRegex.findAll(text).forEach { match ->
                val rawUrl = match.value.trimEnd('.', ',', ';', ')', ']')
                val endIndex = match.range.first + rawUrl.length
                addLink(
                    url = LinkAnnotation.Url(
                        url = rawUrl,
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium
                            )
                        ),
                        linkInteractionListener = { onOpenUrl(rawUrl) }
                    ),
                    start = match.range.first,
                    end = endIndex
                )
            }
        }
    }
    Text(
        text = annotated,
        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
    )
}

@Composable
private fun SenderAvatar(name: String, unread: Boolean, size: Int = 40) {
    val initials = remember(name) {
        val clean = name.substringBefore("(").replace(",", " ").trim()
        val parts = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        when {
            parts.size >= 2 -> "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
            clean.isNotEmpty() -> clean.take(2).uppercase()
            else -> "SC"
        }
    }
    Surface(
        shape = CircleShape,
        color = if (unread) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(size.dp)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = initials,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (unread) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun UnreadCountBadge(count: Int) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primaryContainer
    ) {
        Text(
            text = "$count neu",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun MetaBadge(icon: ImageVector, label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(12.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun SelectPromptPane() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            shadowElevation = 2.dp,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            ),
            modifier = Modifier.size(144.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_messages),
                contentDescription = "Nachricht auswählen",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Nachricht auswählen",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Tippe links auf eine Mitteilung, um den vollständigen Text zu lesen.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun MessagesEmptyState(
    useIllustration: Boolean,
    icon: ImageVector?,
    title: String,
    message: String
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (useIllustration) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 2.dp,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier.size(144.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_empty_messages),
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else if (icon != null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            icon,
                            contentDescription = title,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun MessagesErrorState(message: String, onRetry: () -> Unit) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = maxHeight)
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                Icons.Outlined.WifiOff,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            )
            Spacer(Modifier.height(12.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry) { Text("Erneut versuchen") }
        }
    }
}

@Composable
private fun MessagesLoadingShimmer() {
    val shimmer by rememberInfiniteTransition(label = "msg_shimmer").animateFloat(
        initialValue = 0.08f,
        targetValue = 0.22f,
        animationSpec = infiniteRepeatable(
            tween(900, easing = EaseInOut),
            RepeatMode.Reverse
        ),
        label = "msg_shimmer_val"
    )
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(6) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = shimmer))
            )
        }
    }
}

private fun formatSenderDisplay(raw: String): String =
    if (raw.equals("admin", ignoreCase = true)) "Schulleitung / admin" else raw

private fun buildAttachmentSubtitle(att: MessageAttachment, actionLabel: String): String {
    val sizeText = when {
        att.size >= 1_000_000 -> String.format(Locale.GERMAN, "%.1f MB", att.size / 1_000_000.0)
        att.size >= 1_000 -> "${att.size / 1000} KB"
        att.size > 0 -> "${att.size} B"
        else -> ""
    }
    return if (sizeText.isNotEmpty()) "$sizeText · $actionLabel" else actionLabel
}

private fun formatRelativeDateTime(dt: LocalDateTime): String {
    val today = LocalDate.now()
    val date = dt.toLocalDate()
    val timeStr = dt.format(DateTimeFormatter.ofPattern("HH:mm"))
    return when {
        date == today -> "Heute, $timeStr"
        date == today.minusDays(1) -> "Gestern, $timeStr"
        date.year == today.year -> dt.format(DateTimeFormatter.ofPattern("dd.MM., HH:mm"))
        else -> dt.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
    }
}