// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.ui.ArchiveTestApplication
import com.dpsmpx.dpcall.data.BackupContent
import com.dpsmpx.dpcall.data.BackupReview
import com.dpsmpx.dpcall.domain.Contact
import com.dpsmpx.dpcall.domain.IdentityKeys
import com.dpsmpx.dpcall.ui.home.BackupPreviewDialog
import com.dpsmpx.dpcall.ui.theme.DPCallTheme
import java.io.File
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@Config(application = ArchiveTestApplication::class, sdk = [30], qualifiers = "ru-w360dp-h640dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackupUiTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val keys = IdentityKeys(ByteArray(32), ByteArray(32) { (it + 1).toByte() })
    private val local = Contact("known", "Saved", 100, true)
    private val review = BackupReview(
        BackupContent(keys, listOf(local.copy(name = "Previous"), Contact("B", "New", 101))),
        "SAMPLE" + "0".repeat(40) + "DP1234", listOf(local))
    private fun title(id: Int) = ui.activity.getString(id)
    @After fun reset() = review.close()

    @Test fun securePreviewDefaultsToContactsAndRequiresExplicitReplacement() {
        var confirmed: Boolean? = null
        ui.setContent { DPCallTheme { BackupPreviewDialog(review, false, 0, {}) { confirmed = it } } }
        ui.onNodeWithText(title(R.string.backup_replace_choice)).assertIsOff()
        ui.onNodeWithText(title(R.string.backup_contacts_only)).assertIsDisplayed()
        ui.onNodeWithText(title(R.string.backup_restore_confirm)).assertDoesNotExist()
        ui.onNodeWithText(review.currentCode, substring = true).assertDoesNotExist()
        ui.onNodeWithText(review.backupCode, substring = true).assertDoesNotExist()
        ui.onNodeWithText(title(R.string.backup_replace_choice)).performClick()
        ui.onNodeWithText(title(R.string.backup_change_warning)).assertIsDisplayed()
        ui.onNodeWithText(title(R.string.backup_restore_confirm)).assertIsDisplayed()
        ui.runOnIdle {
            assertNull(confirmed)
            val window = ShadowDialog.getLatestDialog().window!!
            assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            // Opt-in synthetic fixture only, no user account or document provider.
            System.getenv("DPCALL_PHONE_SHOTS")?.let { dir ->
                val root = window.decorView
                val image = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
                root.draw(Canvas(image))
                File(dir, "backup-preview.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        ui.onNodeWithText(title(R.string.backup_restore_confirm)).performClick()
        ui.runOnIdle { assertEquals(true, confirmed) }
    }

    @Test fun anUnavailableKeyRequiresConsentEvenWhenItsCodeMatches() {
        var confirmed = false
        val repair = BackupReview(BackupContent(keys, emptyList()), keys.code, emptyList(), recovery = true)
        ui.setContent { DPCallTheme { BackupPreviewDialog(repair, false, 0, {}) { confirmed = it } } }
        ui.onNodeWithText(title(R.string.backup_same_code)).assertIsDisplayed()
        ui.onNodeWithText(title(R.string.backup_repair)).assertDoesNotExist()
        ui.onNodeWithText(title(R.string.backup_repair_choice)).assertIsOff().performClick()
        ui.onNodeWithText(title(R.string.backup_change_warning)).assertDoesNotExist()
        ui.onNodeWithText(title(R.string.backup_repair)).performClick()
        ui.runOnIdle { assertTrue(confirmed) }
        repair.close()
    }

    @Test @Config(qualifiers = "en-w320dp-h560dp-mdpi")
    fun largeTypePreservesChoiceAndCancelWhenTheDirectoryChanges() {
        var confirmed: Boolean? = null
        var dismissed = false
        var failure by mutableIntStateOf(0)
        ui.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f)) {
                DPCallTheme(darkTheme = true) {
                    BackupPreviewDialog(review, false, failure, { dismissed = true }) { confirmed = it }
                }
            }
        }
        ui.onNodeWithText(title(R.string.backup_contacts_only)).performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(false, confirmed)
            failure = R.string.backup_changed
        }
        ui.onNodeWithText(title(R.string.backup_changed)).performScrollTo().assertIsDisplayed()
        ui.onNodeWithText(title(R.string.backup_contacts_only)).assertIsNotEnabled()
        ui.onNodeWithText(title(R.string.close)).performScrollTo().performClick()
        ui.runOnIdle { assertTrue(dismissed) }
    }
}
