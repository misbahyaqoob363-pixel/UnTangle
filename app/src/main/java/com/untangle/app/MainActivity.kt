package com.untangle.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.untangle.app.ui.components.AnalysisTab
import com.untangle.app.ui.components.DottedCanvasBackground
import com.untangle.app.ui.components.TangleBottomNav
import com.untangle.app.ui.components.TangleTopBar
import com.untangle.app.ui.navigation.ScreenRoute
import com.untangle.app.ui.screens.ActionPlanScreen
import com.untangle.app.ui.screens.AiAdvisorScreen
import com.untangle.app.ui.screens.CompareScreen
import com.untangle.app.ui.screens.FlagsAndToneScreen
import com.untangle.app.ui.screens.HomeScreen
import com.untangle.app.ui.screens.LiveAnalysisProgressScreen
import com.untangle.app.ui.screens.MessageReceiptsScreen
import com.untangle.app.ui.screens.PickParticipantsAndLensScreen
import com.untangle.app.ui.screens.SettingsScreen
import com.untangle.app.ui.screens.SummaryDashboardScreen
import com.untangle.app.ui.screens.AuthScreen
import com.untangle.app.ui.screens.WelcomeScreen
import com.untangle.app.ui.theme.UnTangleTheme
import com.untangle.app.ui.viewmodel.MainViewModel
import com.untangle.app.ui.viewmodel.UiEvent
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
            UnTangleTheme(darkTheme = isDarkMode) {
                UnTangleRootApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        if (action == Intent.ACTION_SEND || action == Intent.ACTION_VIEW) {
            val streamUri = extractStreamUri(intent) ?: intent.data
            if (streamUri != null) {
                viewModel.importFromUri(this, streamUri, fromShareSheet = true)
                return
            }
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                viewModel.ingestChatText("WhatsApp_Shared_Chat.txt", sharedText, fromShareSheet = true)
            }
        } else if (action == Intent.ACTION_SEND_MULTIPLE) {
            val uris = extractStreamUris(intent)
            val txtUri = uris.firstOrNull { u ->
                val str = u.toString().lowercase()
                str.endsWith(".txt") || str.endsWith(".csv")
            } ?: uris.firstOrNull()
            if (txtUri != null) {
                viewModel.importFromUri(this, txtUri, fromShareSheet = true)
            }
        }
    }

    private fun extractStreamUri(intent: Intent): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
    }

    private fun extractStreamUris(intent: Intent): List<Uri> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
    }
}

@Composable
private fun UnTangleRootApp(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val context = LocalContext.current

    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val isAuthenticated by viewModel.isAuthenticated.collectAsStateWithLifecycle()
    val hasSeenWelcome by viewModel.hasSeenWelcome.collectAsStateWithLifecycle()
    val userAccount by viewModel.userAccount.collectAsStateWithLifecycle()
    val savedAnalyses by viewModel.savedAnalyses.collectAsStateWithLifecycle()
    val lenses by viewModel.lenses.collectAsStateWithLifecycle()
    val importedFileName by viewModel.importedFileName.collectAsStateWithLifecycle()
    val parsedChat by viewModel.parsedChat.collectAsStateWithLifecycle()
    val selectedPersonA by viewModel.selectedPersonA.collectAsStateWithLifecycle()
    val selectedPersonB by viewModel.selectedPersonB.collectAsStateWithLifecycle()
    val selectedLensId by viewModel.selectedLensId.collectAsStateWithLifecycle()
    val duration by viewModel.relationshipDuration.collectAsStateWithLifecycle()
    val contextNote by viewModel.userContextNote.collectAsStateWithLifecycle()
    val isSharedFromWhatsApp by viewModel.isSharedFromWhatsApp.collectAsStateWithLifecycle()
    val importError by viewModel.importError.collectAsStateWithLifecycle()
    val progressPercent by viewModel.progressPercent.collectAsStateWithLifecycle()
    val progressMessage by viewModel.progressMessage.collectAsStateWithLifecycle()
    val analysisError by viewModel.analysisError.collectAsStateWithLifecycle()
    val activeAnalysis by viewModel.activeAnalysis.collectAsStateWithLifecycle()
    val advisorMessages by viewModel.advisorMessages.collectAsStateWithLifecycle()
    val isAdvisorTyping by viewModel.isAdvisorTyping.collectAsStateWithLifecycle()
    val apiBaseUrl by viewModel.apiBaseUrl.collectAsStateWithLifecycle()
    val serverStatus by viewModel.serverStatus.collectAsStateWithLifecycle()
    val isCheckingServer by viewModel.isCheckingServer.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val isAuthLoading by viewModel.isAuthLoading.collectAsStateWithLifecycle()
    val isSyncingHistory by viewModel.isSyncingHistory.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { ev ->
            when (ev) {
                is UiEvent.Toast -> Toast.makeText(context, ev.message, Toast.LENGTH_SHORT).show()
                is UiEvent.Navigate -> {
                    navController.navigate(ev.route) {
                        if (ev.route == ScreenRoute.AUTH.route) {
                            popUpTo(0) { inclusive = true }
                        } else if (ev.popUpToHome) {
                            popUpTo(ScreenRoute.HOME.route) { inclusive = false }
                        }
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    val startDestination = when {
        isAuthenticated -> ScreenRoute.HOME.route
        hasSeenWelcome -> ScreenRoute.AUTH.route
        else -> ScreenRoute.WELCOME.route
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: startDestination

    val showChrome = currentRoute !in setOf(
        ScreenRoute.WELCOME.route,
        ScreenRoute.AUTH.route,
        ScreenRoute.PROGRESS.route
    )

    val isAnalysisRoute = currentRoute in setOf(
        ScreenRoute.DASHBOARD.route,
        ScreenRoute.FLAGS.route,
        ScreenRoute.COMPARE.route,
        ScreenRoute.RECEIPTS.route,
        ScreenRoute.PLAN.route
    )

    val currentTab = when (currentRoute) {
        ScreenRoute.DASHBOARD.route -> AnalysisTab.DASHBOARD
        ScreenRoute.FLAGS.route -> AnalysisTab.FLAGS
        ScreenRoute.COMPARE.route -> AnalysisTab.COMPARE
        ScreenRoute.RECEIPTS.route -> AnalysisTab.RECEIPTS
        ScreenRoute.PLAN.route -> AnalysisTab.PLAN
        ScreenRoute.ADVISOR.route -> AnalysisTab.ADVISOR
        else -> AnalysisTab.HOME
    }

    val topBarTitle = when (currentRoute) {
        ScreenRoute.HOME.route -> "UnTangle"
        ScreenRoute.PICK_PARTICIPANTS.route -> "Pick Participants & Lens"
        ScreenRoute.DASHBOARD.route -> "Summary Dashboard"
        ScreenRoute.FLAGS.route -> "Flags & Tone Findings"
        ScreenRoute.COMPARE.route -> "You vs Them"
        ScreenRoute.RECEIPTS.route -> "Message Receipts"
        ScreenRoute.PLAN.route -> "Action Plan"
        ScreenRoute.ADVISOR.route -> "AI Advisor"
        ScreenRoute.SETTINGS.route -> "Settings"
        else -> "UnTangle"
    }

    DottedCanvasBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            if (showChrome) {
                TangleTopBar(
                    title = topBarTitle,
                    subtitle = if (isAnalysisRoute && activeAnalysis != null) {
                        "${activeAnalysis!!.personA} & ${activeAnalysis!!.personB}"
                    } else null,
                    showBack = currentRoute != ScreenRoute.HOME.route,
                    onBack = {
                        if (!navController.popBackStack()) {
                            navController.navigate(ScreenRoute.HOME.route)
                        }
                    },
                    isDarkMode = isDarkMode,
                    onToggleTheme = viewModel::toggleTheme,
                    showPdfAction = isAnalysisRoute && activeAnalysis != null,
                    onExportPdf = { viewModel.exportCurrentPdf(context) },
                    showSettingsAction = currentRoute != ScreenRoute.SETTINGS.route,
                    onOpenSettings = { navController.navigate(ScreenRoute.SETTINGS.route) }
                )
            }

            Box(modifier = Modifier.weight(1f)) {
                NavHost(
                    navController = navController,
                    startDestination = startDestination
                ) {
                    composable(ScreenRoute.WELCOME.route) {
                        WelcomeScreen(
                            isDarkMode = isDarkMode,
                            onToggleTheme = viewModel::toggleTheme,
                            onGetStarted = {
                                viewModel.markWelcomeSeen()
                                navController.navigate(ScreenRoute.AUTH.route)
                            }
                        )
                    }

                    composable(ScreenRoute.AUTH.route) {
                        AuthScreen(
                            isDarkMode = isDarkMode,
                            isLoading = isAuthLoading,
                            serverError = authError,
                            onToggleTheme = viewModel::toggleTheme,
                            onClearServerError = viewModel::clearAuthError,
                            onAuthSubmit = { isSignUp, name, email, password ->
                                viewModel.submitAuth(isSignUp, name, email, password)
                            }
                        )
                    }

                    composable(ScreenRoute.HOME.route) {
                        HomeScreen(
                            userName = userAccount.name,
                            savedAnalyses = savedAnalyses,
                            importError = importError,
                            onFilePicked = { uri -> viewModel.importFromUri(context, uri) },
                            onLoadSampleChat = viewModel::loadSampleChat,
                            onOpenSavedAnalysis = { rec -> viewModel.selectSavedAnalysis(rec) },
                            onDeleteSavedAnalysis = viewModel::deleteAnalysis
                        )
                    }

                    composable(ScreenRoute.PICK_PARTICIPANTS.route) {
                        PickParticipantsAndLensScreen(
                            filename = importedFileName,
                            parsedChat = parsedChat,
                            selectedPersonA = selectedPersonA,
                            selectedPersonB = selectedPersonB,
                            selectedLensId = selectedLensId,
                            lenses = lenses,
                            duration = duration,
                            contextNote = contextNote,
                            isSharedFromWhatsApp = isSharedFromWhatsApp,
                            errorText = importError,
                            onSelectPersonA = viewModel::selectPersonA,
                            onSelectPersonB = viewModel::selectPersonB,
                            onSwapParticipants = viewModel::swapParticipants,
                            onSelectLens = viewModel::selectLens,
                            onDurationChange = viewModel::updateDuration,
                            onContextNoteChange = viewModel::updateContextNote,
                            onStartAnalysis = viewModel::startAnalysis
                        )
                    }

                    composable(ScreenRoute.PROGRESS.route) {
                        LiveAnalysisProgressScreen(
                            percent = progressPercent,
                            stageMessage = progressMessage,
                            errorMessage = analysisError,
                            onRetryRemote = viewModel::startAnalysis,
                            onRunOfflinePreview = viewModel::runOfflinePreview
                        )
                    }

                    composable(ScreenRoute.DASHBOARD.route) {
                        SummaryDashboardScreen(
                            record = activeAnalysis,
                            onOpenFlags = { navController.navigate(ScreenRoute.FLAGS.route) },
                            onOpenAdvisor = { navController.navigate(ScreenRoute.ADVISOR.route) },
                            onExportPdf = { viewModel.exportCurrentPdf(context) },
                            onGoHome = {
                                navController.navigate(ScreenRoute.HOME.route) {
                                    popUpTo(ScreenRoute.HOME.route) { inclusive = true }
                                }
                            }
                        )
                    }

                    composable(ScreenRoute.FLAGS.route) {
                        FlagsAndToneScreen(
                            record = activeAnalysis,
                            onExportPdf = { viewModel.exportCurrentPdf(context) }
                        )
                    }

                    composable(ScreenRoute.COMPARE.route) {
                        CompareScreen(record = activeAnalysis)
                    }

                    composable(ScreenRoute.RECEIPTS.route) {
                        MessageReceiptsScreen(record = activeAnalysis)
                    }

                    composable(ScreenRoute.PLAN.route) {
                        ActionPlanScreen(
                            record = activeAnalysis,
                            onToggleStep = viewModel::toggleActionCheck,
                            onExportPdf = { viewModel.exportCurrentPdf(context) }
                        )
                    }

                    composable(ScreenRoute.ADVISOR.route) {
                        AiAdvisorScreen(
                            activeRecord = activeAnalysis,
                            savedAnalyses = savedAnalyses,
                            messages = advisorMessages,
                            isTyping = isAdvisorTyping,
                            onSelectAnalysis = { rec -> viewModel.selectSavedAnalysis(rec, navigate = false) },
                            onAskQuestion = viewModel::askAdvisor,
                            onClearThread = viewModel::clearAdvisorThread
                        )
                    }

                    composable(ScreenRoute.SETTINGS.route) {
                        SettingsScreen(
                            user = userAccount,
                            savedAnalyses = savedAnalyses,
                            isDarkMode = isDarkMode,
                            apiBaseUrl = apiBaseUrl,
                            serverStatus = serverStatus,
                            isCheckingServer = isCheckingServer,
                            isSyncingHistory = isSyncingHistory,
                            onSetDarkMode = viewModel::setDarkMode,
                            onSaveApiUrl = viewModel::saveApiBaseUrl,
                            onTestConnection = viewModel::testServerConnection,
                            onSyncHistory = { viewModel.syncHistoryFromCloud() },
                            onOpenAnalysis = { rec -> viewModel.selectSavedAnalysis(rec) },
                            onDeleteAnalysis = viewModel::deleteAnalysis,
                            onOpenAiChat = {
                                navController.navigate(ScreenRoute.ADVISOR.route) {
                                    launchSingleTop = true
                                }
                            },
                            onSaveProfile = viewModel::updateProfile,
                            onSetPrivacyToggles = viewModel::updatePrivacyToggles,
                            onUpdatePassword = viewModel::updatePassword,
                            onClearLocalHistory = viewModel::clearAllLocalHistory,
                            onClearServerUploads = viewModel::clearServerUploads,
                            onDeleteAccount = viewModel::deleteAccount,
                            onSignOut = viewModel::signOut
                        )
                    }
                }
            }

            if (showChrome && currentRoute !in setOf(ScreenRoute.PICK_PARTICIPANTS.route, ScreenRoute.SETTINGS.route)) {
                TangleBottomNav(
                    currentTab = currentTab,
                    hasActiveAnalysis = activeAnalysis != null,
                    onSelectTab = { tab ->
                        val target = when (tab) {
                            AnalysisTab.HOME -> ScreenRoute.HOME.route
                            AnalysisTab.DASHBOARD -> ScreenRoute.DASHBOARD.route
                            AnalysisTab.FLAGS -> ScreenRoute.FLAGS.route
                            AnalysisTab.COMPARE -> ScreenRoute.COMPARE.route
                            AnalysisTab.RECEIPTS -> ScreenRoute.RECEIPTS.route
                            AnalysisTab.PLAN -> ScreenRoute.PLAN.route
                            AnalysisTab.ADVISOR -> ScreenRoute.ADVISOR.route
                        }
                        if (target != currentRoute) {
                            navController.navigate(target) {
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }
        }
    }
}
