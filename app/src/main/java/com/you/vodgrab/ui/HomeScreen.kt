package com.you.vodgrab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.you.vodgrab.engine.Engine
import com.you.vodgrab.engine.Phase
import kotlinx.coroutines.launch

@Composable
fun HomeScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf("") }
    var height by remember { mutableStateOf(720) }
    val st = Engine.state
    val busy = st.phase == Phase.DOWNLOADING || st.phase == Phase.CONVERTING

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
                Button(
            onClick = { Engine.updateYtDlp(ctx.applicationContext) },
            enabled = Engine.ready && !Engine.updating && !busy,
            colors = ButtonDefaults.buttonColors(containerColor = Card, contentColor = TextLight)
        ) { Text(if (Engine.updating) "Update ho raha hai..." else "yt-dlp update") }
        if (Engine.updateMsg.isNotBlank()) {
            Text(Engine.updateMsg, color = TextLight, fontSize = 12.sp)
        }

        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Video ya VOD ka link") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Quality", color = TextLight)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(1080, 720).forEach { h ->
                Button(
                    onClick = { height = h },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (height == h) Accent else Card,
                        contentColor = TextLight
                    )
                ) { Text("${h}p") }
            }
        }

        Button(
            onClick = {
                if (busy) Engine.cancel()
                else scope.launch { Engine.run(ctx.applicationContext, url.trim(), height) }
            },
            enabled = Engine.ready && (busy || url.isNotBlank()),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = TextLight)
        ) { Text(if (busy) "Cancel" else "Download") }

        Surface(
            color = Card,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val title = when (st.phase) {
                    Phase.IDLE -> "Link paste karen aur Download dabayen"
                    Phase.DOWNLOADING -> "Download ho raha hai: ${st.percent.toInt()}%"
                    Phase.CONVERTING -> "MP4 mein convert ho raha hai"
                    Phase.DONE -> "Mukammal"
                    Phase.FAILED -> "Fail ho gaya"
                    Phase.CANCELLED -> "Cancel kar diya"
                }
                Text(title, color = TextLight, fontWeight = FontWeight.Bold)
                if (st.phase == Phase.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { st.percent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = Accent
                    )
                } else if (st.phase == Phase.CONVERTING) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Accent)
                }
                if (st.message.isNotBlank()) {
                    Text(st.message, color = TextLight, fontSize = 12.sp, maxLines = 6)
                }
            }
        }
    }
}
