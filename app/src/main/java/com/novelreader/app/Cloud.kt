package com.novelreader.app

import android.accounts.Account
import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { waiting ->
    addOnSuccessListener { waiting.resume(it) }
    addOnFailureListener { waiting.resumeWithException(it) }
}

/** The signed-in account and what is being synced, shared by every screen. */
object Cloud {
    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val uploading = Mutex()
    private var syncing: Job? = null
    private val prefs by lazy { app.getSharedPreferences("sync", Context.MODE_PRIVATE) }

    var email by mutableStateOf<String?>(null)
        private set
    var books by mutableStateOf(emptyList<CloudBook>())
        private set
    /** How far each book being sent or fetched has got, 0 to 1, or below 0 while a download hasn't begun to arrive. */
    val transfers = mutableStateMapOf<String, Float>()
    /** The books on this device that are getting new chapters. */
    val updating = mutableStateMapOf<String, Boolean>()
    /** Goes up whenever the library may have changed underneath a screen. */
    var version by mutableIntStateOf(0)
        private set
    var busy by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var syncedAt by mutableStateOf(0L)
        private set
    var continued by mutableStateOf<Continued?>(null)
    private var progressOn by mutableStateOf(true)
    private var automaticOn by mutableStateOf(true)

    var syncProgress: Boolean
        get() = progressOn
        set(value) { progressOn = value; prefs.edit().putBoolean("progress", value).apply(); if (value) sync() }
    var automatic: Boolean
        get() = automaticOn
        set(value) { automaticOn = value; prefs.edit().putBoolean("automatic", value).apply(); if (value) sync() }

    val signedIn get() = email != null

    fun start(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        email = prefs.getString("email", null)
        progressOn = prefs.getBoolean("progress", true)
        automaticOn = prefs.getBoolean("automatic", true)
        syncedAt = prefs.getLong("syncedAt", 0)
        if (signedIn) books = engine.books()
    }

    private val client get() = Identity.getAuthorizationClient(app)
    private val request get() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_FILE))).build()
    private val remote by lazy {
        DriveRemote(
            token = {
                val result = client.authorize(request).await()
                check(!result.hasResolution()) { "Sign out and sign in again" }
                result.accessToken ?: error("Google gave no access")
            },
            rejected = { client.clearToken(ClearTokenRequest.builder().setToken(it).build()).await() },
        )
    }
    private val engine by lazy { Sync(Library(app), remote, File(app.filesDir, "cloud").apply { mkdirs() }) }

    fun cover(id: String) = engine.cover(id)

    /** Asks Google for access. If the reader has to agree first, the result says how to ask. */
    suspend fun ask(): AuthorizationResult = client.authorize(request).await()

    fun answer(data: Intent?): AuthorizationResult = client.getAuthorizationResultFromIntent(data)

    suspend fun signedIn() {
        val address = remote.email()
        prefs.edit().putString("email", address).apply()
        email = address
        sync()
    }

    /** Forgets the account here. The books stay, both on the device and in Drive. */
    fun signOut() {
        val address = email ?: return
        email = null
        books = emptyList()
        problem = null
        syncedAt = 0
        prefs.edit().remove("email").remove("syncedAt").apply()
        File(app.filesDir, "cloud").deleteRecursively()
        File(app.filesDir, "cloud").mkdirs()
        engine.cover("x").parentFile?.mkdirs()
        // So that signing in again asks which account.
        client.revokeAccess(
            RevokeAccessRequest.builder().setAccount(Account(address, "com.google")).setScopes(listOf(Scope(DRIVE_FILE))).build()
        )
    }

    /** Brings both sides into line, then sends any books still waiting. The job ends before the sending does. */
    fun sync(): Job? {
        if (!signedIn) return null
        syncing?.takeIf { it.isActive }?.let { return it }
        return scope.launch {
            busy = true
            val worked = attempt {
                engine.refresh(syncProgress)?.let { continued = it }
                books = engine.books()
                syncedAt = System.currentTimeMillis()
                prefs.edit().putLong("syncedAt", syncedAt).apply()
            }
            busy = false
            version++
            if (worked) scope.launch { attempt { engine.stale().forEach(::refetch) } }
            if (worked && automatic) scope.launch { uploading.withLock { attempt { engine.waiting().forEach { send(it) } } } }
        }.also { syncing = it }
    }

    private suspend fun attempt(work: suspend () -> Unit): Boolean = runCatching { work() }
        .onSuccess { problem = null }
        .onFailure { problem = it.message ?: "Could not sync" }
        .isSuccess

    private fun refetch(id: String) {
        if (id in transfers) return
        transfers[id] = -1f
        updating[id] = true
        scope.launch {
            attempt { engine.update(id) { transfers[id] = it } }
            transfers.remove(id)
            updating.remove(id)
            version++
        }
    }

    private suspend fun send(id: String) {
        transfers[id] = 0f
        try {
            engine.upload(id) { transfers[id] = it }
            books = engine.books()
        } finally {
            transfers.remove(id)
        }
    }

    fun upload(ids: List<String>) {
        ids.forEach { transfers[it] = 0f }
        scope.launch { uploading.withLock { ids.forEach { id -> attempt { send(id) } } } }
    }

    fun download(id: String) {
        if (id in transfers) return
        // Drive takes several seconds to send the first of a file, so there is nothing to count yet.
        transfers[id] = -1f
        scope.launch {
            attempt {
                engine.download(id) { transfers[id] = it }
                // Its place and read marks come straight after.
                engine.refresh(syncProgress)?.let { continued = it }
            }
            transfers.remove(id)
            version++
        }
    }

    fun remove(id: String) {
        scope.launch {
            attempt { engine.remove(id) }
            books = engine.books()
        }
    }

    fun status(): String = when {
        busy -> "Syncing…"
        problem != null -> problem!!
        syncedAt == 0L -> "Not synced yet"
        System.currentTimeMillis() - syncedAt < DateUtils.MINUTE_IN_MILLIS -> "Just now"
        else -> DateUtils.getRelativeTimeSpanString(syncedAt).toString()
    }
}
