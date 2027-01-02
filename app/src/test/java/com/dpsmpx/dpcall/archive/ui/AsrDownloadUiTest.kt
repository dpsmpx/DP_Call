// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive.ui

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dpsmpx.dpcall.R
import com.dpsmpx.dpcall.archive.*
import com.dpsmpx.dpcall.archive.platform.VoskModelRepository
import java.net.UnknownHostException
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(application = Application::class, sdk = [30], qualifiers = "ru")
class AsrDownloadUiTest {
    @get:Rule val ui = createAndroidComposeRule<AsrModelsActivity>()

    @Test fun diagnosticsDistinguishNetworkStorageAndInvalidBytes() {
        val ctx = ui.activity
        val fallback = R.string.archive_model_error
        val network = ctx.modelError(UnknownHostException("private URL"), fallback)
        assertFalse(network.contains("private URL"))
        assertTrue(network.contains("интернет"))
        assertTrue(ctx.modelError(ModelResponseException(503), fallback).contains("503"))
        assertTrue(ctx.modelError(ModelSpaceException(68000000, 12000000), fallback).contains("Доступно"))
        assertTrue(ctx.modelError(ModelIntegrityException(), fallback).contains("контрольная сумма"))
    }

    @Test fun directInstallIsVisibleBeforeMaintenanceAndRequiresConsent() {
        val ctx = ui.activity
        val download = ui.onAllNodesWithText(ctx.getString(R.string.archive_model_direct_download)).onFirst()
        ui.waitUntil(15000) { runCatching { download.assertIsEnabled() }.isSuccess }
        download.assertIsDisplayed().performClick()
        ui.onNodeWithText(ctx.getString(R.string.archive_model_direct_confirm)).assertIsDisplayed()
        ui.onNode(hasText(ctx.getString(R.string.close)) and hasAnyAncestor(isDialog())).performClick()
        ui.onNodeWithText(ctx.getString(R.string.archive_model_import)).assertDoesNotExist()
        ui.onAllNodesWithText(ctx.getString(R.string.ui_management)).onFirst().performScrollTo().performClick()
        ui.onNodeWithText(ctx.getString(R.string.archive_model_import)).performScrollTo().assertIsDisplayed()
    }

    /** Exercise the actual activity, including consent, the resume button and repository. */
    @Test fun liveResumeRussianFromSettings() {
        assumeTrue(System.getenv("DPCALL_LIVE_MODEL_DIR") != null)
        val activity = ui.activity
        val model = VoskModelRepository.SMALL_RU
        val checkpoint = activity.noBackupFilesDir.resolve("asr-models/weights/resume-${model.sha256}.part")
        val download = activity.getString(R.string.archive_model_direct_download)
        val resume = activity.getString(R.string.archive_model_resume)
        val installed = activity.getString(R.string.archive_model_installed)
        val consent = activity.getString(R.string.archive_model_direct_confirm)
        val cancel = activity.getString(R.string.archive_cancel_asr)
        fun click(label: String) {
            val node = ui.onAllNodesWithText(label).onFirst()
            ui.waitUntil(15000) { runCatching { node.assertIsEnabled() }.isSuccess }
            node.performScrollTo().performClick()
            ui.onNodeWithText(consent).assertExists()
            ui.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        }
        click(download)
        ui.waitUntil(60000) { checkpoint.length() >= 65536 }
        ui.onNodeWithText(cancel).performClick()
        ui.waitUntil(10000) { ui.onAllNodesWithText(resume).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(checkpoint.length() in 1 until model.bytes)
        click(resume)
        ui.waitUntil(120000) { ui.onAllNodesWithText(installed).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(VoskModelRepository(activity).verified())
        assertFalse(checkpoint.exists())
    }
}
