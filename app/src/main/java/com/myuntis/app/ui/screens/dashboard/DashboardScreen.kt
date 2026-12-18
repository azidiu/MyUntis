// ═══════════════════════════════════════════════════════════════
// FILE: ui/screens/dashboard/DashboardScreen.kt
// ═══════════════════════════════════════════════════════════════

package com.myuntis.app.ui.screens.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import com.myuntis.app.data.notifications.NavRequests
import com.myuntis.app.data.repository.AccountCapabilitiesRepository
import com.myuntis.app.data.repository.BoardReplyHelper
import com.myuntis.app.data.repository.BoardRepository
import com.myuntis.app.data.repository.CacheKeys
import com.myuntis.app.data.repository.DataCache
import com.myuntis.app.data.repository.ExamRepository
import com.myuntis.app.data.repository.HomeworkRepository
import com.myuntis.app.data.repository.MensaRepository
import com.myuntis.app.data.repository.SchoolInfoRepository
import com.myuntis.app.data.repository.TimetableRepository
import com.myuntis.app.data.repository.WeatherRepository
import com.myuntis.app.domain.model.Absence
import com.myuntis.app.domain.model.CustomNote
import com.myuntis.app.domain.model.Exam
import com.myuntis.app.domain.model.Holiday
import com.myuntis.app.domain.model.Homework
import com.myuntis.app.domain.model.Lesson
import com.myuntis.app.domain.model.LessonCode
import com.myuntis.app.domain.model.Message
import com.myuntis.app.domain.model.PersonalizationSettings
import com.myuntis.app.domain.model.SeasonTheme
import com.myuntis.app.domain.model.SeasonThemeResolver
import com.myuntis.app.domain.model.WeatherCondition
import com.myuntis.app.domain.model.WeatherSnapshot
import com.myuntis.app.domain.model.isCancelled
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class NextLessonSummary(
    val subjectShort: String,
    val subjectName: String,
    val room: String,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val isOngoing: Boolean,
    val isSubstituted: Boolean
)

data class DashboardUiState(
    val fullName: String = "",
    val className: String = "",
    val greeting: String = "",
    val mensaAvailable: Boolean = false,
    val schoolInfoAvailable: Boolean = false,
    val boardAvailable: Boolean = false,
    val classServicesAvailable: Boolean = false,
    val upcomingHomework: List<Homework> = emptyList(),
    val openHomeworkCount: Int = 0,
    val openNotesCount: Int = 0,
    val upcomingBoardPosts: List<BoardPost> = emptyList(),
    val openBoardCount: Int = 0,
    val upcomingExams: List<Exam> = emptyList(),
    val upcomingExamsCount: Int = 0,
    val unreadMessagesCount: Int = 0,
    val unexcusedAbsencesCount: Int = 0,
    val activeHoliday: Holiday? = null,
    val upcomingHoliday: Holiday? = null,
    val nextLesson: NextLessonSummary? = null,
    val hadLessonsToday: Boolean = false,
    val subjectColors: Map<String, String> = emptyMap(),
    val customTileOrder: List<String> = emptyList(),
    val weatherSnapshot: WeatherSnapshot? = null,
    val activeSeason: SeasonTheme? = null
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
            if (BoardReplyHelper.isReply(post)) return@filter false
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

    fun nextLessonToday(
        lessons: List<Lesson>,
        today: LocalDate = LocalDate.now(),
        now: LocalTime = LocalTime.now()
    ): Pair<NextLessonSummary?, Boolean> {
        val todays = lessons
            .filter { it.date == today && !it.isCancelled }
            .sortedWith(compareBy<Lesson> { it.startTime }.thenBy { it.endTime }.thenBy { it.id })
        if (todays.isEmpty()) return null to false

        val candidate = todays.firstOrNull { it.endTime.isAfter(now) } ?: return null to true
        val ongoing = !now.isBefore(candidate.startTime) && candidate.endTime.isAfter(now)
        return NextLessonSummary(
            subjectShort = candidate.subject.shortName.ifBlank { candidate.subject.longName },
            subjectName = candidate.subject.longName.ifBlank { candidate.subject.shortName },
            room = candidate.rooms.firstOrNull().orEmpty(),
            startTime = candidate.startTime,
            endTime = candidate.endTime,
            isOngoing = ongoing,
            isSubstituted = candidate.code == LessonCode.IRREGULAR || candidate.code == LessonCode.ADDITIONAL
        ) to true
    }

    fun activeOrUpcomingHoliday(
        holidays: List<Holiday>,
        today: LocalDate = LocalDate.now()
    ): Pair<Holiday?, Holiday?> {
        val active = holidays.firstOrNull { it.contains(today) }
        val upcoming = if (active == null) {
            holidays
                .filter { it.startDate.isAfter(today) && !it.startDate.isAfter(today.plusDays(14)) }
                .minByOrNull { it.startDate }
        } else null
        return active to upcoming
    }

    fun orderedTileRoutes(
        mensaAvailable: Boolean,
        schoolInfoAvailable: Boolean,
        boardAvailable: Boolean,
        customOrder: List<String> = emptyList()
    ): List<String> = buildDashboardFeatureCards(
        mensaAvailable = mensaAvailable,
        schoolInfoAvailable = schoolInfoAvailable,
        boardAvailable = boardAvailable,
        customOrder = customOrder
    ).map { it.route }

    fun moveTile(currentRoutes: List<String>, route: String, delta: Int): List<String> {
        val index = currentRoutes.indexOf(route)
        if (index < 0) return currentRoutes
        val target = index + delta
        if (target !in currentRoutes.indices) return currentRoutes
        val mutable = currentRoutes.toMutableList()
        val item = mutable.removeAt(index)
        mutable.add(target, item)
        return mutable
    }
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val dataStore: DataStoreManager,
    private val mensaRepository: MensaRepository,
    private val schoolInfoRepository: SchoolInfoRepository,
    private val cache: DataCache,
    private val homeworkRepository: HomeworkRepository,
    private val examRepository: ExamRepository,
    private val boardRepository: BoardRepository,
    private val timetableRepository: TimetableRepository,
    private val capabilitiesRepository: AccountCapabilitiesRepository,
    private val weatherRepository: WeatherRepository
) : ViewModel() {

    private val boardPosts = MutableStateFlow<List<BoardPost>>(emptyList())

    private val profileAndFlags = combine(
        dataStore.userProfile,
        mensaRepository.supportedFlow,
        schoolInfoRepository.supportedFlow,
        dataStore.subjectColors,
        capabilitiesRepository.capabilities
    ) { profile, mensa, schoolInfo, colors, caps ->
        Tuple5(profile, mensa, schoolInfo, colors, caps)
    }

    private val overviewData = combine(
        cache.flow<List<Homework>>(CacheKeys.HOMEWORK),
        cache.flow<List<Exam>>(CacheKeys.EXAMS),
        boardPosts,
        boardRepository.doneIds()
    ) { homework, exams, posts, doneIds ->
        Tuple4(homework.orEmpty(), exams.orEmpty(), posts, doneIds)
    }

    private val livePulseData = combine(
        cache.flow<List<Lesson>>(CacheKeys.TIMETABLE),
        cache.flow<List<Message>>(CacheKeys.MESSAGES),
        cache.flow<List<Absence>>(CacheKeys.ABSENCES),
        cache.flow<List<Holiday>>(CacheKeys.HOLIDAYS),
        dataStore.customNotes
    ) { lessons, messages, absences, holidays, notes ->
        Tuple5(
            lessons.orEmpty(),
            messages.orEmpty(),
            absences.orEmpty(),
            holidays.orEmpty(),
            notes
        )
    }

    private val personalizationPulse = combine(
        dataStore.personalizationSettings,
        weatherRepository.weatherState
    ) { settings, weather ->
        settings to weather
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        profileAndFlags,
        overviewData,
        livePulseData,
        personalizationPulse
    ) { (profile, mensa, schoolInfo, colors, caps), (homework, exams, posts, doneIds), (lessons, messages, absences, holidays, notes), (personalization, weatherState) ->
        val nowTime = LocalTime.now()
        val hour = nowTime.hour
        val greeting = when {
            hour in 0..11  -> "Guten Morgen"
            hour in 12..17 -> "Guten Nachmittag"
            else           -> "Guten Abend"
        }
        val today = LocalDate.now()
        val isStudent = profile.personType == 5
        val (hwTop, hwOpenCount) = DashboardOverviewHelper.upcomingHomework(homework, today)
        val openNotesCount = notes.count { !it.isCompleted }
        val (boardTop, boardOpenCount) = if (isStudent) {
            DashboardOverviewHelper.upcomingBoardPosts(posts, doneIds, today)
        } else {
            emptyList<BoardPost>() to 0
        }
        val (examsTop, examsCount) = DashboardOverviewHelper.upcomingExams(exams, today)
        val unreadMsgs = messages.count { !it.isRead }
        val unexcusedAbsences = absences.count { !it.isExcused }
        val (activeHol, upcomingHol) = DashboardOverviewHelper.activeOrUpcomingHoliday(holidays, today)
        val (nextLesson, hadToday) = DashboardOverviewHelper.nextLessonToday(lessons, today, nowTime)

        DashboardUiState(
            fullName = profile.fullName.ifBlank { profile.className },
            className = profile.className,
            greeting = greeting,
            mensaAvailable = mensa,
            schoolInfoAvailable = schoolInfo,
            boardAvailable = isStudent,
            classServicesAvailable = caps.classServicesSupported,
            upcomingHomework = hwTop,
            openHomeworkCount = hwOpenCount,
            openNotesCount = openNotesCount,
            upcomingBoardPosts = boardTop,
            openBoardCount = boardOpenCount,
            upcomingExams = examsTop,
            upcomingExamsCount = examsCount,
            unreadMessagesCount = unreadMsgs,
            unexcusedAbsencesCount = unexcusedAbsences,
            activeHoliday = activeHol,
            upcomingHoliday = upcomingHol,
            nextLesson = nextLesson,
            hadLessonsToday = hadToday,
            subjectColors = colors,
            customTileOrder = personalization.dashboardTileOrder,
            weatherSnapshot = if (personalization.weatherEnabled) weatherState.snapshot else null,
            activeSeason = if (personalization.seasonEnabled) SeasonThemeResolver.resolve(today) else null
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
            if (cache.get<List<Holiday>>(CacheKeys.HOLIDAYS) == null) {
                cache.load(CacheKeys.HOLIDAYS, CacheKeys.OLD_YEAR_MAX_AGE_MS, force = false) {
                    timetableRepository.getHolidays()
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
private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

internal data class FeatureCard(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val color: Color,
    val route: String
)

private val timetableCard = FeatureCard(
    title = "Stundenplan",
    subtitle = "Eigener & fremde Pläne",
    icon = Icons.Outlined.CalendarMonth,
    color = Color(0xFF1565C0),
    route = "timetable"
)

private val messagesCard = FeatureCard(
    title = "Nachrichten",
    subtitle = "Eingang, Gesendet & Schreiben",
    icon = Icons.Outlined.Email,
    color = Color(0xFF0277BD),
    route = "messages"
)

private val gradesCard = FeatureCard(
    title = "Noten & Fehlzeiten",
    subtitle = "Noten, Melden & Entschuldigen",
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
    subtitle = "Speiseplan & Fotos",
    icon = Icons.Outlined.Restaurant,
    color = Color(0xFF00796B),
    route = "mensa"
)

private val homeworkCard = FeatureCard(
    title = "Aufgaben & Notizen",
    subtitle = "Hausaufgaben & Erinnerungen",
    icon = Icons.AutoMirrored.Outlined.Assignment,
    color = Color(0xFF2E7D32),
    route = "homework"
)

private val classRegCard = FeatureCard(
    title = "Klassenbuch",
    subtitle = "Einträge & Klassendienste",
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
    subtitle = "Konto, 2FA & Design",
    icon = Icons.Outlined.Settings,
    color = Color(0xFF37474F),
    route = "settings"
)

internal fun buildDashboardFeatureCards(
    mensaAvailable: Boolean,
    schoolInfoAvailable: Boolean,
    boardAvailable: Boolean,
    customOrder: List<String> = emptyList()
): List<FeatureCard> {
    val defaultCards = buildList {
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
    if (customOrder.isEmpty()) return defaultCards
    val byRoute = defaultCards.associateBy { it.route }
    val ordered = customOrder.mapNotNull { byRoute[it] }
    val remaining = defaultCards.filter { it.route !in customOrder }
    return ordered + remaining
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
        uiState.boardAvailable,
        uiState.customTileOrder
    ) {
        buildDashboardFeatureCards(
            mensaAvailable = uiState.mensaAvailable,
            schoolInfoAvailable = uiState.schoolInfoAvailable,
            boardAvailable = uiState.boardAvailable,
            customOrder = uiState.customTileOrder
        )
    }

    val badges = remember(
        uiState.unreadMessagesCount,
        uiState.unexcusedAbsencesCount,
        uiState.openHomeworkCount,
        uiState.openNotesCount,
        uiState.upcomingExamsCount,
        uiState.openBoardCount
    ) {
        buildMap {
            if (uiState.unreadMessagesCount > 0) {
                put("messages", "${uiState.unreadMessagesCount} neu")
            }
            if (uiState.unexcusedAbsencesCount > 0) {
                put("grades", "${uiState.unexcusedAbsencesCount} offen")
            }
            val tasksTotal = uiState.openHomeworkCount + uiState.openNotesCount
            if (tasksTotal > 0) {
                put("homework", "$tasksTotal offen")
            }
            if (uiState.upcomingExamsCount > 0) {
                put("exams", "${uiState.upcomingExamsCount}")
            }
            if (uiState.openBoardCount > 0) {
                put("board", "${uiState.openBoardCount}")
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTwoPaneTablet = maxWidth >= 700.dp
        val isMediumTablet  = maxWidth >= 520.dp

        if (isTwoPaneTablet) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Left Pane: Hero + Quick Actions + Live Overviews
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
                        rounded = true,
                        onTimetableClick = { onNavigate("timetable") }
                    )

                    DashboardQuickActionsRow(
                        classServicesAvailable = uiState.classServicesAvailable,
                        onNavigate = onNavigate,
                        modifier = Modifier.fillMaxWidth()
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

                // Right Pane: Feature grid (max 10 boxes)
                Column(
                    modifier = Modifier
                        .weight(0.58f)
                        .fillMaxHeight()
                ) {
                    Text(
                        "Bereiche",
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
                                badgeText = badges[card.route],
                                aspectRatio = 1.55f,
                                onClick = { onNavigate(card.route) }
                            )
                        }
                    }
                }
            }
        } else {
            val columnCount = if (isMediumTablet) 3 else 2
            LazyVerticalGrid(
                columns = GridCells.Fixed(columnCount),
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                item(span = { GridItemSpan(columnCount) }) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        DashboardHeroCard(
                            uiState = uiState,
                            today = today,
                            rounded = isMediumTablet,
                            onTimetableClick = { onNavigate("timetable") },
                            modifier = if (isMediumTablet) {
                                Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp)
                            } else {
                                Modifier
                            }
                        )

                        Spacer(Modifier.height(10.dp))

                        DashboardQuickActionsRow(
                            classServicesAvailable = uiState.classServicesAvailable,
                            onNavigate = onNavigate,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                "Bereiche",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                        }
                    }
                }

                items(cards, key = { it.route }) { card ->
                    val index = cards.indexOf(card)
                    val col = index % columnCount
                    val startPad = if (col == 0) 14.dp else 0.dp
                    val endPad = if (col == columnCount - 1) 14.dp else 0.dp
                    Box(modifier = Modifier.padding(start = startPad, end = endPad)) {
                        FeatureCardItem(
                            card = card,
                            badgeText = badges[card.route],
                            aspectRatio = if (isMediumTablet) 1.38f else 1.26f,
                            onClick = { onNavigate(card.route) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardQuickActionsRow(
    classServicesAvailable: Boolean,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        QuickActionChip(
            icon = Icons.Outlined.Edit,
            label = "Nachricht",
            testTag = "quick_action_message",
            onClick = {
                NavRequests.requestComposeMessage()
                onNavigate("messages")
            }
        )
        QuickActionChip(
            icon = Icons.Outlined.EventBusy,
            label = "Abwesenheit",
            testTag = "quick_action_absence",
            onClick = {
                NavRequests.requestAbsencesTab()
                onNavigate("grades")
            }
        )
        QuickActionChip(
            icon = Icons.Outlined.StickyNote2,
            label = "Notiz",
            testTag = "quick_action_note",
            onClick = {
                NavRequests.requestNotesTab()
                onNavigate("homework")
            }
        )
        if (classServicesAvailable) {
            QuickActionChip(
                icon = Icons.Outlined.CleaningServices,
                label = "Klassendienst",
                testTag = "quick_action_duty",
                onClick = {
                    NavRequests.requestClassDutiesTab()
                    onNavigate("classreg")
                }
            )
        }
    }
}

@Composable
private fun QuickActionChip(
    icon: ImageVector,
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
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
    onTimetableClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = if (rounded) RoundedCornerShape(20.dp) else RoundedCornerShape(0.dp)
    val timeFmt = remember { DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN) }
    val shortDateFmt = remember { DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN) }

    val heroGradient = remember(uiState.weatherSnapshot, uiState.activeSeason) {
        val weather = uiState.weatherSnapshot
        val season = uiState.activeSeason
        when {
            weather?.condition == WeatherCondition.SNOW -> listOf(
                Color(0xFF0D3252), Color(0xFF155E8A), Color(0xFF2882B8)
            )
            weather?.condition == WeatherCondition.RAIN || weather?.condition == WeatherCondition.STORM -> listOf(
                Color(0xFF1A283A), Color(0xFF28425E), Color(0xFF395B7A)
            )
            season == SeasonTheme.CHRISTMAS -> listOf(
                Color(0xFF143D1C), Color(0xFF1B5E20), Color(0xFF2E7D32)
            )
            season == SeasonTheme.EASTER || season == SeasonTheme.SPRING -> listOf(
                Color(0xFF1E5631), Color(0xFF2E7D32), Color(0xFF43A047)
            )
            season == SeasonTheme.SUMMER_CHILL || (weather?.condition == WeatherCondition.CLEAR && weather.isDay) -> listOf(
                Color(0xFF9E3A08), Color(0xFFD86018), Color(0xFFE68A1E)
            )
            season == SeasonTheme.AUTUMN -> listOf(
                Color(0xFF6B2A0C), Color(0xFFBF4E14), Color(0xFFD46B27)
            )
            weather?.condition == WeatherCondition.CLEAR && !weather.isDay -> listOf(
                Color(0xFF121842), Color(0xFF283593), Color(0xFF3949AB)
            )
            else -> listOf(
                Color(0xFF102A6B), Color(0xFF1565C0), Color(0xFF1976D2)
            )
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(heroGradient))
    ) {
        // Subtle geometric glow accent
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 36.dp, y = (-28).dp)
                .size(140.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.07f))
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column {
                Text(
                    text = uiState.greeting,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White.copy(alpha = 0.85f)
                )
                Text(
                    text = uiState.fullName.ifBlank { "Willkommen" },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                HeroPill(icon = Icons.Outlined.DateRange, text = today)
                if (uiState.className.isNotBlank()) {
                    HeroPill(icon = Icons.Outlined.Group, text = uiState.className)
                }
                uiState.weatherSnapshot?.let { weather ->
                    val wIcon = when (weather.condition) {
                        WeatherCondition.CLEAR -> if (weather.isDay) Icons.Outlined.WbSunny else Icons.Outlined.NightsStay
                        WeatherCondition.CLOUDY, WeatherCondition.FOG -> Icons.Outlined.Cloud
                        WeatherCondition.RAIN -> Icons.Outlined.WaterDrop
                        WeatherCondition.SNOW -> Icons.Outlined.AcUnit
                        WeatherCondition.STORM -> Icons.Outlined.Thunderstorm
                    }
                    val cityPart = weather.locationName.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                    HeroPill(
                        icon = wIcon,
                        text = "${weather.formattedTemperature} ${weather.condition.label}$cityPart"
                    )
                }
                uiState.activeSeason?.let { season ->
                    HeroPill(
                        icon = Icons.Outlined.AutoAwesome,
                        text = season.displayTitle
                    )
                }
                uiState.activeHoliday?.let { holiday ->
                    HeroPill(
                        icon = Icons.Outlined.BeachAccess,
                        text = "Ferien: ${holiday.name}"
                    )
                } ?: uiState.upcomingHoliday?.let { holiday ->
                    HeroPill(
                        icon = Icons.Outlined.Event,
                        text = "Ab ${holiday.startDate.format(shortDateFmt)}: ${holiday.name}"
                    )
                }
            }

            // Live Focus Bar (clickable -> Timetable)
            val focusText: String
            val focusIcon: ImageVector
            val focusColorTint: Color
            when {
                uiState.activeHoliday != null -> {
                    val hol = uiState.activeHoliday
                    focusIcon = Icons.Outlined.Celebration
                    focusText = "${hol.longName} bis ${hol.endDate.format(shortDateFmt)}"
                    focusColorTint = Color(0xFFFFE082)
                }
                uiState.nextLesson != null -> {
                    val lesson = uiState.nextLesson
                    val roomPart = if (lesson.room.isNotBlank()) " · Raum ${lesson.room}" else ""
                    focusIcon = if (lesson.isOngoing) Icons.Outlined.PlayCircle else Icons.Outlined.Schedule
                    focusText = if (lesson.isOngoing) {
                        "Läuft: ${lesson.subjectName}$roomPart bis ${lesson.endTime.format(timeFmt)}"
                    } else {
                        "Nächste: ${lesson.subjectName}$roomPart ab ${lesson.startTime.format(timeFmt)}"
                    }
                    focusColorTint = if (lesson.isSubstituted) Color(0xFFFFCC80) else Color.White
                }
                uiState.hadLessonsToday -> {
                    focusIcon = Icons.Outlined.CheckCircle
                    focusText = "Unterricht für heute beendet"
                    focusColorTint = Color(0xFFA5D6A7)
                }
                else -> {
                    focusIcon = Icons.Outlined.CalendarToday
                    focusText = "Zum aktuellen Stundenplan"
                    focusColorTint = Color.White
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hero_live_focus")
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onTimetableClick),
                shape = RoundedCornerShape(12.dp),
                color = Color.White.copy(alpha = 0.14f)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = focusIcon,
                        contentDescription = null,
                        tint = focusColorTint,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = focusText,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = "Stundenplan öffnen",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroPill(icon: ImageVector, text: String) {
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
                icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun FeatureCardItem(
    card: FeatureCard,
    badgeText: String? = null,
    aspectRatio: Float = 1.3f,
    onClick: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .testTag("dashboard_card_${card.route}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(card.color.copy(alpha = if (isDark) 0.22f else 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        card.icon,
                        contentDescription = card.title,
                        tint = if (isDark) card.color.copy(alpha = 0.95f) else card.color,
                        modifier = Modifier.size(22.dp)
                    )
                }

                if (!badgeText.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = card.color.copy(alpha = if (isDark) 0.25f else 0.12f)
                    ) {
                        Text(
                            text = badgeText,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) card.color.copy(alpha = 0.95f) else card.color,
                            maxLines = 1
                        )
                    }
                }
            }
            Column {
                Text(
                    card.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    card.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}