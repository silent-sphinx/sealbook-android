package com.sealbook.app.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.sealbook.app.ui.auth.AuthScreen
import com.sealbook.app.ui.auth.PairScreen
import com.sealbook.app.ui.auth.PhraseScreen
import com.sealbook.app.ui.auth.RecoverScreen
import com.sealbook.app.ui.auth.ServerSettingsScreen
import com.sealbook.app.ui.calendar.CalendarScreen
import com.sealbook.app.ui.contacts.ContactsScreen
import com.sealbook.app.ui.settings.CalendarSettingsScreen
import com.sealbook.app.ui.settings.SettingsScreen
import com.sealbook.app.ui.settings.SettingsMenuScreen
import com.sealbook.app.ui.settings.SettingsSection
import com.sealbook.app.viewmodel.AuthViewModel

object Routes {
    const val AUTH = "auth"
    const val PHRASE = "phrase"
    const val PAIR = "pair"
    const val RECOVER = "recover"
    const val SERVER_SETTINGS = "server-settings"
    const val CONTACTS = "contacts"
    const val CALENDAR = "calendar"
    const val SETTINGS = "settings"
    const val ACCOUNT_SETTINGS = "account-settings"
    const val CONTACTS_SETTINGS = "contacts-settings"
    const val CALENDAR_SETTINGS = "calendar-settings"
}

/**
 * Switches between the two main screens without stacking them.
 *
 * Contacts is the root of the signed-in graph, so moving to the calendar pops
 * back to it first and saves its state on the way: without that, hopping
 * between the tabs would grow the back stack and leave the system back button
 * walking through a history of tab switches.
 */
private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(Routes.CONTACTS) {
            saveState = true
            inclusive = route == Routes.CONTACTS
        }
        launchSingleTop = true
        restoreState = true
    }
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
        }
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

    NavHost(
        navController = navController,
        startDestination = Routes.AUTH
    ) {
        composable(Routes.AUTH) {
            AuthScreen(
                uiState = uiState,
                onRegister = { u, p -> authViewModel.register(u, p) },
                onLogin = { p -> authViewModel.login(p) },
                onPairJoin = { u -> authViewModel.startPairJoin(u) },
                onNavigateRecover = { navController.navigate(Routes.RECOVER) },
                onOpenSettings = { navController.navigate(Routes.SERVER_SETTINGS) },
                onResetDevice = { authViewModel.resetDevice() }
            )
        }

        composable(Routes.PHRASE) {
            PhraseScreen(
                phrase = uiState.recoveryPhrase ?: "",
                onContinue = {
                    navController.navigate(Routes.CONTACTS) {
                        popUpTo(Routes.AUTH) { inclusive = true }
                    }
                }
            )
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
        }

        composable(Routes.SERVER_SETTINGS) {
            ServerSettingsScreen(
                serverUrl = uiState.serverUrl,
                checkState = uiState.serverCheck,
                onCheckAndSave = { url -> authViewModel.checkAndSaveServerUrl(url) },
                onClearCheck = { authViewModel.clearServerCheck() },
                onBack = { navController.popBackStack() },
            )
        }

        composable(Routes.CONTACTS) {
            val session = uiState.currentSession
            if (session != null) {
                ContactsScreen(
                    session = session,
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onSettings = { navController.navigate(Routes.SETTINGS) },
                    onNavigateCalendar = { navController.switchTab(Routes.CALENDAR) },
                )
            }
        }

        composable(Routes.CALENDAR) {
            val session = uiState.currentSession
            if (session != null) {
                CalendarScreen(
                    session = session,
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) {
                            popUpTo(0) { inclusive = true }
                        }
                    },
                    onSettings = { navController.navigate(Routes.SETTINGS) },
                    onNavigateContacts = { navController.switchTab(Routes.CONTACTS) },
                )
            }
        }

        composable(Routes.SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                SettingsMenuScreen(
                    onBack = { navController.popBackStack() },
                    onAccountSettings = { navController.navigate(Routes.ACCOUNT_SETTINGS) },
                    onContactsSettings = { navController.navigate(Routes.CONTACTS_SETTINGS) },
                    onCalendarSettings = { navController.navigate(Routes.CALENDAR_SETTINGS) }
                )
            }
        }

        composable(Routes.ACCOUNT_SETTINGS) {
            val session = uiState.currentSession
            if (session != null) {
                SettingsScreen(
                    session = session,
                    section = SettingsSection.ACCOUNT,
                    onBack = { navController.popBackStack() },
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
                    },
                    onPasswordChanged = { authViewModel.persistPasswordChange(it) }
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
                    onLock = {
                        authViewModel.lock()
                        navController.navigate(Routes.AUTH) { popUpTo(0) { inclusive = true } }
                    }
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
    }
}
