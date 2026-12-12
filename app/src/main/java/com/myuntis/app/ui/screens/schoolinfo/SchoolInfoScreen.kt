package com.myuntis.app.ui.screens.schoolinfo

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.myuntis.app.data.network.NetworkResult
import com.myuntis.app.data.repository.SchoolInfoRepository
import com.myuntis.app.domain.model.SchoolInfoBadge
import com.myuntis.app.domain.model.SchoolInfoCategory
import com.myuntis.app.domain.model.SchoolInfoData
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

// =============================================================
// VIEW MODEL
// =============================================================
data class SchoolInfoUiState(
    val supported: Boolean = true,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val data: SchoolInfoData? = null,
    val error: String? = null,
    val query: String = "",
    val selectedCategoryIndex: Int? = null
) {
    val selectedCategory: SchoolInfoCategory?
        get() = selectedCategoryIndex?.let { idx ->
            data?.categories?.firstOrNull { it.index == idx }
        }
}

@HiltViewModel
class SchoolInfoViewModel @Inject constructor(
    private val repository: SchoolInfoRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SchoolInfoUiState())
    val uiState: StateFlow<SchoolInfoUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val supported = repository.supportedFlow.first()
            _uiState.update { it.copy(supported = supported, isLoading = supported) }
            if (supported) load(fromPull = false)
        }
    }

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
            when (val result = repository.getSchoolInfo()) {
                is NetworkResult.Success ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            data = result.data,
                            error = null
                        )
                    }
                is NetworkResult.Error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            error = if (it.data == null) result.message else null
                        )
                    }
                else -> _uiState.update { it.copy(isLoading = false, isRefreshing = false) }
            }
        }
    }

    fun onQueryChange(newQuery: String) {
        _uiState.update { it.copy(query = newQuery) }
    }

    fun openCategory(category: SchoolInfoCategory) {
        _uiState.update { it.copy(selectedCategoryIndex = category.index) }
    }

    fun closeCategory() {
        _uiState.update { it.copy(selectedCategoryIndex = null) }
    }
}

// =============================================================
// SCREEN
// =============================================================
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchoolInfoScreen(
    onBack: (() -> Unit)? = null,
    viewModel: SchoolInfoViewModel = hiltViewModel()
) {
    val ui by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val openUrl: (String) -> Unit = { url ->
        val opened = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        }.isSuccess
        if (!opened) {
            scope.launch {
                snackbarHostState.showSnackbar("Link konnte nicht geöffnet werden.")
            }
        }
    }

    var displayedCategory by remember { mutableStateOf<SchoolInfoCategory?>(null) }
    val activeCategory = ui.selectedCategory
    if (activeCategory != null) {
        displayedCategory = activeCategory
    }

    val detailProgress by animateFloatAsState(
        targetValue = if (activeCategory != null) 1f else 0f,
        animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing),
        finishedListener = { finalValue ->
            if (finalValue == 0f && ui.selectedCategory == null) {
                displayedCategory = null
            }
        },
        label = "school_info_detail_progress"
    )

    BackHandler(enabled = activeCategory != null) {
        viewModel.closeCategory()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // ── Stage 1: Übersichtsebene (shifts ~24% left when detail slides in) ──
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = -size.width * 0.24f * detailProgress
                }
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text("Schulinformationen", fontWeight = FontWeight.Bold) },
                        navigationIcon = {
                            if (onBack != null) {
                                IconButton(
                                    onClick = onBack,
                                    modifier = Modifier.testTag("school_info_back_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Zurück")
                                }
                            }
                        }
                    )
                },
                snackbarHost = { SnackbarHost(snackbarHostState) }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                ) {
                    if (!ui.supported) {
                        SchoolInfoEmptyState(
                            icon = Icons.Outlined.Info,
                            title = "Keine Schulinformationen",
                            message = "Für deine Schule sind keine Schulinformationen in der App hinterlegt."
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
                                            ui.error ?: "Schulinformationen konnten nicht geladen werden.",
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(Modifier.height(16.dp))
                                        Button(
                                            onClick = { viewModel.load() },
                                            modifier = Modifier.testTag("school_info_retry_button")
                                        ) {
                                            Text("Erneut versuchen")
                                        }
                                    }
                                }
                                else -> SchoolInfoOverviewContent(
                                    data = ui.data!!,
                                    query = ui.query,
                                    onQueryChange = viewModel::onQueryChange,
                                    onSelectCategory = viewModel::openCategory,
                                    onOpenUrl = openUrl
                                )
                            }
                        }
                    }
                }
            }

            // Subtle backdrop scrim + touch blocker while detail view is active/animating
            if (detailProgress > 0.001f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.14f * detailProgress))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                )
            }
        }

        // ── Stage 2: Detailsebene (full-screen slide-in from right) ──
        val categoryForDetail = displayedCategory
        if (categoryForDetail != null && (activeCategory != null || detailProgress > 0.001f)) {
            SchoolInfoDetailOverlay(
                category = categoryForDetail,
                progress = detailProgress,
                onClose = viewModel::closeCategory,
                onOpenUrl = openUrl
            )
        }
    }
}

@Composable
private fun SchoolInfoOverviewContent(
    data: SchoolInfoData,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelectCategory: (SchoolInfoCategory) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val searchHits = remember(data, query) {
        SchoolInfoRepository.searchCategoryLinks(data, query)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = if (maxWidth >= 600.dp) 3 else 2

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (data.fromCache) {
                item(key = "offline_banner", span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Outlined.CloudOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                "Offline-Stand – wird bei Verbindung aktualisiert",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            // Full-width search box at the top of the scrollable area (no filter chips)
            item(key = "search_box", span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("school_info_search_input"),
                    placeholder = {
                        Text(
                            "Suchen – z. B. WebUntis, Mensa …",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = "Suchen"
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = { onQueryChange("") },
                                modifier = Modifier.testTag("school_info_search_clear")
                            ) {
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Suche leeren"
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    )
                )
            }

            if (query.isBlank()) {
                // Homepage row directly below search box
                items(
                    items = data.startLinks,
                    key = { "start_${it.url}_${it.title}" },
                    span = { GridItemSpan(maxLineSpan) }
                ) { startLink ->
                    SchoolInfoLinkRow(
                        badge = startLink.badge,
                        title = startLink.title,
                        subtitle = startLink.homepageMetaLine,
                        onClick = { onOpenUrl(startLink.url) },
                        modifier = Modifier.testTag("school_info_homepage_row")
                    )
                }

                // Category tiles grid
                items(
                    items = data.categories,
                    key = { "cat_${it.index}" }
                ) { category ->
                    SchoolInfoCategoryTile(
                        category = category,
                        onClick = { onSelectCategory(category) }
                    )
                }
            } else {
                // Flat hit list across all categories
                if (searchHits.isEmpty()) {
                    item(key = "no_hits", span = { GridItemSpan(maxLineSpan) }) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp, horizontal = 16.dp)
                                .testTag("school_info_no_hits"),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Outlined.SearchOff,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            )
                            Text(
                                "Keine Treffer",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                } else {
                    items(
                        items = searchHits,
                        key = { "hit_${it.categoryTitle}_${it.link.url}_${it.link.title}" },
                        span = { GridItemSpan(maxLineSpan) }
                    ) { hit ->
                        SchoolInfoLinkRow(
                            badge = hit.link.badge,
                            title = hit.link.title,
                            subtitle = hit.categoryTitle,
                            onClick = { onOpenUrl(hit.link.url) }
                        )
                    }
                }
            }

            item(key = "bottom_spacer", span = { GridItemSpan(maxLineSpan) }) {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SchoolInfoCategoryTile(
    category: SchoolInfoCategory,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 156.dp)
            .testTag("school_info_tile_${category.index}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 156.dp)
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = category.formattedNumber,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            Text(
                text = category.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 19.sp,
                modifier = Modifier.padding(vertical = 8.dp)
            )

            Text(
                text = category.linkCountLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SchoolInfoDetailOverlay(
    category: SchoolInfoCategory,
    progress: Float,
    onClose: () -> Unit,
    onOpenUrl: (String) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = size.width * (1f - progress)
            },
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 1.dp,
        shadowElevation = 10.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                )
        ) {
            // Top bar with "‹ Zurück" button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onClose,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("school_info_detail_back"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = "Zurück",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item(key = "detail_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = category.formattedNumber,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = category.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                items(
                    items = category.links,
                    key = { "${it.url}_${it.title}" }
                ) { link ->
                    SchoolInfoLinkRow(
                        badge = link.badge,
                        title = link.title,
                        subtitle = link.metaLine,
                        onClick = { onOpenUrl(link.url) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SchoolInfoLinkRow(
    badge: SchoolInfoBadge,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SchoolInfoTypeBadge(badge = badge)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = "Link öffnen",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SchoolInfoTypeBadge(badge: SchoolInfoBadge) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accent = when (badge) {
        SchoolInfoBadge.PDF -> if (isDark) Color(0xFFEF9A9A) else Color(0xFFC62828)
        SchoolInfoBadge.WEB -> if (isDark) Color(0xFF90CAF9) else Color(0xFF1565C0)
        SchoolInfoBadge.VID -> if (isDark) Color(0xFF80CBC4) else Color(0xFF00695C)
        SchoolInfoBadge.FRM -> if (isDark) Color(0xFFCE93D8) else Color(0xFF6A1B9A)
    }

    Surface(
        modifier = Modifier.widthIn(min = 44.dp),
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = if (isDark) 0.18f else 0.12f)
    ) {
        Text(
            text = badge.label,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = accent,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SchoolInfoEmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
