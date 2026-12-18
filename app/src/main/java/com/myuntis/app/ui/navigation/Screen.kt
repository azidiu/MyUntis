package com.myuntis.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.vector.ImageVector

sealed class Screen(val route: String) {
    object Login     : Screen("login")
    object Main      : Screen("main")
    object Dashboard : Screen("dashboard")
    object Timetable : Screen("timetable")
    object Homework  : Screen("homework")
    object Grades    : Screen("grades")
    object Absences  : Screen("absences")
    object Messages  : Screen("messages")
    object Settings  : Screen("settings")
    object ClassReg : Screen("classreg")
    object Exams    : Screen("exams")
    object Mensa : Screen("mensa")
    object Board : Screen("board")
    object SchoolInfo : Screen("schoolinfo")
}

data class BottomNavItem(
    val screen: Screen,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

val bottomNavItems = listOf(
    BottomNavItem(
        screen = Screen.Dashboard,
        label  = "Start",
        selectedIcon   = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home
    ),
    BottomNavItem(
        screen = Screen.Timetable,
        label  = "Stundenplan",
        selectedIcon   = Icons.Filled.CalendarMonth,
        unselectedIcon = Icons.Outlined.CalendarMonth
    ),
    BottomNavItem(
        screen = Screen.Homework,
        label  = "Aufgaben",
        selectedIcon   = Icons.AutoMirrored.Filled.Assignment,
        unselectedIcon = Icons.AutoMirrored.Outlined.Assignment
    ),
    BottomNavItem(
        screen = Screen.Grades,
        label  = "Noten",
        selectedIcon   = Icons.Filled.Star,
        unselectedIcon = Icons.Outlined.Star
    ),
    BottomNavItem(
        screen = Screen.Settings,
        label  = "Einstellungen",
        selectedIcon   = Icons.Filled.Settings,
        unselectedIcon = Icons.Outlined.Settings
    )
)

fun buildTabletNavItems(
    mensaAvailable: Boolean,
    schoolInfoAvailable: Boolean,
    boardAvailable: Boolean,
    customOrder: List<String> = emptyList()
): List<BottomNavItem> {
    val start = BottomNavItem(
        screen = Screen.Dashboard,
        label = "Start",
        selectedIcon = Icons.Filled.Home,
        unselectedIcon = Icons.Outlined.Home
    )
    val available = buildList {
        add(
            BottomNavItem(
                screen = Screen.Timetable,
                label = "Stundenplan",
                selectedIcon = Icons.Filled.CalendarMonth,
                unselectedIcon = Icons.Outlined.CalendarMonth
            )
        )
        add(
            BottomNavItem(
                screen = Screen.Messages,
                label = "Nachrichten",
                selectedIcon = Icons.Filled.Email,
                unselectedIcon = Icons.Outlined.Email
            )
        )
        add(
            BottomNavItem(
                screen = Screen.Grades,
                label = "Noten",
                selectedIcon = Icons.Filled.Star,
                unselectedIcon = Icons.Outlined.Star
            )
        )
        add(
            BottomNavItem(
                screen = Screen.Exams,
                label = "Prüfungen",
                selectedIcon = Icons.Filled.School,
                unselectedIcon = Icons.Outlined.School
            )
        )
        if (boardAvailable) {
            add(
                BottomNavItem(
                    screen = Screen.Board,
                    label = "Schwarzes\nBrett",
                    selectedIcon = Icons.Filled.Forum,
                    unselectedIcon = Icons.Outlined.Forum
                )
            )
        }
        if (mensaAvailable) {
            add(
                BottomNavItem(
                    screen = Screen.Mensa,
                    label = "Mensa",
                    selectedIcon = Icons.Filled.Restaurant,
                    unselectedIcon = Icons.Outlined.Restaurant
                )
            )
        }
        add(
            BottomNavItem(
                screen = Screen.Homework,
                label = "Aufgaben",
                selectedIcon = Icons.AutoMirrored.Filled.Assignment,
                unselectedIcon = Icons.AutoMirrored.Outlined.Assignment
            )
        )
        add(
            BottomNavItem(
                screen = Screen.ClassReg,
                label = "Klassenbuch",
                selectedIcon = Icons.AutoMirrored.Filled.MenuBook,
                unselectedIcon = Icons.AutoMirrored.Outlined.MenuBook
            )
        )
        if (schoolInfoAvailable) {
            add(
                BottomNavItem(
                    screen = Screen.SchoolInfo,
                    label = "Schulinfos",
                    selectedIcon = Icons.Filled.FolderOpen,
                    unselectedIcon = Icons.Outlined.FolderOpen
                )
            )
        }
        add(
            BottomNavItem(
                screen = Screen.Settings,
                label = "Einstellungen",
                selectedIcon = Icons.Filled.Settings,
                unselectedIcon = Icons.Outlined.Settings
            )
        )
    }

    if (customOrder.isEmpty()) return listOf(start) + available
    val byRoute = available.associateBy { it.screen.route }
    val ordered = customOrder.mapNotNull { byRoute[it] }
    val missing = available.filter { it.screen.route !in customOrder }
    return listOf(start) + ordered + missing
}