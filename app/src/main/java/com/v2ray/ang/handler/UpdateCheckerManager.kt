package com.v2ray.ang.handler

import android.os.Build
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.dto.CheckUpdateResult
import com.v2ray.ang.dto.GitHubRelease
import com.v2ray.ang.dto.UrlContentRequest
import kotlinx.coroutines.ensureActive
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object UpdateCheckerManager {
    suspend fun checkForUpdate(includePreRelease: Boolean = false): CheckUpdateResult = withContext(Dispatchers.IO) {
        fun read(url: String): String {
            coroutineContext.ensureActive()
            val direct = HttpUtil.getUrlContent(UrlContentRequest(url = url, timeout = 5000))
            if (!direct.isNullOrBlank()) return direct
            coroutineContext.ensureActive()
            return HttpUtil.getUrlContent(UrlContentRequest(url = url, timeout = 5000,
                httpPort = SettingsManager.getHttpPort(), proxyUsername = SettingsManager.getSocksUsername(),
                proxyPassword = SettingsManager.getSocksPassword()))?.takeIf { it.isNotBlank() }
                ?: error("No update response")
        }

        val repo = org.json.JSONObject(read("https://api.github.com/repositories/${AppConfig.NETIFAY_REPO_ID}"))
        require(repo.getLong("id") == AppConfig.NETIFAY_REPO_ID)
        val slug = repo.getString("full_name")
        require(slug.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")))
        val url = "https://api.github.com/repos/$slug/releases"
        val latestRelease = if (includePreRelease) {
            var page = 1
            var best: GitHubRelease? = null
            val visited = hashSetOf<String>()
            do {
                val releases = requireNotNull(JsonUtil.fromJsonSafe(read("$url?per_page=100&page=$page"),
                    Array<GitHubRelease>::class.java))
                if (releases.isNotEmpty()) check(visited.add(releases.first().tagName))
                for (release in releases) {
                    val tag = release.tagName.removePrefix("v")
                    if (runCatching { compareReleaseVersions(tag, tag) }.isFailure) continue
                    val previous = best
                    if (previous == null || compareReleaseVersions(tag, previous.tagName.removePrefix("v")) > 0) best = release
                }
                page++
            } while (releases.size == 100)
            best
        } else {
            JsonUtil.fromJsonSafe(read("$url/latest"), GitHubRelease::class.java)
        }
        if (latestRelease == null) {
            error("Invalid release metadata")
        }

        val latestVersion = latestRelease.tagName.removePrefix("v")
        LogUtil.i(
            AppConfig.TAG,
            "Found new version: $latestVersion (current: ${BuildConfig.VERSION_NAME})"
        )

        return@withContext if (compareReleaseVersions(latestVersion, BuildConfig.VERSION_NAME) > 0) {
            val downloadUrl = getDownloadUrl(latestRelease, slug)
            CheckUpdateResult(
                hasUpdate = true,
                latestVersion = latestVersion,
                releaseNotes = latestRelease.body,
                downloadUrl = downloadUrl,
                isPreRelease = latestRelease.prerelease
            )
        } else {
            CheckUpdateResult(hasUpdate = false)
        }
    }

    private fun getDownloadUrl(release: GitHubRelease, slug: String): String {
        val version = release.tagName.removePrefix("v")
        val suffix = if (BuildConfig.APPLICATION_ID.endsWith(".fdroid")) "-fdroid" else ""
        for (abi in Build.SUPPORTED_ABIS.toList() + "universal") {
            val name = "NetiFay_$version${suffix}_$abi.apk"
            val asset = release.assets.firstOrNull { it.name == name } ?: continue
            val expected = "${AppConfig.GITHUB_URL}/$slug/releases/download/${release.tagName}/$name"
            require(asset.browserDownloadUrl == expected)
            return expected
        }
        error("No compatible NetiFay APK")
    }
}
