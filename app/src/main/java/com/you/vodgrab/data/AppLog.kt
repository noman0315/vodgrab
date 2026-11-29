package com.you.vodgrab.data

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object AppLog {
    val lines = mutableStateListOf<String>()
    private var file: File? = null
    private const val SEP = "\n-----\n"

    @Synchronized
    fun init(ctx: Context) {
        val f = File(ctx.filesDir, "log.txt")
        file = f
        try {
            if (f.exists()) {
                if (f.length() > 300_000) {
                    f.delete()
                } else {
                    lines.addAll(f.readText().split(SEP).filter { it.isNotBlank() }.takeLast(100))
                }
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun add(tag: String, msg: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = "[$t] $tag\n$msg"
        lines.add(entry)
        while (lines.size > 100) lines.removeAt(0)
        try {
            file?.appendText(entry + SEP)
        } catch (_: Exception) {
        }
    }

    fun text(): String = lines.joinToString(SEP)

    @Synchronized
    fun clear() {
        lines.clear()
        try {
            file?.delete()
        } catch (_: Exception) {
        }
    }
}
