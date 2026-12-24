package com.sealbook.app.navigation

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.compose.currentBackStackEntryAsState
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.data.drive.DriveTransfers
import com.sealbook.app.data.repository.VaultStore
import com.sealbook.app.data.settings.AccountSettingsStore
import com.sealbook.app.data.storage.PinnedTabs
import com.sealbook.app.data.storage.PinnedTabsStore
import com.sealbook.app.sync.SealbookContactSources
import com.sealbook.app.ui.components.AmbientGlow
import com.sealbook.app.ui.components.LocalShellAccount
import com.sealbook.app.ui.components.SealbookBottomBar
import com.sealbook.app.ui.components.ShellAccount
import com.sealbook.app.ui.home.HomeScreen
import com.sealbook.app.ui.shell.MoreSheet
import com.sealbook.app.ui.theme.Background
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
import com.sealbook.app.ui.settings.ScreenshotSection
import com.sealbook.app.ui.settings.LockNameSection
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
import com.sealbook.app.ui.components.LocalFilePicks
import com.sealbook.app.ui.components.rememberFilePicks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

object Routes {
    const val AUTH = "auth"
    const val PHRASE = "phrase"
    const val WELCOME = "welcome"
    const val PAIR = "pair"
    const val RECOVER = "recover"
    const val SERVER_SETTINGS = "server-settings"
    const val HOME = "home"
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

private val sectionOf: Map<String, SealbookTab> = SealbookTab.entries.associateBy(::routeOf)

/** Sections sit one level above Home, so back from any of them lands there. */
private fun NavHostController.openSection(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** The current route with its arguments filled in, so that it can be navigated to again. */
private fun NavHostController.currentRoute(): String? {
    val entry = currentBackStackEntry ?: return null
    val route = entry.destination.route
    if (route != Routes.ACCOUNT_PAGE) return route
    return entry.arguments?.getString("page")?.let { Routes.accountPage(SettingsSection.valueOf(it)) }
}

@Composable
fun SealbookNavGraph(
    navController: NavHostController,
    authViewModel: AuthViewModel,
    driveWanted: MutableStateFlow<Boolean>,
) {
    val uiState by authViewModel.uiState.collectAsState()
    val openDrive by driveWanted.collectAsState()

    // Reactive navigation effects based on state
    LaunchedEffect(uiState.currentSession) {
        if (uiState.currentSession != null) {
            navController.navigate(Routes.HOME) {
                popUpTo(Routes.AUTH) { inclusive = true }
            }
        } else if (navController.currentDestination?.route !in lockedRoutes) {
            // The idle lock drops the session without a screen asking for it.
            navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
        }
    }

    LaunchedEffect(uiState.currentSession, openDrive) {
        if (!openDrive || uiState.currentSession == null) return@LaunchedEffect
        driveWanted.value = false
        navController.openSection(Routes.DRIVE)
    }

    val filePicks = rememberFilePicks(
        session = uiState.currentSession,
        liveSession = { authViewModel.uiState.value.currentSession },
        currentRoute = { navController.currentRoute() },
        openRoute = { if (it in sectionOf) navController.openSection(it) else navController.navigate(it) },
    )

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

    val session = uiState.currentSession
    val route = navController.currentBackStackEntryAsState().value?.destination?.route
    val inShell = session != null && (route == Routes.HOME || route in sectionOf)
    val current = sectionOf[route]
    val settings by AccountSettingsStore.settings.collectAsState()
    val savedPins by PinnedTabsStore.saved.collectAsState()
    val sections = SealbookTab.entries.filter { settings.isEnabled(it.feature) || it == current }
    val pinned = PinnedTabs.resolve(savedPins, settings.enabled).map(SealbookTab::of)
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    fun lock() {
        moreOpen = false
        authViewModel.lock()
        navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
    }

    if (session != null) {
        // Notices from a flush, such as a write the server refused, wherever the person is.
        LaunchedEffect(session) {
            VaultStore.of(session).notices.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
        // Uploads an earlier run left. They wait for the server's copy, which says what the drive already holds.
        LaunchedEffect(session) {
            DriveTransfers.onUnlock()
            val vault = VaultStore.of(session)
            vault.state.first { it.synced }
            DriveTransfers.resume(session, vault)
        }
    }

    val account = remember(session) { session?.let { ShellAccount(it) { moreOpen = true } } }

    Box(modifier = Modifier.fillMaxSize().background(Background)) {
        if (inShell) AmbientGlow()
        CompositionLocalProvider(
            LocalShellAccount provides account.takeIf { inShell },
            LocalFilePicks provides filePicks,
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    if (inShell) {
                        SealbookBottomBar(
                            pinned = pinned,
                            current = current,
                            moreOpen = moreOpen,
                            onHome = { navController.popBackStack(Routes.HOME, inclusive = false) },
                            onTab = { navController.openSection(routeOf(it)) },
                            onMore = { moreOpen = true },
                        )
                    }
                },
            ) { shellPadding ->
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                    modifier = Modifier.padding(shellPadding).consumeWindowInsets(shellPadding),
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
                        uiState.recoveryPhrase?.let { phrase ->
                            PhraseScreen(
                                phrase = phrase,
                                onContinue = {
                                    // A new account is set up before it is used; a recovered one
                                    // has been through this already.
                                    val next = if (uiState.isNewAccount) Routes.WELCOME else Routes.HOME
                                    navController.navigate(next) {
                                        popUpTo(Routes.PHRASE) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                    authViewModel.phraseStored()
                                }
                            )
                        }
                    }

                    composable(Routes.WELCOME) {
                        val session = uiState.currentSession
                        if (session != null) {
                            WelcomeScreen(
                                session = session,
                                onDone = {
                                    authViewModel.welcomeFinished()
                                    navController.navigate(Routes.HOME) {
                                        popUpTo(Routes.WELCOME) { inclusive = true }
                                        launchSingleTop = true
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

                    composable(Routes.HOME) {
                        uiState.currentSession?.let { session ->
                            HomeScreen(session = session, onOpen = { navController.openSection(routeOf(SealbookTab.of(it))) })
                        }
                    }

                    composable(Routes.CONTACTS) {
                        val session = uiState.currentSession
                        if (session != null) {
                            ContactsScreen(
                                session = session,
                            )
                        }
                    }

                    composable(Routes.CALENDAR) {
                        val session = uiState.currentSession
                        if (session != null) {
                            CalendarScreen(
                                session = session,
                                onNavigateTab = { tab -> navController.openSection(routeOf(tab)) },
                            )
                        }
                    }

                    composable(Routes.NOTES) {
                        val session = uiState.currentSession
                        if (session != null) {
                            NotesScreen(
                                session = session,
                            )
                        }
                    }

                    composable(Routes.BOOKMARKS) {
                        val session = uiState.currentSession
                        if (session != null) {
                            BookmarksScreen(
                                session = session,
                            )
                        }
                    }

                    composable(Routes.TASKS) {
                        val session = uiState.currentSession
                        if (session != null) {
                            TasksScreen(
                                session = session,
                            )
                        }
                    }

                    composable(Routes.DRIVE) {
                        val session = uiState.currentSession
                        if (session != null) {
                            DriveScreen(
                                session = session,
                            )
                        }
                    }

                    composable(Routes.TRASH) { entry ->
                        val session = uiState.currentSession
                        val tab = entry.arguments?.getString("tab")?.let { name -> TrashTab.entries.firstOrNull { it.name == name } }
                        if (session != null && tab != null) {
                            TrashScreen(
                                session = session,
                                initial = tab,
                                tabs = TrashTab.entries.filter { trashTab -> sections.any { it.name == trashTab.name } || trashTab == tab },
                                onBack = { navController.popBackStack() },
                            )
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
                                onNameSettings = { navController.navigate(Routes.accountPage(SettingsSection.NAME)) },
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
        }

        if (moreOpen && session != null && inShell) {
            MoreSheet(
                session = session,
                sections = sections,
                pinned = pinned,
                onDismiss = { moreOpen = false },
                onSection = {
                    moreOpen = false
                    navController.openSection(routeOf(it))
                },
                onSavePinned = { tabs -> PinnedTabsStore.save(tabs.map { it.feature }) },
                onSyncNow = {
                    authViewModel.syncNow()
                    if (settings.isEnabled(FeatureKey.CONTACTS)) SealbookContactSources.syncNow(context, session)
                },
                onLock = ::lock,
                onAddDevice = {
                    moreOpen = false
                    navController.navigate(Routes.accountPage(SettingsSection.DEVICES))
                },
                onTrash = {
                    moreOpen = false
                    val tab = current ?: sections.firstOrNull() ?: SealbookTab.CONTACTS
                    navController.navigate(Routes.trash(TrashTab.valueOf(tab.name)))
                },
                onSettings = {
                    moreOpen = false
                    navController.navigate(Routes.SETTINGS)
                },
            )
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
            ScreenshotSection()
        },
        lockNameSection = { LockNameSection(authViewModel) },
    )
}
