package com.you.vodgrab.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Status { QUEUED, DOWNLOADING, PAUSED, CONVERTING, DONE, FAILED, STOPPED }

class Item(
    val id: String,
    val url: String,
    val height: Int,
    title: String = url,
    status: Status = Status.QUEUED,
    percent: Float = 0f,
    message: String = ""
) {
    var title by mutableStateOf(title)
    var status by mutableStateOf(status)
    var percent by mutableStateOf(percent)
    var message by mutableStateOf(message)

    @Volatile
    var stopOnStart = false
}

object Store {
    val items = mutableStateListOf<Item>()
    private var file: File? = null

    fun load(ctx: Context) {
        val f = File(ctx.filesDir, "downloads.json")
        file = f
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                items.add(
                    Item(
                        id = o.getString("id"),
                        url = o.getString("url"),
                        height = o.getInt("height"),
                        title = o.optString("title", o.getString("url")),
                        status = Status.valueOf(o.getString("status")),
                        percent = o.optDouble("percent", 0.0).toFloat(),
                        message = o.optString("message", "")
                    )
                )
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun save() {
        val f = file ?: return
        try {
            val arr = JSONArray()
            for (it in items.toList()) {
                val o = JSONObject()
                o.put("id", it.id)
                o.put("url", it.url)
                o.put("height", it.height)
                o.put("title", it.title)
                o.put("status", it.status.name)
                o.put("percent", it.percent.toDouble())
                o.put("message", it.message)
                arr.put(o)
            }
            f.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}
