package com.you.vodgrab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.you.vodgrab.data.Status
import com.you.vodgrab.data.Store
import com.you.vodgrab.engine.Engine

@Composable
fun HomeScreen() {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var url by remember { mutableStateOf("") }
    var height by remember { mutableStateOf(720) }
    var live by remember { mutableStateOf(false) }
    var fromStart by remember { mutableStateOf(true) }
    var limitText by remember { mutableStateOf("") }
    var showLog by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("VodGrab", color = Accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)

        if (!Engine.ready) {
            Text(
                Engine.initError?.let { "Engine error: $it" }
                    ?: "Engine taiyar ho raha hai (pehli baar 1-2 minute lagte hain)...",
                color = TextLight
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Btn(if (Engine.updating) "Update ho raha hai..." else "yt-dlp update", false) {
                if (Engine.ready && !Engine.updating) Engine.updateYtDlp(ctx.applicationContext)
            }
        }
        if (Engine.updateMsg.isNotBlank()) {
            Text(Engine.updateMsg, color = TextLight, fontSize = 12.sp)
        }

        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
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
                Engine.add(url.trim(), height, live, limitMb, live && fromStart)
                url = ""
            },
            enabled = url.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = TextLight)
        ) { Text("Download list mein jorain") }

        Text("Downloads", color = TextLight, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (Store.items.isEmpty()) {
            Text("Abhi koi download nahi.", color = TextLight, fontSize = 13.sp)
        }
        for (item in Store.items.toList()) {
            ItemCard(item)
        }

        // ---------- Log ----------
        Text("Error Log (testing)", color = TextLight, fontSize = 18.sp, fontWeight = FontWeight.Bold)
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
                Status.CONVERTING -> "MP4 mein convert ho raha hai"
                Status.DONE -> "Mukammal"
                Status.FAILED -> "Fail ho gaya"
                Status.STOPPED -> "Roka gaya"
            }
            Text(label, color = Accent, fontSize = 13.sp)
            if (item.startNote.isNotBlank()) {
                Text(item.startNote, color = TextLight, fontSize = 12.sp)
            }
            if (item.limitMb > 0) {
                val gb = item.limitMb / 1024.0
                Text("Limit: ${"%.1f".format(gb)} GB", color = TextLight, fontSize = 12.sp)
            }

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
                Status.CONVERTING, Status.LIMIT_REACHED ->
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
                        Btn("Copy error", false) {
                            clip.setText(AnnotatedString(item.message))
                        }
                        Btn("Stop & Save", false) { Engine.stopAndSave(item) }
                        Btn("Hata do", false) { Engine.remove(item) }
                    }
                    Status.QUEUED, Status.DONE, Status.STOPPED -> {
                        Btn("Hata do", false) { Engine.remove(item) }
                    }
                    Status.CONVERTING, Status.LIMIT_REACHED -> {}
                }
            }
        }
    }
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) Accent else Card,
            contentColor = TextLight
        )
    ) { Text(text) }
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
