package com.myuntis.app.ui.screens.board

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import com.myuntis.app.R
import com.myuntis.app.ui.components.LinkifiedText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.notifications.DuckOverlayLayoutState
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.model.BoardAttachment
import com.myuntis.app.data.network.model.BoardPost
import com.myuntis.app.data.network.model.BoardStats
import com.myuntis.app.data.network.model.StorageItem
import com.myuntis.app.data.network.model.StorageResponse
import com.myuntis.app.data.repository.BoardReplyHelper
import com.myuntis.app.data.repository.BoardRepository
import com.myuntis.app.data.repository.BoardSnapshot
import com.myuntis.app.data.repository.PostDraft
import com.myuntis.app.data.repository.errorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

// =============================================================
// VIEW MODEL
// =============================================================
private const val MAX_ATTACHMENTS = 5

enum class UploadStatus { UPLOADING, DONE, ERROR }
enum class BoardTab(val label: String) { ALL("Alle"), DONE("Erledigt") }

data class PendingFile(
    val localId: String,
    val name: String,
    val status: UploadStatus,
    val fileId: String? = null,
    val size: Long = 0,
    val error: String? = null
)

data class OpenRequest(val file: File, val mime: String)

data class BoardUiState(
    val isStudent: Boolean            = true,
    val isLoading: Boolean            = true,
    val isRefreshing: Boolean         = false,
    val posts: List<BoardPost>        = emptyList(),
    val stats: BoardStats?            = null,
    val className: String             = "",
    val schoolName: String            = "",
    val error: String?                = null,
    val selectedTab: BoardTab         = BoardTab.ALL,
    val filter: String?               = null,
    val doneIds: Set<String>          = emptySet(),
    val subjects: List<String>        = emptyList(),
    val message: String?              = null,
    val busy: Boolean                 = false,
    val pending: List<PendingFile>    = emptyList(),
    val busyAttachmentId: String?     = null,
    val showStorage: Boolean          = false,
    val storage: StorageResponse?     = null,
    val storageLoading: Boolean       = false
)

@HiltViewModel
class BoardViewModel @Inject constructor(
    private val repository: BoardRepository,
    dataStore: DataStoreManager
) : ViewModel() {

    private val _ui = MutableStateFlow(BoardUiState())
    val uiState: StateFlow<BoardUiState> = _ui.asStateFlow()

    private val _events = MutableSharedFlow<OpenRequest>(extraBufferCapacity = 1)
    val events: SharedFlow<OpenRequest> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.doneIds().collect { ids -> _ui.update { it.copy(doneIds = ids) } }
        }
        viewModelScope.launch {
            dataStore.knownSubjects.collect { list ->
                _ui.update { it.copy(subjects = list.filter { s -> s != "EVT" }.sorted()) }
            }
        }
        viewModelScope.launch {
            if (!repository.isStudentFlow.first()) {
                _ui.update { it.copy(isStudent = false, isLoading = false) }
                return@launch
            }
            repository.getCached()?.let { apply(it) }
            refresh(showIndicator = false)
        }
    }

    private fun apply(snap: BoardSnapshot) {
        _ui.update {
            it.copy(
                posts = snap.posts, stats = snap.stats,
                className = snap.session.className, schoolName = snap.session.schoolName,
                isLoading = false, isRefreshing = false, error = null
            )
        }
    }

    fun refresh() = refresh(showIndicator = true)

    private fun refresh(showIndicator: Boolean) {
        viewModelScope.launch {
            if (showIndicator) _ui.update { it.copy(isRefreshing = true) }
            when (val r = repository.sync()) {
                is NetworkResult.Success -> apply(r.data)
                is NetworkResult.Error -> _ui.update {
                    it.copy(
                        isLoading = false, isRefreshing = false,
                        error = if (it.posts.isEmpty()) r.message else null,
                        message = if (it.posts.isNotEmpty()) r.message else null
                    )
                }
                else -> _ui.update { it.copy(isLoading = false, isRefreshing = false) }
            }
        }
    }

    fun setTab(tab: BoardTab) = _ui.update { it.copy(selectedTab = tab) }
    fun setFilter(type: String?) = _ui.update { it.copy(filter = type) }
    fun messageShown() = _ui.update { it.copy(message = null) }
    fun showMessage(text: String) = _ui.update { it.copy(message = text) }

    fun toggleDone(postId: String, done: Boolean) {
        viewModelScope.launch { repository.setDone(postId, done) }
    }

    /** Downloads the file (or takes it from the disk cache). null = failed. */
    suspend fun fileFor(att: BoardAttachment): File? =
        when (val r = repository.downloadAttachment(att)) {
            is NetworkResult.Success -> r.data
            else -> null
        }

    // ── Create / edit ─────────────────────────────────────────
    fun savePost(editing: BoardPost?, draft: PostDraft, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            val err = if (editing == null) repository.createPost(draft).errorMessage()
            else repository.updatePost(editing, draft).errorMessage()
            if (err == null) {
                _ui.update {
                    it.copy(
                        busy = false, pending = emptyList(),
                        message = if (editing == null) "Beitrag erstellt" else "Gespeichert"
                    )
                }
                onSuccess()
                refresh()
            } else {
                _ui.update { it.copy(busy = false, message = err) }
            }
        }
    }

    fun saveReply(
        parent: BoardPost,
        text: String,
        attachmentIds: List<String>,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true) }
            when (val res = repository.createReply(parent, text, attachmentIds)) {
                is NetworkResult.Success -> {
                    _ui.update {
                        it.copy(
                            busy = false,
                            pending = emptyList(),
                            message = "Antwort gesendet"
                        )
                    }
                    onSuccess()
                    refresh()
                }
                is NetworkResult.Error -> {
                    _ui.update { it.copy(busy = false, message = res.message) }
                }
                else -> _ui.update { it.copy(busy = false) }
            }
        }
    }

    fun deletePost(postId: String) {
        viewModelScope.launch {
            val err = repository.deletePost(postId).errorMessage()
            _ui.update { it.copy(message = err ?: "Beitrag gelöscht") }
            if (err == null) { refresh(); if (_ui.value.showStorage) loadStorage() }
        }
    }

    fun reportPost(post: BoardPost) {
        viewModelScope.launch {
            val err = repository.reportPost(post.id).errorMessage()
            _ui.update { it.copy(message = err ?: "Danke, der Beitrag wurde gemeldet") }
            if (err == null) refresh()
        }
    }

    // ── Attachments: upload while the editor is open ──────────
    fun clearPending() = _ui.update { it.copy(pending = emptyList()) }

    fun removePending(localId: String) =
        _ui.update { it.copy(pending = it.pending.filterNot { p -> p.localId == localId }) }

    private fun updatePending(localId: String, change: (PendingFile) -> PendingFile) {
        _ui.update { s -> s.copy(pending = s.pending.map { if (it.localId == localId) change(it) else it }) }
    }

    fun addFiles(uris: List<Uri>, keptExisting: Int) {
        val free = (MAX_ATTACHMENTS - keptExisting - _ui.value.pending.size).coerceAtLeast(0)
        if (free == 0) { showMessage("Maximal $MAX_ATTACHMENTS Anhänge pro Beitrag."); return }
        if (uris.size > free) showMessage("Nur $free weitere Anhänge möglich, der Rest wurde ignoriert.")

        viewModelScope.launch {
            for (uri in uris.take(free)) {
                val localId = UUID.randomUUID().toString()
                _ui.update {
                    it.copy(
                        pending = it.pending +
                            PendingFile(localId, "Wird hochgeladen …", UploadStatus.UPLOADING)
                    )
                }
                when (val r = repository.uploadFile(uri)) {
                    is NetworkResult.Success -> updatePending(localId) {
                        it.copy(
                            name = r.data.name, size = r.data.size,
                            fileId = r.data.fileId, status = UploadStatus.DONE
                        )
                    }
                    is NetworkResult.Error -> updatePending(localId) {
                        it.copy(name = "Upload fehlgeschlagen", status = UploadStatus.ERROR, error = r.message)
                    }
                    else -> updatePending(localId) { it.copy(status = UploadStatus.ERROR) }
                }
            }
        }
    }

    // ── Attachments: open / save ──────────────────────────────
    fun openAttachment(att: BoardAttachment) {
        if (_ui.value.busyAttachmentId != null) return
        viewModelScope.launch {
            _ui.update { it.copy(busyAttachmentId = att.id) }
            when (val r = repository.downloadAttachment(att)) {
                is NetworkResult.Success -> _events.emit(OpenRequest(r.data, att.mime))
                is NetworkResult.Error -> _ui.update { it.copy(message = r.message) }
                else -> {}
            }
            _ui.update { it.copy(busyAttachmentId = null) }
        }
    }

    fun saveAttachment(att: BoardAttachment) {
        if (_ui.value.busyAttachmentId != null) return
        viewModelScope.launch {
            _ui.update { it.copy(busyAttachmentId = att.id) }
            when (val r = repository.downloadAttachment(att)) {
                is NetworkResult.Success -> {
                    val err = repository.saveAttachment(r.data, att)
                    _ui.update { it.copy(message = err ?: "Gespeichert in Downloads/MyUntis") }
                }
                is NetworkResult.Error -> _ui.update { it.copy(message = r.message) }
                else -> {}
            }
            _ui.update { it.copy(busyAttachmentId = null) }
        }
    }

    // ── Delete vote + storage ─────────────────────────────────
    fun vote(postId: String, vote: Boolean) {
        viewModelScope.launch {
            when (val r = repository.vote(postId, vote)) {
                is NetworkResult.Success -> {
                    val v = r.data
                    _ui.update {
                        it.copy(
                            message = when {
                                v.deleted -> "Der Beitrag wurde gelöscht"
                                vote -> "Stimme abgegeben (${v.count} von ${v.needed})"
                                else -> "Stimme zurückgezogen"
                            }
                        )
                    }
                    refresh()
                    if (_ui.value.showStorage) loadStorage()
                }
                is NetworkResult.Error -> _ui.update { it.copy(message = r.message) }
                else -> {}
            }
        }
    }

    fun openStorage() { _ui.update { it.copy(showStorage = true) }; loadStorage() }
    fun closeStorage() = _ui.update { it.copy(showStorage = false) }

    private fun loadStorage() {
        viewModelScope.launch {
            _ui.update { it.copy(storageLoading = true) }
            when (val r = repository.getStorage()) {
                is NetworkResult.Success -> _ui.update { it.copy(storage = r.data) }
                is NetworkResult.Error -> _ui.update { it.copy(message = r.message) }
                else -> {}
            }
            _ui.update { it.copy(storageLoading = false) }
        }
    }
}

// =============================================================
// SCREEN
// =============================================================
private val TYPES = listOf(
    "HOMEWORK" to "Hausaufgabe", "EXAM" to "Prüfung", "INFO" to "Info", "FILE" to "Datei"
)

private fun dueDateOf(p: BoardPost): LocalDate? =
    p.dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

/** Past exams are automatically marked as "Vorbei"; homework stays open until ticked off. */
private fun isOver(p: BoardPost, today: LocalDate): Boolean =
    p.type == "EXAM" && dueDateOf(p)?.isBefore(today) == true

/** Marked done by the user OR a past exam → belongs in "Erledigt" tab. */
private fun isDone(p: BoardPost, doneIds: Set<String>, today: LocalDate): Boolean =
    (p.id in doneIds) || isOver(p, today)

private val PICK_TYPES = arrayOf(
    "image/*",
    "application/pdf",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "application/vnd.ms-excel",
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "application/vnd.ms-powerpoint",
    "application/vnd.openxmlformats-officedocument.presentationml.presentation"
)

private fun formatBytes(b: Long): String = when {
    b >= 1_000_000 -> String.format(Locale.GERMAN, "%.1f MB", b / 1_000_000.0)
    b >= 1_000 -> "${b / 1000} KB"
    else -> "$b B"
}

private fun attachmentIcon(mime: String): ImageVector = when {
    mime.startsWith("image/") -> Icons.Outlined.Image
    mime == "application/pdf" -> Icons.Outlined.PictureAsPdf
    else -> Icons.Outlined.Description
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardScreen(
    onBack: (() -> Unit)? = null,
    viewModel: BoardViewModel = hiltViewModel()
) {
    val ui by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<BoardPost?>(null) }
    var replyingTo by remember { mutableStateOf<BoardPost?>(null) }
    var confirmDelete by remember { mutableStateOf<BoardPost?>(null) }
    var confirmReport by remember { mutableStateOf<BoardPost?>(null) }

    val scope = rememberCoroutineScope()
    var viewer by remember { mutableStateOf<ViewerState?>(null) }

    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); viewModel.messageShown() }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { req ->
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", req.file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, req.mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            try { context.startActivity(intent) }
            catch (_: ActivityNotFoundException) { viewModel.showMessage("Keine App zum Öffnen gefunden.") }
        }
    }


    confirmDelete?.let { post ->
        val isReply = BoardReplyHelper.isReply(post)
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(if (isReply) "Antwort löschen?" else "Beitrag löschen?") },
            text = {
                Text(
                    if (isReply) "Diese Antwort wird mit allen Anhängen für alle gelöscht."
                    else "„${post.title.orEmpty()}“ wird mit allen Anhängen für alle gelöscht."
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.deletePost(post.id); confirmDelete = null },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Löschen") }
            },
            dismissButton = { OutlinedButton(onClick = { confirmDelete = null }) { Text("Abbrechen") } }
        )
    }

    confirmReport?.let { post ->
        AlertDialog(
            onDismissRequest = { confirmReport = null },
            title = { Text("Beitrag melden?") },
            text = { Text("Wenn mehrere Mitschüler einen Beitrag melden, wird er ausgeblendet, bis er geprüft wurde.") },
            confirmButton = {
                Button(onClick = { viewModel.reportPost(post); confirmReport = null }) { Text("Melden") }
            },
            dismissButton = { OutlinedButton(onClick = { confirmReport = null }) { Text("Abbrechen") } }
        )
    }

    if (ui.showStorage) {
        StorageSheet(
            storage = ui.storage,
            loading = ui.storageLoading,
            onDismiss = viewModel::closeStorage,
            onVote = viewModel::vote,
            onDelete = { item -> confirmDelete = BoardPost(id = item.postId, title = item.title) }
        )
    }

    viewer?.let { v ->
        AttachmentViewer(
            items = v.items,
            startIndex = v.index,
            loadFile = { viewModel.fileFor(it) },
            onOpenExternal = viewModel::openAttachment,
            onSave = viewModel::saveAttachment,
            onDismiss = { viewer = null }
        )
    }

    val boardFabVisible = ui.isStudent && ui.className.isNotBlank() && !showEditor && replyingTo == null
    LaunchedEffect(boardFabVisible) {
        DuckOverlayLayoutState.setBoardFabVisible(boardFabVisible)
    }
    DisposableEffect(Unit) {
        onDispose { DuckOverlayLayoutState.setBoardFabVisible(false) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Schwarzes Brett", fontWeight = FontWeight.Bold)
                            if (ui.className.isNotBlank()) {
                                Text(
                                    ui.className,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
                        }
                    }
                )
            },
            floatingActionButton = {
                if (ui.isStudent && ui.className.isNotBlank() && !showEditor && replyingTo == null) {
                    ExtendedFloatingActionButton(
                        onClick = { viewModel.clearPending(); editing = null; showEditor = true },
                        modifier = Modifier.testTag("board_new_fab"),
                        icon = { Icon(Icons.Outlined.Add, null) },
                        text = { Text("Neu") }
                    )
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                when {
                    !ui.isStudent -> InfoState(
                        icon = Icons.Outlined.Lock,
                        title = "Nur für Schüler",
                        message = "Das Schwarze Brett ist nur für Schüler-Konten verfügbar."
                    )
                    ui.isLoading && ui.posts.isEmpty() ->
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    else -> PullToRefreshBox(
                        isRefreshing = ui.isRefreshing,
                        onRefresh = viewModel::refresh,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if (ui.error != null && ui.posts.isEmpty()) {
                            BoxWithConstraints(Modifier.fillMaxSize()) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = maxHeight)
                                        .verticalScroll(rememberScrollState())
                                        .padding(32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        Icons.Outlined.WifiOff, null, Modifier.size(48.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Text(ui.error ?: "", textAlign = TextAlign.Center)
                                    Spacer(Modifier.height(16.dp))
                                    Button(onClick = viewModel::refresh) { Text("Erneut versuchen") }
                                }
                            }
                        } else {
                            BoardContent(
                                ui = ui,
                                onSelectTab = viewModel::setTab,
                                onFilter = viewModel::setFilter,
                                onToggleDone = { id, done ->
                                    viewModel.toggleDone(id, done)
                                    if (done) scope.launch {
                                        snackbar.currentSnackbarData?.dismiss()
                                        val r = snackbar.showSnackbar(
                                            message = "In „Erledigt“ verschoben",
                                            actionLabel = "Rückgängig",
                                            duration = SnackbarDuration.Short
                                        )
                                        if (r == SnackbarResult.ActionPerformed) viewModel.toggleDone(id, false)
                                    }
                                },
                                onEdit = { viewModel.clearPending(); editing = it; showEditor = true },
                                onReply = { viewModel.clearPending(); replyingTo = it },
                                onDelete = { confirmDelete = it },
                                onReport = { confirmReport = it },
                                onVote = viewModel::vote,
                                onOpenAttachment = viewModel::openAttachment,
                                onSaveAttachment = viewModel::saveAttachment,
                                onOpenStorage = viewModel::openStorage,
                                loadFile = { viewModel.fileFor(it) },
                                onPreview = { items, index -> viewer = ViewerState(items, index) }
                            )
                        }
                    }
                }
            }
        }

        if (showEditor) {
            PostEditorDialog(
                editing = editing,
                subjects = ui.subjects,
                busy = ui.busy,
                pending = ui.pending,
                embedded = onBack == null,
                onPick = viewModel::addFiles,
                onRemovePending = viewModel::removePending,
                onDismiss = { showEditor = false; viewModel.clearPending() },
                onSave = { draft ->
                    viewModel.savePost(editing, draft) { showEditor = false }
                }
            )
        }

        replyingTo?.let { parentPost ->
            ReplyComposerOverlay(
                parent = parentPost,
                busy = ui.busy,
                pending = ui.pending,
                embedded = onBack == null,
                onPick = { uris -> viewModel.addFiles(uris, 0) },
                onRemovePending = viewModel::removePending,
                onDismiss = { replyingTo = null; viewModel.clearPending() },
                onSend = { text, attachmentIds ->
                    viewModel.saveReply(parentPost, text, attachmentIds) { replyingTo = null }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BoardContent(
    ui: BoardUiState,
    onSelectTab: (BoardTab) -> Unit,
    onFilter: (String?) -> Unit,
    onToggleDone: (String, Boolean) -> Unit,
    onEdit: (BoardPost) -> Unit,
    onReply: (BoardPost) -> Unit,
    onDelete: (BoardPost) -> Unit,
    onReport: (BoardPost) -> Unit,
    onVote: (String, Boolean) -> Unit,
    onOpenAttachment: (BoardAttachment) -> Unit,
    onSaveAttachment: (BoardAttachment) -> Unit,
    onOpenStorage: () -> Unit,
    loadFile: suspend (BoardAttachment) -> File?,
    onPreview: (List<BoardAttachment>, Int) -> Unit
) {
    val today = LocalDate.now()
    val repliesByParent = remember(ui.posts) {
        BoardReplyHelper.groupRepliesByParent(ui.posts)
    }
    val shown = remember(ui.posts, ui.selectedTab, ui.filter, ui.doneIds, today) {
        visiblePosts(ui.posts, ui.selectedTab, ui.filter, ui.doneIds, today)
    }
    val openCount = remember(ui.posts, ui.doneIds, today) {
        ui.posts.count { !it.deleted && !BoardReplyHelper.isReply(it) && !isDone(it, ui.doneIds, today) }
    }
    val doneCount = remember(ui.posts, ui.doneIds, today) {
        ui.posts.count { !it.deleted && !BoardReplyHelper.isReply(it) && isDone(it, ui.doneIds, today) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // ── Dedicated Top Tabs: "Alle" | "Erledigt" ──────────────
        PrimaryTabRow(selectedTabIndex = ui.selectedTab.ordinal) {
            Tab(
                selected = ui.selectedTab == BoardTab.ALL,
                onClick = { onSelectTab(BoardTab.ALL) },
                modifier = Modifier.testTag("board_tab_all"),
                text = {
                    Text(
                        if (openCount > 0) "Alle ($openCount)" else "Alle",
                        fontWeight = if (ui.selectedTab == BoardTab.ALL) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            )
            Tab(
                selected = ui.selectedTab == BoardTab.DONE,
                onClick = { onSelectTab(BoardTab.DONE) },
                modifier = Modifier.testTag("board_tab_done"),
                text = {
                    Text(
                        if (doneCount > 0) "Erledigt ($doneCount)" else "Erledigt",
                        fontWeight = if (ui.selectedTab == BoardTab.DONE) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            )
        }

        // Category chips under "Alle"
        if (ui.selectedTab == BoardTab.ALL) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = ui.filter == null,
                        onClick = { onFilter(null) },
                        label = { Text("Alle Typen") }
                    )
                }
                items(TYPES) { (type, label) ->
                    FilterChip(
                        selected = ui.filter == type,
                        onClick = { onFilter(if (ui.filter == type) null else type) },
                        label = { Text(label) }
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isTablet = maxWidth >= 600.dp

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (shown.isEmpty()) {
                    item {
                        when {
                            ui.selectedTab == BoardTab.DONE -> InfoState(
                                imageRes = R.drawable.img_empty_tasks,
                                title = "Noch nichts erledigt",
                                message = "Als „Erledigt“ markierte Einträge und vergangene Prüfungen erscheinen hier."
                            )
                            doneCount > 0 && ui.filter == null -> InfoState(
                                imageRes = R.drawable.img_empty_tasks,
                                title = "Alles erledigt",
                                message = "Abgehakte Einträge und vergangene Prüfungen findest du oben im Tab „Erledigt“."
                            )
                            ui.filter != null -> InfoState(
                                icon = Icons.Outlined.SearchOff,
                                title = "Keine Einträge",
                                message = "Für diesen Filter gibt es aktuell keine offenen Einträge."
                            )
                            else -> InfoState(
                                icon = Icons.Outlined.Forum,
                                title = "Noch nichts da",
                                message = "Trag die erste Hausaufgabe oder Info für deine Klasse ein."
                            )
                        }
                    }
                } else if (isTablet) {
                    val rows = shown.chunked(2)
                    items(rows, key = { pair -> pair.joinToString("_") { it.id } }) { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            pair.forEach { post ->
                                PostCard(
                                    post = post,
                                    replies = repliesByParent[post.id].orEmpty(),
                                    done = post.id in ui.doneIds,
                                    today = today,
                                    busyAttachmentId = ui.busyAttachmentId,
                                    modifier = Modifier.weight(1f),
                                    onToggleDone = { onToggleDone(post.id, it) },
                                    onEdit = { onEdit(post) },
                                    onReply = { onReply(post) },
                                    onDelete = onDelete,
                                    onReport = onReport,
                                    onVote = onVote,
                                    onOpenAttachment = onOpenAttachment,
                                    onSaveAttachment = onSaveAttachment,
                                    loadFile = loadFile,
                                    onPreview = onPreview
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    items(shown, key = { it.id }) { post ->
                        PostCard(
                            post = post,
                            replies = repliesByParent[post.id].orEmpty(),
                            done = post.id in ui.doneIds,
                            today = today,
                            busyAttachmentId = ui.busyAttachmentId,
                            modifier = Modifier.fillMaxWidth(),
                            onToggleDone = { onToggleDone(post.id, it) },
                            onEdit = { onEdit(post) },
                            onReply = { onReply(post) },
                            onDelete = onDelete,
                            onReport = onReport,
                            onVote = onVote,
                            onOpenAttachment = onOpenAttachment,
                            onSaveAttachment = onSaveAttachment,
                            loadFile = loadFile,
                            onPreview = onPreview
                        )
                    }
                }

                item {
                    ui.stats?.let { st ->
                        if (st.quotaBytes > 0) {
                            TextButton(onClick = onOpenStorage, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    "Dateispeicher: ${formatBytes(st.usedBytes)} von ${formatBytes(st.quotaBytes)} · " +
                                        "${st.activeMembers} aktive Mitschüler · Aufräumen",
                                    style = MaterialTheme.typography.labelSmall,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(88.dp))
                }
            }
        }
    }
}

/** Finished posts show strictly under "Erledigt"; open posts show under "Alle". */
private fun visiblePosts(
    posts: List<BoardPost>,
    tab: BoardTab,
    filter: String?,
    doneIds: Set<String>,
    today: LocalDate
): List<BoardPost> {
    val base = posts.filter { !it.deleted && !BoardReplyHelper.isReply(it) }

    if (tab == BoardTab.DONE) {
        return base.filter { isDone(it, doneIds, today) }
            .sortedWith(
                compareByDescending<BoardPost> { dueDateOf(it) ?: LocalDate.MIN }
                    .thenByDescending { it.createdAt }
            )
    }

    val filtered = base.filter { !isDone(it, doneIds, today) && (filter == null || it.type == filter) }
    val upcoming = filtered.filter { dueDateOf(it)?.let { d -> !d.isBefore(today) } == true }
        .sortedBy { dueDateOf(it) }
    val ids = upcoming.map { it.id }.toSet()
    val rest = filtered.filter { it.id !in ids }.sortedByDescending { it.createdAt }
    return upcoming + rest
}

// =============================================================
// POST CARD
// =============================================================
private fun typeStyle(type: String): Pair<String, Color> = when (type) {
    "HOMEWORK" -> "Hausaufgabe" to Color(0xFF1565C0)
    "EXAM"     -> "Prüfung" to Color(0xFFE65100)
    "FILE"     -> "Datei" to Color(0xFF6A1B9A)
    else       -> "Info" to Color(0xFF00796B)
}

@Composable
private fun PostCard(
    post: BoardPost,
    replies: List<BoardPost>,
    done: Boolean,
    today: LocalDate,
    busyAttachmentId: String?,
    modifier: Modifier = Modifier,
    onToggleDone: (Boolean) -> Unit,
    onEdit: () -> Unit,
    onReply: () -> Unit,
    onDelete: (BoardPost) -> Unit,
    onReport: (BoardPost) -> Unit,
    onVote: (String, Boolean) -> Unit,
    onOpenAttachment: (BoardAttachment) -> Unit,
    onSaveAttachment: (BoardAttachment) -> Unit,
    loadFile: suspend (BoardAttachment) -> File?,
    onPreview: (List<BoardAttachment>, Int) -> Unit
) {
    val mine = post.author?.mine == true
    val surface = MaterialTheme.colorScheme.surface

    if (post.hidden && !mine) {
        Card(
            modifier = modifier,
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            elevation = CardDefaults.cardElevation(0.dp)
        ) {
            Text(
                "Dieser Beitrag wurde gemeldet und ist ausgeblendet.",
                Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    var expanded by remember(post.id, post.updatedAt) { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    val (typeLabel, typeColor) = typeStyle(post.type)
    val due = dueDateOf(post)
    val over = isOver(post, today)
    val dim = if (done || over) 0.55f else 1f
    val votes = post.deleteVotes

    Card(
        modifier = modifier.clickable { expanded = !expanded },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {

            // Type · subject · menu
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = RoundedCornerShape(6.dp), color = typeColor.copy(alpha = 0.12f).compositeOver(surface)) {
                    Text(
                        typeLabel,
                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = typeColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                if (!post.subject.isNullOrBlank()) {
                    Text(post.subject, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.weight(1f))
                if (post.hidden && mine) {
                    Text(
                        "ausgeblendet",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.MoreVert, "Mehr", Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (post.canEdit) DropdownMenuItem(
                            text = { Text("Bearbeiten") },
                            leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                            onClick = { menu = false; onEdit() }
                        )
                        if (mine) {
                            DropdownMenuItem(
                                text = { Text("Löschen") },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                onClick = { menu = false; onDelete(post) }
                            )
                        } else {
                            DropdownMenuItem(
                                text = { Text(if (votes?.mine == true) "Stimme zurückziehen" else "Für Löschen stimmen") },
                                leadingIcon = { Icon(Icons.Outlined.HowToVote, null) },
                                onClick = { menu = false; onVote(post.id, votes?.mine != true) }
                            )
                            DropdownMenuItem(
                                text = { Text("Melden") },
                                leadingIcon = { Icon(Icons.Outlined.Flag, null) },
                                onClick = { menu = false; onReport(post) }
                            )
                        }
                    }
                }
            }

            // Title
            Text(
                post.title.orEmpty(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim)
            )

            // Due date
            if (due != null) {
                val days = ChronoUnit.DAYS.between(today, due)
                val (label, color) = when {
                    days < 0L && post.type == "EXAM" ->
                        "vorbei seit ${due.format(DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN))}" to
                            MaterialTheme.colorScheme.onSurfaceVariant
                    days < 0L ->
                        "Überfällig seit ${due.format(DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN))}" to
                            if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
                    days == 0L -> "Heute fällig" to MaterialTheme.colorScheme.error
                    days == 1L -> "Morgen fällig" to Color(0xFFE65100)
                    else       -> "Fällig ${due.format(DateTimeFormatter.ofPattern("EEE, dd.MM.", Locale.GERMAN))}" to
                        MaterialTheme.colorScheme.primary
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Outlined.Event, null, Modifier.size(14.dp), tint = color)
                    Text(label, style = MaterialTheme.typography.labelMedium, color = color)
                }
            }

            // Body
            if (!post.body.isNullOrBlank()) {
                LinkifiedText(
                    text = post.body,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = dim)
                )
            }

            // Attachments
            val images = post.attachments.filter { it.isImage() }
            val previews = post.attachments.filter { it.canPreview() }

            if (images.isNotEmpty()) {
                val single = images.size == 1
                Row(
                    Modifier.fillMaxWidth().then(
                        if (single) Modifier else Modifier.horizontalScroll(rememberScrollState())
                    ),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    images.forEach { img ->
                        ImageThumb(
                            att = img,
                            loadFile = loadFile,
                            modifier = if (single) Modifier.fillMaxWidth().height(180.dp) else Modifier.size(110.dp),
                            onClick = { onPreview(previews, previews.indexOf(img)) }
                        )
                    }
                }
            }

            post.attachments.filter { !it.isImage() }.forEach { att ->
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            if (att.isPdf()) onPreview(previews, previews.indexOf(att)) else onOpenAttachment(att)
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(attachmentIcon(att.mime), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(
                            att.name,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            formatBytes(att.size) + if (att.isPdf()) " · Vorschau" else " · öffnet in anderer App",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (busyAttachmentId == att.id) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { onSaveAttachment(att) }, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Outlined.Download, "In Downloads speichern", Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Delete vote status
            if (votes != null && votes.count > 0) {
                Text(
                    "Löschung: ${votes.count} von ${votes.needed} Stimmen",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            // Replies / Thread
            val visibleReplies = replies.filter { !it.hidden || it.author?.mine == true }
            if (visibleReplies.isNotEmpty()) {
                var repliesExpanded by remember(post.id, visibleReplies.size) {
                    mutableStateOf(visibleReplies.size <= 2)
                }
                val displayedReplies = if (repliesExpanded) visibleReplies else visibleReplies.takeLast(2)

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Antworten (${visibleReplies.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (visibleReplies.size > 2) {
                            TextButton(
                                onClick = { repliesExpanded = !repliesExpanded },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    if (repliesExpanded) "Weniger anzeigen"
                                    else "Alle ${visibleReplies.size} Antworten",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }

                    displayedReplies.forEach { reply ->
                        ReplyItemCard(
                            reply = reply,
                            busyAttachmentId = busyAttachmentId,
                            onDelete = { onDelete(reply) },
                            onReport = { onReport(reply) },
                            onVote = { vote -> onVote(reply.id, vote) },
                            onOpenAttachment = onOpenAttachment,
                            onSaveAttachment = onSaveAttachment,
                            loadFile = loadFile,
                            onPreview = onPreview
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            // Footer: author + Reply button + "Erledigt" tick
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "von ${post.author?.nickname.orEmpty()}" + if (post.openEdit) " · offen zum Ergänzen" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    post.lastEditedBy?.let {
                        Text(
                            "zuletzt bearbeitet von $it",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                TextButton(
                    onClick = onReply,
                    modifier = Modifier.testTag("board_reply_button_${post.id}"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(
                        Icons.Outlined.ChatBubbleOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Antworten", style = MaterialTheme.typography.labelMedium)
                }
                if (over) {
                    Text(
                        "Vorbei",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clickable { onToggleDone(!done) }
                            .padding(start = 4.dp)
                    ) {
                        Text("Erledigt", style = MaterialTheme.typography.labelMedium)
                        Checkbox(
                            checked = done,
                            onCheckedChange = onToggleDone,
                            modifier = Modifier.testTag("board_done_checkbox_${post.id}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplyItemCard(
    reply: BoardPost,
    busyAttachmentId: String?,
    onDelete: () -> Unit,
    onReport: () -> Unit,
    onVote: (Boolean) -> Unit,
    onOpenAttachment: (BoardAttachment) -> Unit,
    onSaveAttachment: (BoardAttachment) -> Unit,
    loadFile: suspend (BoardAttachment) -> File?,
    onPreview: (List<BoardAttachment>, Int) -> Unit
) {
    val mine = reply.author?.mine == true
    val cleanBody = remember(reply.id, reply.body) { BoardReplyHelper.cleanReplyBody(reply) }
    val timeText = remember(reply.createdAt) { formatReplyTimestamp(reply.createdAt) }
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("board_reply_item_${reply.id}"),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Outlined.SubdirectoryArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = buildString {
                        append(reply.author?.nickname.orEmpty().ifBlank { "Mitschüler" })
                        if (timeText.isNotBlank()) append(" · $timeText")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(
                        onClick = { menuOpen = true },
                        modifier = Modifier.testTag("board_reply_menu_${reply.id}")
                    ) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "Antwort-Optionen",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        if (mine) {
                            DropdownMenuItem(
                                text = { Text("Löschen") },
                                leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                onClick = { menuOpen = false; onDelete() }
                            )
                        } else {
                            val votes = reply.deleteVotes
                            DropdownMenuItem(
                                text = { Text(if (votes?.mine == true) "Stimme zurückziehen" else "Für Löschen stimmen") },
                                leadingIcon = { Icon(Icons.Outlined.HowToVote, null) },
                                onClick = { menuOpen = false; onVote(votes?.mine != true) }
                            )
                            DropdownMenuItem(
                                text = { Text("Melden") },
                                leadingIcon = { Icon(Icons.Outlined.Flag, null) },
                                onClick = { menuOpen = false; onReport() }
                            )
                        }
                    }
                }
            }

            if (cleanBody.isNotBlank()) {
                LinkifiedText(
                    text = cleanBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            val images = reply.attachments.filter { it.isImage() }
            val previews = reply.attachments.filter { it.canPreview() }
            if (images.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    images.forEach { img ->
                        ImageThumb(
                            att = img,
                            loadFile = loadFile,
                            modifier = Modifier.size(92.dp),
                            onClick = { onPreview(previews, previews.indexOf(img)) }
                        )
                    }
                }
            }

            reply.attachments.filter { !it.isImage() }.forEach { att ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (att.isPdf()) onPreview(previews, previews.indexOf(att)) else onOpenAttachment(att)
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(attachmentIcon(att.mime), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = att.name,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (busyAttachmentId == att.id) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = { onSaveAttachment(att) }) {
                            Icon(Icons.Outlined.Download, "In Downloads speichern", Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun formatReplyTimestamp(iso: String): String {
    if (iso.isBlank()) return ""
    return runCatching {
        val local = Instant.parse(iso).atZone(java.time.ZoneId.systemDefault())
        local.format(DateTimeFormatter.ofPattern("dd.MM., HH:mm", Locale.GERMAN))
    }.getOrDefault("")
}

// =============================================================
// STORAGE SHEET
// =============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StorageSheet(
    storage: StorageResponse?,
    loading: Boolean,
    onDismiss: () -> Unit,
    onVote: (String, Boolean) -> Unit,
    onDelete: (StorageItem) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Speicher aufräumen", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)

            if (storage == null) {
                if (loading) CircularProgressIndicator() else Text("Keine Daten.")
            } else {
                LinearProgressIndicator(
                    progress = { (storage.usedBytes.toFloat() / storage.quotaBytes.coerceAtLeast(1)).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "${formatBytes(storage.usedBytes)} von ${formatBytes(storage.quotaBytes)} belegt",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Fremde Beiträge werden gelöscht, sobald genug Mitschüler dafür stimmen.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (storage.items.isEmpty()) {
                    Text("Keine Beiträge mit Dateien.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(storage.items, key = { it.postId }) { item ->
                            val mine = item.author?.mine == true
                            val votes = item.deleteVotes
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        listOfNotNull(item.subject?.takeIf { it.isNotBlank() }, item.title)
                                            .joinToString(" · "),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${formatBytes(item.size)} · von ${item.author?.nickname.orEmpty()}" +
                                            (votes?.takeIf { it.count > 0 }?.let { " · ${it.count} von ${it.needed} Stimmen" } ?: ""),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (mine) {
                                    TextButton(onClick = { onDelete(item) }) { Text("Löschen") }
                                } else {
                                    OutlinedButton(onClick = { onVote(item.postId, votes?.mine != true) }) {
                                        Text(if (votes?.mine == true) "Zurückziehen" else "Löschen")
                                    }
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                    }
                }
            }
        }
    }
}

// =============================================================
// DIALOGS
// =============================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PostEditorDialog(
    editing: BoardPost?,
    subjects: List<String>,
    busy: Boolean,
    pending: List<PendingFile>,
    embedded: Boolean,
    onPick: (List<Uri>, Int) -> Unit,
    onRemovePending: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: (PostDraft) -> Unit
) {
    val isAuthor = editing == null || editing.author?.mine == true
    val existing = editing?.attachments.orEmpty()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    var type by remember { mutableStateOf(editing?.type ?: "HOMEWORK") }
    var subject by remember { mutableStateOf(editing?.subject.orEmpty()) }
    var title by remember { mutableStateOf(editing?.title.orEmpty()) }
    var body by remember { mutableStateOf(editing?.body.orEmpty()) }
    var dueDate by remember { mutableStateOf(editing?.dueDate) }
    var openEdit by remember { mutableStateOf(editing?.openEdit ?: false) }
    var keep by remember { mutableStateOf(existing.map { it.id }.toSet()) }
    var showPicker by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onPick(uris, keep.size)
    }

    val attachmentIds = existing.filter { it.id in keep }.map { it.id } +
        pending.filter { it.status == UploadStatus.DONE }.mapNotNull { it.fileId }
    val uploading = pending.any { it.status == UploadStatus.UPLOADING }
    val canSave = title.trim().isNotEmpty() && !busy && !uploading &&
        (type != "FILE" || attachmentIds.isEmpty().not())

    BackHandler {
        dismissKeyboard()
        when {
            showPicker -> showPicker = false
            !busy -> onDismiss()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                contentWindowInsets = if (embedded) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
                topBar = {
                    TopAppBar(
                        windowInsets = if (embedded) WindowInsets(0) else TopAppBarDefaults.windowInsets,
                        title = {
                            Text(
                                text = if (editing == null) "Neuer Beitrag" else "Beitrag bearbeiten",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        navigationIcon = {
                            IconButton(
                                enabled = !busy,
                                onClick = {
                                    dismissKeyboard()
                                    onDismiss()
                                }
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = "Abbrechen")
                            }
                        },
                        actions = {
                            FilledTonalButton(
                                enabled = canSave,
                                onClick = {
                                    dismissKeyboard()
                                    onSave(PostDraft(type, subject, title, body, dueDate, openEdit, attachmentIds))
                                },
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                else Text("Speichern")
                            }
                        }
                    )
                }
            ) { padding ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isAuthor) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(TYPES) { (t, label) ->
                                FilterChip(type == t, { type = t }, { Text(label) })
                            }
                        }
                    }

                    OutlinedTextField(
                        value = subject, onValueChange = { if (it.length <= 40) subject = it },
                        label = { Text("Fach") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    if (subjects.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(subjects) { s ->
                                FilterChip(subject == s, { subject = if (subject == s) "" else s }, { Text(s) })
                            }
                        }
                    }

                    OutlinedTextField(
                        value = title, onValueChange = { if (it.length <= 120) title = it },
                        label = { Text("Titel (z. B. Aufgabe 3 + 4)") }, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = body, onValueChange = { if (it.length <= 4000) body = it },
                        label = { Text("Beschreibung (optional)") }, minLines = 3, modifier = Modifier.fillMaxWidth()
                    )

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            dismissKeyboard()
                            showPicker = true
                        }) {
                            Icon(Icons.Outlined.Event, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                dueDate?.let { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("EEE, dd.MM.yyyy", Locale.GERMAN)) }
                                    ?: "Fällig am …"
                            )
                        }
                        if (dueDate != null) {
                            IconButton(onClick = { dueDate = null }) { Icon(Icons.Outlined.Close, "Datum entfernen") }
                        }
                    }

                    // ── Attachments ──────────────────────────────
                    Text("Anhänge (${attachmentIds.size}/$MAX_ATTACHMENTS)", style = MaterialTheme.typography.labelLarge)

                    existing.forEach { att ->
                        val kept = att.id in keep
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(attachmentIcon(att.mime), null, Modifier.size(18.dp))
                            Text(
                                att.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                textDecoration = if (kept) TextDecoration.None else TextDecoration.LineThrough
                            )
                            if (isAuthor) {
                                TextButton(onClick = { keep = if (kept) keep - att.id else keep + att.id }) {
                                    Text(if (kept) "Entfernen" else "Behalten")
                                }
                            }
                        }
                    }

                    pending.forEach { p ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            when (p.status) {
                                UploadStatus.UPLOADING -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                UploadStatus.DONE -> Icon(
                                    Icons.Outlined.CheckCircle, null, Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                UploadStatus.ERROR -> Icon(
                                    Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    p.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                p.error?.let {
                                    Text(
                                        it, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            IconButton(onClick = { onRemovePending(p.localId) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.Close, "Entfernen", Modifier.size(16.dp))
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { launcher.launch(PICK_TYPES) },
                        enabled = attachmentIds.size + pending.count { it.status != UploadStatus.DONE } < MAX_ATTACHMENTS
                    ) {
                        Icon(Icons.Outlined.AttachFile, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Datei anhängen")
                    }
                    Text(
                        "Fotos, PDF, Word, Excel, PowerPoint · max. 10 MB pro Datei",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (type == "FILE" && attachmentIds.isEmpty()) {
                        Text(
                            "Ein Datei-Beitrag braucht mindestens einen Anhang.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error
                        )
                    }

                    if (isAuthor) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Andere dürfen ergänzen", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "Text und Datum ändern, Dateien hinzufügen. Löschen darfst nur du.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = openEdit, onCheckedChange = { openEdit = it })
                        }
                    }
                }
            }

            if (showPicker) {
                val state = rememberDatePickerState(
                    initialSelectedDateMillis = dueDate?.let {
                        runCatching { LocalDate.parse(it).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }.getOrNull()
                    }
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            dismissKeyboard()
                            showPicker = false
                        }
                        .padding(horizontal = 12.dp, vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        tonalElevation = 6.dp,
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .widthIn(max = 400.dp)
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {}
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 12.dp)
                        ) {
                            DatePicker(
                                state = state,
                                showModeToggle = false
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(onClick = {
                                    dismissKeyboard()
                                    showPicker = false
                                }) { Text("Abbrechen") }
                                Spacer(Modifier.width(8.dp))
                                TextButton(onClick = {
                                    dismissKeyboard()
                                    state.selectedDateMillis?.let { ms ->
                                        dueDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                                    }
                                    showPicker = false
                                }) { Text("OK") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReplyComposerOverlay(
    parent: BoardPost,
    busy: Boolean,
    pending: List<PendingFile>,
    embedded: Boolean,
    onPick: (List<Uri>) -> Unit,
    onRemovePending: (String) -> Unit,
    onDismiss: () -> Unit,
    onSend: (String, List<String>) -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    fun dismissKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    var replyText by remember(parent.id) { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onPick(uris)
    }

    val attachmentIds = pending.filter { it.status == UploadStatus.DONE }.mapNotNull { it.fileId }
    val uploading = pending.any { it.status == UploadStatus.UPLOADING }
    val canSend = (replyText.trim().isNotEmpty() || attachmentIds.isNotEmpty()) && !busy && !uploading

    BackHandler {
        dismissKeyboard()
        if (!busy) onDismiss()
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
            contentWindowInsets = if (embedded) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
            topBar = {
                TopAppBar(
                    windowInsets = if (embedded) WindowInsets(0) else TopAppBarDefaults.windowInsets,
                    title = { Text("Antwort schreiben", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(
                            enabled = !busy,
                            onClick = {
                                dismissKeyboard()
                                onDismiss()
                            }
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = "Abbrechen")
                        }
                    },
                    actions = {
                        FilledTonalButton(
                            enabled = canSend,
                            onClick = {
                                dismissKeyboard()
                                onSend(replyText, attachmentIds)
                            },
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .testTag("board_reply_send_button")
                        ) {
                            if (busy) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            } else {
                                Text("Senden")
                            }
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = listOfNotNull(parent.subject?.takeIf { it.isNotBlank() }, parent.title)
                                .joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (!parent.body.isNullOrBlank()) {
                            Text(
                                text = parent.body,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = replyText,
                    onValueChange = { if (it.length <= 3900) replyText = it },
                    label = { Text("Deine Antwort (z. B. Buchseiten oder Erklärung)") },
                    minLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("board_reply_text_input")
                )

                Text(
                    "Bilder oder Dateien (${attachmentIds.size}/$MAX_ATTACHMENTS)",
                    style = MaterialTheme.typography.labelLarge
                )

                pending.forEach { p ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (p.status) {
                            UploadStatus.UPLOADING -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            UploadStatus.DONE -> Icon(
                                Icons.Outlined.CheckCircle, null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            UploadStatus.ERROR -> Icon(
                                Icons.Outlined.ErrorOutline, null, Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                p.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall
                            )
                            p.error?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        IconButton(onClick = { onRemovePending(p.localId) }) {
                            Icon(Icons.Outlined.Close, "Entfernen", Modifier.size(16.dp))
                        }
                    }
                }

                OutlinedButton(
                    onClick = { launcher.launch(PICK_TYPES) },
                    enabled = attachmentIds.size + pending.count { it.status != UploadStatus.DONE } < MAX_ATTACHMENTS,
                    modifier = Modifier.testTag("board_reply_attach_button")
                ) {
                    Icon(Icons.Outlined.AttachFile, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Foto oder Datei anhängen")
                }

                Text(
                    "Zum Beispiel ein Foto vom Lösungsweg, eine Buchseite oder eine PDF · max. 10 MB pro Datei",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun InfoState(
    @DrawableRes imageRes: Int? = null,
    icon: ImageVector? = null,
    title: String,
    message: String
) {
    Column(
        Modifier.fillMaxWidth().padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (imageRes != null) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                shadowElevation = 2.dp,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                ),
                modifier = Modifier.size(136.dp)
            ) {
                Image(
                    painter = painterResource(id = imageRes),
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
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            message, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center
        )
    }
}