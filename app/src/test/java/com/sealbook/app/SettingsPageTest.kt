package com.sealbook.app

import com.sealbook.app.data.model.AccountSettings
import com.sealbook.app.data.model.FeatureKey
import com.sealbook.app.ui.settings.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsPageTest {
    private fun menu(settings: AccountSettings) =
        SettingsPage.menu(settings).map { (group, pages) -> group.title to pages.map { it.title } }

    @Test
    fun theMenuHasTheDesktopsGroupsAndOrder() {
        assertEquals(
            listOf(
                "Account" to listOf("Profile", "Devices", "Sign out or delete"),
                "Security" to listOf("Password", "Lock and unlock", "Recovery phrase", "Server certificate"),
                "General" to listOf("Appearance", "Features", "Backup and restore"),
                "Apps" to listOf("Contacts", "Calendar", "Notes", "Bookmarks", "Tasks"),
                "Sealbook" to listOf("About"),
            ),
            menu(AccountSettings()),
        )
    }

    @Test
    fun aFeatureThatIsOffLosesItsPage() {
        val features = FeatureKey.entries.associateWith { it != FeatureKey.NOTES }
        val apps = menu(AccountSettings(features = features)).toMap()["Apps"]
        assertEquals(listOf("Contacts", "Calendar", "Bookmarks", "Tasks"), apps)
    }

    @Test
    fun theAppsGroupGoesWhenNoneOfItsPagesShow() {
        val features = FeatureKey.entries.associateWith { it == FeatureKey.DRIVE }
        assertEquals(
            listOf("Account", "Security", "General", "Sealbook"),
            menu(AccountSettings(features = features)).map { it.first },
        )
    }
}
