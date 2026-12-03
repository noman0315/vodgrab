package com.you.vodgrab.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Status {
    QUEUED, DOWNLOADING, PAUSED, LIMIT_REACHED, CONVERTING, DONE, FAILED, STOPPED
}

class Item(
    val id: String,
    val url: String,
    val height: Int,
    val live: Boolean = false,
    val limitMb: Int = 0,
    seg: Int = 0,
    title: String = url,
    status: Status = Status.QUEUED,
    percent: Float = 0f,
    message: String = "",
    fromStart: Boolean = false,
    vodId: String = "",
    catchup: Int = 0,
    val bitrate: Int = 0,
    val partMin: Int = 0,
    partNo: Int = 0
) {
    var seg by mutableStateOf(seg)
    var title by mutableStateOf(title)
    var status by mutableStateOf(status)
    var percent by mutableStateOf(percent)
    var message by mutableStateOf(message)
    var sizeMb by mutableStateOf(0)

    var fromStart by mutableStateOf(fromStart)
    var vodId: String = vodId
    var catchup by mutableStateOf(catchup)
    var startNote by mutableStateOf("")
    var convNote by mutableStateOf("")

    // Parts: ab tak kitne parts kate (har part ka number), aur is file mein kitne kate
    var partNo by mutableStateOf(partNo)

    @Volatile
    var segCut = 0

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
                        live = o.optBoolean("live", false),
                        limitMb = o.optInt("limitMb", 0),
                        seg = o.optInt("seg", 0),
                        title = o.optString("title", o.getString("url")),
                        status = Status.valueOf(o.getString("status")),
                        percent = o.optDouble("percent", 0.0).toFloat(),
                        message = o.optString("message", ""),
                        fromStart = o.optBoolean("fromStart", false),
                        vodId = o.optString("vodId", ""),
                        catchup = o.optInt("catchup", 0),
                        bitrate = o.optInt("bitrate", 0),
                        partMin = o.optInt("partMin", 0),
                        partNo = o.optInt("partNo", 0)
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
                o.put("live", it.live)
                o.put("limitMb", it.limitMb)
                o.put("seg", it.seg)
                o.put("title", it.title)
                o.put("status", it.status.name)
                o.put("percent", it.percent.toDouble())
                o.put("message", it.message)
                o.put("fromStart", it.fromStart)
                o.put("vodId", it.vodId)
                o.put("catchup", it.catchup)
                o.put("bitrate", it.bitrate)
                o.put("partMin", it.partMin)
                o.put("partNo", it.partNo)
                arr.put(o)
            }
            f.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}
