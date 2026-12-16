package com.myuntis.app.ui.screens.mensa

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.repository.MensaConfig
import com.myuntis.app.data.repository.MensaRepository
import com.myuntis.app.domain.model.MensaData
import com.myuntis.app.domain.model.MensaDay
import com.myuntis.app.domain.model.findPlan
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

// =============================================================
// VIEW MODEL
// =============================================================
data class MensaUiState(
    val supported: Boolean    = true,
    val isLoading: Boolean    = true,
    val isRefreshing: Boolean = false,
    val data: MensaData?      = null,
    val error: String?        = null,
    val vegetarian: Boolean   = false,
    val weekOffset: Int       = 0
)

@HiltViewModel
class MensaViewModel @Inject constructor(
    private val repository: MensaRepository,
    private val dataStore: DataStoreManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(MensaUiState(weekOffset = startOffset()))
    val uiState: StateFlow<MensaUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            dataStore.mensaVegetarian.collect { veg ->
                _uiState.update { it.copy(vegetarian = veg) }
            }
        }
        viewModelScope.launch {
            val supported = repository.supportedFlow.first()
            _uiState.update { it.copy(supported = supported, isLoading = supported) }
            if (supported) load(fromPull = false)
        }
    }

    private fun startOffset(): Int = if (LocalDate.now().dayOfWeek.value >= 6) 1 else 0

    fun refresh() = load(fromPull = true)

    fun load(fromPull: Boolean = false) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isRefreshing = fromPull,
                    isLoading = !fromPull && it.data == null,
                    error = if (fromPull && it.data != null) null else if (fromPull) it.error else null
                )
            }
            when (val r = repository.getMensa()) {
                is NetworkResult.Success ->
                    _uiState.update {
                        it.copy(isLoading = false, isRefreshing = false, data = r.data, error = null)
                    }
                is NetworkResult.Error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = if (it.data == null) r.message else null
                        )
                    }
                else -> _uiState.update { it.copy(isLoading = false, isRefreshing = false) }
            }
        }
    }

    fun setVegetarian(value: Boolean) {
        viewModelScope.launch { dataStore.setMensaVegetarian(value) }
    }

    fun previousWeek() = _uiState.update { it.copy(weekOffset = it.weekOffset - 1) }
    fun nextWeek()     = _uiState.update { it.copy(weekOffset = it.weekOffset + 1) }
    fun goToCurrentWeek() = _uiState.update { it.copy(weekOffset = startOffset()) }
}

// =============================================================
// SCREEN
// =============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MensaScreen(
    onBack: (() -> Unit)? = null,
    viewModel: MensaViewModel = hiltViewModel()
) {
    val ui by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mensa", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack, modifier = Modifier.testTag("mensa_back_button")) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (!ui.supported) {
                InfoState(
                    icon = Icons.Outlined.Restaurant,
                    title = "Keine Daten zur Mensa",
                    message = "Für deine Schule gibt es keinen Mensaplan in der App."
                )
            } else {
                PullToRefreshBox(
                    isRefreshing = ui.isRefreshing,
                    onRefresh = viewModel::refresh,
                    modifier = Modifier.fillMaxSize()
                ) {
                    when {
                        ui.isLoading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        ui.data == null -> BoxWithConstraints(Modifier.fillMaxSize()) {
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
                                Text(
                                    ui.error ?: "Mensaplan konnte nicht geladen werden.",
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(onClick = { viewModel.load() }) { Text("Erneut versuchen") }
                            }
                        }
                        else -> MensaContent(
                            ui         = ui,
                            data       = ui.data!!,
                            onVeg      = viewModel::setVegetarian,
                            onPrev     = viewModel::previousWeek,
                            onNext     = viewModel::nextWeek,
                            onThisWeek = viewModel::goToCurrentWeek
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MensaContent(
    ui: MensaUiState,
    data: MensaData,
    onVeg: (Boolean) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onThisWeek: () -> Unit
) {
    val today       = LocalDate.now()
    val todayMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val monday      = todayMonday.plusWeeks(ui.weekOffset.toLong())
    val friday      = monday.plusDays(4)
    val kw          = monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
    val dateFmt     = DateTimeFormatter.ofPattern("dd.MM.")
    val dateFmtY    = DateTimeFormatter.ofPattern("dd.MM.yyyy")

    val base    = data.findPlan(MensaConfig.seasonFor(monday), ui.vegetarian)
    val baseIdx = base?.let { MensaConfig.weekIndex(monday, it.weeks.size) } ?: 0

    val entries: List<Pair<MensaDay, LocalDate?>> = run {
        val result = mutableListOf<Pair<MensaDay, LocalDate?>>()
        for (i in 0..4) {
            val date = monday.plusDays(i.toLong())
            val plan = data.findPlan(MensaConfig.seasonFor(date), ui.vegetarian) ?: continue
            val week = plan.weeks.getOrNull(MensaConfig.weekIndex(monday, plan.weeks.size))
                ?: continue
            week.days.getOrNull(i)?.let { result.add(it to date) }
        }
        base?.weeks?.getOrNull(baseIdx)?.days?.drop(5)?.forEach { result.add(it to null) }
        result
    }

    var previewDish by remember { mutableStateOf<Pair<String, String>?>(null) }

    previewDish?.let { (title, url) ->
        MensaImagePreviewDialog(
            title = title,
            imageUrl = url,
            onDismiss = { previewDish = null }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTablet = maxWidth >= 600.dp
        val listState = rememberLazyListState()
        var lastAutoScrolledWeek by rememberSaveable { mutableStateOf<Int?>(null) }

        LaunchedEffect(ui.weekOffset, entries.size, isTablet) {
            if (entries.isNotEmpty() && lastAutoScrolledWeek != ui.weekOffset) {
                val targetIndex = computeMensaScrollIndex(
                    entryDates = entries.map { it.second },
                    today = today,
                    isTablet = isTablet
                )
                if (targetIndex != null) {
                    listState.animateScrollToItem(targetIndex)
                } else if (lastAutoScrolledWeek != null) {
                    listState.animateScrollToItem(0)
                }
                lastAutoScrolledWeek = ui.weekOffset
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!ui.vegetarian, { onVeg(false) }, { Text("Standard") })
                    FilterChip(ui.vegetarian, { onVeg(true) }, { Text("Vegetarisch") })
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onPrev) { Icon(Icons.Filled.ChevronLeft, "Vorherige Woche") }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "KW $kw · ${monday.format(dateFmt)}–${friday.format(dateFmtY)}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (base != null) {
                            Text(
                                "Woche ${baseIdx + 1} von ${base.weeks.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = onNext) { Icon(Icons.Filled.ChevronRight, "Nächste Woche") }
                }
                if (ui.weekOffset != (if (today.dayOfWeek.value >= 6) 1 else 0)) {
                    TextButton(onClick = onThisWeek, modifier = Modifier.fillMaxWidth()) {
                        Text("Zur aktuellen Woche")
                    }
                }
                if (data.fromCache) {
                    Text(
                        "Offline – zuletzt gespeicherter Plan",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Center
                    )
                }
                HorizontalDivider(
                    modifier = Modifier.padding(top = 6.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                )
            }

            if (entries.isEmpty()) {
                item {
                    InfoState(
                        icon = Icons.Outlined.Restaurant,
                        title = "Keine Daten zur Mensa",
                        message = "Für diese Woche ist kein Plan vorhanden."
                    )
                }
            } else {
                if (isTablet) {
                    val rows = entries.chunked(2)
                    itemsIndexed(rows, key = { i, r -> "${monday}_row_${i}_${r.first().first.name}" }) { _, row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            row.forEach { (day, date) ->
                                Box(modifier = Modifier.weight(1f)) {
                                    MensaDayCard(
                                        day     = day,
                                        date    = date,
                                        isToday = date == today,
                                        isPast  = date != null && date.isBefore(today),
                                        legend  = data.legend,
                                        onPreviewImage = { title, url -> previewDish = title to url }
                                    )
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    itemsIndexed(entries, key = { i, e -> "${monday}_${e.first.name}_$i" }) { _, entry ->
                        val (day, date) = entry
                        MensaDayCard(
                            day     = day,
                            date    = date,
                            isToday = date == today,
                            isPast  = date != null && date.isBefore(today),
                            legend  = data.legend,
                            onPreviewImage = { title, url -> previewDish = title to url }
                        )
                    }
                }

                item {
                    Text(
                        "Angaben ohne Gewähr. Bitte Allergene bei Bedarf vor Ort nachfragen.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

internal fun computeMensaScrollIndex(
    entryDates: List<LocalDate?>,
    today: LocalDate,
    isTablet: Boolean,
    headerItemCount: Int = 2
): Int? {
    if (entryDates.isEmpty()) return null
    val todayIdx = entryDates.indexOfFirst { it == today }
    val targetIdx = if (todayIdx >= 0) {
        todayIdx
    } else {
        entryDates.indexOfFirst { it != null && !it.isBefore(today) }
    }
    if (targetIdx <= 0) return null
    return headerItemCount + if (isTablet) targetIdx / 2 else targetIdx
}

// =============================================================
// DAY CARD
// =============================================================
@Composable
private fun MensaDayCard(
    day: MensaDay,
    date: LocalDate?,
    isToday: Boolean,
    isPast: Boolean,
    legend: Map<String, String>,
    onPreviewImage: (String, String) -> Unit
) {
    var expanded by remember(day.name, day.dish) { mutableStateOf(false) }
    var imageFailed by remember(day.imageUrl) { mutableStateOf(false) }
    var imageLoaded by remember(day.imageUrl) { mutableStateOf(false) }
    val context = LocalContext.current

    val surface   = MaterialTheme.colorScheme.surface
    val cardColor = if (isToday)
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f).compositeOver(surface)
    else surface
    val textAlpha = if (isPast) 0.55f else 1f

    val lines = day.dish.split(";").map { it.trim() }.filter { it.isNotBlank() }
    val hasDish = lines.isNotEmpty()
    val dishTitle = lines.firstOrNull().orEmpty()
    val showImage = hasDish && !day.imageUrl.isNullOrBlank() && !imageFailed

    Card(
        modifier  = Modifier
            .fillMaxWidth()
            .clickable(enabled = hasDish) { expanded = !expanded },
        shape     = RoundedCornerShape(14.dp),
        colors    = CardDefaults.cardColors(containerColor = cardColor),
        border    = BorderStroke(
            1.dp,
            if (isToday) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        elevation = CardDefaults.cardElevation(if (isPast) 0.dp else 1.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .animateContentSize()
        ) {
            if (showImage) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, top = 12.dp)
                        .height(148.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f))
                        .then(
                            if (imageLoaded) {
                                Modifier.clickable { onPreviewImage(dishTitle, day.imageUrl!!) }
                            } else Modifier
                        )
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(day.imageUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = dishTitle.ifBlank { day.name },
                        contentScale = ContentScale.Crop,
                        onLoading = { imageLoaded = false },
                        onSuccess = { imageLoaded = true },
                        onError = { imageFailed = true },
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(if (isPast) 0.72f else 1f)
                    )
                }
            }

            Row(
                modifier = Modifier.padding(
                    start = 14.dp,
                    end = 14.dp,
                    top = if (showImage) 12.dp else 14.dp,
                    bottom = 14.dp
                ),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.width(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        day.name.take(2),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isToday) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface.copy(alpha = textAlpha)
                    )
                    if (date != null) {
                        Text(
                            date.format(DateTimeFormatter.ofPattern("dd.MM.")),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha)
                        )
                    }
                }

                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!hasDish) {
                        Text(
                            "Kein Eintrag",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha)
                        )
                    } else {
                        Text(
                            lines.first(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = textAlpha)
                        )
                        lines.drop(1).forEach {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha)
                            )
                        }
                    }
                }

                if (hasDish) {
                    Icon(
                        if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        null,
                        Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = textAlpha)
                    )
                }
            }

            if (expanded && hasDish) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                )
                Column(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        "Allergene",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (day.allergens.isEmpty()) {
                        Text(
                            "Keine Allergene eingetragen",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        day.allergens.forEach { code ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    code,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(20.dp)
                                )
                                Text(
                                    legend[code] ?: "Unbekannt",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MensaImagePreviewDialog(
    title: String,
    imageUrl: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember(imageUrl) { mutableFloatStateOf(1f) }
    var offset by remember(imageUrl) { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Schließen", tint = Color.White)
                    }
                    Text(
                        text = title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .pointerInput(imageUrl) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                scale = (scale * zoom).coerceIn(1f, 4f)
                                offset = if (scale <= 1f) Offset.Zero else offset + pan
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(imageUrl)
                            .crossfade(true)
                            .build(),
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoState(icon: ImageVector, title: String, message: String) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.size(76.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    icon,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
            }
        }
        Spacer(Modifier.height(14.dp))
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