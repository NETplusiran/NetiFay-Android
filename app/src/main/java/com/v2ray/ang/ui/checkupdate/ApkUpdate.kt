package com.v2ray.ang.ui.checkupdate

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.*
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.util.HttpUtil
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

internal object ApkUpdate {
    private const val LIMIT = 300L * 1024 * 1024
    private val transfer = Mutex()

    suspend fun prune(context: Context) = withContext(Dispatchers.IO) {
        transfer.withLock {
            val pending = context.getSharedPreferences("netifay_transfer", 0)
            val active = pending.getString("file", null)
            File(context.cacheDir, "netifay-updates").listFiles()?.filter {
                !keepTransferFile(it.name, active, pending.contains("version")) &&
                it.isFile && it.name.endsWith(".apk") && it.lastModified() < System.currentTimeMillis() - 86400000L
            }?.forEach { it.delete() }
        }
    }

    suspend fun download(context: Context, url: String, version: String,
        onCall: (okhttp3.Call) -> Unit, progress: (DownloadProgress) -> Unit): File =
        withContext(Dispatchers.IO) {
            transfer.withLock {
                // The repository slug was resolved from its immutable ID by UpdateCheckerManager.
                require(url.matches(Regex("https://github[.]com/[A-Za-z0-9-]+/[A-Za-z0-9_.-]+/releases/download/[A-Za-z0-9._-]+/[^/]+")))
                val name = url.substringAfterLast('/')
                require(name.matches(Regex("NetiFay_[a-zA-Z0-9._-]+[.]apk")))
                val folder = File(context.cacheDir, "netifay-updates").apply { mkdirs() }
                val ready = File(folder, name)
                val partial = File(folder, "$name.partial.apk")
                folder.listFiles()?.filter { it != ready && it != partial && it.lastModified() < System.currentTimeMillis() - 86400000L }
                    ?.forEach { it.delete() }
                if (ready.isFile && verified(context, ready, version)) return@withLock ready
                ready.delete()
                val port = SettingsManager.getHttpPort()
                val routes = if (port > 0) listOf(0, port) else listOf(0)
                for ((index, route) in routes.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    try {
                        fetch(url, route, partial, onCall, progress)
                        break
                    } catch (e: IOException) {
                        if (index == routes.lastIndex) throw e
                    }
                }
                currentCoroutineContext().ensureActive()
                progress(DownloadProgress(partial.length(), partial.length(), verifying = true))
                if (!verified(context, partial, version)) {
                    partial.delete()
                    throw InvalidUpdate()
                }
                currentCoroutineContext().ensureActive()
                check(partial.renameTo(ready))
                ready
            }
        }

    private suspend fun fetch(url: String, port: Int, file: File,
        onCall: (okhttp3.Call) -> Unit, progress: (DownloadProgress) -> Unit) {
        val client = HttpUtil.buildOkHttpClient(30000, port, SettingsManager.getSocksUsername(),
            SettingsManager.getSocksPassword(), true).newBuilder()
            .followSslRedirects(false).connectTimeout(10, TimeUnit.SECONDS).build()
        if (file.length() >= LIMIT) check(file.delete())
        val offset = file.length()
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
        if (offset > 0) request.header("Range", "bytes=$offset-")
        val call = client.newCall(request.build())
        onCall(call)
        currentCoroutineContext().ensureActive()
        call.execute().use { response ->
            check(response.request.url.isHttps)
            if (response.code == 416 && offset > 0) {
                if (response.header("Content-Range") == "bytes */$offset") return
                file.delete()
                throw IOException("Range unavailable")
            }
            if (response.code != 200 && response.code != 206) throw IOException("Download HTTP ${response.code}")
            val body = requireNotNull(response.body)
            val append = response.code == 206
            val size = if (append) {
                val total = resumeTotal(response.header("Content-Range"), offset)
                if (total == null) {
                    file.delete()
                    throw IOException("Invalid download range")
                }
                total
            } else body.contentLength()
            require(size == -1L || size in 1L..LIMIT)
            val input = body.byteStream()
            java.io.FileOutputStream(file, append).use { output ->
                val buffer = ByteArray(65536)
                var total = if (append) offset else 0L
                var lastShown = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= LIMIT && (size < 0 || total <= size))
                    output.write(buffer, 0, count)
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastShown >= 100 || total == size) {
                        progress(DownloadProgress(total, size))
                        lastShown = now
                    }
                }
                if (total == 0L || (size >= 0 && total != size)) throw IOException("Incomplete APK")
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun verified(context: Context, file: File, version: String): Boolean {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        fun signatures(info: PackageInfo) = if (Build.VERSION.SDK_INT >= 28)
            info.signingInfo?.apkContentsSigners?.toSet() else info.signatures?.toSet()
        val installed = pm.getPackageInfo(context.packageName, flags)
        val candidate = pm.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
        val trusted = signatures(installed)
        return candidate.packageName == installed.packageName &&
            candidate.versionName == version &&
            PackageInfoCompat.getLongVersionCode(candidate) > PackageInfoCompat.getLongVersionCode(installed) &&
            !trusted.isNullOrEmpty() && trusted == signatures(candidate)
    }
}
