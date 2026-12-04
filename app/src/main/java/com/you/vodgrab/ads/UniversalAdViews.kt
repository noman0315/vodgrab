package com.you.vodgrab.ads

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun UniversalAdWebView(
    htmlOrUrl: String,
    modifier: Modifier = Modifier,
    transparentBackground: Boolean = true
) {
    if (htmlOrUrl.isBlank()) return

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                if (transparentBackground) {
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                }
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    mediaPlaybackRequiresUserGesture = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                }
                webChromeClient = WebChromeClient()
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val clickedUrl = request?.url?.toString() ?: return false
                        if (clickedUrl.startsWith("http://") || clickedUrl.startsWith("https://")) {
                            try {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clickedUrl)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                                return true
                            } catch (_: Exception) {
                            }
                        }
                        return false
                    }
                }

                val trimmed = htmlOrUrl.trim()
                if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                    loadUrl(trimmed)
                } else {
                    val fullHtml = """
                        <!DOCTYPE html>
                        <html>
                        <head>
                            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                            <style>
                                body { margin: 0; padding: 0; display: flex; justify-content: center; align-items: center; background: transparent; overflow: hidden; }
                            </style>
                        </head>
                        <body>$trimmed</body>
                        </html>
                    """.trimIndent()
                    loadDataWithBaseURL("https://localhost/", fullHtml, "text/html", "UTF-8", null)
                }
            }
        }
    )
}

@Composable
fun BannerAdSlot(modifier: Modifier = Modifier) {
    val config = AdManager.config
    if (!config.adsEnabled || config.bannerHtmlCode.isBlank()) return

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp, max = 90.dp),
        contentAlignment = Alignment.Center
    ) {
        UniversalAdWebView(htmlOrUrl = config.bannerHtmlCode)
    }
}

@Composable
fun NativeAdSlot(modifier: Modifier = Modifier) {
    val config = AdManager.config
    if (!config.adsEnabled || config.nativeHtmlCode.isBlank()) return

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(modifier = Modifier.padding(6.dp)) {
            Text(
                text = "Sponsored",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp)
            )
            UniversalAdWebView(
                htmlOrUrl = config.nativeHtmlCode,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 100.dp, max = 250.dp)
            )
        }
    }
}

@Composable
fun SocialBarAdOverlay() {
    val config = AdManager.config
    if (!config.adsEnabled || config.socialBarHtmlCode.isBlank()) return

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(70.dp),
        contentAlignment = Alignment.BottomCenter
    ) {
        UniversalAdWebView(htmlOrUrl = config.socialBarHtmlCode)
    }
}

@Composable
fun InterstitialAdHost() {
    val config = AdManager.config
    val isShowing = AdManager.showInterstitial || AdManager.showVideoAd
    if (!config.adsEnabled || !isShowing) return

    val content = if (AdManager.showVideoAd) config.videoAdHtmlCode else config.interstitialUrlOrHtml
    var secondsLeft by remember { mutableIntStateOf(config.interstitialCloseDelaySeconds) }

    LaunchedEffect(isShowing) {
        secondsLeft = config.interstitialCloseDelaySeconds
        while (secondsLeft > 0) {
            delay(1000L)
            secondsLeft--
        }
    }

    Dialog(
        onDismissRequest = {
            if (secondsLeft <= 0) {
                AdManager.showInterstitial = false
                AdManager.showVideoAd = false
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            UniversalAdWebView(
                htmlOrUrl = content,
                modifier = Modifier.fillMaxSize(),
                transparentBackground = false
            )

            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp),
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.75f)
            ) {
                if (secondsLeft > 0) {
                    Text(
                        text = "Ad • ${secondsLeft}s",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                } else {
                    TextButton(
                        onClick = {
                            AdManager.showInterstitial = false
                            AdManager.showVideoAd = false
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) {
                        Text("✕ Close", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
