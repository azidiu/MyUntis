// ═══════════════════════════════════════════════════════════════
// FILE: ui/screens/dashboard/DashboardScreen.kt
// ═══════════════════════════════════════════════════════════════

package com.myuntis.app.ui.screens.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.network.model.BoardPost
import com.myuntis.app.data.repository.BoardRepository
import com.myuntis.app.data.repository.CacheKeys
import com.myuntis.app.data.repository.DataCache
import com.myuntis.app.data.repository.ExamRepository
import com.myuntis.app.data.repository.HomeworkRepository
import com.myuntis.app.data.repository.MensaRepository
import com.myuntis.app.data.repository.SchoolInfoRepository
import com.myuntis.app.domain.model.Exam
import com.myuntis.app.domain.model.Homework
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class DashboardUiState(
    val fullName: String = "",
    val className: String = "",
    val greeting: String = "",
    val mensaAvailable: Boolean = false,
    val schoolInfoAvailable: Boolean = false,
    val boardAvailable: Boolean = false,
    val upcomingHomework: List<Homework> = emptyList(),
    val openHomeworkCount: Int = 0,
    val upcomingBoardPosts: List<BoardPost> = emptyList(),
    val openBoardCount: Int = 0,
    val upcomingExams: List<Exam> = emptyList(),
    val upcomingExamsCount: Int = 0,
    val subjectColors: Map<String, String> = emptyMap()
)

internal object DashboardOverviewHelper {

    fun upcomingHomework(
        allHomework: List<Homework>,
        today: LocalDate = LocalDate.now(),
        limit: Int = 3
    ): Pair<List<Homework>, Int> {
        val open = allHomework
            .filter { !it.isCompleted && !it.dueDate.isBefore(today) }
            .sortedBy { it.dueDate }
        return open.take(limit) to open.size
    }

    fun upcomingBoardPosts(
        posts: List<BoardPost>,
        doneIds: Set<String>,
        today: LocalDate = LocalDate.now(),
        limit: Int = 3
    ): Pair<List<BoardPost>, Int> {
        val open = posts.filter { post ->
            if (post.deleted) return@filter false
            if (post.id in doneIds) return@filter false
            val due = post.dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            if (post.type == "EXAM" && due?.isBefore(today) == true) return@filter false
            true
        }.sortedWith(
            compareBy<BoardPost>(
                { post ->
                    val due = post.dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    when {
                        due != null && !due.isBefore(today) -> 0
                        due == null -> 1
                        else -> 2
                    }
                },
                { post ->
                    post.dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                        ?: LocalDate.MAX
                },
                { post ->
                    when (post.type) {
                        "EXAM" -> 0
                        "HOMEWORK" -> 1
                        "INFO" -> 2
                        else -> 3
                    }
                }
            ).thenByDescending { it.createdAt }
        )
        return open.take(limit) to open.size
    }

    fun upcomingExams(
        exams: List<Exam>,
        today: LocalDate = LocalDate.now(),
        limit: Int = 3
    ): Pair<List<Exam>, Int> {
        val upcoming = exams
            .filter { !it.isPast && !it.date.isBefore(today) }
            .sortedWith(compareBy<Exam> { it.date }.thenBy { it.startTime })
        return upcoming.take(limit) to upcoming.size
    }

    fun orderedTileRoutes(
        mensaAvailable: Boolean,
        schoolInfoAvailable: Boolean,
        boardAvailable: Boolean
    ): List<String> = buildDashboardFeatureCards(
        mensaAvailable = mensaAvailable,
        schoolInfoAvailable = schoolInfoAvailable,
        boardAvailable = boardAvailable
    ).map { it.route }
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val dataStore: DataStoreManager,
    private val mensaRepository: MensaRepository,
    private val schoolInfoRepository: SchoolInfoRepository,
    private val cache: DataCache,
    private val homeworkRepository: HomeworkRepository,
    private val examRepository: ExamRepository,
    private val boardRepository: BoardRepository
) : ViewModel() {

    private val boardPosts = MutableStateFlow<List<BoardPost>>(emptyList())

    private val profileAndFlags = combine(
        dataStore.userProfile,
        mensaRepository.supportedFlow,
        schoolInfoRepository.supportedFlow,
        dataStore.subjectColors
    ) { profile, mensa, schoolInfo, colors ->
        Tuple4(profile, mensa, schoolInfo, colors)
    }

    private val overviewData = combine(
        cache.flow<List<Homework>>(CacheKeys.HOMEWORK),
        cache.flow<List<Exam>>(CacheKeys.EXAMS),
        boardPosts,
        boardRepository.doneIds()
    ) { homework, exams, posts, doneIds ->
        Tuple4(homework.orEmpty(), exams.orEmpty(), posts, doneIds)
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        profileAndFlags,
        overviewData
    ) { (profile, mensa, schoolInfo, colors), (homework, exams, posts, doneIds) ->
        val hour = java.time.LocalTime.now().hour
        val greeting = when {
            hour in 0..11  -> "Guten Morgen"
            hour in 12..17 -> "Guten Nachmittag"
            else           -> "Guten Abend"
        }
        val today = LocalDate.now()
        val isStudent = profile.personType == 5
        val (hwTop, hwOpenCount) = DashboardOverviewHelper.upcomingHomework(homework, today)
        val (boardTop, boardOpenCount) = if (isStudent) {
            DashboardOverviewHelper.upcomingBoardPosts(posts, doneIds, today)
        } else {
            emptyList<BoardPost>() to 0
        }
        val (examsTop, examsCount) = DashboardOverviewHelper.upcomingExams(exams, today)

        DashboardUiState(
            fullName = profile.fullName.ifBlank { profile.className },
            className = profile.className,
            greeting = greeting,
            mensaAvailable = mensa,
            schoolInfoAvailable = schoolInfo,
            boardAvailable = isStudent,
            upcomingHomework = hwTop,
            openHomeworkCount = hwOpenCount,
            upcomingBoardPosts = boardTop,
            openBoardCount = boardOpenCount,
            upcomingExams = examsTop,
            upcomingExamsCount = examsCount,
            subjectColors = colors
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, DashboardUiState())

    fun refreshOverviews() {
        viewModelScope.launch {
            if (cache.get<List<Homework>>(CacheKeys.HOMEWORK) == null) {
                cache.load(CacheKeys.HOMEWORK, CacheKeys.MAX_AGE_MS, force = false) {
                    homeworkRepository.getHomework()
                }
            }
        }
        viewModelScope.launch {
            if (cache.get<List<Exam>>(CacheKeys.EXAMS) == null) {
                cache.load(CacheKeys.EXAMS, CacheKeys.MAX_AGE_MS, force = false) {
                    examRepository.getExams()
                }
            }
        }
        viewModelScope.launch {
            val isStudent = dataStore.userProfile.first().personType == 5
            if (!isStudent) {
                boardPosts.value = emptyList()
                return@launch
            }
            boardRepository.getCached()?.let { snap ->
                boardPosts.value = snap.posts
            }
            val synced = boardRepository.sync()
            if (synced is NetworkResult.Success) {
                boardPosts.value = synced.data.posts
            }
        }
    }
}

private data class Tuple4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

internal data class FeatureCard(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val color: Color,
    val route: String
)

private val timetableCard = FeatureCard(
    title = "Stundenplan",
    subtitle = "Woche & Monat",
    icon = Icons.Outlined.CalendarMonth,
    color = Color(0xFF1565C0),
    route = "timetable"
)

private val messagesCard = FeatureCard(
    title = "Nachrichten",
    subtitle = "Schule & Direktion",
    icon = Icons.Outlined.Email,
    color = Color(0xFF0277BD),
    route = "messages"
)

private val gradesCard = FeatureCard(
    title = "Noten",
    subtitle = "Beurteilungen & Fehlstunden",
    icon = Icons.Outlined.Star,
    color = Color(0xFFE65100),
    route = "grades"
)

private val examsCard = FeatureCard(
    title = "Prüfungen",
    subtitle = "Alle Tests & SAs",
    icon = Icons.Outlined.School,
    color = Color(0xFF6A1B9A),
    route = "exams"
)

private val boardCard = FeatureCard(
    title = "Schwarzes Brett",
    subtitle = "Klasse teilen",
    icon = Icons.Outlined.Forum,
    color = Color(0xFF6A1B9A),
    route = "board"
)

private val mensaCard = FeatureCard(
    title = "Mensa",
    subtitle = "Speiseplan",
    icon = Icons.Outlined.Restaurant,
    color = Color(0xFF00796B),
    route = "mensa"
)

private val homeworkCard = FeatureCard(
    title = "Aufgaben",
    subtitle = "Hausaufgaben",
    icon = Icons.AutoMirrored.Outlined.Assignment,
    color = Color(0xFF2E7D32),
    route = "homework"
)

private val classRegCard = FeatureCard(
    title = "Klassenbuch",
    subtitle = "Einträge",
    icon = Icons.AutoMirrored.Outlined.MenuBook,
    color = Color(0xFFAD1457),
    route = "classreg"
)

private val schoolInfoCard = FeatureCard(
    title = "Schulinformationen",
    subtitle = "Dokumente & Links",
    icon = Icons.Outlined.FolderOpen,
    color = Color(0xFF00838F),
    route = "schoolinfo"
)

private val settingsCard = FeatureCard(
    title = "Einstellungen",
    subtitle = "Dark Mode, Farben",
    icon = Icons.Outlined.Settings,
    color = Color(0xFF37474F),
    route = "settings"
)

internal fun buildDashboardFeatureCards(
    mensaAvailable: Boolean,
    schoolInfoAvailable: Boolean,
    boardAvailable: Boolean
): List<FeatureCard> = buildList {
    // 1. Stundenplan, 2. Nachrichten, 3. Noten, 4. Prüfungen,
    // 5. Schwarzes Brett, 6. Mensa, 7. Aufgaben, 8. Klassenbuch,
    // vorletzte: Schulinformationen, letzte: Einstellungen
    add(timetableCard)
    add(messagesCard)
    add(gradesCard)
    add(examsCard)
    if (boardAvailable) add(boardCard)
    if (mensaAvailable) add(mensaCard)
    add(homeworkCard)
    add(classRegCard)
    if (schoolInfoAvailable) add(schoolInfoCard)
    add(settingsCard)
}

@Composable
fun DashboardScreen(
    onNavigate: (String) -> Unit,
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val today = LocalDate.now()
        .format(DateTimeFormatter.ofPattern("EEEE, dd. MMMM yyyy", Locale.GERMAN))
        .replaceFirstChar { it.uppercaseChar() }

    LaunchedEffect(Unit) {
        viewModel.refreshOverviews()
    }

    val cards = remember(
        uiState.mensaAvailable,
        uiState.schoolInfoAvailable,
        uiState.boardAvailable
    ) {
        buildDashboardFeatureCards(
            mensaAvailable = uiState.mensaAvailable,
            schoolInfoAvailable = uiState.schoolInfoAvailable,
            boardAvailable = uiState.boardAvailable
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        // Dashboard sits beside the ~86dp NavigationRail on tablets, so >= 700dp inner width
        // covers standard tablets in both landscape and large portrait layouts.
        val isTwoPaneTablet = maxWidth >= 700.dp
        val isMediumTablet  = maxWidth >= 520.dp

        if (isTwoPaneTablet) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Left Pane: Welcome hero card + live overviews (Aufgaben, Schwarzes Brett, Prüfungen)
                Column(
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DashboardHeroCard(
                        uiState = uiState,
                        today = today,
                        rounded = true
                    )

                    UpcomingHomeworkOverviewCard(
                        items = uiState.upcomingHomework,
                        openCount = uiState.openHomeworkCount,
                        subjectColors = uiState.subjectColors,
                        onClick = { onNavigate("homework") }
                    )

                    if (uiState.boardAvailable) {
                        UpcomingBoardOverviewCard(
                            posts = uiState.upcomingBoardPosts,
                            openCount = uiState.openBoardCount,
                            onClick = { onNavigate("board") }
                        )
                    }

                    UpcomingExamsOverviewCard(
                        exams = uiState.upcomingExams,
                        totalUpcoming = uiState.upcomingExamsCount,
                        onClick = { onNavigate("exams") }
                    )

                    Spacer(Modifier.height(4.dp))
                }

                // Right Pane: Feature grid
                Column(
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight()
                ) {
                    Text(
                        "Übersicht",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        items(cards, key = { it.route }) { card ->
                            FeatureCardItem(
                                card = card,
                                aspectRatio = 1.55f,
                                onClick = { onNavigate(card.route) }
                            )
                        }
                    }
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                DashboardHeroCard(
                    uiState = uiState,
                    today = today,
                    rounded = isMediumTablet,
                    modifier = if (isMediumTablet) {
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    } else {
                        Modifier
                    }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "Übersicht",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    )
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(if (isMediumTablet) 3 else 2),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(cards, key = { it.route }) { card ->
                        FeatureCardItem(
                            card = card,
                            aspectRatio = if (isMediumTablet) 1.4f else 1.3f,
                            onClick = { onNavigate(card.route) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpcomingHomeworkOverviewCard(
    items: List<Homework>,
    openCount: Int,
    subjectColors: Map<String, String>,
    onClick: () -> Unit
) {
    val accent = Color(0xFF2E7D32)
    OverviewSectionCard(
        title = "Aufgaben stehen bevor",
        icon = Icons.AutoMirrored.Outlined.Assignment,
        accent = accent,
        badgeText = if (openCount > 0) "$openCount offen" else null,
        emptyText = "Keine offenen Aufgaben in nächster Zeit",
        isEmpty = items.isEmpty(),
        testTag = "dashboard_overview_homework",
        onClick = onClick
    ) {
        items.forEachIndexed { index, hw ->
            val pillColor = parseHexColorOrNull(subjectColors[hw.subjectShortName]) ?: accent
            OverviewItemRow(
                tag = hw.subjectShortName.ifBlank { hw.subjectName.take(5) },
                tagColor = pillColor,
                title = hw.text.ifBlank { hw.subjectName },
                dateLabel = formatRelativeDate(hw.dueDate)
            )
            if (index < items.lastIndex) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )
            }
        }
    }
}

@Composable
private fun UpcomingBoardOverviewCard(
    posts: List<BoardPost>,
    openCount: Int,
    onClick: () -> Unit
) {
    val accent = Color(0xFF6A1B9A)
    OverviewSectionCard(
        title = "Schwarzes Brett",
        icon = Icons.Outlined.Forum,
        accent = accent,
        badgeText = if (openCount > 0) "$openCount offen" else null,
        emptyText = "Keine offenen Aufgaben oder Prüfungen",
        isEmpty = posts.isEmpty(),
        testTag = "dashboard_overview_board",
        onClick = onClick
    ) {
        posts.forEachIndexed { index, post ->
            val typeLabel = when (post.type) {
                "EXAM" -> "Prüfung"
                "HOMEWORK" -> "Aufgabe"
                "FILE" -> "Datei"
                else -> "Info"
            }
            val pillLabel = listOfNotNull(
                typeLabel,
                post.subject?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            val pillColor = when (post.type) {
                "EXAM" -> Color(0xFFE65100)
                "HOMEWORK" -> Color(0xFF2E7D32)
                else -> accent
            }
            val parsedDate = post.dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val displayTitle = post.title?.trim()?.takeIf { it.isNotBlank() }
                ?: post.body?.trim()?.takeIf { it.isNotBlank() }
                ?: typeLabel

            OverviewItemRow(
                tag = pillLabel,
                tagColor = pillColor,
                title = displayTitle,
                dateLabel = parsedDate?.let(::formatRelativeDate) ?: ""
            )
            if (index < posts.lastIndex) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )
            }
        }
    }
}

@Composable
private fun UpcomingExamsOverviewCard(
    exams: List<Exam>,
    totalUpcoming: Int,
    onClick: () -> Unit
) {
    val accent = Color(0xFFE65100)
    OverviewSectionCard(
        title = "Prüfungen stehen bevor",
        icon = Icons.Outlined.School,
        accent = accent,
        badgeText = if (totalUpcoming > 0) "$totalUpcoming geplant" else null,
        emptyText = "Keine bevorstehenden Prüfungen",
        isEmpty = exams.isEmpty(),
        testTag = "dashboard_overview_exams",
        onClick = onClick
    ) {
        exams.forEachIndexed { index, exam ->
            OverviewItemRow(
                tag = exam.subject.ifBlank { "Prüfung" },
                tagColor = accent,
                title = exam.name.ifBlank { exam.description.ifBlank { exam.subject } },
                dateLabel = formatRelativeDate(exam.date)
            )
            if (index < exams.lastIndex) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                )
            }
        }
    }
}

@Composable
private fun OverviewSectionCard(
    title: String,
    icon: ImageVector,
    accent: Color,
    badgeText: String?,
    emptyText: String,
    isEmpty: Boolean,
    testTag: String,
    onClick: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (badgeText != null) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = accent.copy(alpha = 0.12f)
                        ) {
                            Text(
                                text = badgeText,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = accent
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "Öffnen",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )

            if (isEmpty) {
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun OverviewItemRow(
    tag: String,
    tagColor: Color,
    title: String,
    dateLabel: String
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = tagColor.copy(alpha = if (isDark) 0.22f else 0.12f)
        ) {
            Text(
                text = tag,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isDark) tagColor.copy(alpha = 0.95f) else tagColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (dateLabel.isNotBlank()) {
            Text(
                text = dateLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

private fun formatRelativeDate(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date) {
        today -> "Heute"
        today.plusDays(1) -> "Morgen"
        else -> date.format(DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN))
    }
}

private fun parseHexColorOrNull(hex: String?): Color? {
    if (hex.isNullOrBlank()) return null
    return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull()
}

@Composable
private fun DashboardHeroCard(
    uiState: DashboardUiState,
    today: String,
    rounded: Boolean,
    modifier: Modifier = Modifier
) {
    val shape = if (rounded) RoundedCornerShape(20.dp) else RoundedCornerShape(0.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF1A237E), Color(0xFF1565C0))
                )
            )
            .padding(horizontal = 20.dp, vertical = 22.dp)
    ) {
        Column {
            Text(
                uiState.greeting,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.85f)
            )
            Text(
                uiState.fullName.ifBlank { "Willkommen" },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White.copy(alpha = 0.16f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            Icons.Outlined.DateRange,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            today,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White,
                            fontSize = 11.sp
                        )
                    }
                }
                if (uiState.className.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.White.copy(alpha = 0.16f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Group,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                uiState.className,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureCardItem(
    card: FeatureCard,
    aspectRatio: Float = 1.3f,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .testTag("dashboard_card_${card.route}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(card.color.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    card.icon,
                    contentDescription = card.title,
                    tint = card.color,
                    modifier = Modifier.size(24.dp)
                )
            }
            Column {
                Text(
                    card.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    card.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}