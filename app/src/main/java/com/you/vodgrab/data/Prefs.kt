package com.you.vodgrab.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object Prefs {
    var folder by mutableStateOf("VodGrab")
    var autoUpdate by mutableStateOf(true)

    private var sp: SharedPreferences? = null

    fun init(ctx: Context) {
        val s = ctx.getSharedPreferences("vg", Context.MODE_PRIVATE)
        sp = s
        folder = s.getString("p_folder", "VodGrab") ?: "VodGrab"
        autoUpdate = s.getBoolean("p_auto", true)
    }

    fun save() {
        sp?.edit()
            ?.putString("p_folder", folder)
            ?.putBoolean("p_auto", autoUpdate)
            ?.apply()
    }

    fun safeFolder(): String {
        val f = folder.replace(Regex("[^A-Za-z0-9 _-]"), "").trim()
        return if (f.isBlank()) "VodGrab" else f
    }
}
