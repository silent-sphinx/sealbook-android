package com.sealbook.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.sealbook.app.ui.auth.AuthScreen
import com.sealbook.app.ui.auth.CertificateChangeDialog
import com.sealbook.app.ui.auth.PairScreen
import com.sealbook.app.ui.auth.PhraseScreen
import com.sealbook.app.ui.auth.RecoverScreen
import com.sealbook.app.ui.auth.ServerSettingsScreen
import com.sealbook.app.ui.auth.ServerSetupScreen
import com.sealbook.app.ui.auth.WelcomeScreen
import com.sealbook.app.ui.bookmarks.BookmarksScreen
import com.sealbook.app.ui.drive.DriveScreen
import com.sealbook.app.ui.calendar.CalendarScreen
import com.sealbook.app.ui.components.SealbookTab
import com.sealbook.app.ui.contacts.ContactsScreen
import com.sealbook.app.ui.notes.NotesScreen
import com.sealbook.app.ui.settings.AppearanceSettingsScreen
import com.sealbook.app.ui.settings.AutoLockSection
import com.sealbook.app.ui.settings.CalendarSettingsScreen
import com.sealbook.app.ui.settings.ContactSyncScreen
import com.sealbook.app.ui.settings.FeaturesSettingsScreen
import com.sealbook.app.ui.settings.FingerprintUnlockSection
import com.sealbook.app.ui.settings.NotesSettingsScreen
import com.sealbook.app.ui.settings.SettingsScreen
import com.sealbook.app.ui.settings.SettingsMenuScreen
import com.sealbook.app.ui.settings.SettingsSection
import com.sealbook.app.ui.settings.TasksSettingsScreen
import com.sealbook.app.ui.settings.BookmarksSettingsScreen
import com.sealbook.app.ui.tasks.TasksScreen
import com.sealbook.app.data.TrashTab
import com.sealbook.app.data.model.Session
import com.sealbook.app.ui.trash.TrashScreen
import com.sealbook.app.viewmodel.AuthViewModel

object Routes {
    const val AUTH = "auth"
    const val PHRASE = "phrase"
    const val WELCOME = "welcome"
    const val PAIR = "pair"
    const val RECOVER = "recover"
    const val SERVER_SETTINGS = "server-settings"
    const val CONTACTS = "contacts"
    const val CALENDAR = "calendar"
    const val NOTES = "notes"
    const val BOOKMARKS = "bookmarks"
    const val TASKS = "tasks"
    const val DRIVE = "drive"
    const val SETTINGS = "settings"
    const val ACCOUNT_SETTINGS = "account-settings"
    const val FEATURES_SETTINGS = "features-settings"
    const val APPEARANCE_SETTINGS = "appearance-settings"
    const val CONTACTS_SETTINGS = "contacts-settings"
    const val CONTACTS_SYNC = "contacts-sync"
    const val CALENDAR_SETTINGS = "calendar-settings"
    const val NOTES_SETTINGS = "notes-settings"
    const val TASKS_SETTINGS = "tasks-settings"
    const val BOOKMARKS_SETTINGS = "bookmarks-settings"
    const val ACCOUNT_PAGE = "account-settings/{page}"
    const val TRASH = "trash/{tab}"

    fun trash(tab: TrashTab) = "trash/${tab.name}"
    fun accountPage(page: SettingsSection) = "account-settings/${page.name}"
}

/** Routes that need no open session. */
private val lockedRoutes = setOf(
    null,
    Routes.AUTH,
    Routes.PAIR,
    Routes.RECOVER,
    Routes.SERVER_SETTINGS,
)

/** The route each tab leads to. */
fun routeOf(tab: SealbookTab): String = when (tab) {
    SealbookTab.CONTACTS -> Routes.CONTACTS
    SealbookTab.CALENDAR -> Routes.CALENDAR
    SealbookTab.NOTES -> Routes.NOTES
    SealbookTab.BOOKMARKS -> Routes.BOOKMARKS
    SealbookTab.TASKS -> Routes.TASKS
    SealbookTab.DRIVE -> Routes.DRIVE
}

private fun NavHostController.switchTab(route: String) {
    if (popBackStack(route, inclusive = false)) return
    navigate(route) { launchSingleTop = true }
}

@Composable
fun SealbookNavGraph(
    navController: NavHostController,
    authViewModel: AuthViewModel
) {
    val uiState by authViewModel.uiState.collectAsState()

    // Reactive navigation effects based on state
    LaunchedEffect(uiState.currentSession) {
        if (uiState.currentSession != null) {
            navController.navigate(Routes.CONTACTS) {
                popUpTo(Routes.AUTH) { inclusive = true }
            }
        } else if (navController.currentDestination?.route !in lockedRoutes) {
            // The idle lock drops the session without a screen asking for it.
            navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
        }
    }

    uiState.certificateChange?.let { change ->
        CertificateChangeDialog(
            change = change,
            onAccept = { authViewModel.acceptCertificateChange() },
            onDismiss = { authViewModel.dismissCertificateChange() },
        )
    }

    LaunchedEffect(uiState.recoveryPhrase) {
        if (uiState.recoveryPhrase != null && uiState.currentSession != null) {
            navController.navigate(Routes.PHRASE)
        }
    }

    LaunchedEffect(uiState.pairState) {
        if (uiState.pairState != null) {
            navController.navigate(Routes.PAIR)
        }
    }

    val startDestination = remember {
        if (uiState.serverUrl.isBlank()) Routes.SERVER_SETTINGS else Routes.AUTH
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(Routes.AUTH) {
            AuthScreen(
                uiState = uiState,
                onRegister = { u, p -> authViewModel.register(u, p) },
                onLogin = { p -> authViewModel.login(p) },
                onPairJoin = { u -> authViewModel.startPairJoin(u) },
                onNavigateRecover = { navController.navigate(Routes.RECOVER) },
                onOpenSettings = { navController.navigate(Routes.SERVER_SETTINGS) },
                onResetDevice = { authViewModel.resetDevice() },
                biometricEnrolled = uiState.biometric.isEnrolled,
                biometricCipher = { authViewModel.biometricUnlockCipher() },
                onBiometricUnlock = { authViewModel.unlockWithBiometric(it) },
                onBiometricError = { authViewModel.reportBiometricUnlockFailure(it) }
            )
        }

        composable(Routes.PHRASE) {
            PhraseScreen(
                phrase = uiState.recoveryPhrase ?: "",
                onContinue = {
                    // A new account is set up before it is used; a recovered one
                    // has been through this already.
                    val next = if (uiState.isNewAccount) Routes.WELCOME else Routes.CONTACTS
                    navController.navigate(next) {
                        popUpTo(Routes.AUTH) { inclusive = true }
                    }
                }
            )
        }

        composable(Routes.WELCOME) {
            val session = uiState.currentSession
            if (session != null) {
                WelcomeScreen(
                    session = session,
                    onDone = {
                        authViewModel.welcomeFinished()
                        navController.navigate(Routes.CONTACTS) {
                            popUpTo(Routes.WELCOME) { inclusive = true }
                        }
                    },
                )
            }
        }

        composable(Routes.PAIR) {
            val pairState = uiState.pairState
            if (pairState != null) {
                PairScreen(
                    pairState = pairState,
                    isLoading = uiState.isLoading,
                    errorMessage = uiState.errorMessage,
                    onFinishLogin = { p -> authViewModel.finishPairLogin(p) },
                    onCancel = {
                        authViewModel.clearError()
                        navController.popBackStack()
                    }
                )
            }
        }

        composable(Routes.RECOVER) {
            RecoverScreen(
                isLoading = uiState.isLoading,
                errorMessage = uiState.errorMessage,
                onRecover = { u, ph, p -> authViewModel.recover(u, ph, p) },
                onBack = {
                    authViewModel.clearError()
                    navController.popBackStack()
                }
            )
            uiState.phraseToConfirm?.let { replacement ->
                com.sealbook.app.ui.components.PhraseConfirmDialog(
                    phrase = replacement,
                    onConfirmed = authViewModel::phraseConfirmed,
                    onAbandon = authViewModel::phraseAbandoned,
                )
            }
        }

        composable(Routes.SERVER_SETTINGS) {
            val firstRun = navController.previousBackStackEntry == null
            LaunchedEffect(firstRun, uiState.serverCheck.isReachable) {
                if (firstRun && uiState.serverCheck.isReachable == true) {
                    authViewModel.clearServerCheck()
                    navController.navigate(Routes.AUTH) {
                        popUpTo(Routes.SERVER_SETTINGS) { inclusive = true }
                    }
                }
            }
            if (firstRun) {
                ServerSetupScreen(
                    serverUrl = uiState.serverUrl,
                    checkState = uiState.serverCheck,
                    savedCa = uiState.customCa,
                    onCheckAndSave = { url, ca -> authViewModel.checkAndSaveServerUrl(url, ca) },
                    onClearCheck = { authViewModel.clearServerCheck() },
                )
            } else {
                ServerSettingsScreen(
                    serverUrl = uiState.serverUrl,
                    checkState = uiState.serverCheck,
                    savedCa = uiState.customCa,
                    onCheckAndSave = { url, ca -> authViewModel.checkAndSaveServerUrl(url, ca) },
                    onClearCheck = { authViewModel.clearServerCheck() },
                    onBack = { navController.popBackStack() },
                )
            }
        }

        composable(Routes.CONTACTS) {
            val session = uiState.currentSession
            if (session != null) {
                ContactsScreen(
                    session = session,
                    onTrash = { navController.navigate(Routes.trash(TrashTab.CONTACTS)) },
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onSettings = { navController.navigate(Routes.SETTINGS) },
                    onNavigateTab = { tab -> navController.switchTab(routeOf(tab)) },
                )
            }
        }

        composable(Routes.CALENDAR) {
            val session = uiState.currentSession
            if (session != null) {
                CalendarScreen(
                    session = session,
                    onTrash = { navController.navigate(Routes.trash(TrashTab.CALENDAR)) },
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onSettings = { navController.navigate(Routes.SETTINGS) },
                    onNavigateTab = { tab -> navController.switchTab(routeOf(tab)) },
                )
            }
        }

        composable(Routes.NOTES) {
            val session = uiState.currentSession
            if (session != null) {
                NotesScreen(
                    session = session,
                    onTrash = { navController.navigate(Routes.trash(TrashTab.NOTES)) },
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onSettings = { navController.navigate(Routes.SETTINGS) },
                    onNavigateTab = { tab -> navController.switchTab(routeOf(tab)) },
                )
            }
        }

        composable(Routes.BOOKMARKS) {
            val session = uiState.currentSession
            if (session != null) {
                BookmarksScreen(
                    session = session,
                    onTrash = { navController.navigate(Routes.trash(TrashTab.BOOKMARKS)) },
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onSettings = { navController.navigate(Routes.SETTINGS) },
                    onNavigateTab = { tab -> navController.switchTab(routeOf(tab)) },
                )
            }
        }

        composable(Routes.TASKS) {
            val session = uiState.currentSession
            if (session != null) {
                TasksScreen(
                    session = session,
                    onTrash = { navController.navigate(Routes.trash(TrashTab.TASKS)) },
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onSettings = { navController.navigate(Routes.SETTINGS) },
                    onNavigateTab = { tab -> navController.switchTab(routeOf(tab)) },
                )
            }
        }

        composable(Routes.DRIVE) {
            val session = uiState.currentSession
            if (session != null) {
                DriveScreen(
                    session = session,
                    onTrash = { navController.navigate(Routes.trash(TrashTab.DRIVE)) },
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onSettings = { navController.navigate(Routes.SETTINGS) },
                    onNavigateTab = { tab -> navController.switchTab(routeOf(tab)) },
                )
            }
        }

        composable(Routes.TRASH) { entry ->
            val session = uiState.currentSession
            val tab = entry.arguments?.getString("tab")?.let { name -> TrashTab.entries.firstOrNull { it.name == name } }
            if (session != null && tab != null) {
                TrashScreen(session = session, tab = tab, onBack = { navController.popBackStack() })
            }
        }

        composable(Routes.SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                SettingsMenuScreen(
                    username = session.state.username,
                    server = session.state.server,
                    onBack = { navController.popBackStack() },
                    onAccountSettings = { navController.navigate(Routes.ACCOUNT_SETTINGS) },
                    onFeaturesSettings = { navController.navigate(Routes.FEATURES_SETTINGS) },
                    onAppearanceSettings = { navController.navigate(Routes.APPEARANCE_SETTINGS) },
                    onContactsSettings = { navController.navigate(Routes.CONTACTS_SETTINGS) },
                    onCalendarSettings = { navController.navigate(Routes.CALENDAR_SETTINGS) },
                    onNotesSettings = { navController.navigate(Routes.NOTES_SETTINGS) },
                    onTasksSettings = { navController.navigate(Routes.TASKS_SETTINGS) },
                    onBookmarksSettings = { navController.navigate(Routes.BOOKMARKS_SETTINGS) },
                )
            }
        }

        composable(Routes.ACCOUNT_SETTINGS) {
            uiState.currentSession?.let { AccountSettingsRoute(SettingsSection.ACCOUNT, it, navController, authViewModel) }
        }

        composable(Routes.ACCOUNT_PAGE) { entry ->
            val page = entry.arguments?.getString("page")?.let { name ->
                SettingsSection.entries.firstOrNull { it.name == name && it != SettingsSection.CONTACTS }
            }
            val session = uiState.currentSession
            if (page != null && session != null) AccountSettingsRoute(page, session, navController, authViewModel)
        }

        composable(Routes.FEATURES_SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                FeaturesSettingsScreen(
                    session = session,
                    onBack = { navController.popBackStack() },
                )
            }
        }

        composable(Routes.APPEARANCE_SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                AppearanceSettingsScreen(
                    session = session,
                    onBack = { navController.popBackStack() },
                )
            }
        }

        composable(Routes.CONTACTS_SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                SettingsScreen(
                    session = session,
                    section = SettingsSection.CONTACTS,
                    onBack = { navController.popBackStack() },
                    onPhoneSync = { navController.navigate(Routes.CONTACTS_SYNC) },
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
                    }
                )
            }
        }

        composable(Routes.CONTACTS_SYNC) {
            val session = uiState.currentSession
            if (session != null) {
                ContactSyncScreen(
                    session = session,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        composable(Routes.CALENDAR_SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                CalendarSettingsScreen(
                    session = session,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        composable(Routes.NOTES_SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                NotesSettingsScreen(
                    session = session,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        composable(Routes.TASKS_SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                TasksSettingsScreen(
                    session = session,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        composable(Routes.BOOKMARKS_SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                BookmarksSettingsScreen(
                    session = session,
                    onBack = { navController.popBackStack() }
                )
            }
        }
    }
}

/** The account menu and each of its pages, which share these callbacks. */
@Composable
private fun AccountSettingsRoute(
    page: SettingsSection,
    session: Session,
    navController: NavHostController,
    authViewModel: AuthViewModel,
) {
    SettingsScreen(
        session = session,
        section = page,
        onOpenPage = { navController.navigate(Routes.accountPage(it)) },
        onBack = { navController.popBackStack() },
        onLock = {
            authViewModel.lock()
            navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
        },
        onSignOut = {
            authViewModel.signOut()
            navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
        },
        onPasswordChanged = { authViewModel.persistPasswordChange(it) },
        onUsernameChanged = {
            authViewModel.persistUsernameChange(it)
            authViewModel.lock()
            navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
        },
        onAccountDeleted = {
            authViewModel.signOut()
            navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
        },
        unlockSection = {
            FingerprintUnlockSection(authViewModel)
            AutoLockSection(authViewModel)
        }
    )
}
