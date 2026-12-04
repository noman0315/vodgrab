package com.you.vodgrab.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class PStatus { QUEUED, PROCESSING, DONE, FAILED }

class Part(
    val id: String,
    val itemId: String,
    val no: Int,
    val name: String,
    val file: String,
    val bitrate: Int,
    status: PStatus = PStatus.QUEUED,
    percent: Float = 0f,
    message: String = ""
) {
    var status by mutableStateOf(status)
    var percent by mutableStateOf(percent)
    var message by mutableStateOf(message)
}

object PartStore {
    val parts = mutableStateListOf<Part>()
    private var file: File? = null

    fun load(ctx: Context) {
        val f = File(ctx.filesDir, "parts2.json")
        file = f
        if (!f.exists()) return
        try {
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                parts.add(
                    Part(
                        id = o.getString("id"),
                        itemId = o.getString("itemId"),
                        no = o.getInt("no"),
                        name = o.getString("name"),
                        file = o.getString("file"),
                        bitrate = o.optInt("bitrate", 0),
                        status = PStatus.valueOf(o.getString("status")),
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
            for (p in parts.toList()) {
                val o = JSONObject()
                o.put("id", p.id)
                o.put("itemId", p.itemId)
                o.put("no", p.no)
                o.put("name", p.name)
                o.put("file", p.file)
                o.put("bitrate", p.bitrate)
                o.put("status", p.status.name)
                o.put("percent", p.percent.toDouble())
                o.put("message", p.message)
                arr.put(o)
            }
            f.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}
