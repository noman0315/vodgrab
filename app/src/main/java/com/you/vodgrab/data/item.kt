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
    QUEUED, DOWNLOADING, PAUSED, CONVERTING, DONE, FAILED, STOPPED
}

class Item(
    val id: String,
    val url: String,
    val height: Int,
    val live: Boolean,
    val bitrate: Int,      // 0 = Original, 1 = Medium, 2 = Low
    val partMode: Int,     // 0 = by size (partSize in MB), 1 = by time (partSize in minutes)
    val partSize: Int,
    fromStart: Boolean = false,
    seg: Int = 0,
    title: String = url,
    status: Status = Status.QUEUED,
    percent: Float = 0f,
    message: String = "",
    vodId: String = "",
    catchup: Int = 0,
    partNo: Int = 0,
    cutSec: Double = 0.0
) {
    var seg by mutableStateOf(seg)
    var title by mutableStateOf(title)
    var status by mutableStateOf(status)
    var percent by mutableStateOf(percent)
    var message by mutableStateOf(message)
    var sizeMb by mutableStateOf(0)

    // Twitch live "from beginning": catchup 0 = not started, 1 = VOD part running, 2 = VOD part done
    var fromStart by mutableStateOf(fromStart)
    var vodId: String = vodId
    var catchup by mutableStateOf(catchup)
    var startNote by mutableStateOf("")

    // Number of parts created so far, and how many seconds of the current file are already cut
    var partNo by mutableStateOf(partNo)
    var cutSec: Double = cutSec

    @Volatile
    var stopOnStart = false
}

object Store {
    val items = mutableStateListOf<Item>()
    private var file: File? = null

    fun load(ctx: Context) {
        val f = File(ctx.filesDir, "downloads2.json")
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
                        live = o.getBoolean("live"),
                        bitrate = o.optInt("bitrate", 0),
                        partMode = o.optInt("partMode", 1),
                        partSize = o.optInt("partSize", 10),
                        fromStart = o.optBoolean("fromStart", false),
                        seg = o.optInt("seg", 0),
                        title = o.optString("title", o.getString("url")),
                        status = Status.valueOf(o.getString("status")),
                        percent = o.optDouble("percent", 0.0).toFloat(),
                        message = o.optString("message", ""),
                        vodId = o.optString("vodId", ""),
                        catchup = o.optInt("catchup", 0),
                        partNo = o.optInt("partNo", 0),
                        cutSec = o.optDouble("cutSec", 0.0)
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
                o.put("bitrate", it.bitrate)
                o.put("partMode", it.partMode)
                o.put("partSize", it.partSize)
                o.put("fromStart", it.fromStart)
                o.put("seg", it.seg)
                o.put("title", it.title)
                o.put("status", it.status.name)
                o.put("percent", it.percent.toDouble())
                o.put("message", it.message)
                o.put("vodId", it.vodId)
                o.put("catchup", it.catchup)
                o.put("partNo", it.partNo)
                o.put("cutSec", it.cutSec)
                arr.put(o)
            }
            f.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}
