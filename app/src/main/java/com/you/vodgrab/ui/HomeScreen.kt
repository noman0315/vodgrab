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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.you.vodgrab.data.Item
import com.you.vodgrab.data.Status
import com.you.vodgrab.data.Store
import com.you.vodgrab.engine.Engine

@Composable
fun HomeScreen() {
    val ctx = LocalContext.current
    var url by remember { mutableStateOf("") }
    var height by remember { mutableStateOf(720) }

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
            label = { Text("Video ya VOD ka link") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Quality", color = TextLight)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(1080, 720).forEach { h ->
                Button(
                    onClick = { height = h },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (height == h) Accent else Card,
                        contentColor = TextLight
                    )
                ) { Text("${h}p") }
            }
        }

        Button(
            onClick = {
                Engine.add(url.trim(), height)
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
    }
}

@Composable
private fun ItemCard(item: Item) {
    Surface(
        color = Card,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.title, color = TextLight, fontWeight = FontWeight.Bold, maxLines = 2)

            val label = when (item.status) {
                Status.QUEUED -> "Qatar mein (${item.height}p)"
                Status.DOWNLOADING -> "Download ho raha hai: ${item.percent.toInt()}%"
                Status.PAUSED -> "Pause: ${item.percent.toInt()}%"
                Status.CONVERTING -> "MP4 mein convert ho raha hai"
                Status.DONE -> "Mukammal"
                Status.FAILED -> "Fail ho gaya"
                Status.STOPPED -> "Roka gaya"
            }
            Text(label, color = Accent, fontSize = 13.sp)

            when (item.status) {
                Status.DOWNLOADING, Status.PAUSED ->
                    LinearProgressIndicator(
                        progress = { item.percent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = Accent
                    )
                Status.CONVERTING ->
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent)
                else -> {}
            }

            if (item.message.isNotBlank()) {
                Text(item.message, color = TextLight, fontSize = 12.sp, maxLines = 4)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (item.status) {
                    Status.DOWNLOADING -> {
                        Btn("Pause", true) { Engine.pause(item) }
                        Btn("Stop & Save", false) { Engine.stopAndSave(item) }
                    }
                    Status.PAUSED, Status.FAILED -> {
                        Btn("Resume", true) { Engine.resume(item) }
                        Btn("Stop & Save", false) { Engine.stopAndSave(item) }
                        Btn("Hata do", false) { Engine.remove(item) }
                    }
                    Status.QUEUED, Status.DONE, Status.STOPPED -> {
                        Btn("Hata do", false) { Engine.remove(item) }
                    }
                    Status.CONVERTING -> {}
                }
            }
        }
    }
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
