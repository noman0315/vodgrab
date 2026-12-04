package com.you.vodgrab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.you.vodgrab.ads.AdConfig
import com.you.vodgrab.ads.AdManager
import com.you.vodgrab.ads.AdOverlay
import com.you.vodgrab.ads.BannerAd
import com.you.vodgrab.data.AppLog
import com.you.vodgrab.data.Item
import com.you.vodgrab.data.Kind
import com.you.vodgrab.data.Link
import com.you.vodgrab.data.PStatus
import com.you.vodgrab.data.Part
import com.you.vodgrab.data.PartStore
import com.you.vodgrab.data.Prefs
import com.you.vodgrab.data.Site
import com.you.vodgrab.data.Status
import com.you.vodgrab.data.Store
import com.you.vodgrab.engine.Engine

private fun bitrateLabel(b: Int): String =
    when (b) {
        1 -> "Medium"
        2 -> "Low"
        else -> "Original"
    }

private fun partLabel(mode: Int, size: Int): String =
    if (mode == 0) {
        if (size >= 1024) "%.1f GB".format(size / 1024.0) + " each"
        else "$size MB each"
    } else {
        "$size min each"
    }

@Composable
fun HomeScreen() {
    var tab by remember { mutableStateOf(0) }
    var url by remember { mutableStateOf("") }

    InterstitialAdHost()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
            Text("VodGrab", color = Accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            if (!Engine.ready) {
                Text(
                    Engine.initError?.let { "Engine error: $it" }
                        ?: "Engine is starting (the first launch can take 1-2 minutes)...",
                    color = TextLight,
                    fontSize = 13.sp
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TabBtn("Home", tab == 0) { tab = 0 }
            TabBtn("Downloads (${Store.items.size})", tab == 1) { tab = 1 }
            TabBtn("Settings", tab == 2) { tab = 2 }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                0 -> AddTab(url, { url = it }) {
                    url = ""
                    tab = 1
                }
                1 -> DownloadsTab()
                else -> SettingsTab()
            }
        }

        BannerAd()
        AdOverlay()
    }
}

// ---------------- Home tab ----------------

@Composable
private fun AddTab(url: String, onUrl: (String) -> Unit, onAdded: () -> Unit) {
    val ctx = LocalContext.current
    val info = Link.parse(url)
    val valid = info.kind != Kind.UNKNOWN

    var height by remember { mutableStateOf(0) }
    var bitrate by remember { mutableStateOf(-1) }
    var mode by remember { mutableStateOf(-1) }
    var sizeSel by remember { mutableStateOf(-1) }
    var timeSel by remember { mutableStateOf(-1) }
    var sizeCustom by remember { mutableStateOf("") }
    var timeCustom by remember { mutableStateOf("") }
    var fromStart by remember { mutableStateOf(true) }

    val sizeMb: Int = when (sizeSel) {
        0 -> 512
        1 -> 1024
        2 -> 2048
        3 -> {
            val gb = sizeCustom.replace(',', '.').toDoubleOrNull()
            if (gb != null && gb >= 0.1 && gb <= 100.0) (gb * 1024).toInt() else 0
        }
        else -> 0
    }
    val timeMin: Int = when (timeSel) {
        0 -> 10
        1 -> 20
        2 -> 30
        3 -> timeCustom.toIntOrNull()?.takeIf { it in 1..240 } ?: 0
        else -> 0
    }
    val partSize = if (mode == 0) sizeMb else if (mode == 1) timeMin else 0
    val canStart = valid && height != 0 && bitrate >= 0 && partSize > 0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        OutlinedTextField(
            value = url,
            onValueChange = onUrl,
            label = { Text("Paste Twitch or Kick link") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        if (url.isNotBlank() && !valid) {
            Text("Only Twitch and Kick links are supported.", color = Accent, fontSize = 13.sp)
        }

        if (valid) {
            val siteName = if (info.site == Site.TWITCH) "Twitch" else "Kick"
            val kindName = if (info.kind == Kind.LIVE) "live stream" else "video (VOD / clip)"
            Text("Detected: $siteName $kindName", color = Accent, fontSize = 13.sp)

            if (info.site == Site.TWITCH && info.kind == Kind.LIVE) {
                Text("Live stream starts from", color = TextLight)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("Beginning", fromStart) { fromStart = true }
                    Choice("Now", !fromStart) { fromStart = false }
                }
            }

            Text("1. Quality", color = TextLight, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("1080p", height == 1080) { height = 1080 }
                Choice("720p", height == 720) { height = 720 }
            }

            Text("2. Bitrate", color = TextLight, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Original", bitrate == 0) { bitrate = 0 }
                Choice("Medium 2.5M", bitrate == 1) { bitrate = 1 }
                Choice("Low 1M", bitrate == 2) { bitrate = 2 }
            }
            if (bitrate > 0) {
                Text(
                    "Medium and Low re-encode every part. This is slow on a phone.",
                    color = TextLight,
                    fontSize = 12.sp
                )
            }
        }

        if (valid && height != 0 && bitrate >= 0) {
            Text("3. Split into parts by", color = TextLight, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Size", mode == 0) { mode = 0 }
                Choice("Time", mode == 1) { mode = 1 }
            }

            if (mode == 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("0.5 GB", sizeSel == 0) { sizeSel = 0 }
                    Choice("1 GB", sizeSel == 1) { sizeSel = 1 }
                    Choice("2 GB", sizeSel == 2) { sizeSel = 2 }
                    Choice("Custom", sizeSel == 3) { sizeSel = 3 }
                }
                if (sizeSel == 3) {
                    OutlinedTextField(
                        value = sizeCustom,
                        onValueChange = { sizeCustom = it },
                        label = { Text("Custom size in GB (0.1 or more)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (mode == 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("10 min", timeSel == 0) { timeSel = 0 }
                    Choice("20 min", timeSel == 1) { timeSel = 1 }
                    Choice("30 min", timeSel == 2) { timeSel = 2 }
                    Choice("Custom", timeSel == 3) { timeSel = 3 }
                }
                if (timeSel == 3) {
                    OutlinedTextField(
                        value = timeCustom,
                        onValueChange = { timeCustom = it.filter { c -> c.isDigit() }.take(3) },
                        label = { Text("Custom minutes (1-240)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (partSize > 0) {
                Text(
                    "Every ${partLabel(mode, partSize).removeSuffix(" each")} is cut into a separate part " +
                        "and processed in the Parts section while the download keeps running.",
                    color = TextLight,
                    fontSize = 12.sp
                )
            }
        }

        Button(
            onClick = {
                AdManager.onUserAction(
                    context = ctx,
                    triggerDirectLink = true,
                    triggerInterstitial = true
                ) {
                    val ok = Engine.add(
                        url.trim(), height, bitrate, mode, partSize,
                        info.site == Site.TWITCH && info.kind == Kind.LIVE && fromStart
                    )
                if (ok) {
                    AdManager.onDownloadStarted()
                    onAdded()
                }
                }
            },
            enabled = canStart,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = TextLight)
        ) { Text("Start download") }
    }
}

// ---------------- Downloads tab ----------------

@Composable
private fun DownloadsTab() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SectionTitle("Downloads")
        if (Store.items.isEmpty()) {
            Text("No downloads yet.", color = TextLight, fontSize = 14.sp)
        }
        for (item in Store.items.toList()) {
            ItemCard(item)
        }

        NativeAdSlot()

        val parts = PartStore.parts.toList().reversed()
        if (parts.isNotEmpty()) {
            val pending = parts.count { it.status == PStatus.QUEUED || it.status == PStatus.PROCESSING }
            SectionTitle("Parts (local processing) - pending: $pending")
            Text(
                "Temp files are deleted automatically after each part is saved.",
                color = TextLight,
                fontSize = 12.sp
            )
            for (p in parts) {
                PartCard(p)
            }
        }
    }
}

@Composable
private fun ItemCard(item: Item) {
    val clip = LocalClipboardManager.current
    Surface(
        color = Card,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val tag = if (item.live) "[LIVE] " else ""
            Text(tag + item.title, color = TextLight, fontWeight = FontWeight.Bold, maxLines = 2)

            val label = when (item.status) {
                Status.QUEUED -> "Queued (${item.height}p)"
                Status.DOWNLOADING ->
                    if (item.live && item.fromStart && item.catchup == 1)
                        "Downloading from the beginning: ${item.sizeMb} MB"
                    else if (item.live && item.fromStart && item.catchup == 2)
                        "Beginning done, now following live: ${item.sizeMb} MB"
                    else if (item.live) "Recording live: ${item.sizeMb} MB"
                    else "Downloading: ${item.percent.toInt()}% (${item.sizeMb} MB)"
                Status.PAUSED -> "Paused: ${item.sizeMb} MB"
                Status.CONVERTING -> "Finishing: cutting the last part"
                Status.DONE -> "Finished"
                Status.FAILED -> "Failed"
                Status.STOPPED -> "Stopped"
            }
            Text(label, color = Accent, fontSize = 13.sp)

            if (item.startNote.isNotBlank()) {
                Text(item.startNote, color = TextLight, fontSize = 12.sp)
            }

            Text(
                "${item.height}p | ${bitrateLabel(item.bitrate)} | " +
                    "Parts: ${partLabel(item.partMode, item.partSize)} (created: ${item.partNo})",
                color = TextLight,
                fontSize = 12.sp
            )

            when (item.status) {
                Status.DOWNLOADING, Status.PAUSED ->
                    if (item.live) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent)
                    } else {
                        LinearProgressIndicator(
                            progress = { item.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = Accent
                        )
                    }
                Status.CONVERTING ->
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent)
                else -> {}
            }

            if (item.message.isNotBlank()) {
                val isErr = item.status == Status.FAILED || item.status == Status.STOPPED
                SelectionContainer {
                    Text(
                        item.message,
                        color = TextLight,
                        fontSize = 12.sp,
                        fontFamily = if (isErr) FontFamily.Monospace else FontFamily.Default,
                        maxLines = if (isErr) Int.MAX_VALUE else 4
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (item.status) {
                    Status.DOWNLOADING -> {
                        Btn("Pause", true) { Engine.pause(item) }
                        Btn("Stop & Save", false) { Engine.stopAndSave(item) }
                    }
                    Status.PAUSED -> {
                        Btn("Resume", true) { Engine.resume(item) }
                        Btn("Stop & Save", false) { Engine.stopAndSave(item) }
                        Btn("Remove", false) { Engine.remove(item) }
                    }
                    Status.FAILED -> {
                        Btn("Resume", true) { Engine.resume(item) }
                        Btn("Copy error", false) { clip.setText(AnnotatedString(item.message)) }
                        Btn("Stop & Save", false) { Engine.stopAndSave(item) }
                        Btn("Remove", false) { Engine.remove(item) }
                    }
                    Status.QUEUED, Status.DONE, Status.STOPPED -> {
                        Btn("Remove", false) { Engine.remove(item) }
                    }
                    Status.CONVERTING -> {}
                }
            }
        }
    }
}

@Composable
private fun PartCard(p: Part) {
    val clip = LocalClipboardManager.current
    Surface(
        color = Card,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(p.name, color = TextLight, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 2)

            val label = when (p.status) {
                PStatus.QUEUED -> "Queued"
                PStatus.PROCESSING ->
                    if (p.percent > 0f) "Processing: ${p.percent.toInt()}%" else "Processing"
                PStatus.DONE -> "Finished"
                PStatus.FAILED -> "Failed"
            }
            Text(label + " | " + bitrateLabel(p.bitrate), color = Accent, fontSize = 13.sp)

            if (p.status == PStatus.PROCESSING) {
                if (p.percent > 0f) {
                    LinearProgressIndicator(
                        progress = { p.percent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = Accent
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent)
                }
            }

            if (p.message.isNotBlank()) {
                val isErr = p.status == PStatus.FAILED
                SelectionContainer {
                    Text(
                        p.message,
                        color = TextLight,
                        fontSize = 12.sp,
                        fontFamily = if (isErr) FontFamily.Monospace else FontFamily.Default,
                        maxLines = if (isErr) Int.MAX_VALUE else 3
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (p.status) {
                    PStatus.PROCESSING -> {
                        if (p.bitrate > 0) {
                            Btn("Save original instead", false) { Engine.cancelPartEncode(p) }
                        }
                    }
                    PStatus.FAILED -> {
                        Btn("Retry", true) { Engine.retryPart(p) }
                        Btn("Copy error", false) { clip.setText(AnnotatedString(p.message)) }
                        Btn("Remove", false) { Engine.removePart(p) }
                    }
                    PStatus.QUEUED, PStatus.DONE -> {
                        Btn("Remove", false) { Engine.removePart(p) }
                    }
                }
            }
        }
    }
}

// ---------------- Settings tab ----------------

@Composable
private fun SettingsTab() {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var showLog by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf("") }
    var storage by remember { mutableStateOf(Engine.storageInfo()) }
    var storageMsg by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SectionTitle("Save folder")
        OutlinedTextField(
            value = Prefs.folder,
            onValueChange = {
                Prefs.folder = it
                Prefs.save()
            },
            label = { Text("Folder name inside Movies") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text("Videos are saved to: Movies/${Prefs.safeFolder()}", color = TextLight, fontSize = 12.sp)

        SectionTitle("yt-dlp")
        Text(
            "Version: " + (if (Engine.ytVersion.isBlank()) "(loading)" else Engine.ytVersion),
            color = TextLight,
            fontSize = 13.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (Engine.updating) "Updating..." else "Update yt-dlp", true) {
                if (Engine.ready && !Engine.updating) Engine.updateYtDlp(ctx.applicationContext)
            }
        }
        if (Engine.updateMsg.isNotBlank()) {
            Text(Engine.updateMsg, color = TextLight, fontSize = 12.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Update automatically every 12 hours", color = TextLight, modifier = Modifier.weight(1f))
            Switch(
                checked = Prefs.autoUpdate,
                onCheckedChange = {
                    Prefs.autoUpdate = it
                    Prefs.save()
                }
            )
        }

        SectionTitle("Ads")
        Text(AdManager.statusText(), color = TextLight, fontSize = 13.sp)
        if (AdManager.rewardedReady()) {
            Btn("Watch a video: no ads for ${AdConfig.AD_FREE_MINUTES} min", true) {
                AdManager.showRewarded()
            }
        }
        Text(storage, color = TextLight, fontSize = 13.sp)
        Text(
            "Temp files are cleaned automatically after each part and each download.",
            color = TextLight,
            fontSize = 12.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Refresh", false) { storage = Engine.storageInfo() }
            Btn("Clean temp now", true) {
                storageMsg = Engine.cleanTemp()
                storage = Engine.storageInfo()
            }
        }
        if (storageMsg.isNotBlank()) {
            Text(storageMsg, color = Accent, fontSize = 12.sp)
        }

        SectionTitle("Error log (testing)")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (showLog) "Hide log" else "Show log", false) { showLog = !showLog }
            Btn("Copy log", true) {
                clip.setText(AnnotatedString(AppLog.text()))
                copied = "Log copied (${AppLog.lines.size} entries)"
            }
            Btn("Clear", false) {
                AppLog.clear()
                copied = "Log cleared"
            }
        }
        if (copied.isNotBlank()) {
            Text(copied, color = Accent, fontSize = 12.sp)
        }
        if (showLog) {
            Surface(
                color = Card,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                SelectionContainer {
                    Text(
                        text = if (AppLog.lines.isEmpty()) "The log is empty."
                        else AppLog.lines.toList().takeLast(30).reversed()
                            .joinToString("\n\n-----\n\n"),
                        color = TextLight,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

// ---------------- Small helpers ----------------

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = TextLight, fontSize = 18.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun TabBtn(text: String, selected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) Accent else Card,
            contentColor = TextLight
        )
    ) { Text(text, fontSize = 13.sp, maxLines = 1) }
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) Accent else Card,
            contentColor = TextLight
        )
    ) { Text(text, fontSize = 14.sp, maxLines = 1) }
}

@Composable
private fun Btn(text: String, primary: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) Accent else Bg,
            contentColor = TextLight
        )
    ) { Text(text, fontSize = 13.sp) }
}
