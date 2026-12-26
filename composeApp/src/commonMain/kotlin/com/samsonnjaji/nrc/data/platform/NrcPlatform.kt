package com.samsonnjaji.nrc.data.platform

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Named text documents private to this app. Implementations throw when a read or write fails. */
interface DocumentStore {
    suspend fun list(): List<String>
    suspend fun read(name: String): String?
    suspend fun readFirstLine(name: String): String?
    /** Replaces the whole document or leaves the old one intact. */
    suspend fun write(name: String, text: String)
    suspend fun delete(name: String)
}

/** Watches a robot while the app is not on screen. */
interface BackgroundWatch {
    /** Asks for whatever the device needs. Returns false when the person says no. */
    suspend fun allow(): Boolean
    fun start(robotId: String)
    fun stop()
    /** Shows a notification, unless the app is on screen and shows the alert itself. */
    fun alert(title: String, detail: String)
}

/** What each client platform supplies to the shared console. */
interface NrcPlatform {
    val store: DocumentStore
    val initialSettings: AppSettings

    /** The page origin when running in a browser. */
    val servedFrom: String? get() = null

    /** Looks for robots that share themselves on this network. Null where the platform cannot search, as in a browser. */
    val searchNearby: (suspend () -> List<NearbyRobot>)? get() = null

    /** Null where the app cannot run in the background, as in a browser. */
    val backgroundWatch: BackgroundWatch? get() = null

    /** Links that opened this app, such as the one in a robot's QR code. */
    val openedLinks: Flow<String> get() = emptyFlow()

    /** The app theme can differ from the device theme, so system icons drawn over the app must follow it. */
    fun onThemeShown(dark: Boolean) = Unit

    /** Lets the user choose where to save. Returns false when they cancel. */
    suspend fun saveFile(fileName: String, mimeType: String, text: String): Boolean

    /** Lets the user choose a file. Returns null when they cancel. */
    suspend fun openFile(): String?
}
