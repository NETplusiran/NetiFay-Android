package com.v2ray.ang.ui.base

import android.net.Uri
import android.os.Bundle
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.helper.FileChooserHelper
import com.v2ray.ang.helper.PermissionHelper
import com.v2ray.ang.helper.QRCodeScannerHelper

/**
 * HelperBaseComponentActivity extends BaseComponentActivity and provides additional helpers for
 * activities that need file chooser, permission requesting, or QR code scanning functionality.
 *
 * Activities that don't need these features should extend BaseComponentActivity directly.
 * Activities that need file selection, permissions, or QR code scanning should extend this class.
 *
 * Additional Responsibilities:
 * - Provide file chooser helpers for selecting and creating files.
 * - Provide permission request helpers with callbacks.
 * - Provide QR code scanning helpers with camera permission handling.
 */
abstract class HelperBaseComponentActivity : BaseComponentActivity() {

    private lateinit var fileChooser: FileChooserHelper
    private lateinit var permissionRequester: PermissionHelper
    private lateinit var qrCodeScanner: QRCodeScannerHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fileChooser = FileChooserHelper(this, ::onFilePicked, ::onDocumentCreated)
        permissionRequester = PermissionHelper(this)
        qrCodeScanner = QRCodeScannerHelper(this, ::onQrScanned)
    }

    /**
     * Check if permission is granted and request it if not.
     * Convenience method that delegates to permissionRequester.
     *
     * @param permissionType The type of permission to check and request
     * @param onGranted Callback to execute when permission is granted
     */
    protected fun checkAndRequestPermission(
        permissionType: PermissionType,
        onGranted: () -> Unit
    ) {
        permissionRequester.request(permissionType, onGranted)
    }

    // Rebind result handlers on every creation, including Android restoring a pending picker.
    protected open fun onFilePicked(uri: Uri?) {}
    protected open fun onDocumentCreated(uri: Uri?) {}
    protected open fun onQrScanned(scanResult: String?) {}

    protected fun launchFileChooser(mimeType: String = "*/*") = fileChooser.launch(mimeType)
    protected fun launchCreateDocument(fileName: String) = fileChooser.createDocument(fileName)
    protected fun launchQRCodeScanner() = qrCodeScanner.launch()
}
