package com.samsonnjaji.nrc.data.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readLine
import kotlinx.io.readString
import kotlinx.io.writeString

/** Files in one app-owned directory. Writes go to a temporary file first, then replace the target atomically. */
class FileDocumentStore(directory: String) : DocumentStore {
    private val root = Path(directory)
    private val files = SystemFileSystem

    override suspend fun list(): List<String> = withContext(Dispatchers.Default) {
        if (!files.exists(root)) emptyList()
        else files.list(root).map { it.name }.filterNot { it.endsWith(TEMPORARY_SUFFIX) }
    }

    override suspend fun read(name: String): String? = withContext(Dispatchers.Default) {
        path(name).takeIf(files::exists)?.let { file -> files.source(file).buffered().use { it.readString() } }
    }

    override suspend fun readFirstLine(name: String): String? = withContext(Dispatchers.Default) {
        path(name).takeIf(files::exists)?.let { file -> files.source(file).buffered().use { it.readLine() } }
    }

    override suspend fun write(name: String, text: String) = withContext(Dispatchers.Default) {
        files.createDirectories(root)
        val temporary = path(name + TEMPORARY_SUFFIX)
        files.sink(temporary).buffered().use { it.writeString(text) }
        files.atomicMove(temporary, path(name))
    }

    override suspend fun delete(name: String) = withContext(Dispatchers.Default) {
        files.delete(path(name), mustExist = false)
    }

    private fun path(name: String): Path {
        require(NAME_PATTERN.matches(name)) { "Invalid document name." }
        return Path(root, name)
    }

    private companion object {
        const val TEMPORARY_SUFFIX = ".tmp"
        val NAME_PATTERN = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*")
    }
}
