@file:OptIn(ExperimentalWasmJsInterop::class)

package com.samsonnjaji.nrc

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.DocumentStore
import com.samsonnjaji.nrc.data.platform.NrcPlatform
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    ComposeViewport(viewportContainerId = "nrc") { App(WebPlatform) }
}

private object WebPlatform : NrcPlatform {
    override val store = BrowserDocumentStore
    override val servedFrom: String = pageOrigin()
    override val initialSettings = AppSettings(serverUrl = servedFrom)

    override suspend fun saveFile(fileName: String, mimeType: String, text: String): Boolean {
        downloadText(fileName, mimeType, text)
        return true
    }

    override suspend fun openFile(): String? = suspendCancellableCoroutine { continuation ->
        pickTextFile { text -> if (continuation.isActive) continuation.resume(text) }
    }
}

/** Browser storage is small (about 5 MB per site); a write that does not fit fails and is reported. */
private object BrowserDocumentStore : DocumentStore {
    private const val PREFIX = "nrc/"

    override suspend fun list(): List<String> =
        (0 until storageLength()).mapNotNull(::storageKey).filter { it.startsWith(PREFIX) }.map { it.removePrefix(PREFIX) }

    override suspend fun read(name: String): String? = storageGet(PREFIX + name)
    override suspend fun readFirstLine(name: String): String? = read(name)?.substringBefore('\n')

    override suspend fun write(name: String, text: String) {
        check(storageSet(PREFIX + name, text)) {
            "Browser storage is full. Delete a mission, or use the desktop app for long recordings."
        }
    }

    override suspend fun delete(name: String) = storageRemove(PREFIX + name)
}

private fun pageOrigin(): String = js("window.location.origin")
private fun storageLength(): Int = js("window.localStorage.length")
private fun storageKey(index: Int): String? = js("window.localStorage.key(index)")
private fun storageGet(key: String): String? = js("window.localStorage.getItem(key)")
private fun storageRemove(key: String): Unit = js("window.localStorage.removeItem(key)")
private fun storageSet(key: String, value: String): Boolean =
    js("{ try { window.localStorage.setItem(key, value); return true; } catch (e) { return false; } }")

private fun downloadText(name: String, type: String, text: String): Unit = js(
    """{
        const url = URL.createObjectURL(new Blob([text], { type: type }));
        const link = document.createElement('a');
        link.href = url;
        link.download = name;
        link.click();
        setTimeout(() => URL.revokeObjectURL(url), 10000);
    }"""
)

private fun pickTextFile(onResult: (String?) -> Unit): Unit = js(
    """{
        const input = document.createElement('input');
        input.type = 'file';
        input.oncancel = () => onResult(null);
        input.onchange = () => {
            const file = input.files[0];
            if (file) file.text().then(onResult, () => onResult(null)); else onResult(null);
        };
        input.click();
    }"""
)
