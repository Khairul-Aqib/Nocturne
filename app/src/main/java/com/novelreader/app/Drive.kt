package com.novelreader.app

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class RemoteFile(val name: String, val id: String, val size: Long, val modified: String)

/** Where synced files are kept: Google Drive, or a stand-in when testing. */
interface Remote {
    suspend fun list(): Map<String, RemoteFile>
    /** [size] is what the file is known to hold, for telling how far along it is. */
    suspend fun download(id: String, to: File, size: Long = 0, progress: (Float) -> Unit = {})
    /** Writes [from] as [name], over the file [existing] if there is one. */
    suspend fun upload(name: String, from: File, existing: String?, progress: (Float) -> Unit = {})
    suspend fun remove(id: String)
}

private const val API = "https://www.googleapis.com/drive/v3/files"
private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
private const val FOLDER = "application/vnd.google-apps.folder"

/**
 * The Drive REST API with the drive.file permission, which only ever shows the files Nocturne made.
 * [token] gives an access token; [rejected] is called with one that Drive refused.
 */
class DriveRemote(private val token: suspend () -> String, private val rejected: suspend (String) -> Unit) : Remote {
    private var folder: String? = null

    private suspend fun <T> call(
        url: String, method: String = "GET", send: (HttpURLConnection.() -> Unit)? = null, read: HttpURLConnection.() -> T,
    ): T = withContext(Dispatchers.IO) {
        val access = token()
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.instanceFollowRedirects = false
            // Java's connection has no PATCH, so it is asked for by header.
            connection.requestMethod = if (method == "PATCH") "POST" else method
            if (method == "PATCH") connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            connection.setRequestProperty("Authorization", "Bearer $access")
            send?.invoke(connection)
            val code = connection.responseCode
            if (code == 401) rejected(access)
            if (code !in 200..299) {
                val why = runCatching {
                    JSONObject(connection.errorStream.bufferedReader().readText()).getJSONObject("error").getString("message")
                }.getOrDefault("error $code")
                error("Google Drive: $why")
            }
            connection.read()
        } finally {
            connection.disconnect()
        }
    }

    private fun HttpURLConnection.json(body: JSONObject) {
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        outputStream.use { it.write(body.toString().toByteArray()) }
    }

    private fun HttpURLConnection.reply() = JSONObject(inputStream.bufferedReader().readText())

    /** The account signed in to. */
    suspend fun email(): String = call("https://www.googleapis.com/drive/v3/about?fields=user(emailAddress)") {
        reply().getJSONObject("user").getString("emailAddress")
    }

    override suspend fun list(): Map<String, RemoteFile> {
        val found = mutableListOf<RemoteFile>()
        var page: String? = null
        do {
            val url = "$API?q=trashed%3Dfalse&pageSize=1000&fields=nextPageToken,files(id,name,size,modifiedTime,mimeType)" +
                (page?.let { "&pageToken=$it" } ?: "")
            val reply = call(url) { reply() }
            val files = reply.optJSONArray("files") ?: JSONArray()
            for (i in 0 until files.length()) {
                val file = files.getJSONObject(i)
                val name = file.getString("name")
                if (file.optString("mimeType") == FOLDER) {
                    if (name == "Nocturne") folder = file.getString("id")
                } else {
                    found += RemoteFile(name, file.getString("id"), file.optLong("size"), file.optString("modifiedTime"))
                }
            }
            page = reply.optString("nextPageToken").ifEmpty { null }
        } while (page != null)
        // Should two files share a name, the newer one counts.
        return found.sortedBy { it.modified }.associateBy { it.name }
    }

    private suspend fun folder(): String {
        folder ?: list()
        return folder ?: call(API, "POST", { json(JSONObject().put("name", "Nocturne").put("mimeType", FOLDER)) }) {
            reply().getString("id")
        }.also { folder = it }
    }

    // The reply often doesn't say how long it is, so the size from the file list is used.
    override suspend fun download(id: String, to: File, size: Long, progress: (Float) -> Unit) = call(
        "$API/$id?alt=media", send = { setRequestProperty("Accept-Encoding", "identity") },
    ) {
        val total = if (size > 0) size else contentLengthLong
        inputStream.use { from ->
            to.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = from.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    if (total > 0) progress(done.toFloat() / total)
                }
            }
        }
    }

    override suspend fun upload(name: String, from: File, existing: String?, progress: (Float) -> Unit) {
        val details = JSONObject()
        if (existing == null) details.put("name", name).put("parents", JSONArray().put(folder()))
        // In two steps, as large files need: ask where to send it, then send it there.
        val session = call(
            if (existing == null) "$UPLOAD?uploadType=resumable" else "$UPLOAD/$existing?uploadType=resumable",
            if (existing == null) "POST" else "PATCH",
            { json(details) },
        ) { getHeaderField("Location") ?: error("Google Drive did not accept the upload") }
        val total = from.length()
        call(session, "PUT", {
            doOutput = true
            setFixedLengthStreamingMode(total)
            outputStream.use { out ->
                from.inputStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (total > 0) progress(done.toFloat() / total)
                    }
                }
            }
        }) { }
    }

    /** Moves the file to the Drive bin, where it can be got back for a while. */
    override suspend fun remove(id: String) {
        call("$API/$id", "PATCH", { json(JSONObject().put("trashed", true)) }) { }
    }
}
