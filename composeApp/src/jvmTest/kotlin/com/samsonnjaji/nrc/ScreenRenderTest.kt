package com.samsonnjaji.nrc

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.samsonnjaji.nrc.app.NrcConsole
import com.samsonnjaji.nrc.data.platform.ThemeChoice
import com.samsonnjaji.nrc.presentation.ConsoleShell
import com.samsonnjaji.nrc.presentation.NrcTheme
import com.samsonnjaji.nrc.presentation.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Draws every screen at three sizes in both themes. The images land in build/screenshots for review. */
class ScreenRenderTest {
    private val sizes = mapOf("phone" to (390 to 1500), "tablet" to (820 to 1500), "desktop" to (1400 to 1250))

    @Test
    fun everyScreenDrawsAtEverySize() = runBlocking {
        val output = File("build/screenshots").apply { mkdirs() }
        val scope = CoroutineScope(Dispatchers.Default.limitedParallelism(1))
        val console = NrcConsole(scope, FakePlatform())
        console.start()
        withTimeout(20_000) {
            console.state.first { it.liveFrames.size >= 60 }
            console.startRecording()
            console.state.first { (it.recording?.frameCount ?: 0) >= 5 }
            console.stopRecording()
            console.state.first { it.missions.isNotEmpty() }
            console.runSweep(0.7f)
            console.state.first { it.sweep != null }
            console.clearNotice()
        }
        val frozen = console.state.value.copy(notice = null)
        scope.cancel()

        for ((sizeName, size) in sizes) for (theme in listOf(ThemeChoice.DARK, ThemeChoice.LIGHT)) for (screen in Screen.entries) {
            val scene = ImageComposeScene(size.first, size.second, Density(1f)) {
                NrcTheme(theme) { ConsoleShell(frozen, console, screen) }
            }
            val image = try {
                scene.render()
                scene.render(500_000_000)
            } finally {
                scene.close()
            }
            val pixels = Bitmap.makeFromImage(image)
            val colours = (0 until size.second step 7).flatMap { y -> (0 until size.first step 7).map { x -> pixels.getColor(x, y) } }.toSet()
            assertTrue(colours.size > 5, "$screen is blank at $sizeName size")
            File(output, "$sizeName-${theme.name.lowercase()}-${screen.name.lowercase()}.png")
                .writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }
}
