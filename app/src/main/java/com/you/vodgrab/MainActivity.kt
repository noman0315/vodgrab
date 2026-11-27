package com.you.vodgrab

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.you.vodgrab.ui.HomeScreen
import com.you.vodgrab.ui.VodGrabTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Download ke dauran screen band na ho
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            VodGrabTheme { HomeScreen() }
        }
    }
}
