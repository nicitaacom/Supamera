@file:Suppress("DEPRECATION")

package com.nicitaacom.supamera

import android.app.AlertDialog
import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES
import android.text.format.Formatter
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

private fun Context.connection(wifiOnly: Boolean): Network? {
    val manager = getSystemService(ConnectivityManager::class.java)
    val network = manager.activeNetwork ?: return null
    val caps = manager.getNetworkCapabilities(network) ?: return null
    if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return null
    if (
        wifiOnly &&
            (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
    )
        return null
    return network
}

// Keep redirects on the original network. Automatic downloads must never fall back to mobile data.
private fun Network.fetch(address: String, read: (InputStream) -> Unit) {
    var url = URL(address)
    repeat(4) {
        val connection = openConnection(url) as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 15_000
            connection.useCaches = false
            connection.setRequestProperty("User-Agent", "Supamera-Android")
            when (connection.responseCode) {
                200 -> return connection.inputStream.use(read)
                301,
                302,
                303,
                307,
                308 -> {
                    url = URL(url, connection.getHeaderField("Location"))
                    check(url.protocol == "https" && url.host in downloadHosts)
                }
                else -> error("GitHub release unavailable")
            }
        } finally {
            connection.disconnect()
        }
    }
    error("Too many redirects")
}

private val downloadHosts =
    setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

private fun PackageInfo.identity() =
    ApkIdentity(
        packageName,
        checkNotNull(versionName),
        longVersionCode,
        checkNotNull(signingInfo?.apkContentsSigners?.singleOrNull()).toByteArray(),
    )

internal object AppUpdates {
    private val worker = Executors.newSingleThreadExecutor()
    private var installation: Installation? = null

    private fun Network.latest(installed: String): ReleaseApk? {
        val metadata = ByteArrayOutputStream()
        fetch(LATEST_RELEASE) { copyBounded(it, metadata, 512 * 1024L) }
        return latestApk(metadata.toString("UTF-8"), installed)
    }

    private fun Network.downloadApk(release: ReleaseApk, apk: File) {
        fetch(release.url) { source -> apk.outputStream().use { release.download(source, it) } }
    }

    private fun Context.installedApp() =
        packageManager
            .getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            .identity()

    private fun Context.validUpdate(apk: File, installed: ApkIdentity, version: String): Boolean {
        val candidate =
            packageManager.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
                ?: return false
        val minSdk = candidate.applicationInfo?.minSdkVersion ?: return false
        return minSdk <= Build.VERSION.SDK_INT && installed.accepts(candidate.identity(), version)
    }

    private fun download(
        network: Network,
        installed: String,
        apk: File,
        store: SharedPreferences,
        now: Long,
    ) {
        store.edit().putLong("lastCheck", now).remove("version").remove("asked").apply()
        apk.delete()
        val release = network.latest(installed) ?: return
        try {
            network.downloadApk(release, apk)
            store.edit().putString("version", release.version).apply()
        } catch (e: Exception) {
            apk.delete()
            throw e
        }
    }

    fun checkAutomatically(host: MainActivity) {
        if (!host.prefs.autoUpdate || installation != null) return
        val context = host.applicationContext
        worker.execute {
            // A failed check must leave the camera usable, including offline and on low storage.
            try {
                val store = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
                val apk = File(context.cacheDir, "Supamera-update.apk")
                val manager = context.packageManager
                val now = System.currentTimeMillis()
                val due = updateDue(store.getLong("lastCheck", 0), now)
                if (!due && !store.contains("version")) return@execute
                val installed = context.installedApp()
                if (due) {
                    val network = context.connection(wifiOnly = true) ?: return@execute
                    download(network, installed.version, apk, store, now)
                }

                // Recheck even a cached APK before handing it to the system installer.
                val version = store.getString("version", null) ?: return@execute
                val allowed = manager.canRequestPackageInstalls()
                if (!allowed && store.getBoolean("asked", false)) return@execute
                if (!context.validUpdate(apk, installed, version)) {
                    store.edit().remove("version").apply()
                    apk.delete()
                    return@execute
                }
                if (RenderService.busy || RenderService.pending(context).isNotEmpty())
                    return@execute
                if (!allowed) {
                    host.main.post {
                        if (host.canInstallUpdate() && !store.getBoolean("asked", false)) {
                            store.edit().putBoolean("asked", true).apply()
                            askForAccess(host, version)
                        }
                    }
                    return@execute
                }
                install(host, apk, version) {
                    store.edit().remove("version").apply()
                    apk.delete()
                }
            } catch (e: Exception) {
                // Redirects can contain signed URLs. Keep their details out of logs.
                Log.w("Supamera", "Update check skipped (${e.javaClass.simpleName})")
            }
        }
    }

    // A deliberate check neither reads nor resets the daily timer or the automatic switch.
    fun checkNow(host: MainActivity) {
        val dialog = host.sheet(host.getString(R.string.check_for_updates))
        val status = dialog.note(host.getString(R.string.checking_updates))
        dialog.open()
        val context = host.applicationContext
        worker.execute {
            try {
                val network = context.connection(wifiOnly = false)
                val version =
                    checkNotNull(
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName
                    )
                val release = network?.latest(version)
                host.main.post {
                    if (!dialog.isShowing || host.isDestroyed) return@post
                    if (network == null) {
                        status.setText(R.string.update_offline)
                    } else if (release == null) {
                        status.text = host.getString(R.string.update_current, version)
                    } else {
                        val size = Formatter.formatShortFileSize(host, release.size)
                        status.text =
                            host.getString(R.string.update_available, release.version, size)
                        dialog.button("Download and install", true) {
                            dialog.dismiss()
                            if (host.packageManager.canRequestPackageInstalls())
                                downloadNow(host, release)
                            else askForAccess(host, release.version) { downloadNow(host, release) }
                        }
                    }
                    dialog.button(if (release == null) "Done" else "Later") { dialog.dismiss() }
                }
            } catch (e: Exception) {
                host.main.post {
                    if (dialog.isShowing) {
                        status.setText(R.string.update_check_failed)
                        dialog.button("Done") { dialog.dismiss() }
                    }
                }
            }
        }
    }

    private fun downloadNow(host: MainActivity, release: ReleaseApk) {
        val dialog = host.sheet("Supamera ${release.version}")
        val status = dialog.note("Downloading and verifying the update…")
        dialog.open()
        val context = host.applicationContext
        worker.execute {
            try {
                val network = checkNotNull(context.connection(wifiOnly = false))
                val apk = File.createTempFile("update-", ".apk", context.cacheDir)
                try {
                    network.downloadApk(release, apk)
                    check(context.validUpdate(apk, context.installedApp(), release.version))
                    install(host, apk, release.version, dialog)
                } finally {
                    apk.delete()
                }
            } catch (e: Exception) {
                host.main.post {
                    if (dialog.isShowing) {
                        status.setText(R.string.update_download_failed)
                        dialog.button("Done") { dialog.dismiss() }
                    }
                }
            }
        }
    }

    private fun askForAccess(host: MainActivity, version: String, onAllowed: (() -> Unit)? = null) {
        val sheet = host.sheet("Supamera $version is ready")
        sheet.note(
            "To install signed updates from GitHub, turn on “Allow from this source” for Supamera."
        )
        sheet.button("Open settings", true) {
            sheet.dismiss()
            val uri = Uri.parse("package:${host.packageName}")
            runCatching { host.startActivity(Intent(ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri)) }
                .onSuccess {
                    if (onAllowed != null)
                        host.runWhenActive = {
                            if (host.packageManager.canRequestPackageInstalls()) onAllowed()
                            else host.toast("Update postponed")
                        }
                }
                .onFailure { host.toast("Open Settings → Install unknown apps → Supamera") }
        }
        sheet.button("Later") { sheet.dismiss() }
        sheet.open()
    }

    private fun install(
        host: MainActivity,
        apk: File,
        version: String,
        request: Sheet? = null,
        onSubmit: () -> Unit = {},
    ) {
        val installer = host.packageManager.packageInstaller
        val id = stage(installer, apk)
        host.main.post {
            if (!host.canInstallUpdate(request) || installation != null) {
                runCatching { installer.abandonSession(id) }
                if (request?.isShowing == true && !host.isDestroyed) {
                    request.dismiss()
                    host.toast("Update postponed. Try again when the camera is idle.")
                }
                return@post
            }
            request?.dismiss()
            onSubmit()
            val update = Installation(host, id)
            installation = update
            update.submit(installer, version)
        }
    }

    private fun stage(installer: PackageInstaller, apk: File): Int {
        val params =
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(SUPAMERA_PACKAGE)
        params.setSize(apk.length())
        if (Build.VERSION.SDK_INT >= 31)
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
            }
            return id
        } catch (e: Exception) {
            installer.abandonSession(id)
            throw e
        }
    }

    // Keep capture controls covered between commit and Android replacing the running process.
    private class Installation(val host: MainActivity, val id: Int) {
        private val progress =
            AlertDialog.Builder(host).setTitle("Updating Supamera").setCancelable(false).create()
        private val timeout = Runnable { finish() }

        fun submit(installer: PackageInstaller, version: String) {
            progress.setMessage("Installing version $version…")
            progress.show()
            host.main.postDelayed(timeout, 120_000)
            runCatching {
                    // Android must be able to add status extras to this explicit callback.
                    val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                    val receiver = Intent(host, UpdateReceiver::class.java)
                    val callback = PendingIntent.getBroadcast(host, id, receiver, flags)
                    installer.openSession(id).use { it.commit(callback.intentSender) }
                }
                .onFailure { finish() }
        }

        fun finish(success: Boolean = false) {
            host.main.removeCallbacks(timeout)
            if (!success) runCatching { host.packageManager.packageInstaller.abandonSession(id) }
            installation = null
            if (!host.isDestroyed) {
                progress.dismiss()
                if (!success) host.toast("Update postponed. Try again in Settings.")
            }
        }
    }

    fun detach(host: MainActivity) {
        installation?.takeIf { it.host === host }?.finish()
    }

    fun result(intent: Intent) {
        val current = installation ?: return
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != current.id) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                val host = current.host
                runCatching {
                        check(!host.isFinishing && !host.isDestroyed)
                        host.startActivity(checkNotNull(confirm))
                    }
                    .onFailure { current.finish() }
            }
            PackageInstaller.STATUS_SUCCESS -> current.finish(true)
            else -> current.finish()
        }
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = AppUpdates.result(intent)
}
