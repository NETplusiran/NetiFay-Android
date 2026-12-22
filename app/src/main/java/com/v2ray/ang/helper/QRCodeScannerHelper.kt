package com.v2ray.ang.helper

import android.app.Activity
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.v2ray.ang.ui.ScannerActivity

/**
 * Helper for scanning QR codes.
 *
 * This class encapsulates the logic for launching the QR code scanner activity
 * and handling the scan result.
 */
class QRCodeScannerHelper(private val activity: ComponentActivity, onResult: (String?) -> Unit) {

    private val scanLauncher: ActivityResultLauncher<Intent> =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val scanResult = result.data?.getStringExtra("SCAN_RESULT")
                onResult(scanResult)
            } else {
                onResult(null)
            }
        }

    fun launch() {
        scanLauncher.launch(Intent(activity, ScannerActivity::class.java))
    }
}
