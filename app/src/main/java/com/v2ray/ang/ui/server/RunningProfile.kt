package com.v2ray.ang.ui.server

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.ComponentActivity
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.v2ray.ang.AppConfig
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.Utils

internal fun ComponentActivity.observeRunningProfile(guid: () -> String): State<Boolean> {
    val running = mutableStateOf(false)
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        private var revision = 0
        private fun refresh() {
            val request = ++revision
            val id = guid()
            if (id.isBlank()) return
            MessageHelper.sendMsg2ServiceForResult(applicationContext, AppConfig.MSG_QUERY_PROFILE, id) {
                if (request == revision) running.value = it
            }
        }

        private val events = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.getIntExtra("key", 0)) {
                    AppConfig.MSG_STATE_RUNNING, AppConfig.MSG_STATE_NOT_RUNNING,
                    AppConfig.MSG_STATE_START_SUCCESS, AppConfig.MSG_STATE_START_FAILURE,
                    AppConfig.MSG_STATE_STOP_SUCCESS -> refresh()
                }
            }
        }

        override fun onStart(owner: LifecycleOwner) {
            ContextCompat.registerReceiver(this@observeRunningProfile, events,
                IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY), Utils.receiverFlags())
            refresh()
        }

        override fun onStop(owner: LifecycleOwner) {
            revision++
            unregisterReceiver(events)
        }
    })
    return running
}
