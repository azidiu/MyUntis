// ═══════════════════════════════════════════════════════════════
// FILE: ui/screens/classreg/ClassRegScreen.kt
// ═══════════════════════════════════════════════════════════════

package com.myuntis.app.ui.screens.classreg

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.notifications.NavRequests
import com.myuntis.app.data.repository.AccountCapabilitiesRepository
import com.myuntis.app.data.repository.CacheKeys
import com.myuntis.app.data.repository.ClassRegRepository
import com.myuntis.app.data.repository.DataCache
import com.myuntis.app.data.repository.SessionManager
import com.myuntis.app.domain.model.ClassDuty
import com.myuntis.app.domain.model.ClassRegEntry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class ClassRegUiState(
    val isLoading: Boolean           = true,
    val isRefreshing: Boolean        = false,
    val entries: List<ClassRegEntry> = emptyList(),
    val error: String?               = null,
    val classServicesSupported: Boolean = false,
    val dutiesLoading: Boolean       = false,
    val dutiesRefreshing: Boolean    = false,
    val dutiesLoaded: Boolean        = false,
    val duties: List<ClassDuty>      = emptyList(),
    val dutiesError: String?         = null,
    val currentPersonId: Int         = 0
)

@HiltViewModel
class ClassRegViewModel @Inject constructor(
    private val repository: ClassRegRepository,
    private val sessionManager: SessionManager,
    private val cache: DataCache,
    private val dataStore: DataStoreManager,
    private val capabilitiesRepository: AccountCapabilitiesRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(ClassRegUiState())
    val uiState: StateFlow<ClassRegUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            dataStore.userProfile.collect { profile ->
                _uiState.update { it.copy(currentPersonId = profile.personId) }
            }
        }
        viewModelScope.launch {
            capabilitiesRepository.capabilities.collect { caps ->
                _uiState.update { it.copy(classServicesSupported = caps.classServicesSupported) }
            }
        }
        cache.get<List<ClassRegEntry>>(CacheKeys.CLASSREG)?.let { list ->
            _uiState.update { it.copy(isLoading = false, entries = list) }
        }
        cache.get<List<ClassDuty>>(CacheKeys.CLASS_SERVICES)?.let { duties ->
            _uiState.update { it.copy(dutiesLoading = false, dutiesLoaded = true, duties = duties) }
        }
        viewModelScope.launch {
            cache.flow<List<ClassRegEntry>>(CacheKeys.CLASSREG).collect { list ->
                if (list != null) _uiState.update {
                    it.copy(isLoading = false, isRefreshing = false, entries = list, error = null)
                }
            }
        }
        viewModelScope.launch {
            cache.flow<List<ClassDuty>>(CacheKeys.CLASS_SERVICES).collect { list ->
                if (list != null) _uiState.update {
                    it.copy(
                        dutiesLoading = false,
                        dutiesRefreshing = false,
                        dutiesLoaded = true,
                        duties = list,
                        dutiesError = null
                    )
                }
            }
        }
        loadInternal(force = false)
    }

    fun load() = loadInternal(force = true)

    fun loadDuties(force: Boolean = false) {
        if (!force && _uiState.value.dutiesLoaded && _uiState.value.dutiesError == null) return
        viewModelScope.launch {
            val hadData = cache.get<List<ClassDuty>>(CacheKeys.CLASS_SERVICES) != null ||
                _uiState.value.duties.isNotEmpty()
            if (force) {
                _uiState.update {
                    it.copy(
                        dutiesRefreshing = true,
                        dutiesLoading = !hadData && it.dutiesError == null,
                        dutiesError = if (hadData) null else it.dutiesError
                    )
                }
            } else if (!hadData) {
                _uiState.update { it.copy(dutiesLoading = true, dutiesError = null) }
            }

            val r = cache.load(CacheKeys.CLASS_SERVICES, CacheKeys.MAX_AGE_MS, force) {
                sessionManager.ensureFresh()
                repository.getClassServices()
            }
            when (r) {
                is NetworkResult.Success -> {
                    _uiState.update {
                        it.copy(
                            dutiesLoading = false,
                            dutiesRefreshing = false,
                            dutiesLoaded = true,
                            duties = r.data,
                            dutiesError = null
                        )
                    }
                }
                is NetworkResult.Error -> {
                    _uiState.update {
                        it.copy(
                            dutiesLoading = false,
                            dutiesRefreshing = false,
                            dutiesLoaded = true,
                            dutiesError = if (hadData) null else r.message
                        )
                    }
                }
                is NetworkResult.Loading -> Unit
            }
        }
    }

    private fun loadInternal(force: Boolean) {
        viewModelScope.launch {
            val hadData = cache.get<List<ClassRegEntry>>(CacheKeys.CLASSREG) != null ||
                _uiState.value.entries.isNotEmpty()
            if (force) {
                _uiState.update {
                    it.copy(
                        isRefreshing = true,
                        isLoading = !hadData && it.error == null,
                        error = if (hadData) null else it.error
                    )
                }
            } else if (!hadData) {
                _uiState.update { it.copy(isLoading = true, error = null) }
            }

            val r = cache.load(CacheKeys.CLASSREG, CacheKeys.MAX_AGE_MS, force) {
                sessionManager.ensureFresh()
                repository.getEntries()
            }
            if (r is NetworkResult.Error) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        error = if (hadData) null else r.message
                    )
                }
            } else {
                _uiState.update { it.copy(isLoading = false, isRefreshing = false, error = null) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClassRegScreen(
    onBack: (() -> Unit)? = null,
    viewModel: ClassRegViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val openDutiesTab by NavRequests.openClassDutiesTab.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(uiState.classServicesSupported) {
        if (!uiState.classServicesSupported && selectedTab != 0) {
            selectedTab = 0
        }
    }

    LaunchedEffect(openDutiesTab, uiState.classServicesSupported) {
        if (openDutiesTab) {
            if (uiState.classServicesSupported) {
                selectedTab = 1
                viewModel.loadDuties(force = false)
            }
            NavRequests.consumeClassDutiesTab()
        }
    }

    LaunchedEffect(selectedTab, uiState.classServicesSupported) {
        if (selectedTab == 1 && uiState.classServicesSupported) {
            viewModel.loadDuties(force = false)
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text("Klassenbuch", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("classreg_back_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück")
                            }
                        }
                    }
                )
                if (uiState.classServicesSupported) {
                    PrimaryTabRow(selectedTabIndex = selectedTab) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            text = { Text("Einträge") },
                            modifier = Modifier.testTag("classreg_tab_entries")
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("Klassendienste") },
                            modifier = Modifier.testTag("classreg_tab_duties")
                        )
                    }
                }
            }
        }
    ) { padding ->
        if (selectedTab == 0) {
            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = viewModel::load,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isTablet = maxWidth >= 600.dp

                    when {
                        uiState.isLoading -> {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        }
                        uiState.error != null -> {
                            ClassRegErrorBox(
                                message = uiState.error!!,
                                minHeight = maxHeight,
                                onRetry = viewModel::load
                            )
                        }
                        uiState.entries.isEmpty() -> {
                            ClassRegEmptyBox(
                                title = "Keine Einträge",
                                subtitle = "Für das aktuelle Schuljahr liegen keine Klassenbucheinträge vor.",
                                minHeight = maxHeight
                            )
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (isTablet) {
                                    val rows = uiState.entries.chunked(2)
                                    items(rows, key = { row -> row.joinToString("_") { it.id.toString() } }) { row ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            row.forEach { entry ->
                                                Box(modifier = Modifier.weight(1f)) {
                                                    ClassRegEntryCard(entry)
                                                }
                                            }
                                            if (row.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                } else {
                                    items(uiState.entries, key = { it.id }) { entry ->
                                        ClassRegEntryCard(entry)
                                    }
                                }
                                item { Spacer(Modifier.height(16.dp)) }
                            }
                        }
                    }
                }
            }
        } else {
            PullToRefreshBox(
                isRefreshing = uiState.dutiesRefreshing,
                onRefresh = { viewModel.loadDuties(force = true) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isTablet = maxWidth >= 600.dp

                    when {
                        uiState.dutiesLoading -> {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        }
                        uiState.dutiesError != null -> {
                            ClassRegErrorBox(
                                message = uiState.dutiesError!!,
                                minHeight = maxHeight,
                                onRetry = { viewModel.loadDuties(force = true) }
                            )
                        }
                        uiState.duties.isEmpty() -> {
                            ClassRegEmptyBox(
                                title = "Keine Klassendienste",
                                subtitle = "Für deine Klasse sind aktuell keine Dienste eingetragen.",
                                minHeight = maxHeight
                            )
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (isTablet) {
                                    val rows = uiState.duties.chunked(2)
                                    items(rows, key = { row -> row.joinToString("_") { "${it.id}_${it.personId}" } }) { row ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            row.forEach { duty ->
                                                Box(modifier = Modifier.weight(1f)) {
                                                    ClassDutyCard(
                                                        duty = duty,
                                                        isOwn = uiState.currentPersonId > 0 && duty.personId == uiState.currentPersonId
                                                    )
                                                }
                                            }
                                            if (row.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                } else {
                                    items(uiState.duties, key = { "${it.id}_${it.personId}_${it.dutyLabel}" }) { duty ->
                                        ClassDutyCard(
                                            duty = duty,
                                            isOwn = uiState.currentPersonId > 0 && duty.personId == uiState.currentPersonId
                                        )
                                    }
                                }
                                item { Spacer(Modifier.height(16.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassRegErrorBox(
    message: String,
    minHeight: androidx.compose.ui.unit.Dp,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Outlined.WifiOff, null, Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(0.5f)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            message,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text("Erneut versuchen") }
    }
}

@Composable
private fun ClassRegEmptyBox(
    title: String,
    subtitle: String,
    minHeight: androidx.compose.ui.unit.Dp
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.size(80.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.AutoMirrored.Outlined.MenuBook,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(38.dp)
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ClassDutyCard(duty: ClassDuty, isOwn: Boolean) {
    val accent = if (isOwn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    val container = if (isOwn) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("classreg_duty_card_${duty.id}"),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = container),
        border = BorderStroke(
            width = if (isOwn) 1.5.dp else 1.dp,
            color = if (isOwn) accent.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = accent.copy(alpha = 0.14f),
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (isOwn) Icons.Outlined.VerifiedUser else Icons.Outlined.Badge,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = duty.dutyLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = duty.fullName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (isOwn) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = accent.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = "Dein Dienst",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                }
            }
        }
    }
}

@Composable
private fun ClassRegEntryCard(entry: ClassRegEntry) {
    val fmt = DateTimeFormatter.ofPattern("EEE, dd. MMM yyyy", Locale.GERMAN)
    var expanded by remember { mutableStateOf(false) }

    val dotColor = if (entry.isPersonal) Color(0xFFE65100) else MaterialTheme.colorScheme.primary
    val label    = if (entry.isPersonal) "Persönlich" else "Klasse"

    val surface = MaterialTheme.colorScheme.surface
    val cardColor = if (entry.isPersonal)
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.15f).compositeOver(surface)
    else
        surface

    Card(
        modifier  = Modifier
            .fillMaxWidth()
            .testTag("classreg_card_${entry.id}")
            .clickable { expanded = !expanded },
        shape     = RoundedCornerShape(14.dp),
        colors    = CardDefaults.cardColors(containerColor = cardColor),
        border    = BorderStroke(
            1.dp,
            if (entry.isPersonal) Color(0xFFE65100).copy(alpha = 0.3f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        entry.subjectName,
                        style      = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines   = 1
                    )
                    Text(
                        "${entry.date.format(fmt).replaceFirstChar { it.uppercaseChar() }} · ${entry.time.toString().take(5)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = dotColor.copy(alpha = 0.12f)
                ) {
                    Text(
                        label,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style    = MaterialTheme.typography.labelSmall,
                        color    = dotColor,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Icon(
                    if (expanded) Icons.Outlined.KeyboardArrowUp
                    else Icons.Outlined.KeyboardArrowDown,
                    null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded) {
                HorizontalDivider(
                    modifier  = Modifier.padding(horizontal = 14.dp),
                    color     = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (entry.text.isNotBlank()) {
                        Text(
                            entry.text,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (entry.teacherName.isNotBlank()) {
                        DetailRow("Lehrer", entry.teacherName)
                    }
                    if (entry.category.isNotBlank()) {
                        DetailRow("Kategorie", entry.category)
                    }
                    if (entry.reason.isNotBlank() && entry.reason != entry.category) {
                        DetailRow("Grund", entry.reason)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "$label:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp)
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}