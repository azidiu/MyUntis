package com.myuntis.app.ui.screens.main

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.myuntis.app.data.notifications.DuckOverlayLayoutState
import com.myuntis.app.data.notifications.NavRequests
import com.myuntis.app.ui.navigation.Screen
import com.myuntis.app.ui.navigation.bottomNavItems
import com.myuntis.app.ui.navigation.buildTabletNavItems
import com.myuntis.app.ui.screens.board.BoardScreen
import com.myuntis.app.ui.screens.classreg.ClassRegScreen
import com.myuntis.app.ui.screens.dashboard.DashboardScreen
import com.myuntis.app.ui.screens.exams.ExamsScreen
import com.myuntis.app.ui.screens.grades.GradesScreen
import com.myuntis.app.ui.screens.homework.HomeworkScreen
import com.myuntis.app.ui.screens.mensa.MensaScreen
import com.myuntis.app.ui.screens.messages.MessagesScreen
import com.myuntis.app.ui.screens.schoolinfo.SchoolInfoScreen
import com.myuntis.app.ui.screens.settings.SettingsScreen
import com.myuntis.app.ui.screens.timetable.TimetableScreen
import com.myuntis.app.ui.theme.UpdateAlert

@Composable
fun MainScreen(
    onLogout: () -> Unit,
    onNavigate: (String) -> Unit = {}
) {
    val mainViewModel: MainViewModel = hiltViewModel()
    val tabletFlags by mainViewModel.tabletNavFlags.collectAsStateWithLifecycle()
    val appUpdateState by mainViewModel.appUpdateState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // App comes back from background → renew session if it is older than 5 min
    DisposableEffect(context) {
        val activity = context.findComponentActivity()
        if (activity == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> mainViewModel.onAppResumed()
                    Lifecycle.Event.ON_STOP  -> mainViewModel.onAppStopped()
                    else -> {}
                }
            }
            activity.lifecycle.addObserver(observer)
            onDispose { activity.lifecycle.removeObserver(observer) }
        }
    }

    val innerNavController = rememberNavController()
    val navBackStackEntry  by innerNavController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination

    val phoneInnerRoutes = remember {
        setOf(
            Screen.Dashboard.route,
            Screen.Timetable.route,
            Screen.Homework.route,
            Screen.Grades.route,
            Screen.Settings.route
        )
    }

    val railItems = remember(tabletFlags) {
        buildTabletNavItems(
            mensaAvailable = tabletFlags.mensaAvailable,
            schoolInfoAvailable = tabletFlags.schoolInfoAvailable,
            boardAvailable = tabletFlags.boardAvailable,
            customOrder = tabletFlags.customTileOrder
        )
    }
    val tabletInnerRoutes = remember(railItems) {
        railItems.map { it.screen.route }.toSet()
    }

    // One shared size for all bottom bar labels: shrinks until the longest one fits on one line
    var navLabelSize by remember { mutableFloatStateOf(12f) }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        LaunchedEffect(useNavigationRail, currentDestination?.route) {
            DuckOverlayLayoutState.setMainLayout(
                useRail = useNavigationRail,
                innerRoute = currentDestination?.route
            )
        }

        // On tablet, all rail items live inside innerNavController so the left NavigationRail stays visible.
        // On phone, the 5 bottom-bar tabs use innerNavController and secondary screens push to AppNavGraph.
        val smartNavigate: (String) -> Unit = { route ->
            val activeInner = if (useNavigationRail) tabletInnerRoutes else phoneInnerRoutes
            if (route in activeInner) {
                innerNavController.navigate(route) {
                    popUpTo(innerNavController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState    = true
                }
            } else {
                onNavigate(route)
            }
        }

        // A tapped notification asks to open a screen
        val requestedRoute by NavRequests.route.collectAsState()
        LaunchedEffect(requestedRoute, useNavigationRail) {
            requestedRoute?.let { rawRoute ->
                if (rawRoute == "homework_notes") {
                    NavRequests.requestNotesTab()
                    smartNavigate(Screen.Homework.route)
                } else {
                    smartNavigate(rawRoute)
                }
                NavRequests.consume()
            }
        }

        Scaffold(
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar {
                        bottomNavItems.forEach { item ->
                            val isSelected = currentDestination?.hierarchy
                                ?.any { it.route == item.screen.route } == true

                            NavigationBarItem(
                                selected = isSelected,
                                onClick  = { smartNavigate(item.screen.route) },
                                modifier = Modifier.testTag("bottom_nav_${item.screen.route}"),
                                icon     = {
                                    SettingsNavIcon(
                                        isSettings = item.screen == Screen.Settings,
                                        showUpdateBadge = appUpdateState.updateAvailable,
                                        isSelected = isSelected,
                                        selectedIcon = item.selectedIcon,
                                        unselectedIcon = item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.label,
                                        fontSize = navLabelSize.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        onTextLayout = { r ->
                                            if (r.didOverflowWidth && navLabelSize > 8f) navLabelSize -= 0.5f
                                        }
                                    )
                                },
                                alwaysShowLabel = true
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        modifier = Modifier.widthIn(min = 86.dp),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        header = {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.School,
                                    contentDescription = "MyUntis",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier
                                        .padding(10.dp)
                                        .size(22.dp)
                                )
                            }
                        }
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Spacer(modifier = Modifier.height(4.dp))
                            railItems.forEach { item ->
                                val isSelected = currentDestination?.hierarchy
                                    ?.any { it.route == item.screen.route } == true

                                NavigationRailItem(
                                    selected = isSelected,
                                    onClick  = { smartNavigate(item.screen.route) },
                                    modifier = Modifier.testTag("rail_nav_${item.screen.route}"),
                                    icon     = {
                                        SettingsNavIcon(
                                            isSettings = item.screen == Screen.Settings,
                                            showUpdateBadge = appUpdateState.updateAvailable,
                                            isSelected = isSelected,
                                            selectedIcon = item.selectedIcon,
                                            unselectedIcon = item.unselectedIcon,
                                            contentDescription = item.label.replace("\n", " ")
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = item.label,
                                            fontSize = 10.sp,
                                            lineHeight = 12.sp,
                                            textAlign = TextAlign.Center,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    alwaysShowLabel = true
                                )
                            }
                        }
                    }
                    VerticalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    NavHost(
                        navController    = innerNavController,
                        startDestination = Screen.Dashboard.route,
                        modifier         = Modifier.fillMaxSize(),
                        enterTransition  = { fadeIn(tween(200)) },
                        exitTransition   = { fadeOut(tween(200)) }
                    ) {
                        composable(Screen.Dashboard.route) {
                            DashboardScreen(onNavigate = smartNavigate)
                        }
                        composable(Screen.Timetable.route) { TimetableScreen() }
                        composable(Screen.Messages.route)  { MessagesScreen(onBack = null) }
                        composable(Screen.Grades.route)    { GradesScreen() }
                        composable(Screen.Exams.route)     { ExamsScreen(onBack = null) }
                        composable(Screen.Board.route)     { BoardScreen(onBack = null) }
                        composable(Screen.Mensa.route)     { MensaScreen(onBack = null) }
                        composable(Screen.Homework.route)  { HomeworkScreen() }
                        composable(Screen.ClassReg.route)  { ClassRegScreen(onBack = null) }
                        composable(Screen.SchoolInfo.route) { SchoolInfoScreen(onBack = null) }
                        composable(Screen.Settings.route)  {
                            SettingsScreen(onLogout = onLogout)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsNavIcon(
    isSettings: Boolean,
    showUpdateBadge: Boolean,
    isSelected: Boolean,
    selectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    unselectedIcon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String
) {
    val iconVector = if (isSelected) selectedIcon else unselectedIcon
    if (isSettings && showUpdateBadge) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = UpdateAlert,
                    modifier = Modifier
                        .size(9.dp)
                        .testTag("settings_update_badge")
                )
            }
        ) {
            Icon(
                imageVector = iconVector,
                contentDescription = "$contentDescription (Update verfügbar)"
            )
        }
    } else {
        Icon(
            imageVector = iconVector,
            contentDescription = contentDescription
        )
    }
}

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper    -> baseContext.findComponentActivity()
    else                 -> null
}