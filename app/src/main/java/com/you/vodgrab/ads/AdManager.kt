package com.you.vodgrab.ads

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class AdKind { INTERSTITIAL, REWARDED }

class AdRequest(val kind: AdKind, val url: String, val seconds: Int)

object AdManager {
    var overlay by mutableStateOf<AdRequest?>(null)
    var adFreeUntil by mutableStateOf(0L)

    private var startCount = 0
    private var lastShown = 0L
    private var sp: SharedPreferences? = null

    fun init(ctx: Context) {
        val s = ctx.getSharedPreferences("vg", Context.MODE_PRIVATE)
        sp = s
        adFreeUntil = s.getLong("ad_free_until", 0L)
    }

    fun active(): Boolean =
        AdConfig.ENABLED && System.currentTimeMillis() >= adFreeUntil

    fun bannerReady(): Boolean =
        active() && AdConfig.BANNER_HTML.isNotBlank()

    fun rewardedReady(): Boolean =
        AdConfig.ENABLED && AdConfig.REWARDED_URL.isNotBlank()

    fun statusText(): String {
        val now = System.currentTimeMillis()
        return when {
            !AdConfig.ENABLED -> "Ads are off (AdConfig.ENABLED is false)."
            adFreeUntil > now -> "Ad-free for another ${(adFreeUntil - now) / 60000L + 1} min."
            else -> "Ads are on."
        }
    }

    // Call this when the user starts a download
    fun onDownloadStarted() {
        if (!active() || AdConfig.INTERSTITIAL_URL.isBlank()) return
        startCount += 1
        if (startCount % AdConfig.INTERSTITIAL_EVERY != 0) return
        val now = System.currentTimeMillis()
        if (now - lastShown < AdConfig.INTERSTITIAL_MIN_GAP_SEC * 1000L) return
        lastShown = now
        overlay = AdRequest(
            AdKind.INTERSTITIAL,
            AdConfig.INTERSTITIAL_URL,
            AdConfig.INTERSTITIAL_CLOSE_AFTER_SEC
        )
    }

    fun showRewarded() {
        if (!rewardedReady()) return
        overlay = AdRequest(AdKind.REWARDED, AdConfig.REWARDED_URL, AdConfig.REWARDED_SECONDS)
    }

    fun finish(req: AdRequest) {
        if (req.kind == AdKind.REWARDED) {
            adFreeUntil = System.currentTimeMillis() + AdConfig.AD_FREE_MINUTES * 60000L
            sp?.edit()?.putLong("ad_free_until", adFreeUntil)?.apply()
        }
        overlay = null
    }
}
