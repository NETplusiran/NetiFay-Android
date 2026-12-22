package com.v2ray.ang.ui.server

import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

internal class ProfileSaveViewModel : ViewModel() {
    private val saved = Channel<String?>(Channel.BUFFERED)
    private var saving = false

    fun submit(id: String, profile: ProfileItem, raw: String? = null): Boolean {
        if (saving) return false
        saving = true
        val snapshot = profile.copy()
        viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { MmkvManager.saveFromEditor(id, snapshot, raw) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (result == null) saving = false
            saved.send(result)
        }
        return true
    }

    fun observe(activity: ComponentActivity) {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.STARTED) {
                saved.receiveAsFlow().collect { id ->
                    if (id == null) activity.toast(R.string.toast_failure)
                    else {
                        activity.toastSuccess(R.string.toast_success)
                        // The daemon checks the actual active ID on return to MainActivity.
                        ProfileEditorResult.run { activity.finishSaved(id, false) }
                    }
                }
            }
        }
    }
}
