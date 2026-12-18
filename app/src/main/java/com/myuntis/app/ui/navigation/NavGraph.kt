package com.myuntis.app.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.myuntis.app.data.notifications.DuckOverlayLayoutState
import com.myuntis.app.data.notifications.NavRequests
import com.myuntis.app.data.repository.AppUpdateRepository
import com.myuntis.app.ui.components.DuckCompanionOverlay
import com.myuntis.app.ui.components.DuckOverlayViewModel
import com.myuntis.app.ui.screens.board.BoardScreen
import com.myuntis.app.ui.screens.classreg.ClassRegScreen
import com.myuntis.app.ui.screens.exams.ExamsScreen
import com.myuntis.app.ui.screens.login.LoginScreen
import com.myuntis.app.ui.screens.main.MainScreen
import com.myuntis.app.ui.screens.mensa.MensaScreen
import com.myuntis.app.ui.screens.messages.MessagesScreen
import com.myuntis.app.ui.screens.schoolinfo.SchoolInfoScreen
import com.myuntis.app.ui.theme.UpdateAlert
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppUpdateViewModel @Inject constructor(
    private val appUpdateRepository: AppUpdateRepository
) : ViewModel() {
    val updateState = appUpdateRepository.state
    val showStartupPrompt = appUpdateRepository.showStartupPrompt

    init {
        viewModelScope.launch {
            appUpdateRepository.checkOnStartup()
        }
    }

    fun dismissPrompt() {
        appUpdateRepository.dismissStartupPrompt()
    }
}

// =============================================================
// APP NAV GRAPH
// =============================================================
// The root navigation graph of the entire app.
// Handles only the top-level flow: Login ↔ Main.
// The bottom navigation within Main is in MainScreen.kt.
//
// Navigation flow:
//   Login ──(success)──▶ Main
//   Main  ──(logout) ──▶ Login
// =============================================================
@Composable
fun AppNavGraph(
    updateViewModel: AppUpdateViewModel = hiltViewModel(),
    duckViewModel: DuckOverlayViewModel = hiltViewModel()
) {
    val navController = rememberNavController()
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = currentBackStackEntry?.destination?.route
    val updateState by updateViewModel.updateState.collectAsStateWithLifecycle()
    val showStartupPrompt by updateViewModel.showStartupPrompt.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current

    val duckEnabled by duckViewModel.duckEnabled.collectAsStateWithLifecycle()
    val duckModelSource by duckViewModel.duckModelSource.collectAsStateWithLifecycle()
    val duckAppearance by duckViewModel.duckAppearance.collectAsStateWithLifecycle()
    val duckSkinOverride by duckViewModel.selectedSkinOverride.collectAsStateWithLifecycle()
    val duckFaceOverride by duckViewModel.selectedFaceOverride.collectAsStateWithLifecycle()
    val duckPreviewLoopAnimation by duckViewModel.duckPreviewLoopAnimation.collectAsStateWithLifecycle()
    val duckBubbleOpen by duckViewModel.duckBubbleOpen.collectAsStateWithLifecycle()
    val duckReplyText by duckViewModel.duckReplyText.collectAsStateWithLifecycle()
    val duckOneShotAnimation by duckViewModel.duckOneShotAnimation.collectAsStateWithLifecycle()
    val duckOneShotNonce by duckViewModel.duckOneShotNonce.collectAsStateWithLifecycle()

    val useNavigationRail by DuckOverlayLayoutState.useNavigationRail.collectAsStateWithLifecycle()
    val innerRoute by DuckOverlayLayoutState.innerRoute.collectAsStateWithLifecycle()
    val homeworkNotesTabActive by DuckOverlayLayoutState.homeworkNotesTabActive.collectAsStateWithLifecycle()
    val boardFabVisible by DuckOverlayLayoutState.boardFabVisible.collectAsStateWithLifecycle()
    val messagesFabVisible by DuckOverlayLayoutState.messagesFabVisible.collectAsStateWithLifecycle()

    if (showStartupPrompt && updateState.updateAvailable && currentRoute != Screen.Login.route) {
        AlertDialog(
            onDismissRequest = { updateViewModel.dismissPrompt() },
            icon = {
                Icon(
                    imageVector = Icons.Outlined.SystemUpdate,
                    contentDescription = null,
                    tint = UpdateAlert
                )
            },
            title = { Text("Update verfügbar") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = updateState.versionSummaryLine,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Auf GitHub steht eine neuere Version von MyUntis zum Herunterladen bereit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        updateViewModel.dismissPrompt()
                        runCatching { uriHandler.openUri(updateState.downloadUrl) }
                    },
                    modifier = Modifier.testTag("update_dialog_download")
                ) {
                    Text("Herunterladen")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { updateViewModel.dismissPrompt() },
                    modifier = Modifier.testTag("update_dialog_dismiss")
                ) {
                    Text("Später")
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    NavHost(
        navController = navController,
        // Always start at Login; LoginViewModel auto-navigates
        // to Main if the user is already logged in
        startDestination = Screen.Login.route,
        enterTransition = {
            slideInHorizontally(
                initialOffsetX = { it },
                animationSpec = tween(300)
            ) + fadeIn(tween(300))
        },
        exitTransition = {
            slideOutHorizontally(
                targetOffsetX = { -it },
                animationSpec = tween(300)
            ) + fadeOut(tween(300))
        },
        popEnterTransition = {
            slideInHorizontally(
                initialOffsetX = { -it },
                animationSpec = tween(300)
            ) + fadeIn(tween(300))
        },
        popExitTransition = {
            slideOutHorizontally(
                targetOffsetX = { it },
                animationSpec = tween(300)
            ) + fadeOut(tween(300))
        }
    ) {
        // ---- LOGIN ----
        composable(Screen.Login.route) {
            LoginScreen(
                onLoginSuccess = {
                    navController.navigate(Screen.Main.route) {
                        // Remove Login from backstack: Back button exits app
                        popUpTo(Screen.Login.route) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            )
        }

        // ---- MAIN (with bottom navigation) ----
        composable(Screen.Main.route) {
            MainScreen(
                onLogout = {
                    navController.navigate(Screen.Login.route) {
                        popUpTo(Screen.Main.route) { inclusive = true }
                        launchSingleTop = true
                    }
                },
                onNavigate = { route ->
                    navController.navigate(route)
                }
            )
        }

        composable(Screen.ClassReg.route) {
            ClassRegScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Exams.route) {
            ExamsScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Mensa.route) {
            MensaScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Board.route) {
            BoardScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.Messages.route) {
            MessagesScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.SchoolInfo.route) {
            SchoolInfoScreen(onBack = { navController.popBackStack() })
        }
    }

    if (duckEnabled && currentRoute != null && currentRoute != Screen.Login.route) {
        val isOnMain = currentRoute == Screen.Main.route
        val hasBottomNavBar = isOnMain && !useNavigationRail
        val hasFab = when {
            currentRoute == Screen.Board.route || (isOnMain && innerRoute == Screen.Board.route) ->
                boardFabVisible
            currentRoute == Screen.Messages.route || (isOnMain && innerRoute == Screen.Messages.route) ->
                messagesFabVisible
            isOnMain && innerRoute == Screen.Homework.route ->
                homeworkNotesTabActive
            else -> false
        }
        val bottomClearance = (if (hasBottomNavBar) 84.dp else 8.dp) + (if (hasFab) 76.dp else 0.dp)

        val navigateFromDuck: (String) -> Unit = { targetRoute ->
            val phoneInnerRoutes = setOf(
                Screen.Dashboard.route,
                Screen.Timetable.route,
                Screen.Homework.route,
                Screen.Grades.route,
                Screen.Settings.route
            )
            if (useNavigationRail || targetRoute in phoneInnerRoutes) {
                if (currentRoute != Screen.Main.route) {
                    navController.popBackStack(Screen.Main.route, inclusive = false)
                }
                NavRequests.request(targetRoute)
            } else if (currentRoute != targetRoute) {
                navController.navigate(targetRoute) {
                    popUpTo(Screen.Main.route) { saveState = false }
                    launchSingleTop = true
                }
            }
        }

        DuckCompanionOverlay(
            modelStorage = duckViewModel.duckModelStorage,
            modelSource = duckModelSource,
            appearance = duckAppearance,
            selectedSkinOverride = duckSkinOverride,
            selectedFaceOverride = duckFaceOverride,
            selectedPreviewAnimation = duckPreviewLoopAnimation,
            oneShotAnimation = duckOneShotAnimation,
            oneShotNonce = duckOneShotNonce,
            bubbleOpen = duckBubbleOpen,
            replyText = duckReplyText,
            bottomClearance = bottomClearance,
            onTapDuck = duckViewModel::onTapDuck,
            onOneShotFinished = duckViewModel::onDuckOneShotFinished,
            onCloseBubble = duckViewModel::closeDuckBubble,
            onSubmitCommand = { cmd -> duckViewModel.submitDuckCommand(cmd, navigateFromDuck) },
            onSelectSkin = duckViewModel::selectSkinOverride,
            onSelectFace = duckViewModel::selectFaceOverride,
            onSelectAnimation = duckViewModel::selectTestAnimation
        )
    }
    }
}