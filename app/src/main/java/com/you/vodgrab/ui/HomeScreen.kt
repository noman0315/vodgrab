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
import com.you.vodgrab.data.AppLog
import com.you.vodgrab.data.Item
import com.you.vodgrab.data.PStatus
import com.you.vodgrab.data.Part
import com.you.vodgrab.data.PartStore
import com.you.vodgrab.data.Prefs
import com.you.vodgrab.data.Status
import com.you.vodgrab.data.Store
import com.you.vodgrab.engine.Engine

private fun bitrateLabel(b: Int): String =
    when (b) {
        1 -> "Medium"
        2 -> "Low"
        else -> "Original"
    }

@Composable
fun HomeScreen() {
    var tab by remember { mutableStateOf(0) }
    var url by remember { mutableStateOf("") }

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
                        ?: "Engine taiyar ho raha hai (pehli baar 1-2 minute lagte hain)...",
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
    }
}

// ---------------- Home tab ----------------

@Composable
private fun AddTab(url: String, onUrl: (String) -> Unit, onAdded: () -> Unit) {
    var height by remember { mutableStateOf(Prefs.height) }
    var bitrate by remember { mutableStateOf(Prefs.bitrate) }
    var live by remember { mutableStateOf(false) }
    var fromStart by remember { mutableStateOf(true) }
    var limitText by remember { mutableStateOf(Prefs.limitText) }
    var partMin by remember { mutableStateOf(if (Prefs.partMin in listOf(0, 10, 20, 30)) Prefs.partMin else 0) }
    var partCustom by remember {
        mutableStateOf(if (Prefs.partMin in listOf(0, 10, 20, 30)) "" else Prefs.partMin.toString())
    }
    val effPart = partCustom.toIntOrNull()?.coerceIn(1, 240) ?: partMin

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
            label = { Text("Video, VOD ya live ka link") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Qisam", color = TextLight)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Choice("VOD / Video", !live) { live = false }
            Choice("Live stream", live) { live = true }
        }

        if (live) {
            Text("Live kahan se shuru ho", color = TextLight)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Choice("Shuru se (Twitch)", fromStart) { fromStart = true }
                Choice("Abhi se", !fromStart) { fromStart = false }
            }
        }

        Text("Quality", color = TextLight)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(1080, 720).forEach { h ->
                Choice("${h}p", height == h) { height = h }
            }
        }

        Text("Bitrate", color = TextLight)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Original", bitrate == 0) { bitrate = 0 }
            Choice("Medium 2.5M", bitrate == 1) { bitrate = 1 }
            Choice("Low 1M", bitrate == 2) { bitrate = 2 }
        }
        if (bitrate > 0) {
            Text(
                "Medium aur Low mein video dobara encode hoti hai. Mobile par ye dheema hai, lambi video mein kai ghante lag sakte hain.",
                color = TextLight,
                fontSize = 12.sp
            )
        }

        Text("Parts (har N minute ka alag hissa)", color = TextLight)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Poori", partMin == 0 && partCustom.isBlank()) { partMin = 0; partCustom = "" }
            Choice("10 min", partMin == 10 && partCustom.isBlank()) { partMin = 10; partCustom = "" }
            Choice("20 min", partMin == 20 && partCustom.isBlank()) { partMin = 20; partCustom = "" }
            Choice("30 min", partMin == 30 && partCustom.isBlank()) { partMin = 30; partCustom = "" }
        }
        OutlinedTextField(
            value = partCustom,
            onValueChange = { partCustom = it.filter { c -> c.isDigit() }.take(3) },
            label = { Text("Ya apne minute likhen (1-240)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth()
        )
        if (effPart > 0) {
            Text(
                "Har $effPart minute par ek alag part kat kar Downloads tab ke Parts section mein process hoga. Download ruke ga nahi.",
                color = TextLight,
                fontSize = 12.sp
            )
        }

        OutlinedTextField(
            value = limitText,
            onValueChange = { limitText = it },
            label = { Text("Size limit GB mein (khali = koi limit nahi)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = {
                val gb = limitText.replace(',', '.').toDoubleOrNull()
                val limitMb = if (gb != null && gb > 0) (gb * 1024).toInt() else 0
                Engine.add(url.trim(), height, live, limitMb, live && fromStart, bitrate, effPart)
                onAdded()
            },
            enabled = url.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = TextLight)
        ) { Text("Download list mein jorain") }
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
            Text("Abhi koi download nahi.", color = TextLight, fontSize = 14.sp)
        }
        for (item in Store.items.toList()) {
            ItemCard(item)
        }

        val parts = PartStore.parts.toList().reversed()
        if (parts.isNotEmpty()) {
            val pending = parts.count { it.status == PStatus.QUEUED || it.status == PStatus.PROCESSING }
            SectionTitle("Parts (local process) - baqi: $pending")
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
                Status.QUEUED -> "Qatar mein (${item.height}p)"
                Status.DOWNLOADING ->
                    if (item.live && item.fromStart && item.catchup == 1)
                        "Shuru se download ho raha hai: ${item.sizeMb} MB"
                    else if (item.live && item.fromStart && item.catchup == 2)
                        "Shuru ka hissa mukammal, ab live ke sath: ${item.sizeMb} MB"
                    else if (item.live) "Live record ho rahi hai: ${item.sizeMb} MB"
                    else "Download ho raha hai: ${item.percent.toInt()}% (${item.sizeMb} MB)"
                Status.PAUSED -> "Pause: ${item.sizeMb} MB"
                Status.LIMIT_REACHED -> "Size limit poori, save ho raha hai"
                Status.CONVERTING ->
                    if (item.partMin > 0) "Aakhri hissa kat raha hai"
                    else if (item.bitrate > 0 && item.percent > 0f)
                        "Encode ho raha hai: ${item.percent.toInt()}%"
                    else "MP4 mein convert ho raha hai"
                Status.DONE -> "Mukammal"
                Status.FAILED -> "Fail ho gaya"
                Status.STOPPED -> "Roka gaya"
            }
            Text(label, color = Accent, fontSize = 13.sp)

            if (item.startNote.isNotBlank()) {
                Text(item.startNote, color = TextLight, fontSize = 12.sp)
            }

            val info = buildString {
                append("Bitrate: ").append(bitrateLabel(item.bitrate))
                if (item.partMin > 0) {
                    append(" | Parts: ").append(item.partMin).append(" min (bane: ")
                        .append(item.partNo).append(")")
                }
                if (item.limitMb > 0) {
                    append(" | Limit: ").append("%.1f".format(item.limitMb / 1024.0)).append(" GB")
                }
            }
            Text(info, color = TextLight, fontSize = 12.sp)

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
                    if (item.partMin == 0 && item.bitrate > 0 && item.percent > 0f) {
                        LinearProgressIndicator(
                            progress = { item.percent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = Accent
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent)
                    }
                Status.LIMIT_REACHED ->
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
                        Btn("Hata do", false) { Engine.remove(item) }
                    }
                    Status.FAILED -> {
                        Btn("Resume", true) { Engine.resume(item) }
                        Btn("Copy error", false) { clip.setText(AnnotatedString(item.message)) }
                        Btn("Stop & Save", false) { Engine.stopAndSave(item) }
                        Btn("Hata do", false) { Engine.remove(item) }
                    }
                    Status.QUEUED, Status.DONE, Status.STOPPED -> {
                        Btn("Hata do", false) { Engine.remove(item) }
                    }
                    Status.CONVERTING -> {
                        if (item.partMin == 0 && item.bitrate > 0) {
                            Btn("Original save karo", false) { Engine.cancelEncode(item) }
                        }
                    }
                    Status.LIMIT_REACHED -> {}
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
                PStatus.QUEUED -> "Qatar mein"
                PStatus.PROCESSING ->
                    if (p.percent > 0f) "Process ho raha hai: ${p.percent.toInt()}%"
                    else "Process ho raha hai"
                PStatus.DONE -> "Mukammal"
                PStatus.FAILED -> "Fail ho gaya"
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
                            Btn("Original save karo", false) { Engine.cancelPartEncode(p) }
                        }
                    }
                    PStatus.FAILED -> {
                        Btn("Dobara koshish", true) { Engine.retryPart(p) }
                        Btn("Copy error", false) { clip.setText(AnnotatedString(p.message)) }
                        Btn("Hata do", false) { Engine.removePart(p) }
                    }
                    PStatus.QUEUED, PStatus.DONE -> {
                        Btn("Hata do", false) { Engine.removePart(p) }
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
        SectionTitle("Default settings")
        Text("Quality", color = TextLight)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(1080, 720).forEach { h ->
                Choice("${h}p", Prefs.height == h) {
                    Prefs.height = h
                    Prefs.save()
                }
            }
        }
        Text("Bitrate", color = TextLight)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Original", Prefs.bitrate == 0) { Prefs.bitrate = 0; Prefs.save() }
            Choice("Medium 2.5M", Prefs.bitrate == 1) { Prefs.bitrate = 1; Prefs.save() }
            Choice("Low 1M", Prefs.bitrate == 2) { Prefs.bitrate = 2; Prefs.save() }
        }
        Text("Parts", color = TextLight)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Poori", Prefs.partMin == 0) { Prefs.partMin = 0; Prefs.save() }
            Choice("10 min", Prefs.partMin == 10) { Prefs.partMin = 10; Prefs.save() }
            Choice("20 min", Prefs.partMin == 20) { Prefs.partMin = 20; Prefs.save() }
            Choice("30 min", Prefs.partMin == 30) { Prefs.partMin = 30; Prefs.save() }
        }
        OutlinedTextField(
            value = Prefs.limitText,
            onValueChange = {
                Prefs.limitText = it
                Prefs.save()
            },
            label = { Text("Default size limit GB (khali = koi nahi)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth()
        )

        SectionTitle("Save folder")
        OutlinedTextField(
            value = Prefs.folder,
            onValueChange = {
                Prefs.folder = it
                Prefs.save()
            },
            label = { Text("Movies ke andar folder ka naam") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Text("Videos yahan save hon gi: Movies/${Prefs.safeFolder()}", color = TextLight, fontSize = 12.sp)

        SectionTitle("yt-dlp")
        Text(
            "Version: " + (if (Engine.ytVersion.isBlank()) "(abhi load ho raha hai)" else Engine.ytVersion),
            color = TextLight,
            fontSize = 13.sp
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (Engine.updating) "Update ho raha hai..." else "yt-dlp update", true) {
                if (Engine.ready && !Engine.updating) Engine.updateYtDlp(ctx.applicationContext)
            }
        }
        if (Engine.updateMsg.isNotBlank()) {
            Text(Engine.updateMsg, color = TextLight, fontSize = 12.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Har 12 ghante mein khud update", color = TextLight, modifier = Modifier.weight(1f))
            Switch(
                checked = Prefs.autoUpdate,
                onCheckedChange = {
                    Prefs.autoUpdate = it
                    Prefs.save()
                }
            )
        }

        SectionTitle("Storage")
        Text(storage, color = TextLight, fontSize = 13.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn("Dobara dekho", false) { storage = Engine.storageInfo() }
            Btn("Temp saaf karo", true) {
                storageMsg = Engine.cleanTemp()
                storage = Engine.storageInfo()
            }
        }
        if (storageMsg.isNotBlank()) {
            Text(storageMsg, color = Accent, fontSize = 12.sp)
        }

        SectionTitle("Error Log (testing)")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (showLog) "Log chupao" else "Log dikhao", false) { showLog = !showLog }
            Btn("Log copy", true) {
                clip.setText(AnnotatedString(AppLog.text()))
                copied = "Log copy ho gaya (${AppLog.lines.size} entries)"
            }
            Btn("Saaf karo", false) {
                AppLog.clear()
                copied = "Log saaf ho gaya"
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
                        text = if (AppLog.lines.isEmpty()) "Log khali hai."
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

// ---------------- Chhote helpers ----------------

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
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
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
