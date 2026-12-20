package com.v2ray.ang.ui

import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.main.MainActivity
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async

class UrlSchemeActivity : BaseComponentActivity() {

    private val importer by viewModels<ShareImporter>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val success = try {
                val incoming = intent
                val data = incoming.data
                val link = when {
                    incoming.action == Intent.ACTION_SEND && incoming.type == "text/plain" ->
                        incoming.getStringExtra(Intent.EXTRA_TEXT)
                    incoming.action == Intent.ACTION_VIEW && data?.host in setOf("install-config", "install-sub") ->
                        data?.getQueryParameter("url")?.let { url ->
                            val fragment = data.encodedFragment
                            sharedLink(url, fragment)
                        }
                    else -> null
                }
                !link.isNullOrBlank() && importer.runImport(link)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                LogUtil.e(AppConfig.TAG, "Unable to process shared configuration")
                false
            }
            val existing = importer.existingId.takeUnless { success }
            if (success) toast(R.string.import_subscription_success)
            else if (existing == null) toastError(R.string.import_subscription_failure)
            startActivity(Intent(this@UrlSchemeActivity, MainActivity::class.java).apply {
                if (existing != null) putExtra("existingSubId", existing)
            })
            finish()
        }
    }

    @Composable
    override fun ScreenContent() = Unit
}

internal fun sharedLink(url: String, encodedFragment: String?): String =
    if (url.isNotBlank() && !encodedFragment.isNullOrEmpty() && '#' !in url)
        "$url#$encodedFragment" else url

class ShareImporter : ViewModel() {
    private var pending: kotlinx.coroutines.Deferred<Boolean>? = null
    var existingId: String? = null
        private set

    suspend fun runImport(link: String): Boolean {
        val task = pending ?: viewModelScope.async(Dispatchers.IO) {
            val (count, subscriptions) = AngConfigManager.importBatchConfig(link, "", true) { existingId = it }
            count + subscriptions > 0
        }.also { pending = it }
        return task.await()
    }
}
