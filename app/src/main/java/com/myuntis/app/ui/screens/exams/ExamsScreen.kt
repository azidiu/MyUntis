package com.myuntis.app.ui.screens.exams

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.R
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.repository.CacheKeys
import com.myuntis.app.data.repository.DataCache
import com.myuntis.app.data.repository.ExamRepository
import com.myuntis.app.data.repository.SessionManager
import com.myuntis.app.domain.model.Exam
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class ExamsUiState(
    val isLoading: Boolean    = true,
    val isRefreshing: Boolean = false,
    val exams: List<Exam>     = emptyList(),
    val error: String?        = null
) {
    val pastExams: List<Exam>   get() = exams.filter { it.isPast }
    val futureExams: List<Exam> get() = exams.filter { !it.isPast }
}

@HiltViewModel
class ExamsViewModel @Inject constructor(
    private val repository: ExamRepository,
    private val sessionManager: SessionManager,
    private val cache: DataCache
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExamsUiState())
    val uiState: StateFlow<ExamsUiState> = _uiState.asStateFlow()

    init {
        cache.get<List<Exam>>(CacheKeys.EXAMS)?.let { list ->
            _uiState.update { it.copy(isLoading = false, exams = list) }
        }
        viewModelScope.launch {
            cache.flow<List<Exam>>(CacheKeys.EXAMS).collect { list ->
                if (list != null) _uiState.update {
                    it.copy(isLoading = false, isRefreshing = false, exams = list, error = null)
                }
            }
        }
        loadInternal(force = false)
    }

    fun load() = loadInternal(force = true)

    private fun loadInternal(force: Boolean) {
        viewModelScope.launch {
            val hadData = cache.get<List<Exam>>(CacheKeys.EXAMS) != null ||
                _uiState.value.exams.isNotEmpty()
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

            val r = cache.load(CacheKeys.EXAMS, CacheKeys.MAX_AGE_MS, force) {
                sessionManager.ensureFresh()
                repository.getExams()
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
fun ExamsScreen(
    onBack: (() -> Unit)? = null,
    viewModel: ExamsViewModel = hiltViewModel()
) {
    val uiState   by viewModel.uiState.collectAsState()
    val listState = rememberLazyListState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Prüfungen", fontWeight = FontWeight.Bold)
                        if (uiState.exams.isNotEmpty()) {
                            Text(
                                "${uiState.futureExams.size} kommend · ${uiState.pastExams.size} vergangen",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("exams_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück")
                        }
                    }
                }
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = viewModel::load,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isTablet = maxWidth >= 600.dp

                LaunchedEffect(uiState.exams, isTablet) {
                    if (uiState.exams.isNotEmpty()) {
                        val pastCount = if (isTablet) uiState.pastExams.chunked(2).size else uiState.pastExams.size
                        val targetIndex = if (uiState.pastExams.isNotEmpty()) pastCount + 1 else 0
                        listState.scrollToItem(targetIndex.coerceAtLeast(0))
                    }
                }

                when {
                    uiState.isLoading -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                    uiState.error != null -> {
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
                                Icons.Outlined.WifiOff, null, Modifier.size(48.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(0.5f)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(uiState.error!!, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = viewModel::load) { Text("Erneut versuchen") }
                        }
                    }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (uiState.pastExams.isNotEmpty()) {
                            item {
                                SectionDivider(
                                    label = "Vergangene Prüfungen",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(0.6f)
                                )
                            }
                            if (isTablet) {
                                val rows = uiState.pastExams.chunked(2)
                                itemsIndexed(
                                    items = rows,
                                    key = { i, row -> "past_row_${i}_${row.first().id}" }
                                ) { _, row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        row.forEach { exam ->
                                            Box(modifier = Modifier.weight(1f)) {
                                                ExamCard(exam = exam, dimmed = true)
                                            }
                                        }
                                        if (row.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = uiState.pastExams,
                                    key   = { i, e -> "past_${e.id}_$i" }
                                ) { _, exam ->
                                    ExamCard(exam = exam, dimmed = true)
                                }
                            }
                        }

                        item {
                            SectionDivider(
                                label = "Aktuelle & kommende Prüfungen",
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        if (uiState.futureExams.isEmpty()) {
                            item {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(22.dp),
                                        shadowElevation = 2.dp,
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                                        ),
                                        modifier = Modifier.size(128.dp)
                                    ) {
                                        Image(
                                            painter = painterResource(id = R.drawable.img_empty_tasks),
                                            contentDescription = "Keine aktuellen Prüfungen",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Keine aktuellen Prüfungen",
                                        style      = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "Keine weiteren Prüfungen eingetragen.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        } else if (isTablet) {
                            val rows = uiState.futureExams.chunked(2)
                            itemsIndexed(
                                items = rows,
                                key = { i, row -> "future_row_${i}_${row.first().id}" }
                            ) { _, row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    row.forEach { exam ->
                                        Box(modifier = Modifier.weight(1f)) {
                                            ExamCard(exam = exam, dimmed = false)
                                        }
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = uiState.futureExams,
                                key   = { i, e -> "future_${e.id}_$i" }
                            ) { _, exam ->
                                ExamCard(exam = exam, dimmed = false)
                            }
                        }

                        item { Spacer(Modifier.height(24.dp)) }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun SectionDivider(label: String, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = color.copy(alpha = 0.3f))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.Bold
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = color.copy(alpha = 0.3f))
    }
}

@Composable
private fun ExamCard(exam: Exam, dimmed: Boolean) {
    val dateFmt = DateTimeFormatter.ofPattern("EEE, dd. MMM yyyy", Locale.GERMAN)
    var expanded by remember { mutableStateOf(false) }

    val alpha     = if (dimmed) 0.55f else 1f
    val today     = LocalDate.now()
    val isToday   = exam.date == today
    val isSoon    = !exam.isPast && exam.date <= today.plusDays(3)
    val accentColor = when {
        dimmed    -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
        isToday   -> MaterialTheme.colorScheme.error
        isSoon    -> Color(0xFFE65100)
        else      -> MaterialTheme.colorScheme.primary
    }

    val surface = MaterialTheme.colorScheme.surface
    val cardColor = if (isToday && !dimmed)
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.2f).compositeOver(surface)
    else
        surface

    Card(
        modifier  = Modifier
            .fillMaxWidth()
            .testTag("exam_card_${exam.id}")
            .clickable { expanded = !expanded },
        shape     = RoundedCornerShape(14.dp),
        colors    = CardDefaults.cardColors(containerColor = cardColor),
        border    = BorderStroke(
            1.dp,
            if (isToday && !dimmed) MaterialTheme.colorScheme.error.copy(alpha = 0.3f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        elevation = CardDefaults.cardElevation(if (dimmed) 0.dp else 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(accentColor.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        exam.subject.take(4),
                        style      = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color      = accentColor,
                        fontSize   = if (exam.subject.length <= 2) 14.sp else 9.sp
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        exam.date.format(dateFmt).replaceFirstChar { it.uppercaseChar() },
                        style      = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color      = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)
                    )
                    Text(
                        "${exam.startTime.toString().take(5)} – ${exam.endTime.toString().take(5)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
                    )
                }

                if (exam.grade.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = accentColor.copy(alpha = 0.12f)
                    ) {
                        Text(
                            exam.grade,
                            modifier   = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style      = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color      = accentColor
                        )
                    }
                }

                if (isToday && !dimmed) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
                    ) {
                        Text(
                            "Heute",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Icon(
                    if (expanded) Icons.Outlined.KeyboardArrowUp
                    else Icons.Outlined.KeyboardArrowDown,
                    null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)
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
                    if (exam.name.isNotBlank()) {
                        Text(
                            exam.name,
                            style      = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (exam.description.isNotBlank() && exam.description != exam.name) {
                        Text(
                            exam.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (exam.teachers.isNotEmpty()) {
                        ExamDetailRow("Lehrer", exam.teachers.joinToString(", "))
                    }
                    if (exam.rooms.isNotEmpty()) {
                        ExamDetailRow("Raum", exam.rooms.joinToString(", "))
                    }
                    if (exam.grade.isNotBlank()) {
                        ExamDetailRow("Note", exam.grade)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExamDetailRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "$label:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(60.dp)
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}