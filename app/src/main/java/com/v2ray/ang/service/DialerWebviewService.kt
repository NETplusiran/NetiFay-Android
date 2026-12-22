package com.v2ray.ang.service

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.v2ray.ang.contracts.IDialerService

class DialerWebviewService(private val onFailure: () -> Unit) : IDialerService {
    @Volatile private var closed = false
    private var webView: WebView? = null
    private val handler = Handler(Looper.getMainLooper())

    /**
     * Starts the WebView.
     * @param context Service context
     */
    @SuppressLint("SetJavaScriptEnabled")
    override fun start(context: Context, dialerAddr: String) {
        if (closed) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post {
                if (!closed) try {
                    start(context, dialerAddr)
                } catch (e: Exception) {
                    com.v2ray.ang.util.LogUtil.e(com.v2ray.ang.AppConfig.TAG, "WebView dialer reload failed", e)
                    if (!closed) onFailure()
                }
            }
            return
        }
        if (webView != null) return
        if (dialerAddr.isEmpty()) return
        val dialerUrl = "http://$dialerAddr/"

        webView = WebView(context.applicationContext).apply {
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                // Allow JS to run even if not triggered by user
                mediaPlaybackRequiresUserGesture = false
                // Prevent aggressive caching issues
                cacheMode = WebSettings.LOAD_DEFAULT
            }

            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.onResume()
                    view?.resumeTimers()
                }
            }

            loadUrl(dialerUrl)
        }

        // onPageFinished resumes the page. A recurring timer must not wake an idle service.
    }

    override fun stop() {
        closed = true
        handler.removeCallbacksAndMessages(null)
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post {
                runCatching { stop() }.onFailure { error ->
                    com.v2ray.ang.util.LogUtil.e(com.v2ray.ang.AppConfig.TAG, "WebView dialer shutdown failed", error)
                }
            }
            return
        }
        webView?.apply {
            stopLoading()
            // Important to call onPause to stop internal Chromium threads properly
            onPause()
            destroy()
        }
        webView = null
    }

}
