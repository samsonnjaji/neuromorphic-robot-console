package com.samsonnjaji.nrc

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.BackgroundWatch
import com.samsonnjaji.nrc.data.platform.FileDocumentStore
import com.samsonnjaji.nrc.data.platform.NrcPlatform
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity(), NrcPlatform, BackgroundWatch {
    private var picked = CompletableDeferred<Uri?>()

    // The file name carries the type; a fixed MIME type keeps Android from appending a second extension.
    private val createDocument = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { picked.complete(it) }
    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { picked.complete(it) }

    private var answered = CompletableDeferred<Boolean>()
    private val askToNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { answered.complete(it) }

    private val links = Channel<String>(Channel.CONFLATED)
    override val openedLinks = links.receiveAsFlow()

    override val backgroundWatch get() = this

    override suspend fun allow(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            answered = CompletableDeferred()
            askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
            return answered.await()
        }
        return getSystemService(NotificationManager::class.java).areNotificationsEnabled()
    }

    override fun start(robotId: String) = WatchService.start(this, robotId)

    override fun stop() {
        stopService(Intent(this, WatchService::class.java))
    }

    override fun alert(title: String, detail: String) {
        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) WatchService.alert(this, title, detail)
    }

    override fun onDestroy() {
        // The connection ends with the screen that owns it, so the notification must not claim otherwise.
        stop()
        super.onDestroy()
    }

    override val store by lazy { FileDocumentStore(filesDir.resolve("nrc").path) }
    override val initialSettings = AppSettings()
    override val searchNearby = ::searchLan

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A restored screen still carries the link that first opened it, which was answered already.
        if (savedInstanceState == null) intent.dataString?.let(links::trySend)
        enableEdgeToEdge()
        setContent { App(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let(links::trySend)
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
