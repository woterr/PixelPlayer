package com.theveloper.pixelplay.data.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.theveloper.pixelplay.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber

sealed interface UpdateState {
    /** Not checked yet, or this build has nowhere to get updates from. */
    data object Unknown : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val update: AppUpdate) : UpdateState
    data class Downloading(val update: AppUpdate, val progress: Float) : UpdateState
    /** Handed to Android, which may ask the user to confirm. */
    data class Installing(val update: AppUpdate) : UpdateState
    /** [update] is null when the check itself failed. */
    data class Failed(val update: AppUpdate?) : UpdateState
}

/**
 * Finds, downloads and installs new versions from the GitHub releases of this app.
 *
 * Android only accepts an APK signed with the key of the installed one, so a tampered release
 * cannot get in. The first update asks for permission and a confirmation; from Android 12 on
 * later ones install without asking, because the app is then its own installer.
 */
@Singleton
class AppUpdater @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataStore: DataStore<Preferences>,
    client: OkHttpClient,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val busy = Mutex()
    private val http = client.newBuilder()
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Unknown)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    val isSupported: Boolean = BuildConfig.UPDATE_URL.isNotEmpty()

    val automatic: Flow<Boolean> = dataStore.data.map { it[AUTOMATIC] ?: true }
    suspend fun setAutomatic(on: Boolean) {
        dataStore.edit { it[AUTOMATIC] = on }
    }

    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /** Returns the update, if there is one. */
    suspend fun check(): AppUpdate? = withContext(Dispatchers.IO) {
        if (!isSupported) return@withContext null
        busy.withLock {
            _state.value = UpdateState.Checking
            try {
                val update = fetchManifest()?.updateFor(BuildConfig.VERSION_CODE, Build.SUPPORTED_ABIS.toList())
                _state.value = update?.let(UpdateState::Available) ?: UpdateState.UpToDate
                if (update == null) downloads().deleteRecursively()
                update
            } catch (e: CancellationException) {
                _state.value = UpdateState.Unknown
                throw e
            } catch (e: Exception) {
                Timber.w(e, "Update check failed")
                _state.value = UpdateState.Failed(null)
                null
            }
        }
    }

    /** Runs on its own, so leaving the screen does not stop it. */
    fun start(update: AppUpdate) {
        scope.launch { install(update) }
    }

    suspend fun install(update: AppUpdate): Boolean = withContext(Dispatchers.IO) {
        if (!busy.tryLock()) return@withContext false
        try {
            _state.value = UpdateState.Downloading(update, 0f)
            val apk = download(update)
            _state.value = UpdateState.Installing(update)
            commit(update, apk)
            true
        } catch (e: CancellationException) {
            _state.value = UpdateState.Available(update)
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not install version %s", update.versionName)
            _state.value = UpdateState.Failed(update)
            false
        } finally {
            busy.unlock()
        }
    }

    /** Called with the result of the installation; success needs no handling as it restarts the app. */
    internal fun onInstallStopped(declined: Boolean) {
        val update = (_state.value as? UpdateState.Installing)?.update ?: return
        _state.value = if (declined) UpdateState.Available(update) else UpdateState.Failed(update)
    }

    private fun fetchManifest(): UpdateManifest? {
        val request = Request.Builder().url("${BuildConfig.UPDATE_URL}/latest/download/update.json").build()
        http.newCall(request).execute().use { response ->
            // No release has been published yet.
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return UpdateManifest.parse(response.peekBody(MAX_MANIFEST_BYTES).string())
        }
    }

    private fun downloads() = File(context.cacheDir, "updates")

    /** Goes on where an interrupted download stopped. */
    private suspend fun download(update: AppUpdate): File {
        val folder = downloads().apply { mkdirs() }
        val file = File(folder, "${update.versionCode}-${update.apk.sha256.take(12)}.apk")
        folder.listFiles()?.forEach { if (it != file) it.delete() }
        if (file.length() > update.apk.size) file.delete()

        if (file.length() < update.apk.size) {
            val from = file.length()
            val request = Request.Builder()
                .url("${BuildConfig.UPDATE_URL}/download/${update.tag}/${update.apk.file}")
                .apply { if (from > 0) header("Range", "bytes=$from-") }
                .build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val resumed = response.code == 206
                var done = if (resumed) from else 0L
                java.io.FileOutputStream(file, resumed).use { output ->
                    val input = response.body.byteStream()
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        done += read
                        if (done > update.apk.size) throw IOException("Larger than announced")
                        output.write(buffer, 0, read)
                        _state.value = UpdateState.Downloading(update, done.toFloat() / update.apk.size)
                    }
                }
            }
        }
        if (!sha256(file).equals(update.apk.sha256, ignoreCase = true)) {
            file.delete()
            throw IOException("The downloaded file is damaged")
        }
        return file
    }

    private fun commit(update: AppUpdate, apk: File) {
        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output, 256 * 1024) }
                session.fsync(output)
            }
            val result = PendingIntent.getBroadcast(
                context,
                id,
                Intent(context, UpdateInstallReceiver::class.java)
                    .putExtra(UpdateInstallReceiver.EXTRA_VERSION, update.versionName),
                // Android adds the result to the intent, so it has to be mutable.
                PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
            )
            session.commit(result.intentSender)
        }
    }

    companion object {
        private val AUTOMATIC = booleanPreferencesKey("automatic_updates")
        private const val MAX_MANIFEST_BYTES = 256L * 1024

        internal fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
