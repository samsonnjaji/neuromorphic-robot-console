package com.samsonnjaji.nrc

import com.samsonnjaji.nrc.data.platform.AppSettings
import com.samsonnjaji.nrc.data.platform.BackgroundWatch
import com.samsonnjaji.nrc.data.platform.DocumentStore
import com.samsonnjaji.nrc.data.platform.NearbyRobot
import com.samsonnjaji.nrc.data.platform.NrcPlatform

class FakePlatform(override val initialSettings: AppSettings = CONNECTED_SETTINGS) : NrcPlatform {
    val documents = mutableMapOf<String, String>()
    val exported = mutableMapOf<String, String>()
    var fileToOpen: String? = null
    var failWrites = false
    override var searchNearby: (suspend () -> List<NearbyRobot>)? = { emptyList() }
    override var backgroundWatch: BackgroundWatch? = null

    override val store = object : DocumentStore {
        override suspend fun list() = documents.keys.toList()
        override suspend fun read(name: String) = documents[name]
        override suspend fun readFirstLine(name: String) = documents[name]?.substringBefore('\n')
        override suspend fun write(name: String, text: String) {
            check(!failWrites) { "The disk is full." }
            documents[name] = text
        }
        override suspend fun delete(name: String) { documents.remove(name) }
    }

    override suspend fun saveFile(fileName: String, mimeType: String, text: String): Boolean {
        exported[fileName] = text
        return true
    }

    override suspend fun openFile() = fileToOpen
}

class FakeBackgroundWatch : BackgroundWatch {
    var allowed = true
    var watching: String? = null
    val alerts = mutableListOf<String>()

    override suspend fun allow() = allowed
    override fun start(robotId: String) { watching = robotId }
    override fun stop() { watching = null }
    override fun alert(title: String, detail: String) { alerts += title }
}
