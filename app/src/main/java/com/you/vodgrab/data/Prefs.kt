package com.you.vodgrab.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object Prefs {
    var height by mutableStateOf(720)
    var bitrate by mutableStateOf(0)
    var limitText by mutableStateOf("")
    var folder by mutableStateOf("VodGrab")
    var autoUpdate by mutableStateOf(true)
    var partMin by mutableStateOf(0)

    private var sp: SharedPreferences? = null

    fun init(ctx: Context) {
        val s = ctx.getSharedPreferences("vg", Context.MODE_PRIVATE)
        sp = s
        height = s.getInt("p_height", 720)
        bitrate = s.getInt("p_bitrate", 0)
        limitText = s.getString("p_limit", "") ?: ""
        folder = s.getString("p_folder", "VodGrab") ?: "VodGrab"
        autoUpdate = s.getBoolean("p_auto", true)
        partMin = s.getInt("p_partmin", 0)
    }

    fun save() {
        sp?.edit()
            ?.putInt("p_height", height)
            ?.putInt("p_bitrate", bitrate)
            ?.putString("p_limit", limitText)
            ?.putString("p_folder", folder)
            ?.putBoolean("p_auto", autoUpdate)
            ?.putInt("p_partmin", partMin)
            ?.apply()
    }

    fun safeFolder(): String {
        val f = folder.replace(Regex("[^A-Za-z0-9 _-]"), "").trim()
        return if (f.isBlank()) "VodGrab" else f
    }
}
