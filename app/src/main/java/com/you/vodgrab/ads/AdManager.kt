package com.you.vodgrab.ads

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object AdManager {
    var config by mutableStateOf(AdNetworkConfig())
        private set

    var showInterstitial by mutableStateOf(false)
    var showVideoAd by mutableStateOf(false)

    private var actionCounter = 0
    private var lastInterstitialTime = 0L
    private const val MIN_INTERVAL_MS = 45_000L // Har 45 seconds mein max 1 full-screen ad

    fun updateConfig(newConfig: AdNetworkConfig) {
        config = newConfig
    }

    fun onUserAction(
        context: Context,
        triggerDirectLink: Boolean = true,
        triggerInterstitial: Boolean = true,
        everyNClicks: Int = 2,
        onComplete: () -> Unit = {}
    ) {
        if (!config.adsEnabled) {
            onComplete()
            return
        }

        actionCounter++

        // 1. Direct Link trigger (Har N clicks par 1 baar)
        if (triggerDirectLink &&
            config.directLinkUrl.startsWith("http") &&
            !config.directLinkUrl.contains("example.com")
        ) {
            if (actionCounter % everyNClicks == 1) {
                openDirectLink(context, config.directLinkUrl)
            }
        }

        // 2. Interstitial Full-Screen Ad trigger
        val now = System.currentTimeMillis()
        if (triggerInterstitial &&
            config.interstitialUrlOrHtml.isNotBlank() &&
            !config.interstitialUrlOrHtml.contains("example.com") &&
            (now - lastInterstitialTime) >= MIN_INTERVAL_MS
        ) {
            lastInterstitialTime = now
            showInterstitial = true
        }

        onComplete()
    }

    fun openDirectLink(context: Context, url: String = config.directLinkUrl) {
        if (!config.adsEnabled || url.isBlank()) return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun triggerVideoAd() {
        if (config.adsEnabled && config.videoAdHtmlCode.isNotBlank()) {
            showVideoAd = true
        }
    }
}
