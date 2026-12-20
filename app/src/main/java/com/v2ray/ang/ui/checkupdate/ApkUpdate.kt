package com.v2ray.ang.ui.checkupdate

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

internal object ApkUpdate {
    private const val LIMIT = 300L * 1024 * 1024
    private val client = OkHttpClient.Builder()
        .followSslRedirects(false)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

    suspend fun download(context: Context, url: String, version: String,
        onCall: (okhttp3.Call) -> Unit, progress: (DownloadProgress) -> Unit): File =
        withContext(Dispatchers.IO) {
            require(url.startsWith("https://github.com/NETplusiran/NetiFay-Android/releases/download/"))
            val folder = File(context.cacheDir, "netifay-updates").apply { mkdirs() }
            folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000L }
                ?.forEach { it.delete() }
            val file = File.createTempFile("update-", ".apk", folder)
            try {
                val call = client.newCall(Request.Builder().url(url).build())
                onCall(call)
                currentCoroutineContext().ensureActive()
                call.execute().use { response ->
                    check(response.code == 200 && response.request.url.isHttps)
                    val body = requireNotNull(response.body)
                    val size = body.contentLength()
                    require(size == -1L || size in 1L..LIMIT)
                    val input = body.byteStream()
                    file.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var total = 0L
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
                        check(total > 0 && (size < 0 || total == size))
                        progress(DownloadProgress(total, total, verifying = true))
                    }
                }
                currentCoroutineContext().ensureActive()
                if (!verified(context, file, version)) throw InvalidUpdate()
                currentCoroutineContext().ensureActive()
                file
            } catch (e: Exception) {
                file.delete()
                throw e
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
