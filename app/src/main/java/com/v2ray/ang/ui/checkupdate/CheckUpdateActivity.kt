package com.v2ray.ang.ui.checkupdate

import android.os.Bundle
import androidx.activity.viewModels
import com.v2ray.ang.extension.toTrafficString
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.NavigationBarsSpacer
import com.v2ray.ang.ui.compose.SettingsMenuItem
import com.v2ray.ang.ui.compose.SettingsSwitchItem
import com.v2ray.ang.ui.compose.VersionInfoBlock
import com.v2ray.ang.ui.compose.verticalScrollbar
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator

class CheckUpdateActivity : BaseComponentActivity() {
    companion object {
        const val REQUESTED_VERSION = "com.netifay.requestedVersion"
    }

    private val viewModel: CheckUpdateViewModel by viewModels()

    private val installer = UpdateInstaller(this) { viewModel }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installer.observe()
        if (savedInstanceState == null) {
            viewModel.checkForUpdates(intent.getStringExtra(REQUESTED_VERSION))
        }
    }

    @Composable
    override fun ScreenContent() {
        CheckUpdateScreen(viewModel = viewModel, onInstall = installer::install, onBackClick = { finish() })
    }
}

@Composable
fun CheckUpdateScreen(
    viewModel: CheckUpdateViewModel,
    onInstall: () -> Unit,
    onBackClick: () -> Unit
) {
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val ready by viewModel.ready.collectAsStateWithLifecycle()
    val fa = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language == "fa"

    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val checkPreRelease by viewModel.checkPreRelease.collectAsStateWithLifecycle()
    val showUpdateDialog by viewModel.showUpdateDialog.collectAsStateWithLifecycle()
    val updateResult by viewModel.updateResult.collectAsStateWithLifecycle()

    val libVersion = androidx.compose.runtime.remember { CoreNativeManager.getLibVersion() }
    val versionText = "v${BuildConfig.VERSION_NAME} ($libVersion)"

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(
                title = stringResource(R.string.update_check_for_update),
                onBackClick = onBackClick,
                isLoading = isLoading && progress == null
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
        ) {
            val transfer = progress
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                if (updateResult?.hasUpdate == true) {
                    Text(stringResource(R.string.update_new_version_found, updateResult?.latestVersion.orEmpty()),
                        style = MaterialTheme.typography.titleMedium)
                } else if (updateResult != null) {
                    Text(stringResource(R.string.update_already_latest_version))
                }
                if (transfer != null) {
                    val percent = transfer.percent
                    val label = when {
                        transfer.verifying -> if (fa) "در حال بررسی امضای فایل…" else "Verifying APK signature…"
                        percent == null -> if (fa) "در حال دانلود…" else "Downloading…"
                        fa -> "در حال دانلود · $percent٪"
                        else -> "Downloading · $percent%"
                    }
                    Text(label, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium)
                    if (percent == null || transfer.verifying) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    Text(transfer.bytes.toTrafficString() +
                        if (transfer.total > 0) " / " + transfer.total.toTrafficString() else "",
                        Modifier.padding(vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
                            fontFeatureSettings = "tnum"))
                    TextButton(onClick = viewModel::cancelDownload) {
                        Text(stringResource(R.string.action_cancel))
                    }
                } else if (!isLoading && ready == null && !showUpdateDialog && updateResult?.hasUpdate == true) {
                    Button(onClick = viewModel::download, modifier = Modifier.fillMaxWidth()) {
                        Text(if (fa) "دانلود به‌روزرسانی" else "Download update")
                    }
                }
                if (ready != null) {
                    Text(if (fa) "نسخهٔ جدید آماده است. در صورت درخواست اندروید، نصب از نتیفای را مجاز کنید."
                        else "Update ready. Allow installation from NetiFay if Android asks.")
                    Button(onClick = onInstall, modifier = Modifier.fillMaxWidth()) {
                        Text(if (fa) "نصب به‌روزرسانی" else "Install update")
                    }
                }
                if (!showUpdateDialog) updateResult?.releaseNotes?.takeIf { it.isNotBlank() }?.let {
                    Text(it, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (!isLoading) {
                SettingsSwitchItem(
                    icon = painterResource(R.drawable.ic_source_code_24dp),
                    title = stringResource(R.string.update_check_pre_release),
                    checked = checkPreRelease,
                    onCheckedChange = { viewModel.toggleCheckPreRelease(it) }
                )
                SettingsMenuItem(
                    icon = painterResource(R.drawable.ic_check_update_24dp),
                    title = stringResource(R.string.update_check_for_update),
                    onClick = { viewModel.checkForUpdates() }
                )
            }
            VersionInfoBlock(versionText = versionText)
            NavigationBarsSpacer()
        }
    }

    if (showUpdateDialog && updateResult != null) {
        val result = updateResult!!
        AlertDialog(
            onDismissRequest = { viewModel.dismissUpdateDialog() },
            title = { Text(stringResource(R.string.update_new_version_found, result.latestVersion ?: "")) },
            text = {
                val scrollState = rememberScrollState()
                Text(
                    text = result.releaseNotes.orEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .verticalScrollbar(scrollState)
                )
            },
            confirmButton = {
                TextButton(onClick = viewModel::download) {
                    Text(if (fa) "دانلود به‌روزرسانی" else "Download update")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissUpdateDialog() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}
