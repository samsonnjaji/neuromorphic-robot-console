package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.ConnectionMode
import com.samsonnjaji.nrc.data.platform.FileDocumentStore
import com.samsonnjaji.nrc.data.platform.NrcPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

class DesktopPlatform : NrcPlatform {
    override val store = FileDocumentStore(
        System.getenv("NRC_DATA_DIR")?.takeIf { it.isNotBlank() } ?: "${System.getProperty("user.home")}/.nrc"
    )

    /** NRC_API_BASE_URL keeps the documented relay test working; saved settings take over afterwards. */
    override val initialSettings: AppSettings = System.getenv("NRC_API_BASE_URL")?.takeIf { it.isNotBlank() }?.let {
        AppSettings(
            mode = ConnectionMode.RELAY,
            serverUrl = it,
            robotId = System.getenv("NRC_ROBOT_ID")?.takeIf(String::isNotBlank) ?: "nrc-desktop-relay",
            accessToken = System.getenv("NRC_API_TOKEN").orEmpty()
        )
    } ?: AppSettings()

    override suspend fun saveFile(fileName: String, mimeType: String, text: String): Boolean {
        val target = choose(FileDialog.SAVE, "Save $fileName", fileName) ?: return false
        withContext(Dispatchers.IO) { target.writeText(text) }
        return true
    }

    override suspend fun openFile(): String? {
        val source = choose(FileDialog.LOAD, "Import a mission", null) ?: return null
        return withContext(Dispatchers.IO) { source.readText() }
    }

    private suspend fun choose(mode: Int, title: String, fileName: String?): File? = withContext(Dispatchers.IO) {
        val dialog = FileDialog(null as Frame?, title, mode).apply {
            file = fileName
            isVisible = true
        }
        dialog.file?.let { File(dialog.directory, it) }
    }
}
