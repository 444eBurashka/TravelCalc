package com.example.travelcalc

import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.travelcalc.ui.SyncButton
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class PairingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun tokenAndQr() {
        val root = compose.activity.cacheDir.resolve(UUID.randomUUID().toString()).apply { mkdirs() }
        val context = object : ContextWrapper(compose.activity) {
            override fun getNoBackupFilesDir() = root
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val sync = SyncManager(context, scope)
        val fake = "github_pat_" + "x".repeat(82)
        try {
            compose.setContent { SyncButton(sync) }
            compose.onNodeWithText("Синхронизация").performClick()
            compose.onNodeWithText("Сканировать QR").assertExists()
            compose.onNode(hasSetTextAction()).performScrollTo().performTextInput(fake)
            compose.onNodeWithText("Подключить и объединить").performScrollTo().performClick()
            compose.waitUntil(10000) { sync.connected.value }
            assertEquals(fake, runBlocking { SyncManager(context, scope).tokenForQr() })
            assertFalse(root.resolve("github.key").readText().contains(fake))
            compose.onNodeWithText("Показать QR на минуту").performScrollTo().performClick()
            val qr = hasContentDescription("QR для подключения")
            compose.waitUntil(5000) { compose.onAllNodes(qr).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(qr).performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("Отключить на этом устройстве").performScrollTo().performClick()
            compose.waitUntil(5000) { !root.resolve("github.key").exists() }
            assertNull(runBlocking { sync.tokenForQr() })
        } finally {
            scope.cancel()
            root.resolve("github.key").delete()
            root.delete()
        }
    }
}
