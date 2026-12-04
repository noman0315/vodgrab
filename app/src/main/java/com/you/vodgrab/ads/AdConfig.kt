package com.you.vodgrab.ads

object AdConfig {
    // Turn this on only after you paste your codes below
    const val ENABLED = false

    // BANNER: paste the full HTML/JS tag from your ad network (320x50 or 300x250).
    // Do not put a dollar sign in it.
    const val BANNER_HTML = ""
    const val BANNER_HEIGHT_DP = 60

    // INTERSTITIAL: paste a direct link / smart link URL from your network
    const val INTERSTITIAL_URL = ""
    const val INTERSTITIAL_EVERY = 3          // show on every 3rd download start
    const val INTERSTITIAL_MIN_GAP_SEC = 120  // never more often than this
    const val INTERSTITIAL_CLOSE_AFTER_SEC = 5

    // REWARDED: a link shown for a few seconds, then the user gets ad-free time
    const val REWARDED_URL = ""
    const val REWARDED_SECONDS = 15
    const val AD_FREE_MINUTES = 60
}
