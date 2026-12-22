package com.v2ray.ang.ui.shortcut

import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Composable
import com.v2ray.ang.R
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.ui.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.main.MainActivity

class ScScannerActivity : HelperBaseComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) importQRcode()
    }

    @Composable
    override fun ScreenContent() = Unit

    private fun importQRcode() {
        launchQRCodeScanner()
    }

    override fun onQrScanned(scanResult: String?) {
        if (scanResult == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            var existing: String? = null
            val (count, countSub) = withContext(Dispatchers.IO) {
                AngConfigManager.importBatchConfig(scanResult, "", true) { existing = it }
            }

            if (count + countSub > 0) {
                toastSuccess(R.string.toast_success)
            } else if (existing == null) {
                toastError(R.string.toast_failure)
            }

            startActivity(Intent(this@ScScannerActivity, MainActivity::class.java).apply {
                if (count + countSub == 0) putExtra("existingSubId", existing)
            })
            finish()
        }
    }
}
