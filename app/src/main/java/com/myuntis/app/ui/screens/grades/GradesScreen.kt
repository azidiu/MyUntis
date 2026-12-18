package com.myuntis.app.ui.screens.grades

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.myuntis.app.R
import com.myuntis.app.data.notifications.NavRequests
import com.myuntis.app.domain.model.Absence
import com.myuntis.app.domain.model.AbsenceBreakdown
import com.myuntis.app.domain.model.AbsenceDayGroup
import com.myuntis.app.domain.model.AbsenceLessonBreakdown
import com.myuntis.app.domain.model.AbsenceStatistics
import com.myuntis.app.domain.model.AbsenceSubjectSummary
import com.myuntis.app.domain.model.GradeEntry
import com.myuntis.app.domain.model.GradeSubjectSort
import com.myuntis.app.domain.model.SubjectWithGrades
import com.myuntis.app.ui.components.InAppAttachmentViewer
import com.myuntis.app.ui.components.LoadedPreviewFile
import com.myuntis.app.ui.components.PreviewItem
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

// =============================================================
// GRADE COLOR
// =============================================================
@Composable
private fun isDarkTheme(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

@Composable
private fun gradeColor(v: Float): Color {
    val dark = isDarkTheme()
    return when (v.roundToInt()) {
        in Int.MIN_VALUE..5 -> if (dark) Color(0xFFFF4444) else Color(0xFFD32F2F)
        6                   -> if (dark) Color(0xFFFF8800) else Color(0xFFE65100)
        7                   -> if (dark) Color(0xFFFFCC00) else Color(0xFFB88600)
        8                   -> if (dark) Color(0xFF00FF88) else Color(0xFF2E9E4F)
        9                   -> if (dark) Color(0xFF44FF88) else Color(0xFF1B7F3B)
        else                -> if (dark) Color(0xFF00D4FF) else Color(0xFF0088A3)
    }
}

@Composable
private fun gradeBucketColors(): List<Color> = (4..10).map { gradeColor(it.toFloat()) }

// =============================================================
// MAIN SCREEN
// =============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradesScreen(viewModel: GradesViewModel = hiltViewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val openAbsencesTab by NavRequests.openAbsencesTab.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var previewPdfFile by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(openAbsencesTab) {
        if (openAbsencesTab) {
            viewModel.closeDetail()
            viewModel.setTab(GradesTab.ABSENCES)
            NavRequests.consumeAbsencesTab()
        }
    }

    LaunchedEffect(uiState.absenceActionMessage) {
        uiState.absenceActionMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearActionMessage()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is GradesScreenEvent.OpenPdfPreview -> previewPdfFile = event.file
                is GradesScreenEvent.OpenExternalPdf -> {
                    runCatching {
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            event.file
                        )
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/pdf")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(intent)
                    }.onFailure { err ->
                        val msg = if (err is ActivityNotFoundException) {
                            "Keine PDF-App gefunden."
                        } else {
                            "PDF konnte nicht geöffnet werden."
                        }
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            }
        }
    }

    previewPdfFile?.let { pdf ->
        InAppAttachmentViewer(
            items = listOf(PreviewItem("excuse_pdf", pdf.name, "application/pdf")),
            startIndex = 0,
            loadFile = { LoadedPreviewFile(pdf, "application/pdf", pdf.name) },
            onOpenExternal = { _, _ -> viewModel.openPdfExternally(pdf) },
            onSave = { _, _ -> viewModel.savePdfToDownloads(pdf) },
            onDismiss = { previewPdfFile = null }
        )
    }

    uiState.deleteConfirmTarget?.let { target ->
        val fmt = remember { DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN) }
        AlertDialog(
            onDismissRequest = viewModel::dismissDeleteConfirm,
            title = { Text("Abwesenheit löschen?") },
            text = {
                Text(
                    "Soll die gemeldete Abwesenheit am ${target.date.format(fmt)} (${target.startTime.toString().take(5)}–${target.endTime.toString().take(5)}) wirklich gelöscht werden?"
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::confirmDeleteAbsence) {
                    Text("Löschen", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissDeleteConfirm) {
                    Text("Abbrechen")
                }
            }
        )
    }

    // The detail page of one subject replaces the whole screen
    val detail = uiState.detailLessonId?.let { id -> uiState.subjects.firstOrNull { it.lessonId == id } }
    if (detail != null) {
        SubjectDetailScreen(
            subject     = detail,
            uiState     = uiState,
            onBack      = viewModel::closeDetail,
            onAddSim    = { viewModel.addSimGrade(detail.lessonId, it) },
            onRemoveSim = { viewModel.removeSimGrade(detail.lessonId, it) }
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {

            // ── Header ───────────────────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Noten & Fehlstunden",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                if (uiState.absenceActionBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                }
            }

            // ── Main tabs: Register / Fehlstunden ─────────────────
            PrimaryTabRow(selectedTabIndex = uiState.activeTab.ordinal) {
                GradesTab.entries.forEach { tab ->
                    Tab(
                        selected = uiState.activeTab == tab,
                        onClick  = { viewModel.setTab(tab) },
                        modifier = Modifier.testTag("grades_tab_${tab.name.lowercase()}"),
                        text     = { Text(tab.label, fontWeight = if (uiState.activeTab == tab) FontWeight.SemiBold else FontWeight.Normal) }
                    )
                }
            }

            when (uiState.activeTab) {
                GradesTab.GRADES   -> {
                    YearSelector(uiState, viewModel::selectYear)
                    PullToRefreshBox(
                        isRefreshing = uiState.isRefreshingGrades,
                        onRefresh = viewModel::loadGrades,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        GradesContent(uiState, viewModel)
                    }
                }
                GradesTab.ABSENCES -> {
                    PullToRefreshBox(
                        isRefreshing = uiState.isRefreshingAbsences,
                        onRefresh = viewModel::loadAbsences,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        AbsencesContent(uiState, viewModel)
                    }
                }
            }
        }

        uiState.editorState?.let { editor ->
            AbsenceEditorOverlay(
                state = editor,
                reasons = uiState.absenceReasons,
                onUpdate = viewModel::updateEditor,
                onSave = viewModel::saveEditor,
                onDismiss = viewModel::dismissEditor
            )
        }

        uiState.excuseState?.let { excuse ->
            ExcuseMessageOverlay(
                state = excuse,
                onUpdate = viewModel::updateExcuse,
                onSend = viewModel::sendExcuseMessage,
                onDismiss = viewModel::dismissExcuse
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(12.dp)
        )
    }
}

// =============================================================
// YEAR SELECTOR
// =============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun YearSelector(uiState: GradesUiState, onSelect: (Int?) -> Unit) {
    if (uiState.schoolYears.size < 2) return

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsIndexed(uiState.schoolYears) { index, year ->
            val isCurrent = index == 0
            val selected = if (isCurrent)
                uiState.selectedYearId == null || uiState.selectedYearId == year.id
            else
                uiState.selectedYearId == year.id

            FilterChip(
                selected = selected,
                onClick  = { onSelect(if (isCurrent) null else year.id) },
                label    = { Text(year.name) }
            )
        }
    }
}

// =============================================================
// GRADES CONTENT
// =============================================================
@Composable
private fun GradesContent(uiState: GradesUiState, viewModel: GradesViewModel) {
    if (uiState.isLoadingGrades) { ShimmerLoading(); return }
    if (uiState.gradesError != null) { ErrorState(uiState.gradesError, onRetry = viewModel::loadGrades); return }

    Column(modifier = Modifier.fillMaxSize()) {

        // ── Stat cards ───────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StatCard(
                label  = "Realwert",
                value  = "%.2f".format(uiState.realwert),
                color  = gradeColor(uiState.realwert),
                modifier = Modifier.weight(1f)
            )
            StatCard(
                label  = "Zeugnis Ø",
                value  = "%.2f".format(uiState.zeugnisAvg),
                color  = gradeColor(uiState.zeugnisAvg),
                modifier = Modifier.weight(1f)
            )
        }

        if (uiState.hasSim) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Simulation aktiv · ${uiState.simCount} Testnote${if (uiState.simCount == 1) "" else "n"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                TextButton(onClick = viewModel::resetSim) { Text("Zurücksetzen") }
            }
        }

        // ── Sub-tabs: Register / Analyse ─────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .padding(3.dp),
        ) {
            StatsTab.entries.forEach { tab ->
                val selected = uiState.activeStatsTab == tab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { viewModel.setStatsTab(tab) }
                        .background(
                            if (selected) MaterialTheme.colorScheme.surface
                            else Color.Transparent
                        )
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        when (uiState.activeStatsTab) {
            StatsTab.REGISTER -> RegisterTab(uiState, viewModel)
            StatsTab.ANALYSE  -> AnalyseTab(uiState, viewModel::setSubjectSort)
        }
    }
}

// =============================================================
// STAT CARD
// =============================================================
@Composable
private fun StatCard(label: String, value: String, color: Color, modifier: Modifier) {
    Card(
        modifier = modifier,
        shape    = RoundedCornerShape(16.dp),
        colors   = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border   = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = color)
        }
    }
}

// =============================================================
// REGISTER TAB (Responsive 2-column on Tablet)
// =============================================================
private fun fmt1(v: Float) = String.format(Locale.GERMAN, "%.1f", v)
private fun fmt2(v: Float) = String.format(Locale.GERMAN, "%.2f", v)

@Composable
private fun RegisterTab(uiState: GradesUiState, viewModel: GradesViewModel) {
    if (uiState.subjects.isEmpty()) {
        EmptyState(
            imageRes = R.drawable.img_empty_grades,
            title = "Keine Noten",
            message = "Für dieses Schuljahr wurden noch keine Noten eingetragen."
        )
        return
    }
    val allOpen = uiState.subjects.all { it.lessonId in uiState.expanded }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTablet = maxWidth >= 600.dp

        if (isTablet) {
            val rows = uiState.subjects.chunked(2)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { viewModel.setAllExpanded(!allOpen) }) {
                            Text(if (allOpen) "Alle einklappen" else "Alle ausklappen")
                        }
                    }
                }
                items(rows) { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        pair.forEach { subject ->
                            Card(
                                modifier  = Modifier.weight(1f),
                                shape     = RoundedCornerShape(16.dp),
                                colors    = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border    = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                elevation = CardDefaults.cardElevation(1.dp)
                            ) {
                                SubjectPanel(
                                    subject   = subject,
                                    average   = uiState.averageOf(subject),
                                    sim       = uiState.sim[subject.lessonId].orEmpty(),
                                    expanded  = subject.lessonId in uiState.expanded,
                                    onToggle  = { viewModel.toggleExpanded(subject.lessonId) },
                                    onDetails = { viewModel.openDetail(subject.lessonId) }
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { viewModel.setAllExpanded(!allOpen) }) {
                            Text(if (allOpen) "Alle einklappen" else "Alle ausklappen")
                        }
                    }
                }
                item {
                    Card(
                        modifier  = Modifier.fillMaxWidth(),
                        shape     = RoundedCornerShape(16.dp),
                        colors    = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border    = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        elevation = CardDefaults.cardElevation(1.dp)
                    ) {
                        Column {
                            uiState.subjects.forEachIndexed { index, subject ->
                                SubjectPanel(
                                    subject   = subject,
                                    average   = uiState.averageOf(subject),
                                    sim       = uiState.sim[subject.lessonId].orEmpty(),
                                    expanded  = subject.lessonId in uiState.expanded,
                                    onToggle  = { viewModel.toggleExpanded(subject.lessonId) },
                                    onDetails = { viewModel.openDetail(subject.lessonId) }
                                )
                                if (index < uiState.subjects.lastIndex) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun SubjectPanel(
    subject: SubjectWithGrades,
    average: Float,
    sim: List<SimGrade>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onDetails: () -> Unit
) {
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, label = "arrow")
    val dateFmt = DateTimeFormatter.ofPattern("dd.MM.yy")

    Column(Modifier.fillMaxWidth().animateContentSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    subject.subjectShort,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subject.teachers.isNotBlank()) {
                    Text(
                        subject.teachers,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                fmt1(average) + if (sim.isNotEmpty()) " ★" else "",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = gradeColor(average)
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Outlined.KeyboardArrowDown,
                contentDescription = if (expanded) "Einklappen" else "Ausklappen",
                modifier = Modifier.size(22.dp).rotate(arrow),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (expanded) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
            )
            if (subject.finalMarkName.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Zeugnisnote", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(subject.finalMarkName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
            }

            subject.entries.forEach { e ->
                PanelRow(
                    left = e.date.format(dateFmt),
                    text = e.description.ifBlank { e.examType.ifBlank { "Beurteilung" } },
                    value = e.markName,
                    color = gradeColor(e.markValue),
                    italic = true
                )
            }
            sim.forEach { g ->
                PanelRow(
                    left = "★",
                    text = "Testnote",
                    value = g.label,
                    color = gradeColor(g.value),
                    italic = false
                )
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                OutlinedButton(onClick = onDetails) { Text("Details") }
            }
        }
    }
}

@Composable
private fun PanelRow(left: String, text: String, value: String, color: Color, italic: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(left, Modifier.width(62.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text, Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Black, color = color)
    }
}

// =============================================================
// DETAIL PAGE (Responsive 2-column on Tablet)
// =============================================================
@Composable
private fun SubjectDetailScreen(
    subject: SubjectWithGrades,
    uiState: GradesUiState,
    onBack: () -> Unit,
    onAddSim: (String) -> Boolean,
    onRemoveSim: (Int) -> Unit
) {
    BackHandler(onBack = onBack)

    val sim = uiState.sim[subject.lessonId].orEmpty()
    val real = subject.entries.sortedBy { it.date }
    val values = real.map { it.markValue } + sim.map { it.value }
    val avg = if (values.isEmpty()) 0f else values.average().toFloat()
    val avgWithoutSim = if (real.isEmpty()) 0f else real.map { it.markValue }.average().toFloat()
    val positive = values.count { it >= 6f }
    val negative = values.size - positive

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück") }
            Column {
                Text(subject.subjectShort, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (subject.teachers.isNotBlank()) {
                    Text(subject.teachers, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        BoxWithConstraints(Modifier.weight(1f)) {
            val isTablet = maxWidth >= 600.dp

            if (isTablet) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        AverageSummaryCard(avg, avgWithoutSim, sim.size)
                        RatioSummaryCard(positive, negative)
                        TrendSummaryCard(values, real.size)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MeanCalculatorCard(real, sim, onAddSim, onRemoveSim)
                        RescueCalculatorCard(values)
                    }
                }
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AverageSummaryCard(avg, avgWithoutSim, sim.size)
                    RatioSummaryCard(positive, negative)
                    MeanCalculatorCard(real, sim, onAddSim, onRemoveSim)
                    RescueCalculatorCard(values)
                    TrendSummaryCard(values, real.size)
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun AverageSummaryCard(avg: Float, avgWithoutSim: Float, simSize: Int) {
    DetailCard("Durchschnittsnote") {
        Text(fmt2(avg), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = gradeColor(avg))
        if (simSize > 0) {
            Text(
                "inkl. $simSize Testnote${if (simSize == 1) "" else "n"} · ohne: ${fmt2(avgWithoutSim)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun RatioSummaryCard(positive: Int, negative: Int) {
    DetailCard("Notenverhältnis") {
        Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column {
                Text("$positive", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = gradeColor(8f))
                Text("positiv (ab 6)", style = MaterialTheme.typography.labelMedium)
            }
            Column {
                Text("$negative", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black, color = gradeColor(5f))
                Text("negativ (unter 6)", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeanCalculatorCard(
    real: List<GradeEntry>,
    sim: List<SimGrade>,
    onAddSim: (String) -> Boolean,
    onRemoveSim: (Int) -> Unit
) {
    DetailCard("Mittelwert-Rechner") {
        Text(
            "Füge Testnoten hinzu und sieh, wie sich dein Schnitt ändert.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            real.forEach { e -> GradeChip(e.markName, e.markValue, sim = false, onRemove = null) }
            sim.forEachIndexed { i, g ->
                GradeChip(g.label, g.value, sim = true, onRemove = { onRemoveSim(i) })
            }
        }
        GradeInputRow(onAdd = onAddSim)
    }
}

@Composable
private fun RescueCalculatorCard(values: List<Float>) {
    DetailCard("Rettungsrechner") {
        Text(
            "Welche Note brauchst du für deinen Wunsch-Ø?",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        RescueCalculator(current = values)
    }
}

@Composable
private fun TrendSummaryCard(values: List<Float>, realSize: Int) {
    DetailCard("Trend") {
        if (values.size < 2) {
            Text(
                "Für einen Verlauf braucht es mindestens zwei Noten.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            TrendChart(values = values, simFrom = realSize)
        }
    }
}

@Composable
private fun DetailCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier  = Modifier.fillMaxWidth(),
        shape     = RoundedCornerShape(16.dp),
        colors    = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border    = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun GradeChip(label: String, value: Float, sim: Boolean, onRemove: (() -> Unit)?) {
    val color = gradeColor(value)
    val surface = MaterialTheme.colorScheme.surface
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.12f).compositeOver(surface),
        border = BorderStroke(
            1.dp, if (sim) MaterialTheme.colorScheme.primary else color.copy(alpha = 0.5f)
        )
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (sim) Text("★", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Black, color = color)
            if (onRemove != null) {
                Icon(
                    Icons.Outlined.Close, "Entfernen",
                    Modifier.size(16.dp).clickable(onClick = onRemove),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun GradeInputRow(onAdd: (String) -> Boolean) {
    var text by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }

    fun submit() {
        if (text.isBlank()) return
        if (onAdd(text)) { text = ""; invalid = false } else invalid = true
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 6) { text = it; invalid = false } },
                modifier = Modifier.weight(1f),
                label = { Text("z. B. 8, 8+, 7/8") },
                singleLine = true,
                isError = invalid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() })
            )
            Button(onClick = { submit() }) { Text("Hinzufügen") }
        }
        if (invalid) {
            Text(
                "Ungültige Note. Erlaubt: 1 bis 10, zum Beispiel 8, 8+, 8- oder 7/8.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun RescueCalculator(current: List<Float>) {
    var targetText by remember { mutableStateOf("") }
    var countText by remember { mutableStateOf("1") }

    val target = parseGrade(targetText)
    val count = countText.toIntOrNull()?.takeIf { it in 1..20 }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = targetText,
                onValueChange = { if (it.length <= 5) targetText = it },
                modifier = Modifier.weight(1.4f),
                label = { Text("Ziel-Ø (z. B. 9)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Next)
            )
            OutlinedTextField(
                value = countText,
                onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) countText = it },
                modifier = Modifier.weight(1f),
                label = { Text("Noten") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done)
            )
        }

        Text(
            "Aktuell: Ø ${if (current.isEmpty()) "–" else fmt2(current.average().toFloat())} mit ${current.size} Noten",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        when {
            targetText.isBlank() -> {}
            target == null -> Text(
                "Ungültiges Ziel. Erlaubt: 1 bis 10, zum Beispiel 9 oder 8,5.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error
            )
            count == null -> Text(
                "Anzahl der Noten: 1 bis 20.",
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error
            )
            else -> GoalText(goalFor(current, target, count), count)
        }
    }
}

@Composable
private fun TrendChart(values: List<Float>, simFrom: Int) {
    val lineColor = MaterialTheme.colorScheme.primary
    val avgColor  = Color(0xFFE44D25)
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val dotFill   = MaterialTheme.colorScheme.surface
    val running   = values.indices.map { i -> values.take(i + 1).average().toFloat() }

    Row(Modifier.fillMaxWidth().height(180.dp)) {
        Column(
            Modifier.fillMaxHeight().padding(end = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            (10 downTo 4).forEach {
                Text("$it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Canvas(Modifier.weight(1f).fillMaxHeight()) {
            val padY = 8.dp.toPx()
            val padX = 10.dp.toPx()
            val top = padY
            val bottom = size.height - padY
            fun y(v: Float) = bottom - (v.coerceIn(4f, 10f) - 4f) / 6f * (bottom - top)
            fun x(i: Int) = padX + i * (size.width - 2 * padX) / (values.size - 1)

            for (g in 4..10) {
                drawLine(gridColor, Offset(0f, y(g.toFloat())), Offset(size.width, y(g.toFloat())), 1.dp.toPx())
            }

            val gradePath = Path()
            val avgPath = Path()
            values.forEachIndexed { i, v ->
                if (i == 0) { gradePath.moveTo(x(i), y(v)); avgPath.moveTo(x(i), y(running[i])) }
                else { gradePath.lineTo(x(i), y(v)); avgPath.lineTo(x(i), y(running[i])) }
            }
            drawPath(gradePath, lineColor, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            drawPath(
                avgPath, avgColor,
                style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
            )

            values.forEachIndexed { i, v ->
                val center = Offset(x(i), y(v))
                if (i >= simFrom) {
                    drawCircle(dotFill, 5.dp.toPx(), center)
                    drawCircle(lineColor, 5.dp.toPx(), center, style = Stroke(2.dp.toPx()))
                } else {
                    drawCircle(lineColor, 5.dp.toPx(), center)
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(lineColor))
            Text("Note", style = MaterialTheme.typography.labelSmall)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(avgColor))
            Text("Ø bis dahin", style = MaterialTheme.typography.labelSmall)
        }
        if (values.size > simFrom) {
            Text("○ = Testnote", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GoalText(goal: GoalResult, count: Int) {
    val noteWord = if (count == 1) "Note" else "Noten"
    val (text, color) = when (goal) {
        GoalResult.Reached ->
            "Das Ziel ist schon sicher.\nSelbst mit ${count}× Note 4 bleibst du darüber." to gradeColor(8f)
        is GoalResult.Impossible ->
            "Mit $count $noteWord nicht möglich.\nDafür wäre ein Ø von ${"%.2f".format(goal.needed)} nötig " +
                "(höchstens 10). Probier mehr Noten." to MaterialTheme.colorScheme.error
        is GoalResult.Needed ->
            "${count}× mindestens ${goal.label}\n(rechnerisch Ø ${"%.2f".format(goal.needed)})" to
                MaterialTheme.colorScheme.primary
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = color)
}

// =============================================================
// ANALYSE TAB (Responsive 2-column on Tablet)
// =============================================================
@Composable
private fun AnalyseTab(
    uiState: GradesUiState,
    onSortChange: (GradeSubjectSort) -> Unit
) {
    val counts = uiState.gradeCounts
    val total = counts.sumOf { it.second }
    val bucketColors = gradeBucketColors()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTablet = maxWidth >= 600.dp

        if (isTablet) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top
            ) {
                DistributionCard(counts, total, bucketColors, Modifier.weight(1f))
                SubjectAveragesCard(uiState, onSortChange, Modifier.weight(1f))
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                DistributionCard(counts, total, bucketColors, Modifier.fillMaxWidth())
                SubjectAveragesCard(uiState, onSortChange, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun DistributionCard(
    counts: List<Pair<String, Int>>,
    total: Int,
    bucketColors: List<Color>,
    modifier: Modifier
) {
    Card(
        modifier  = modifier,
        shape     = RoundedCornerShape(20.dp),
        colors    = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border    = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Notenverteilung", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            if (total == 0) {
                Text("Keine Noten vorhanden", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                DonutChart(counts = counts, total = total)

                val nonZero = counts.filter { it.second > 0 }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    nonZero.chunked(4).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { (label, cnt) ->
                                val idx = (label.toIntOrNull() ?: 4) - 4
                                val c = if (idx in bucketColors.indices) bucketColors[idx] else Color.Gray
                                Box(
                                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                        .background(c.copy(alpha = 0.12f)).padding(6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(label, style = MaterialTheme.typography.labelSmall, color = c, fontWeight = FontWeight.Bold)
                                        Text("×$cnt", style = MaterialTheme.typography.labelSmall, color = c.copy(alpha = 0.8f))
                                    }
                                }
                            }
                            repeat(4 - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubjectAveragesCard(
    uiState: GradesUiState,
    onSortChange: (GradeSubjectSort) -> Unit,
    modifier: Modifier
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier  = modifier,
        shape     = RoundedCornerShape(20.dp),
        colors    = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border    = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    "Fach-Übersicht",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )

                Box {
                    FilterChip(
                        selected = uiState.subjectSort != GradeSubjectSort.ALPHABETICAL,
                        onClick = { sortMenuExpanded = true },
                        modifier = Modifier.testTag("grades_sort_button"),
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Sort,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(
                                text = uiState.subjectSort.shortLabel,
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    )

                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false }
                    ) {
                        GradeSubjectSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                trailingIcon = if (uiState.subjectSort == option) {
                                    { Icon(Icons.Outlined.Check, contentDescription = null) }
                                } else null,
                                modifier = Modifier.testTag("grades_sort_${option.key}"),
                                onClick = {
                                    sortMenuExpanded = false
                                    onSortChange(option)
                                }
                            )
                        }
                    }
                }
            }

            uiState.sortedSubjectsForOverview.forEach { subject ->
                val avg = uiState.averageOf(subject)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(subject.subjectShort, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(70.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)

                    val fraction = ((avg - 4f) / 6f).coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f))
                    ) {
                        Box(
                            modifier = Modifier.fillMaxHeight().fillMaxWidth(fraction)
                                .clip(RoundedCornerShape(4.dp)).background(gradeColor(avg))
                        )
                    }

                    Text(
                        "%.1f".format(avg),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = gradeColor(avg),
                        modifier = Modifier.width(34.dp),
                        textAlign = TextAlign.End
                    )
                }
            }
        }
    }
}

@Composable
private fun DonutChart(counts: List<Pair<String, Int>>, total: Int) {
    val bucketColors = gradeBucketColors()

    val avgValue = counts
        .filter { it.second > 0 }
        .sumOf { (label, cnt) -> (label.toIntOrNull() ?: 0) * cnt }
        .let { if (total > 0) it.toFloat() / total else 0f }
    val avgText = if (total > 0) "%.1f".format(avgValue) else ""

    Box(modifier = Modifier.size(180.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 38.dp.toPx()
            val radius = (size.minDimension - strokeW) / 2f
            val topLeft = Offset(x = center.x - radius, y = center.y - radius)
            val arcSize = Size(radius * 2, radius * 2)

            var startAngle = -90f
            val gapDeg = 2f

            counts.forEachIndexed { i, (_, cnt) ->
                if (cnt > 0) {
                    val sweep = (cnt.toFloat() / total) * 360f - gapDeg
                    val c = if (i in bucketColors.indices) bucketColors[i] else Color.Gray
                    drawArc(
                        color = c, startAngle = startAngle, sweepAngle = sweep.coerceAtLeast(0f),
                        useCenter = false, topLeft = topLeft, size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Butt)
                    )
                    startAngle += sweep + gapDeg
                }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(avgText, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = gradeColor(avgValue))
            Text("$total Noten", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// =============================================================
// ABSENCES CONTENT (Exact Timetable Evaluation + Tablet 2-col)
// =============================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AbsencesContent(uiState: GradesUiState, viewModel: GradesViewModel) {
    when {
        uiState.isLoadingAbsences -> ShimmerLoading()
        uiState.absencesError != null -> ErrorState(uiState.absencesError, onRetry = viewModel::loadAbsences)
        uiState.absences.isEmpty() -> {
            Column(modifier = Modifier.fillMaxSize()) {
                if (uiState.showCreateAbsence) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(
                            onClick = viewModel::openCreateAbsence,
                            enabled = !uiState.absenceActionBusy,
                            modifier = Modifier.testTag("absence_create_button")
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Abwesenheit melden")
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    EmptyState(
                        imageRes = R.drawable.img_empty_tasks,
                        title = "Keine Fehlstunden",
                        message = "Keine Fehlstunden eingetragen."
                    )
                }
            }
        }
        else -> {
            val dayGroups = uiState.filteredDayGroups
            val subjectSummaries = uiState.filteredSubjectSummaries
            val allSubjectHoursTotal = subjectSummaries.sumOf { it.totalHours }.coerceAtLeast(1)

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isTablet = maxWidth >= 600.dp

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // ── 0) Absence Actions Row (Report / Excuse PDF) ──
                    item {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (uiState.showCreateAbsence) {
                                Button(
                                    onClick = viewModel::openCreateAbsence,
                                    enabled = !uiState.absenceActionBusy,
                                    modifier = Modifier.testTag("absence_create_button")
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Abwesenheit melden")
                                }
                            }
                            FilledTonalButton(
                                onClick = viewModel::downloadExcusePdf,
                                enabled = !uiState.absenceActionBusy && uiState.absences.isNotEmpty(),
                                modifier = Modifier.testTag("absence_pdf_button")
                            ) {
                                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Entschuldigungs-PDF")
                            }
                        }
                    }

                    // ── 1) KPI Summary Cards (Gesamt / Entschuldigt / Offen) ──
                    item {
                        AbsenceKpiSection(
                            stats = uiState.absenceStats,
                            entryCount = uiState.absences.size,
                            usesTimegrid = uiState.usesTimegrid,
                            isTablet = isTablet
                        )
                    }

                    // ── 2) Yearly progress card (Fehlzeiten im Schuljahr) ──
                    if (uiState.weeklyHours > 0) {
                        item {
                            AbsencePercentCard(
                                missedHours = uiState.absenceStats.totalHours,
                                weeklyHours = uiState.weeklyHours,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // ── Subtle timetable sync indicator while fetching past weeks ──
                    if (uiState.isResolvingAbsenceTimetable) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp
                                )
                                Text(
                                    "Stundenplan für Fehltage wird geladen…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }

                    // ── 3) View mode & Status filter toggles ──
                    item {
                        AbsenceFilterControls(
                            viewMode = uiState.absenceViewMode,
                            filter = uiState.absenceFilter,
                            isTablet = isTablet,
                            onViewModeChange = viewModel::setAbsenceViewMode,
                            onFilterChange = viewModel::setAbsenceFilter
                        )
                    }

                    // ── 4) Filtered Content: Nach Tagen / Nach Fächern ──
                    when (uiState.absenceViewMode) {
                        AbsenceViewMode.DAYS -> {
                            if (dayGroups.isEmpty()) {
                                item {
                                    EmptyFilterCard(
                                        when (uiState.absenceFilter) {
                                            AbsenceFilter.UNEXCUSED -> "Keine offenen / unentschuldigten Fehlstunden."
                                            AbsenceFilter.EXCUSED -> "Keine entschuldigten Fehlstunden."
                                            AbsenceFilter.ALL -> "Keine Fehlstunden vorhanden."
                                        }
                                    )
                                }
                            } else if (isTablet) {
                                val rows = dayGroups.chunked(2)
                                items(rows, key = { row -> row.joinToString("_") { it.date.toString() } }) { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        pair.forEach { group ->
                                            AbsenceDayCard(
                                                group = group,
                                                isExcuseSent = uiState::isExcuseSentFor,
                                                onEdit = viewModel::openEditAbsence,
                                                onDelete = viewModel::requestDeleteAbsence,
                                                onExcuse = viewModel::openExcuseDialog,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                items(dayGroups, key = { it.date.toString() }) { group ->
                                    AbsenceDayCard(
                                        group = group,
                                        isExcuseSent = uiState::isExcuseSentFor,
                                        onEdit = viewModel::openEditAbsence,
                                        onDelete = viewModel::requestDeleteAbsence,
                                        onExcuse = viewModel::openExcuseDialog,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }

                            // Bottom summary card matching screenshot ("Fehlstunden pro Fach")
                            if (subjectSummaries.isNotEmpty()) {
                                item {
                                    AbsenceBySubjectSummaryCard(
                                        summaries = subjectSummaries,
                                        onSubjectClick = { viewModel.setAbsenceViewMode(AbsenceViewMode.SUBJECTS) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }

                        AbsenceViewMode.SUBJECTS -> {
                            if (subjectSummaries.isEmpty()) {
                                item {
                                    EmptyFilterCard("Keine Fächer für diesen Filter gefunden.")
                                }
                            } else if (isTablet) {
                                val rows = subjectSummaries.chunked(2)
                                items(rows, key = { row -> row.joinToString("_") { it.subjectShort } }) { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        pair.forEach { summary ->
                                            AbsenceSubjectCard(
                                                summary = summary,
                                                totalHours = allSubjectHoursTotal,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            } else {
                                items(subjectSummaries, key = { it.subjectShort }) { summary ->
                                    AbsenceSubjectCard(
                                        summary = summary,
                                        totalHours = allSubjectHoursTotal,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }

                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun AbsenceKpiSection(
    stats: AbsenceStatistics,
    entryCount: Int,
    usesTimegrid: Boolean,
    isTablet: Boolean
) {
    val dark = isDarkTheme()
    val greenColor = if (dark) Color(0xFF4ADE80) else Color(0xFF2E7D32)
    val redColor = if (dark) Color(0xFFF87171) else MaterialTheme.colorScheme.error
    val subtitle = if (isTablet) {
        "$entryCount ${if (entryCount == 1) "Eintrag" else "Einträge"} · ${if (usesTimegrid) "Zeitraster" else "50-Min-Takt"}"
    } else {
        "$entryCount Eintr. · ${if (usesTimegrid) "Zeitraster" else "50-Min"}"
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isTablet) 20.dp else 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AbsenceKpiColumn(
                    label = if (isTablet) "Fehlstunden gesamt" else "Gesamt",
                    value = "${stats.totalHours} Std.",
                    valueColor = MaterialTheme.colorScheme.onSurface,
                    isTablet = isTablet,
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
                AbsenceKpiColumn(
                    label = "Entschuldigt",
                    value = "${stats.excusedHours} Std.",
                    valueColor = greenColor,
                    isTablet = isTablet,
                    modifier = Modifier.weight(1f)
                )
                VerticalDivider(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                )
                AbsenceKpiColumn(
                    label = if (isTablet) "Offen / Unentschuldigt" else "Offen",
                    value = "${stats.unexcusedHours} Std.",
                    valueColor = redColor,
                    isTablet = isTablet,
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AbsenceKpiColumn(
    label: String,
    value: String,
    valueColor: Color,
    isTablet: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = if (isTablet) 12.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = value,
            style = if (isTablet) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Black,
            color = valueColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AbsencePercentCard(
    missedHours: Int,
    weeklyHours: Int,
    modifier: Modifier = Modifier
) {
    if (weeklyHours <= 0) return

    val total = weeklyHours * AbsenceRules.SCHOOL_WEEKS
    val pct = (missedHours * 100f / total).coerceAtLeast(0f)
    val limit = AbsenceRules.LIMIT_PERCENT
    val maxAllowedHours = (total * (limit / 100f)).roundToInt()
    val bufferHours = (maxAllowedHours - missedHours).coerceAtLeast(0)

    val dark = isDarkTheme()
    val dangerColor = if (dark) Color(0xFFF87171) else MaterialTheme.colorScheme.error
    val statusColor = when {
        pct >= limit -> dangerColor
        pct >= limit * 0.7f -> gradeColor(6f)
        else -> MaterialTheme.colorScheme.primary
    }
    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    "Fehlzeiten im Schuljahr",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "$missedHours von ~$total Std. (~$weeklyHours Std./Woche)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    String.format(Locale.GERMAN, "%.1f %%", pct),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                    color = statusColor
                )
                Text(
                    text = if (pct < limit) "noch ~$bufferHours Std. offen"
                    else "25 %-Marke überschritten",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (pct < limit) MaterialTheme.colorScheme.onSurfaceVariant else dangerColor,
                    modifier = Modifier.padding(bottom = 3.dp)
                )
            }

            // Progress bar representing 0% .. 100% with 25% threshold marker line
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                ) {
                    val barHeight = 8.dp.toPx()
                    val barTop = (size.height - barHeight) / 2f
                    val corner = CornerRadius(barHeight / 2f, barHeight / 2f)

                    drawRoundRect(
                        color = trackBg,
                        topLeft = Offset(0f, barTop),
                        size = Size(size.width, barHeight),
                        cornerRadius = corner
                    )

                    val thresholdX = size.width * (limit / 100f)
                    val rawFrac = (pct / 100f).coerceIn(0f, 1f)
                    val fillW = if (missedHours > 0) maxOf(barHeight, size.width * rawFrac) else 0f
                    if (fillW > 0f) {
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                0.0f to statusColor,
                                0.20f to Color(0xFFEF6C00),
                                0.25f to dangerColor,
                                1.0f to dangerColor,
                                startX = 0f,
                                endX = size.width
                            ),
                            topLeft = Offset(0f, barTop),
                            size = Size(fillW.coerceAtMost(size.width), barHeight),
                            cornerRadius = corner
                        )
                    }

                    // 25 % threshold marker
                    drawLine(
                        color = dangerColor.copy(alpha = 0.9f),
                        start = Offset(thresholdX, 0f),
                        end = Offset(thresholdX, size.height),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }

                Box(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "25 %",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = dangerColor,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxWidth(0.5f)
                            .wrapContentWidth(Alignment.CenterHorizontally)
                    )
                }
            }
        }
    }
}

@Composable
private fun AbsenceFilterControls(
    viewMode: AbsenceViewMode,
    filter: AbsenceFilter,
    isTablet: Boolean,
    onViewModeChange: (AbsenceViewMode) -> Unit,
    onFilterChange: (AbsenceFilter) -> Unit
) {
    val modeGroup = @Composable {
        SegmentedPillRow {
            AbsenceViewMode.entries.forEach { mode ->
                SegmentedPillItem(
                    label = mode.label,
                    selected = viewMode == mode,
                    onClick = { onViewModeChange(mode) },
                    modifier = Modifier.testTag("absence_mode_${mode.name.lowercase()}")
                )
            }
        }
    }

    val filterGroup = @Composable {
        SegmentedPillRow {
            AbsenceFilter.entries.forEach { f ->
                SegmentedPillItem(
                    label = f.label,
                    selected = filter == f,
                    onClick = { onFilterChange(f) },
                    modifier = Modifier.testTag("absence_filter_${f.name.lowercase()}")
                )
            }
        }
    }

    if (isTablet) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            modeGroup()
            filterGroup()
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            modeGroup()
            filterGroup()
        }
    }
}

@Composable
private fun SegmentedPillRow(content: @Composable RowScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )
    }
}

@Composable
private fun SegmentedPillItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun EmptyFilterCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    ) {
        Text(
            text = message,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AbsenceDayCard(
    group: AbsenceDayGroup,
    isExcuseSent: (Absence) -> Boolean,
    onEdit: (Absence) -> Unit,
    onDelete: (Absence) -> Unit,
    onExcuse: (Absence) -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEEE, dd. MMM yyyy", Locale.GERMAN) }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Day header: "Montag, 12. Okt. 2026" | "4 Std. gezählt"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = group.date.format(dateFmt).replaceFirstChar { it.uppercaseChar() },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${group.countedHours} Std. gezählt",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (group.countedHours > 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            group.entries.forEachIndexed { idx, entry ->
                AbsenceDayEntryBlock(
                    breakdown = entry,
                    excuseSent = isExcuseSent(entry.absence),
                    onEdit = { onEdit(entry.absence) },
                    onDelete = { onDelete(entry.absence) },
                    onExcuse = { onExcuse(entry.absence) }
                )
                if (idx < group.entries.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AbsenceDayEntryBlock(
    breakdown: AbsenceBreakdown,
    excuseSent: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onExcuse: () -> Unit
) {
    val absence = breakdown.absence
    val dark = isDarkTheme()
    val isZero = breakdown.countedHours == 0
    val greenColor = if (dark) Color(0xFF4ADE80) else Color(0xFF2E7D32)
    val redColor = if (dark) Color(0xFFF87171) else MaterialTheme.colorScheme.error
    val statusColor = when {
        isZero -> MaterialTheme.colorScheme.onSurfaceVariant
        absence.isExcused -> greenColor
        excuseSent -> MaterialTheme.colorScheme.primary
        else -> redColor
    }
    val statusLabel = when {
        isZero -> "Entfallen"
        absence.isExcused -> "Entschuldigt"
        excuseSent -> "Entschuldigung gesendet"
        else -> "Offen"
    }
    val isFutureAbsence = absence.future || !absence.date.isBefore(LocalDate.now())

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Time range + total hours | Status label
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${absence.startTime.toString().take(5)} – ${absence.endTime.toString().take(5)}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold
                )
                Text("·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    text = if (isZero) "0 Std." else "${breakdown.countedHours} Std.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isZero) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = statusColor
            )
        }

        // Real matched timetable lessons
        if (breakdown.matchedLessons.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                breakdown.matchedLessons.forEach { lesson ->
                    MatchedLessonRow(lesson)
                }
            }
        } else {
            Text(
                text = if (breakdown.usesTimetable) {
                    "Kein Unterricht im Stundenplan – zählt nicht (0 Std.)."
                } else {
                    "Zeitraum geschätzt (kein Stundenplan-Eintrag verfügbar)."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontStyle = FontStyle.Italic
            )
        }

        // Reason & optional detail note
        if (absence.reason.isNotBlank()) {
            Text(
                text = absence.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (absence.detail.isNotBlank() && absence.detail != absence.reason) {
            Text(
                text = absence.detail,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
            )
        }

        // Actions for unexcused entries
        if (!absence.isExcused) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isFutureAbsence) {
                    OutlinedButton(
                        onClick = onEdit,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Bearbeiten", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Outlined.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Löschen", style = MaterialTheme.typography.labelMedium)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onExcuse,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Outlined.MailOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (excuseSent) "Erneut entschuldigen" else "Entschuldigen",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchedLessonRow(lesson: AbsenceLessonBreakdown) {
    val label = if (lesson.subjectLong.isNotBlank() && lesson.subjectLong != lesson.subjectShort) {
        "${lesson.subjectShort} (${lesson.subjectLong})"
    } else {
        lesson.subjectShort
    }

    val bgColor = if (lesson.isCancelled) {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${lesson.startTime.toString().take(5)}–${lesson.endTime.toString().take(5)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                softWrap = false
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = if (lesson.isCancelled) MaterialTheme.colorScheme.onSurfaceVariant
                else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (lesson.isCancelled) TextDecoration.LineThrough else TextDecoration.None,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (lesson.isCancelled) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                ) {
                    Text(
                        "Entfällt",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (lesson.isSubstituted) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                ) {
                    Text(
                        "Ersatz",
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = "${lesson.hours} Std.",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (lesson.isCancelled) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onSurface,
            softWrap = false
        )
    }
}

@Composable
private fun AbsenceBySubjectSummaryCard(
    summaries: List<AbsenceSubjectSummary>,
    onSubjectClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Fehlstunden pro Fach",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                TextButton(
                    onClick = onSubjectClick,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text("Details", style = MaterialTheme.typography.labelMedium)
                }
            }

            summaries.forEachIndexed { index, summary ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onSubjectClick)
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = summary.subjectShort,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold
                        )
                        if (summary.subjectLong.isNotBlank() && summary.subjectLong != summary.subjectShort) {
                            Text(
                                text = summary.subjectLong,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Text(
                        text = "${summary.totalHours} Std.",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (index < summaries.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}

@Composable
private fun AbsenceSubjectCard(
    summary: AbsenceSubjectSummary,
    totalHours: Int,
    modifier: Modifier = Modifier
) {
    val dateFmt = remember { DateTimeFormatter.ofPattern("EEE, dd.MM.yy", Locale.GERMAN) }
    val dark = isDarkTheme()
    val greenColor = if (dark) Color(0xFF4ADE80) else Color(0xFF2E7D32)
    val redColor = if (dark) Color(0xFFF87171) else MaterialTheme.colorScheme.error
    val share = (summary.totalHours.toFloat() / totalHours.coerceAtLeast(1)).coerceIn(0f, 1f)
    var expanded by remember { mutableStateOf(false) }

    Card(
        modifier = modifier.clickable { expanded = !expanded },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().animateContentSize().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        summary.subjectShort,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (summary.subjectLong.isNotBlank() && summary.subjectLong != summary.subjectShort) {
                        Text(
                            summary.subjectLong,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "${summary.totalHours} Std.",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = if (expanded) "Einklappen" else "Ausklappen",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { share },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = if (summary.unexcusedHours > 0) redColor else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                strokeCap = StrokeCap.Round
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Entschuldigt: ${summary.excusedHours} Std.",
                    style = MaterialTheme.typography.labelSmall,
                    color = greenColor,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "Offen: ${summary.unexcusedHours} Std.",
                    style = MaterialTheme.typography.labelSmall,
                    color = redColor,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${(share * 100f).roundToInt()} %",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (expanded && summary.occurrences.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    summary.occurrences.forEach { occ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${occ.date.format(dateFmt)} · ${occ.startTime.toString().take(5)}–${occ.endTime.toString().take(5)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                if (occ.reason.isNotBlank()) {
                                    Text(
                                        occ.reason,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Text(
                                "${occ.hours} Std.",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (occ.isExcused) greenColor else redColor
                            )
                        }
                    }
                }
            }
        }
    }
}

// =============================================================
// EMPTY / ERROR / LOADING
// =============================================================
@Composable
private fun EmptyState(
    @DrawableRes imageRes: Int? = null,
    icon: ImageVector? = null,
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
            if (imageRes != null) {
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
            Spacer(Modifier.height(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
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
            Icon(Icons.Outlined.WifiOff, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
            Spacer(Modifier.height(12.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onRetry) { Text("Erneut versuchen") }
        }
    }
}

@Composable
private fun ShimmerLoading() {
    val shimmer by rememberInfiniteTransition(label = "s").animateFloat(
        initialValue = 0.08f, targetValue = 0.22f,
        animationSpec = infiniteRepeatable(tween(900, easing = EaseInOut), RepeatMode.Reverse),
        label = "sv"
    )
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(6) { i ->
            Box(modifier = Modifier.fillMaxWidth().height(if (i == 0) 80.dp else 60.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.onSurface.copy(alpha = shimmer)))
        }
    }
}