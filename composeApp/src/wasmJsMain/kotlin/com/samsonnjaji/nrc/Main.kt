@file:OptIn(ExperimentalWasmJsInterop::class)

package com.samsonnjaji.nrc

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.DocumentStore
import com.samsonnjaji.nrc.data.platform.NrcPlatform
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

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

/** IndexedDB, because localStorage ends at about 5 MB, which is less than a minute of telemetry. */
private object BrowserDocumentStore : DocumentStore {
    override suspend fun list(): List<String> = request("readonly", "keys").orEmpty().split('\n').filter { it.isNotEmpty() }
    override suspend fun read(name: String): String? = request("readonly", "get", name)
    override suspend fun readFirstLine(name: String): String? = request("readonly", "firstLine", name)
    override suspend fun write(name: String, text: String) { request("readwrite", "put", name, text) }
    override suspend fun delete(name: String) { request("readwrite", "delete", name) }

    private suspend fun request(mode: String, action: String, key: String = "", value: String = ""): String? =
        suspendCancellableCoroutine { continuation ->
            storageRequest(
                mode, action, key, value,
                done = { if (continuation.isActive) continuation.resume(it) },
                failed = { if (continuation.isActive) continuation.resumeWithException(IllegalStateException("Browser storage failed: $it")) }
            )
        }
}

private fun pageOrigin(): String = js("window.location.origin")

/** Reports success only when the transaction has committed, so a full disk is never mistaken for a saved mission. */
private fun storageRequest(
    mode: String, action: String, key: String, value: String, done: (String?) -> Unit, failed: (String) -> Unit
): Unit = js(
    """{
        const open = window.indexedDB.open('nrc', 1);
        open.onupgradeneeded = () => open.result.createObjectStore('documents');
        open.onerror = () => failed(String(open.error));
        open.onsuccess = () => {
            const db = open.result;
            const transaction = db.transaction('documents', mode);
            const store = transaction.objectStore('documents');
            const request = action === 'keys' ? store.getAllKeys()
                : action === 'put' ? store.put(value, key)
                : action === 'delete' ? store.delete(key) : store.get(key);
            transaction.oncomplete = () => {
                db.close();
                const found = request.result;
                done(action === 'keys' ? found.join('\n')
                    : action === 'get' ? (found ?? null)
                    : action === 'firstLine' ? (found?.split('\n', 1)[0] ?? null) : null);
            };
            transaction.onabort = () => { db.close(); failed(String(transaction.error)); };
        };
    }"""
)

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
