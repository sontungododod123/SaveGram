package com.savegram.app.data.update

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import androidx.core.content.pm.PackageInfoCompat
import com.savegram.app.data.download.FileDownloader
import com.savegram.app.data.download.HttpStatusException
import com.savegram.app.data.log.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Content of update.json, written by tools/update-manifest.mjs. */
@Serializable
data class UpdateManifest(
    val versionCode: Long,
    val versionName: String,
    val url: String,
    val sha256: String,
    val size: Long,
    val notes: String = "",
)

enum class UpdateStep {
    /** On a metered network: nothing is fetched before the person agrees. */
    WAITING,
    DOWNLOADING,
    READY,
    NO_NETWORK,

    /** The published file is unusable. That is not the user's fault, so it must not lock them out. */
    BROKEN,
}

/** Answer to a check the person asked for. [OFF]: this build has no update address. */
enum class CheckResult { NEWER, CURRENT, FAILED, OFF }

data class PendingUpdate(val manifest: UpdateManifest, val step: UpdateStep, val apk: File, val fraction: Float = 0f)

/**
 * Looks for a newer release and prepares it. While [pending] is set the app shows nothing else. A server that cannot be
 * reached never sets it, so the app keeps working offline.
 */
class AppUpdater(
    private val context: Context,
    private val client: OkHttpClient,
    /** Empty in debug builds: they are signed with another key, so a release could never be installed over them. */
    private val manifestUrl: String,
    private val installedVersion: Long,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloader = FileDownloader(client)
    private val folder = File(context.cacheDir, "update")
    private val json = Json { ignoreUnknownKeys = true }
    private val _pending = MutableStateFlow<PendingUpdate?>(null)
    val pending: StateFlow<PendingUpdate?> = _pending
    private var job: Job? = null
    @Volatile private var checkedAt = 0L

    /** Call whenever the app comes to the front; it asks the server at most once per [CHECK_EVERY_MS]. */
    fun check() {
        if (manifestUrl.isEmpty() || job?.isActive == true || _pending.value != null) return
        if (checkedAt != 0L && System.currentTimeMillis() - checkedAt < CHECK_EVERY_MS) return
        job = scope.launch {
            lookUp()
            if (!metered()) prepare()
        }
    }

    /** Asks the server right away. A newer version then goes the same way as one [check] finds. */
    suspend fun checkNow(): CheckResult {
        if (manifestUrl.isEmpty()) return CheckResult.OFF
        job?.join()
        val reached = _pending.value != null || withContext(Dispatchers.IO) { lookUp() }
        val update = _pending.value ?: return if (reached) CheckResult.CURRENT else CheckResult.FAILED
        if (update.step == UpdateStep.WAITING && !metered()) download()
        return CheckResult.NEWER
    }

    private fun metered() = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    /** Also the retry button: the release may have been corrected or withdrawn in the meantime. */
    fun download() {
        val previous = job
        job = scope.launch {
            previous?.join() // the screen changes a moment before that attempt has ended
            if (_pending.value?.step == UpdateStep.READY) return@launch
            lookUp()
            prepare()
        }
    }

    /** False when the server gave no usable answer. */
    private fun lookUp(): Boolean {
        val manifest = try {
            fetchManifest()
        } catch (e: Exception) {
            AppLog.d("update", "check failed", e)
            return false
        }
        checkedAt = System.currentTimeMillis()
        if (manifest.versionCode > installedVersion) {
            _pending.value = PendingUpdate(manifest, UpdateStep.WAITING, File(folder, "${manifest.versionCode}.apk"))
        } else {
            folder.deleteRecursively() // left over from the update that brought us here
            _pending.value = null
        }
        return true
    }

    /** Lets the person in although an update is due. Offered for [UpdateStep.BROKEN] only. */
    fun skip() {
        _pending.value = null
    }

    private fun fetchManifest(): UpdateManifest =
        client.newCall(Request.Builder().url(manifestUrl).header("Cache-Control", "no-cache").build()).execute().use {
            if (!it.isSuccessful) throw HttpStatusException(it.code)
            json.decodeFromString(it.peekBody(MAX_MANIFEST_BYTES).string())
        }

    private suspend fun prepare() {
        val update = _pending.value ?: return
        step(UpdateStep.DOWNLOADING)
        val result = try {
            folder.mkdirs()
            downloader.download(update.manifest.url, update.apk, update.manifest.size) { _, done, total ->
                if (total > 0) _pending.update { it?.copy(fraction = done.toFloat() / total) }
            }
            val problem = problem(update)
            if (problem != null) {
                AppLog.d("update", "rejected ${update.manifest.versionName}: $problem")
                update.apk.delete()
            }
            if (problem == null) UpdateStep.READY else UpdateStep.BROKEN
        } catch (e: Exception) {
            // Everything is caught: a crash here would come back on every start, with no way to update out of it.
            AppLog.d("update", "download failed", e)
            if (e is IOException && e !is HttpStatusException) UpdateStep.NO_NETWORK else UpdateStep.BROKEN
        }
        step(result)
    }

    private fun step(step: UpdateStep) = _pending.update { it?.copy(step = step) }

    /**
     * Null when the file is exactly what was announced and Android will accept it over this app. Anything else would
     * fail in the installer and ask for the same update forever.
     */
    private fun problem(update: PendingUpdate): String? {
        if (!sha256(update.apk).equals(update.manifest.sha256, ignoreCase = true)) return "checksum"
        val new = context.packageManager.getPackageArchiveInfo(update.apk.path, SIGNATURES) ?: return "not an APK"
        val own = context.packageManager.getPackageInfo(context.packageName, SIGNATURES)
        return when {
            new.packageName != own.packageName -> "package ${new.packageName}"
            PackageInfoCompat.getLongVersionCode(new) != update.manifest.versionCode -> "version code"
            new.signers().isEmpty() || new.signers() != own.signers() -> "signed with another key"
            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.signers() = signatures.orEmpty().filterNotNull().toSet()

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            generateSequence { input.read(buffer).takeIf { it >= 0 } }.forEach { digest.update(buffer, 0, it) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val CHECK_EVERY_MS = 60 * 60_000L
        const val MAX_MANIFEST_BYTES = 64 * 1024L

        // The newer GET_SIGNING_CERTIFICATES is ignored for APK files on Android 9, this one works everywhere.
        @Suppress("DEPRECATION")
        @SuppressLint("PackageManagerGetSignatures")
        const val SIGNATURES = PackageManager.GET_SIGNATURES
    }
}
