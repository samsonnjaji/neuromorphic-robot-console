package com.samsonnjaji.nrc

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.FileDocumentStore
import com.samsonnjaji.nrc.data.platform.NrcPlatform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity(), NrcPlatform {
    private var picked = CompletableDeferred<Uri?>()

    // The file name carries the type; a fixed MIME type keeps Android from appending a second extension.
    private val createDocument = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { picked.complete(it) }
    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { picked.complete(it) }

    override val store by lazy { FileDocumentStore(filesDir.resolve("nrc").path) }
    override val initialSettings = AppSettings()
    override val searchNearby = ::searchLan

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { App(this) }
    }

    override fun onThemeShown(dark: Boolean) {
        val bars = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
    }

    override suspend fun saveFile(fileName: String, mimeType: String, text: String): Boolean {
        val target = pick { createDocument.launch(fileName) } ?: return false
        withContext(Dispatchers.IO) {
            checkNotNull(contentResolver.openOutputStream(target, "wt")) { "The file could not be opened." }
                .use { it.write(text.toByteArray()) }
        }
        return true
    }

    override suspend fun openFile(): String? {
        val source = pick { openDocument.launch(arrayOf("*/*")) } ?: return null
        return withContext(Dispatchers.IO) {
            checkNotNull(contentResolver.openInputStream(source)) { "The file could not be opened." }
                .use { it.readBytes().decodeToString() }
        }
    }

    private suspend fun pick(launch: () -> Unit): Uri? {
        picked = CompletableDeferred()
        launch()
        return picked.await()
    }
}
