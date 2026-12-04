package com.you.vodgrab.ads

data class AdNetworkConfig(
    val adsEnabled: Boolean = true,

    // 1. BANNER AD (320x50 ya Responsive HTML/JS Script yahan paste karein)
    val bannerHtmlCode: String = """
        <div style="text-align:center;color:#999;font-family:sans-serif;font-size:12px;padding:10px;">
            Banner Ad Area (Paste JS Script Here)
        </div>
    """.trimIndent(),

    // 2. NATIVE / IN-PAGE AD (HTML/JS Script yahan paste karein)
    val nativeHtmlCode: String = """
        <div style="text-align:center;color:#999;font-family:sans-serif;font-size:12px;padding:16px;">
            Native Ad Area (Paste JS Script Here)
        </div>
    """.trimIndent(),

    // 3. SOCIAL BAR / FLOATING AD (Adsterra Social Bar JS Script yahan paste karein)
    val socialBarHtmlCode: String = "",

    // 4. INTERSTITIAL FULL-SCREEN AD (Direct Link URL ya Full-Screen JS Script)
    val interstitialUrlOrHtml: String = "https://example.com",
    val interstitialCloseDelaySeconds: Int = 5,

    // 5. DIRECT LINK / POPUNDER AD (Download button click par browser mein khulega)
    val directLinkUrl: String = "https://example.com",

    // 6. VIDEO / VAST AD (Video ad HTML/JS script ya player URL)
    val videoAdHtmlCode: String = ""
)
