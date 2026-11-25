package com.you.vodgrab

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import com.you.vodgrab.ui.Accent
import com.you.vodgrab.ui.Bg
import com.you.vodgrab.ui.VodGrabTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VodGrabTheme {
                Box(
                    modifier = Modifier.fillMaxSize().background(Bg),
                    contentAlignment = Alignment.Center
                ) {
                    Text("VodGrab", color = Accent, fontSize = 32.sp)
                }
            }
        }
    }
}
