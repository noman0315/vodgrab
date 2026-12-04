package com.you.vodgrab.ads

import android.content.Intent
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.you.vodgrab.ui.Accent
import com.you.vodgrab.ui.Bg
import com.you.vodgrab.ui.TextLight
import kotlinx.coroutines.delay

@Composable
fun BannerAd() {
    if (!AdManager.bannerReady()) return
    val html = "<html><head><meta name='viewport' content='width=device-width, initial-scale=1'></head>" +
        "<body style='margin:0;padding:0;background:transparent'>" +
        AdConfig.BANNER_HTML + "</body></html>"

    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(AdConfig.BANNER_HEIGHT_DP.dp),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                setBackgroundColor(0)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?, request: WebResourceRequest?
                    ): Boolean {
                        try {
                            val i = Intent(Intent.ACTION_VIEW, request?.url)
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            ctx.startActivity(i)
                        } catch (_: Exception) {
                        }
                        return true
                    }
                }
                loadDataWithBaseURL("https://localhost/", html, "text/html", "utf-8", null)
            }
        },
        onRelease = { it.destroy() }
    )
}

@Composable
fun AdOverlay() {
    val req = AdManager.overlay ?: return
    var left by remember(req) { mutableStateOf(req.seconds) }

    LaunchedEffect(req) {
        while (left > 0) {
            delay(1000)
            left -= 1
        }
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Bg)
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                val rewarded = req.kind == AdKind.REWARDED
                val label = if (rewarded) {
                    if (left > 0) "Reward in ${left}s" else "Claim reward"
                } else {
                    if (left > 0) "Close in ${left}s" else "Close"
                }
                Button(
                    onClick = { AdManager.finish(req) },
                    enabled = left == 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = TextLight,
                        disabledContainerColor = Color(0xFF2A2F3A),
                        disabledContentColor = TextLight
                    )
                ) { Text(label) }
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        webViewClient = WebViewClient()
                        loadUrl(req.url)
                    }
                },
                onRelease = { it.destroy() }
            )
        }
    }
}
