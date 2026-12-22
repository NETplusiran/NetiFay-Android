package com.v2ray.ang.ui.checkupdate

import androidx.activity.ComponentActivity
import com.v2ray.ang.R
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider

internal class UpdateInstaller(
    private val activity: ComponentActivity,
    private val model: () -> CheckUpdateViewModel
) {
    private val permission = activity.registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) {
        if (Build.VERSION.SDK_INT < 26 || activity.packageManager.canRequestPackageInstalls()) install()
        else android.widget.Toast.makeText(activity, R.string.net_install_permission, android.widget.Toast.LENGTH_LONG).show()
    }

    fun install(): Unit = with(activity) {
        val file = model().ready.value ?: return@with
        try {
            if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
                permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")))
                return@with
            }
            check(file.isFile)
            val apk = FileProvider.getUriForFile(this, "$packageName.cache", file)
            startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apk, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: Exception) {
            android.widget.Toast.makeText(this, R.string.toast_failure, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun observe() {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model().installRequests.collect { install() }
            }
        }
    }
}
