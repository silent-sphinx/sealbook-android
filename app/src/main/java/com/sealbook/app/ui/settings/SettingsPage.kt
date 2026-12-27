package com.sealbook.app.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.ui.graphics.vector.ImageVector
import com.sealbook.app.data.model.AccountSettings
import com.sealbook.app.data.model.FeatureKey

enum class SettingsGroup(val title: String) {
    ACCOUNT("Account"),
    SECURITY("Security"),
    GENERAL("General"),
    APPS("Apps"),
    SEALBOOK("Sealbook"),
}

/**
 * Every settings page, in menu order. The groups, names and order are the desktop's
 * too (`settings-screen.slint` in sealbook-desktop), so change them in both.
 *
 * One that [isSecret] shows or asks for a password, a phrase or a pairing code. One
 * with a [feature] is hidden while that feature is off.
 */
enum class SettingsPage(
    val group: SettingsGroup,
    val title: String,
    val description: String,
    val icon: ImageVector,
    val isSecret: Boolean = false,
    val feature: FeatureKey? = null,
) {
    PROFILE(SettingsGroup.ACCOUNT, "Profile", "Your name and username", Icons.Default.Person, isSecret = true),
    DEVICES(SettingsGroup.ACCOUNT, "Devices", "Add a device, manage paired ones", Icons.Default.Devices, isSecret = true),
    LEAVE(
        SettingsGroup.ACCOUNT,
        "Sign out or delete",
        "Leave this device, or erase your account",
        Icons.AutoMirrored.Filled.Logout,
    ),

    PASSWORD(
        SettingsGroup.SECURITY,
        "Password",
        "Change the password that unlocks your vault",
        Icons.Default.Password,
        isSecret = true,
    ),
    LOCK(SettingsGroup.SECURITY, "Lock and unlock", "Fingerprint, auto-lock and screenshots", Icons.Default.Lock),
    RECOVERY(SettingsGroup.SECURITY, "Recovery phrase", "Your 24 recovery words", Icons.Default.Key, isSecret = true),
    SERVER(
        SettingsGroup.SECURITY,
        "Server certificate",
        "The server you use, and how it is trusted",
        Icons.Default.VerifiedUser,
    ),

    APPEARANCE(SettingsGroup.GENERAL, "Appearance", "Theme and accent colour", Icons.Default.Palette),
    FEATURES(SettingsGroup.GENERAL, "Features", "Choose which apps appear", Icons.Default.Tune),
    BACKUP(SettingsGroup.GENERAL, "Backup and restore", "Export or restore your whole account", Icons.Default.Backup),

    CONTACTS(
        SettingsGroup.APPS,
        "Contacts",
        "Address books, phone sync, reminders, import and export",
        Icons.Default.Contacts,
        feature = FeatureKey.CONTACTS,
    ),
    CALENDAR(
        SettingsGroup.APPS,
        "Calendar",
        "First day of the week, reminders, import and export",
        Icons.Default.CalendarMonth,
        feature = FeatureKey.CALENDAR,
    ),
    NOTES(
        SettingsGroup.APPS,
        "Notes",
        "Import and export",
        Icons.AutoMirrored.Filled.StickyNote2,
        feature = FeatureKey.NOTES,
    ),
    BOOKMARKS(
        SettingsGroup.APPS,
        "Bookmarks",
        "Import and export",
        Icons.Default.Bookmarks,
        feature = FeatureKey.BOOKMARKS,
    ),
    TASKS(SettingsGroup.APPS, "Tasks", "Import and export", Icons.Default.Checklist, feature = FeatureKey.TASKS),

    ABOUT(SettingsGroup.SEALBOOK, "About", "Version and licences", Icons.Default.Info);

    companion object {
        /** The menu for an account: its groups in order, each with the pages it shows. */
        fun menu(settings: AccountSettings): Map<SettingsGroup, List<SettingsPage>> =
            entries.filter { it.feature == null || settings.isEnabled(it.feature) }.groupBy { it.group }
    }
}
