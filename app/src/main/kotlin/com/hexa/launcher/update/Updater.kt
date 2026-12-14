package com.hexa.launcher.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** A published version of the launcher. */
data class Release(val versionCode: Int, val name: String, val notes: String, val apkUrl: String, val sizeBytes: Long)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val current: String) : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val progress: Float) : UpdateState
    data object Installing : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Checks the project's GitHub releases for a newer build and installs it through Android's package
 * installer (the user confirms the installation, as Android requires). Only talks to GitHub when
 * the user taps "check for updates".
 */
class Updater(
    private val context: Context,
    private val io: CoroutineDispatcher,
    private val currentCode: Int,
    private val currentName: String,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    suspend fun check() {
        _state.value = UpdateState.Checking
        _state.value = try {
            val release = withContext(io) { latest() }
            if (release != null && release.versionCode > currentCode) UpdateState.Available(release) else UpdateState.UpToDate(currentName)
        } catch (e: Exception) {
            UpdateState.Failed("Não foi possível verificar: sem ligação à Internet ou GitHub indisponível")
        }
    }

    private fun latest(): Release? {
        val conn = (URL(RELEASES_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "HexaLauncher/$currentName")
        }
        try {
            if (conn.responseCode == 404) return null
            if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP ${conn.responseCode}")
            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            return parse(json)
        } finally {
            conn.disconnect()
        }
    }

    /** Downloads the APK of [release] and hands it to the package installer. */
    suspend fun install(release: Release) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.Failed("Permite ao Hexa instalar aplicações e toca outra vez em Atualizar")
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        try {
            val apk = withContext(io) { download(release) }
            _state.value = UpdateState.Installing
            withContext(io) { commit(apk) }
        } catch (e: Exception) {
            _state.value = UpdateState.Failed("A transferência falhou: tenta outra vez")
        }
    }

    private fun download(release: Release): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "hexa-${release.versionCode}.apk")
        var url = URL(release.apkUrl)
        var conn: HttpURLConnection
        // GitHub answers with a redirect to its file servers.
        var hops = 0
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "HexaLauncher/$currentName")
            }
            val code = conn.responseCode
            if (code in 300..399 && hops++ < 5) {
                url = URL(url, conn.getHeaderField("Location"))
                conn.disconnect()
                continue
            }
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            break
        }
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.sizeBytes
        conn.inputStream.use { input ->
            out.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var read = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    read += n
                    if (total > 0) _state.value = UpdateState.Downloading(release, (read.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
        conn.disconnect()
        return out
    }

    private fun commit(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("hexa.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    fun reset() {
        _state.value = UpdateState.Idle
    }

    companion object {
        const val REPOSITORY = "mello13256/launcher-v1"
        const val RELEASES_URL = "https://api.github.com/repos/$REPOSITORY/releases/latest"

        /** Version code from a tag such as "v2.0.137" or "build-137" (the last number). */
        fun codeOf(tag: String): Int? = Regex("(\\d+)\\D*$").find(tag)?.groupValues?.get(1)?.toIntOrNull()

        fun parse(json: JSONObject): Release? {
            val tag = json.optString("tag_name")
            val code = codeOf(tag) ?: return null
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name")
                if (name.endsWith(".apk") && !name.contains("debug")) {
                    return Release(code, json.optString("name").ifEmpty { tag }, json.optString("body"), a.optString("browser_download_url"), a.optLong("size"))
                }
            }
            return null
        }
    }
}

/** Receives the installer's answer; asks the user to confirm when Android requires it. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // the new version restarts the launcher
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Toast.makeText(
                context,
                "A versão instalada foi assinada de outra forma: exporta a configuração, desinstala o Hexa e instala a nova versão",
                Toast.LENGTH_LONG,
            ).show()
            PackageInstaller.STATUS_FAILURE_ABORTED -> Toast.makeText(context, "Atualização cancelada", Toast.LENGTH_SHORT).show()
            else -> Toast.makeText(context, "A atualização falhou", Toast.LENGTH_LONG).show()
        }
    }
}
