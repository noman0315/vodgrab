package com.you.vodgrab.engine

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.you.vodgrab.data.AppLog
import com.you.vodgrab.data.Item
import com.you.vodgrab.data.PStatus
import com.you.vodgrab.data.Part
import com.you.vodgrab.data.PartStore
import com.you.vodgrab.data.Prefs
import com.you.vodgrab.data.Status
import com.you.vodgrab.data.Store
import com.you.vodgrab.service.DownloadService
import com.you.vodgrab.service.Notif
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

object Engine {
    var ready by mutableStateOf(false)
    var initError by mutableStateOf<String?>(null)
    var updating by mutableStateOf(false)
    var updateMsg by mutableStateOf("")
    var ytVersion by mutableStateOf("")

    private lateinit var appCtx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val streamPart = Regex(".*\\.f[0-9]+\\..*")
    private val idPrefix = Regex("^vg_[0-9]+_(s[0-9]+_)?")
    private val extTail = Regex("(\\.mp4|\\.ts|\\.part|\\.mkv|\\.webm)+$")
    private val reDur = Regex("Duration: (\\d+):(\\d+):(\\d+(?:\\.\\d+)?)")
    private val reTime = Regex("time=(\\d+):(\\d+):(\\d+)")
    private val reSpeed = Regex("speed=\\s*([0-9.]+)x")

    private val cutLock = Any()

    @Volatile private var active: Item? = null
    @Volatile private var request: String? = null
    @Volatile private var ffProcess: Process? = null
    @Volatile private var partProc: Process? = null
    @Volatile private var serviceOn = false
    @Volatile private var cancelEnc = false
    @Volatile private var cancelPartEnc = false
    @Volatile private var workerRunning = false

    // ---------- Shuruaat ----------

    fun init(app: Application) {
        appCtx = app.applicationContext
        AppLog.init(appCtx)
        Prefs.init(appCtx)
        Store.load(app)
        PartStore.load(app)
        for (it in Store.items.toList()) {
            if (it.status == Status.DOWNLOADING ||
                it.status == Status.CONVERTING ||
                it.status == Status.LIMIT_REACHED
            ) {
                it.status = Status.PAUSED
                it.message = "App band ho gayi thi. Resume ya Stop & Save dabayen."
            }
        }
        Store.save()
        for (p in PartStore.parts.toList()) {
            if (p.status == PStatus.PROCESSING) {
                p.status = PStatus.QUEUED
                p.message = "App band ho gayi thi, dobara shuru hoga."
            }
        }
        PartStore.save()
        Thread {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)

                val prefs = appCtx.getSharedPreferences("vg", Context.MODE_PRIVATE)
                val last = prefs.getLong("lastUpdate", 0L)
                if (Prefs.autoUpdate && System.currentTimeMillis() - last > 12 * 3600 * 1000L) {
                    updating = true
                    updateMsg = "yt-dlp update ho raha hai..."
                    updateMsg = doUpdate()
                    updating = false
                }
                try {
                    ytVersion = YoutubeDL.getInstance().version(appCtx).toString()
                } catch (_: Exception) {
                }

                ready = true
                pump()
                kickParts()
            } catch (e: Exception) {
                updating = false
                initError = e.message ?: e.toString()
            }
        }.start()
    }

    // ---------- Buttons ke kaam ----------

    fun add(
        url: String, height: Int, live: Boolean, limitMb: Int,
        fromStart: Boolean, bitrate: Int, partMin: Int
    ) {
        val item = Item(
            id = "vg_" + System.currentTimeMillis(),
            url = url,
            height = height,
            live = live,
            limitMb = limitMb,
            fromStart = fromStart,
            bitrate = bitrate,
            partMin = partMin
        )
        Store.items.add(0, item)
        AppLog.add(
            item.id,
            "Naya item: $url | live=$live | fromStart=$fromStart | ${height}p | " +
                "bitrate=$bitrate | parts=${partMin}min | limit=${limitMb}MB"
        )
        Store.save()
        pump()
    }

    fun pause(item: Item) {
        if (active === item && item.status == Status.DOWNLOADING) {
            request = "pause"
            killDownload(item)
        }
    }

    fun resume(item: Item) {
        if (item.status == Status.PAUSED || item.status == Status.FAILED) {
            item.status = Status.QUEUED
            item.message = ""
            Store.save()
            pump()
        }
    }

    fun stopAndSave(item: Item) {
        if (active === item && item.status == Status.DOWNLOADING) {
            request = "stop"
            killDownload(item)
        } else if (item.status == Status.PAUSED || item.status == Status.FAILED) {
            item.stopOnStart = true
            item.status = Status.QUEUED
            item.message = ""
            Store.save()
            pump()
        }
    }

    fun cancelEncode(item: Item) {
        if (item.status == Status.CONVERTING && item.bitrate > 0) {
            cancelEnc = true
            ffProcess?.destroy()
        }
    }

    fun remove(item: Item) {
        if (item.status == Status.DOWNLOADING ||
            item.status == Status.CONVERTING ||
            item.status == Status.LIMIT_REACHED
        ) return
        scope.launch {
            tmpDir().listFiles { f -> f.isFile && f.name.startsWith(item.id) }?.forEach { it.delete() }
        }
        Store.items.remove(item)
        Store.save()
    }

    // ---------- Parts ke buttons ----------

    fun cancelPartEncode(p: Part) {
        if (p.status == PStatus.PROCESSING && p.bitrate > 0) {
            cancelPartEnc = true
            partProc?.destroy()
        }
    }

    fun retryPart(p: Part) {
        if (p.status == PStatus.FAILED) {
            p.status = PStatus.QUEUED
            p.message = ""
            PartStore.save()
            kickParts()
        }
    }

    fun removePart(p: Part) {
        if (p.status == PStatus.PROCESSING) return
        scope.launch {
            partsDir().listFiles { f -> f.name.startsWith(p.id) }?.forEach { it.delete() }
        }
        PartStore.parts.remove(p)
        PartStore.save()
    }

    private fun killDownload(item: Item) {
        try {
            YoutubeDL.getInstance().destroyProcessById(item.id)
        } catch (_: Exception) {
        }
    }

    // ---------- Storage ----------

    fun storageInfo(): String {
        var tmp = 0L
        tmpDir().listFiles()?.forEach { if (it.isFile) tmp += it.length() }
        partsDir().listFiles()?.forEach { tmp += it.length() }
        return "Khali jagah: ${freeMb()} MB | Temp files: ${tmp / 1048576L} MB"
    }

    fun cleanTemp(): String {
        if (active != null) return "Download chal raha hai, abhi saaf nahi ho sakta."
        var freed = 0L
        val ids = Store.items.map { it.id }
        tmpDir().listFiles()?.forEach { f ->
            if (f.isFile && ids.none { f.name.startsWith(it) }) {
                freed += f.length()
                f.delete()
            }
        }
        val keep = PartStore.parts.map { it.id }
        partsDir().listFiles()?.forEach { f ->
            if (keep.none { f.name.startsWith(it) }) {
                freed += f.length()
                f.delete()
            }
        }
        return "Temp saaf: ${freed / 1048576L} MB azaad hue"
    }

    // ---------- Service (background) ----------

    private fun setService(on: Boolean) {
        if (on == serviceOn) return
        try {
            val i = Intent(appCtx, DownloadService::class.java)
            if (on) ContextCompat.startForegroundService(appCtx, i) else appCtx.stopService(i)
            serviceOn = on
        } catch (_: Exception) {
        }
    }

    private fun refreshService() {
        val need = active != null ||
            PartStore.parts.any { it.status == PStatus.QUEUED || it.status == PStatus.PROCESSING }
        setService(need)
    }

    // ---------- Queue ----------

    @Synchronized
    private fun pump() {
        if (!ready || active != null) return
        val next = Store.items.lastOrNull { it.status == Status.QUEUED }
        if (next == null) {
            refreshService()
            return
        }
        setService(true)
        active = next
        request = null
        scope.launch {
            try {
                process(next)
            } catch (e: Exception) {
                next.status = Status.FAILED
                next.message = (e.message ?: e.toString()).takeLast(300)
                Store.save()
            } finally {
                active = null
                pump()
            }
        }
    }

    private fun tmpDir(): File =
        File(appCtx.getExternalFilesDir(null) ?: appCtx.filesDir, "tmp").apply { mkdirs() }

    private fun partsDir(): File = File(tmpDir(), "parts").apply { mkdirs() }

    private fun freeMb(): Long =
        (appCtx.getExternalFilesDir(null)?.usableSpace ?: 0L) / 1048576L

    // ---------- ffmpeg helper ----------

    private fun ldPath(): String {
        val pkgs = File(appCtx.noBackupFilesDir, "youtubedl-android/packages")
        return listOf(
            File(pkgs, "python/usr/lib"),
            File(pkgs, "ffmpeg/usr/lib"),
            File(appCtx.applicationInfo.nativeLibraryDir)
        ).joinToString(":") { it.absolutePath }
    }

    private fun ffRun(
        args: List<String>,
        keep: Int = 2500,
        onLine: ((String) -> Unit)? = null,
        holder: ((Process) -> Unit)? = null
    ): Pair<Int, String> {
        val bin = File(appCtx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!bin.exists()) return Pair(-1, "ffmpeg file nahi mili: " + bin.absolutePath)
        val cmd = ArrayList<String>()
        cmd.add(bin.absolutePath)
        cmd.addAll(args)
        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = ldPath()
        val p = pb.start()
        holder?.invoke(p)
        val tail = StringBuilder()
        p.inputStream.bufferedReader().forEachLine { line ->
            tail.append(line).append('\n')
            if (tail.length > keep) tail.delete(0, tail.length - keep)
            onLine?.invoke(line)
        }
        var code = -1
        var intr = false
        while (true) {
            try {
                code = p.waitFor()
                break
            } catch (e: InterruptedException) {
                intr = true
            }
        }
        if (intr) Thread.currentThread().interrupt()
        return Pair(code, tail.toString())
    }

    private fun probeDur(f: File): Double {
        var dur = 0.0
        ffRun(listOf("-hide_banner", "-i", f.absolutePath), 3000, { line ->
            if (dur == 0.0) {
                val m = reDur.find(line)
                if (m != null) {
                    dur = m.groupValues[1].toDouble() * 3600 +
                        m.groupValues[2].toDouble() * 60 +
                        m.groupValues[3].toDouble()
                }
            }
        })
        return dur
    }

    // ---------- Size watcher ----------

    private fun dirBytes(dir: File, id: String): Long {
        var total = 0L
        dir.listFiles { f -> f.isFile && f.name.startsWith(id) }?.forEach { total += it.length() }
        return total
    }

    private fun startWatcher(item: Item, dir: File): Thread {
        val t = Thread {
            try {
                while (true) {
                    val bytes = dirBytes(dir, item.id)
                    item.sizeMb = (bytes / 1048576L).toInt()
                    val text = if (item.live) {
                        "LIVE record ho rahi hai: ${item.sizeMb} MB"
                    } else {
                        "Download: ${item.percent.toInt()}% (${item.sizeMb} MB)"
                    }
                    Notif.update(appCtx, text)
                    if (item.limitMb > 0 && request == null &&
                        bytes >= item.limitMb.toLong() * 1048576L
                    ) {
                        request = "limit"
                        AppLog.add(item.id, "Limit hit: $bytes bytes (${item.sizeMb} MB)")
                        killDownload(item)
                    }
                    Thread.sleep(2000)
                }
            } catch (_: InterruptedException) {
            }
        }
        t.isDaemon = true
        t.start()
        return t
    }

    // ---------- Parts: kaatna ----------

    private fun titleOf(src: File): String =
        src.name.replace(idPrefix, "").replace(extTail, "")

    // Wo file jo abhi download ho rahi hai (ya ho chuki)
    private fun growingSource(item: Item, dir: File): File? {
        val prefix = if (item.live) item.id + "_s" + item.seg + "_" else item.id + "_"
        return dir.listFiles { f ->
            f.isFile && f.name.startsWith(prefix) &&
                !f.name.contains("-Frag") &&
                !f.name.endsWith(".ytdl") &&
                !f.name.endsWith(".temp") &&
                !f.name.endsWith("_out.mp4") &&
                !streamPart.matches(f.name) &&
                f.length() > 0
        }?.maxByOrNull { it.length() }
    }

    private fun cutPart(item: Item, src: File, startSec: Long, lenSec: Long): Boolean {
        val no = item.partNo + 1
        val id = item.id + "_p" + String.format(Locale.US, "%03d", no)
        val out = File(partsDir(), "$id.mkv")
        val args = mutableListOf("-y")
        if (startSec > 0) args += listOf("-ss", startSec.toString())
        args += listOf("-i", src.absolutePath)
        if (lenSec > 0) args += listOf("-t", lenSec.toString())
        args += listOf(
            "-map", "0:v?", "-map", "0:a?", "-dn",
            "-c", "copy", "-f", "matroska", out.absolutePath
        )
        val (code, tail) = ffRun(args)
        AppLog.add(item.id, "Part $no cut: start=${startSec}s len=${lenSec}s exit=$code")
        if (code != 0 || !out.exists() || out.length() == 0L) {
            AppLog.add(item.id, "Part $no cut FAIL:\n" + tail.takeLast(700))
            out.delete()
            return false
        }
        val name = titleOf(src) + "_Part" + String.format(Locale.US, "%03d", no)
        item.partNo = no
        Store.save()
        PartStore.parts.add(
            Part(
                id = id,
                itemId = item.id,
                no = no,
                name = name,
                file = out.absolutePath,
                bitrate = item.bitrate
            )
        )
        PartStore.save()
        kickParts()
        return true
    }

    private fun cutReadyLocked(item: Item, dir: File) {
        val n = item.partMin * 60L
        val src = growingSource(item, dir) ?: return
        val dur = probeDur(src)
        if (dur <= 0.0) return
        while (dur >= (item.segCut + 1) * n + 4.0) {
            if (!cutPart(item, src, item.segCut * n, n)) return
            item.segCut += 1
        }
    }

    private fun flushLocked(item: Item, dir: File): Boolean {
        val n = item.partMin * 60L
        val src = growingSource(item, dir) ?: return true
        val dur = probeDur(src)
        if (dur <= 0.0) {
            AppLog.add(item.id, "Flush: duration nahi mili (${src.name})")
            return false
        }
        while (dur >= (item.segCut + 1) * n + 4.0) {
            if (!cutPart(item, src, item.segCut * n, n)) return false
            item.segCut += 1
        }
        val rem = dur - item.segCut * n
        if (rem >= 3.0) {
            if (!cutPart(item, src, item.segCut * n, 0L)) return false
            item.segCut += 1
        }
        return true
    }

    private fun flushTail(item: Item, dir: File): Boolean =
        synchronized(cutLock) { flushLocked(item, dir) }

    private fun startCutter(item: Item, dir: File): Thread? {
        if (item.partMin <= 0) return null
        val t = Thread {
            try {
                Thread.sleep(10000)
                while (true) {
                    try {
                        synchronized(cutLock) { cutReadyLocked(item, dir) }
                    } catch (e: InterruptedException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.add(item.id, "Cutter ERROR: " + (e.message ?: e.toString()))
                    }
                    Thread.sleep(10000)
                }
            } catch (_: InterruptedException) {
            }
        }
        t.isDaemon = true
        t.start()
        return t
    }

    // ---------- Parts: process (alag worker) ----------

    @Synchronized
    private fun kickParts() {
        if (!ready || workerRunning) return
        if (PartStore.parts.none { it.status == PStatus.QUEUED }) {
            refreshService()
            return
        }
        workerRunning = true
        setService(true)
        scope.launch {
            try {
                runPartWorker()
            } catch (e: Exception) {
                AppLog.add("parts", "Worker ERROR: " + (e.message ?: e.toString()))
            }
            workerRunning = false
            kickParts()
        }
    }

    private fun runPartWorker() {
        while (true) {
            val p = PartStore.parts.toList().firstOrNull { it.status == PStatus.QUEUED } ?: return
            processPart(p)
        }
    }

    private fun processPart(p: Part) {
        p.status = PStatus.PROCESSING
        p.percent = 0f
        p.message = "Shuru ho raha hai..."
        PartStore.save()

        val src = File(p.file)
        if (!src.exists()) {
            p.status = PStatus.FAILED
            p.message = "Cut ki hui file nahi mili: " + p.file
            PartStore.save()
            return
        }
        val out = File(src.parentFile, p.id + "_out.mp4")
        cancelPartEnc = false
        var ok = false
        var note = ""
        try {
            if (p.bitrate > 0) {
                ok = partFfmpeg(p, src, out, p.bitrate, false)
                if (!ok) {
                    note = if (cancelPartEnc) {
                        "Encode chhor diya, original quality mein save hui. "
                    } else {
                        "Encode fail hua, original quality mein save hui. "
                    }
                    cancelPartEnc = false
                    p.percent = 0f
                    p.message = "Original quality mein ban raha hai..."
                }
            }
            if (!ok) {
                for (adts in listOf(false, true)) {
                    if (out.exists()) out.delete()
                    ok = partFfmpeg(p, src, out, 0, adts)
                    if (ok) break
                }
            }
            if (!ok) {
                p.status = PStatus.FAILED
                PartStore.save()
                return
            }
            val where = saveToMovies(out, p.name + ".mp4")
            p.message = note + where
            p.percent = 100f
            p.status = PStatus.DONE
            src.delete()
            out.delete()
            AppLog.add(p.itemId, "Part ${p.no} save: ${p.name}")
        } catch (e: Exception) {
            p.status = PStatus.FAILED
            p.message = (e.message ?: e.toString()).takeLast(900)
            AppLog.add(p.itemId, "Part ${p.no} ERROR: " + (e.message ?: e.toString()))
        }
        PartStore.save()
    }

    private fun partFfmpeg(p: Part, src: File, out: File, bitrate: Int, adts: Boolean): Boolean {
        val args = mutableListOf(
            "-y", "-i", src.absolutePath,
            "-map", "0:v?", "-map", "0:a?", "-dn"
        )
        if (bitrate == 0) {
            args += listOf("-c", "copy")
            if (adts) args += listOf("-bsf:a", "aac_adtstoasc")
        } else {
            val vb = if (bitrate == 1) "2500k" else "1000k"
            val buf = if (bitrate == 1) "5000k" else "2000k"
            val ab = if (bitrate == 1) "128k" else "96k"
            args += listOf(
                "-c:v", "libx264", "-preset", "veryfast",
                "-b:v", vb, "-maxrate", vb, "-bufsize", buf,
                "-pix_fmt", "yuv420p",
                "-c:a", "aac", "-b:a", ab
            )
        }
        args += listOf("-movflags", "+faststart", out.absolutePath)

        var durSec = 0.0
        var lastPct = -1
        val (code, tail) = ffRun(
            args,
            2500,
            { line ->
                if (durSec == 0.0) {
                    val d = reDur.find(line)
                    if (d != null) {
                        durSec = d.groupValues[1].toDouble() * 3600 +
                            d.groupValues[2].toDouble() * 60 +
                            d.groupValues[3].toDouble()
                    }
                }
                if (durSec > 0.0) {
                    val mt = reTime.find(line)
                    if (mt != null) {
                        val t = mt.groupValues[1].toDouble() * 3600 +
                            mt.groupValues[2].toDouble() * 60 +
                            mt.groupValues[3].toDouble()
                        val pct = (t / durSec * 100.0).coerceIn(0.0, 100.0)
                        val sp = reSpeed.find(line)?.groupValues?.get(1) ?: "?"
                        p.percent = pct.toFloat()
                        p.message = "Process: ${pct.toInt()}% (speed ${sp}x)"
                        if (pct.toInt() != lastPct) {
                            lastPct = pct.toInt()
                            Notif.update(appCtx, "Part ${p.no}: $lastPct% (speed ${sp}x)")
                        }
                    }
                }
            },
            { pr -> partProc = pr }
        )
        partProc = null
        AppLog.add(
            p.itemId,
            "Part ${p.no} ffmpeg bitrate=$bitrate adts=$adts exit=$code\n" + tail.takeLast(700)
        )
        if (code != 0) p.message = "ffmpeg error ($code): " + tail.takeLast(900)
        return code == 0 && out.exists() && out.length() > 0
    }

    // ---------- Twitch: chalta hua VOD dhundhna ----------

    private fun findLiveVod(item: Item): String? {
        val login = Regex("twitch\\.tv/([A-Za-z0-9_]+)").find(item.url)?.groupValues?.get(1)
        if (login == null || login.equals("videos", true)) {
            AppLog.add(item.id, "VOD talash: Twitch channel ka link nahi hai.")
            return null
        }
        val chan = "https://www.twitch.tv/$login/videos?filter=archives&sort=time"
        return try {
            val req = YoutubeDLRequest(chan)
            req.addOption("--playlist-items", "1")
            req.addOption("--skip-download")
            req.addOption("--no-warnings")
            req.addOption("--print", "VG|%(id)s|%(live_status)s|%(duration)s|%(timestamp)s")
            val r = YoutubeDL.getInstance().execute(req, item.id + "_find") { _, _, _ -> }
            val line = r.out.lines().firstOrNull { it.startsWith("VG|") }
            AppLog.add(
                item.id,
                "VOD talash ($chan)\nNateeja: " + (line ?: "(kuch nahi)\n" + r.out.takeLast(500))
            )
            if (line == null) return null
            val parts = line.split("|")
            if (parts.size >= 3 && parts[2].trim() == "is_live") {
                parts[1].trim().removePrefix("v")
            } else {
                null
            }
        } catch (e: Exception) {
            AppLog.add(item.id, "VOD talash ERROR: " + (e.message ?: e.toString()).takeLast(800))
            null
        }
    }

    private fun liveUrl(item: Item): String {
        val login = Regex("twitch\\.tv/([A-Za-z0-9_]+)").find(item.url)?.groupValues?.get(1)
        return if (login != null && !login.equals("videos", true)) {
            "https://www.twitch.tv/$login"
        } else {
            item.url
        }
    }

    // ---------- Download ----------

    private fun formatFor(url: String, h: Int, live: Boolean): String {
        val u = url.lowercase()
        return if (live || u.contains("twitch.tv") || u.contains("kick.com")) {
            "b[height<=$h]/b/bv*[height<=$h]+ba"
        } else {
            "bv*[height<=$h]+ba/b[height<=$h]/b"
        }
    }

    private fun runYtDlp(item: Item, dir: File, url: String, prefix: String, fromStart: Boolean) {
        val req = YoutubeDLRequest(url)
        req.addOption("-f", formatFor(url, item.height, item.live))
        req.addOption("--hls-use-mpegts")
        req.addOption("--restrict-filenames")
        req.addOption("--no-playlist")
        req.addOption("--continue")
        if (fromStart) req.addOption("--live-from-start")
        AppLog.add(item.id, "yt-dlp: $url | live-from-start=$fromStart")
        req.addOption("-o", dir.absolutePath + "/" + prefix + "%(title).60B.%(ext)s")

        YoutubeDL.getInstance().execute(req, item.id) { progress, _, line ->
            if (progress >= 0) item.percent = progress.coerceIn(0f, 100f)
            item.message = line
        }
    }

    private fun download(
        item: Item, dir: File, url: String, prefix: String, fromStart: Boolean = false
    ) {
        try {
            runYtDlp(item, dir, url, prefix, fromStart)
        } catch (e: Exception) {
            val m = e.message ?: ""
            val oldYtDlp = request == null &&
                (m.contains("Precondition", true) || m.contains("HTTP Error 400", true))
            if (oldYtDlp) {
                item.message = "yt-dlp purana lag raha hai. Update karke dobara koshish ho rahi hai..."
                updating = true
                updateMsg = doUpdate()
                updating = false
                runYtDlp(item, dir, url, prefix, fromStart)
            } else {
                throw e
            }
        }
    }

    private fun process(item: Item) {
        val dir = tmpDir()

        if (item.stopOnStart) {
            item.stopOnStart = false
            finishStop(item, dir, null)
            return
        }

        if (item.live && item.fromStart && item.catchup == 0) {
            item.status = Status.DOWNLOADING
            item.message = "Stream ka VOD dhundha ja raha hai..."
            Store.save()
            val vid = findLiveVod(item)
            if (vid != null) {
                item.vodId = vid
                item.catchup = 1
                item.seg = 1
            } else {
                item.fromStart = false
                item.startNote = "Chalta hua VOD nahi mila (streamer ne past broadcasts band kiye ho sakte hain, ya Twitch link nahi). Isliye abhi se record ho rahi hai."
                AppLog.add(item.id, item.startNote)
            }
            Store.save()
        }

        val catching = item.live && item.fromStart && item.catchup == 1
        if (item.live && !catching) item.seg = item.seg + 1
        item.segCut = if (!item.live || catching) item.partNo else 0
        item.status = Status.DOWNLOADING
        item.message = ""
        Store.save()

        AppLog.add(
            item.id,
            "Download shuru: seg=${item.seg} catchup=${item.catchup} partNo=${item.partNo} | " +
                "khali jagah=${freeMb()} MB"
        )
        val watcher = startWatcher(item, dir)
        val cutter = startCutter(item, dir)
        try {
            if (catching) {
                AppLog.add(item.id, "Shuru se download: VOD ${item.vodId}")
                download(item, dir, "https://www.twitch.tv/videos/" + item.vodId, item.id + "_s1_", true)

                if (request == null) {
                    if (item.partMin > 0) {
                        synchronized(cutLock) {
                            if (flushLocked(item, dir)) {
                                dir.listFiles { f -> f.isFile && f.name.startsWith(item.id + "_s1_") }
                                    ?.forEach { it.delete() }
                            }
                            item.segCut = 0
                            item.catchup = 2
                            item.seg = 2
                        }
                    } else {
                        item.catchup = 2
                        item.seg = 2
                    }
                    Store.save()
                    AppLog.add(item.id, "VOD ka hissa mukammal. Ab live ke sath chal rahi hai.")
                    try {
                        download(item, dir, liveUrl(item), item.id + "_s2_")
                    } catch (e: Exception) {
                        val m = e.message ?: ""
                        val offline = request == null &&
                            (m.contains("not currently live", true) || m.contains("offline", true))
                        if (offline) {
                            AppLog.add(item.id, "Stream khatam ho chuki hai. Save kiya ja raha hai.")
                        } else {
                            throw e
                        }
                    }
                }
            } else {
                val prefix = if (item.live) item.id + "_s" + item.seg + "_" else item.id + "_"
                download(item, dir, item.url, prefix)
            }
        } catch (e: Exception) {
            if (request == null) {
                watcher.interrupt()
                cutter?.interrupt()
                item.status = Status.FAILED
                item.message = (e.message ?: e.toString()).takeLast(1500)
                AppLog.add(item.id, "yt-dlp ERROR: " + (e.message ?: e.toString()))
                Store.save()
                return
            }
        }
        watcher.interrupt()
        cutter?.interrupt()

        when (request) {
            "pause" -> {
                item.status = Status.PAUSED
                val resumableFile = !item.live || (item.fromStart && item.catchup == 1)
                item.message = if (item.live && item.catchup == 1) {
                    "Pause hai. Resume se VOD ka hissa wahin se chale ga."
                } else if (item.live) {
                    "Live ruki hai. Resume se naya hissa shuru hoga (beech ka hissa wapas nahi aata)."
                } else {
                    "Pause hai. Resume dabane par wahin se chale ga."
                }
                if (item.partMin > 0 && !resumableFile) {
                    if (flushTail(item, dir)) {
                        dir.listFiles { f ->
                            f.isFile && f.name.startsWith(item.id + "_s" + item.seg + "_")
                        }?.forEach { it.delete() }
                    }
                }
                Store.save()
            }
            "stop" -> finishStop(item, dir, null)
            "limit" -> {
                item.status = Status.LIMIT_REACHED
                item.message = "Size limit poori ho gayi. Save ho raha hai..."
                Store.save()
                finishStop(item, dir, "Size limit par kaati gayi.")
            }
            else -> {
                if (item.partMin > 0) {
                    finishParts(item, dir, null)
                } else if (item.live) {
                    finishLive(item, dir, null)
                } else {
                    finishNormal(item, dir)
                }
            }
        }
    }

    // ---------- Khatam hone par ----------

    private fun pickSource(dir: File, id: String): File? =
        dir.listFiles { f ->
            f.isFile && f.name.startsWith(id) &&
                !f.name.endsWith(".part") &&
                !f.name.endsWith(".ytdl") &&
                !f.name.endsWith(".temp") &&
                !f.name.endsWith("_out.mp4") &&
                !streamPart.matches(f.name)
        }?.maxByOrNull { it.length() }

    private fun finishParts(item: Item, dir: File, note: String?) {
        item.status = Status.CONVERTING
        item.message = "Aakhri hissa kaata ja raha hai..."
        Store.save()
        Notif.update(appCtx, "Aakhri hissa kaata ja raha hai...")

        if (!item.live || (item.fromStart && item.catchup == 1)) item.segCut = item.partNo
        val ok = flushTail(item, dir)
        val made = PartStore.parts.count { it.itemId == item.id }
        val head = if (note != null) "$note " else ""

        if (!ok) {
            item.status = Status.FAILED
            item.message = head + "Aakhri hissa nahi kat saka (Log dekhen). Ab tak $made parts ban chuke hain."
            Store.save()
            return
        }
        dir.listFiles { f -> f.isFile && f.name.startsWith(item.id) }?.forEach { it.delete() }
        item.percent = 100f
        if (made == 0) {
            item.status = Status.STOPPED
            item.message = head + "Abhi tak kuch download nahi hua."
        } else {
            item.status = Status.DONE
            item.message = head + "Download mukammal. Kul $made parts bane, Parts section mein process ho rahe hain."
        }
        Store.save()
    }

    private fun finishNormal(item: Item, dir: File) {
        val src = pickSource(dir, item.id)
        if (src == null) {
            val names = dir.listFiles { f -> f.isFile && f.name.startsWith(item.id) }
                ?.joinToString("\n") { it.name + " (" + it.length() + " bytes)" } ?: "(kuch nahi)"
            item.status = Status.FAILED
            item.message = "Download hui file nahi mili. Folder mein:\n$names"
            AppLog.add(item.id, item.message)
            Store.save()
            return
        }
        convertAndSave(
            item, dir, listOf("-i", src.absolutePath), src.nameWithoutExtension, src.name, null
        )
    }

    private fun finishStop(item: Item, dir: File, note: String?) {
        if (item.partMin > 0) {
            finishParts(item, dir, note)
            return
        }
        if (item.live) {
            finishLive(item, dir, note)
            return
        }
        val doneNote = note ?: "Adhoori video."

        val src = pickSource(dir, item.id)
        if (src != null) {
            convertAndSave(
                item, dir, listOf("-i", src.absolutePath), src.nameWithoutExtension, src.name, doneNote
            )
            return
        }

        val parts = (dir.listFiles { f ->
            f.isFile && f.name.startsWith(item.id) && f.name.endsWith(".part") &&
                !f.name.contains("-Frag") && f.length() > 0
        }?.toList() ?: emptyList()).sortedBy { it.name }

        if (parts.isEmpty()) {
            item.status = Status.STOPPED
            item.message = "Abhi tak kuch download nahi hua."
            Store.save()
            return
        }

        val inputs = parts.take(2)
        val base = inputs[0].name
            .removeSuffix(".part")
            .substringBeforeLast('.')
            .replace(Regex("\\.f[^.]+$"), "")
        val pre = mutableListOf<String>()
        for (f in inputs) {
            pre += listOf("-i", f.absolutePath)
        }
        convertAndSave(item, dir, pre, base, inputs.joinToString(", ") { it.name }, doneNote)
    }

    private fun finishLive(item: Item, dir: File, note: String?) {
        val sources = ArrayList<File>()
        for (n in 1..item.seg) {
            val prefix = item.id + "_s" + n + "_"
            val files = dir.listFiles { f ->
                f.isFile && f.name.startsWith(prefix) && !f.name.contains("-Frag") &&
                    !f.name.endsWith(".ytdl") &&
                    !f.name.endsWith(".temp") &&
                    !f.name.endsWith("_out.mp4") &&
                    !streamPart.matches(f.name) &&
                    f.length() > 0
            }?.toList() ?: emptyList()

            val finals = files.filter { !it.name.endsWith(".part") }
            val chosen = finals.maxByOrNull { it.length() } ?: files.maxByOrNull { it.length() }
            if (chosen != null) {
                if (chosen.name.endsWith(".part")) {
                    val ts = File(dir, chosen.name.removeSuffix(".part") + ".ts")
                    chosen.copyTo(ts, overwrite = true)
                    sources.add(ts)
                } else {
                    sources.add(chosen)
                }
            }
        }

        if (sources.isEmpty()) {
            item.status = Status.STOPPED
            item.message = "Abhi tak kuch record nahi hua."
            Store.save()
            return
        }

        val title = sources[0].name.replace(idPrefix, "").replace(extTail, "")
        val base = item.id + "_" + title
        val pre: List<String>
        if (sources.size == 1) {
            pre = listOf("-i", sources[0].absolutePath)
        } else {
            val list = File(dir, item.id + "_list.txt")
            list.writeText(sources.joinToString("\n") { "file '" + it.absolutePath + "'" })
            pre = listOf("-f", "concat", "-safe", "0", "-i", list.absolutePath)
        }
        val liveNote = note
            ?: (if (item.startNote.isNotBlank()) item.startNote else null)
            ?: (if (sources.size > 1) "Live ke ${sources.size} hisse jore gaye." else null)
        convertAndSave(item, dir, pre, base, sources.joinToString(", ") { it.name }, liveNote)
    }

    // ---------- Convert aur save (poori file) ----------

    private fun bitrateName(b: Int): String =
        when (b) {
            1 -> "Medium (~2.5 Mbps)"
            2 -> "Low (~1 Mbps)"
            else -> "Original"
        }

    private fun convertAndSave(
        item: Item, dir: File, pre: List<String>, base: String, desc: String, note: String?
    ) {
        item.status = Status.CONVERTING
        item.percent = 0f
        item.message = if (item.bitrate > 0) {
            "Encode shuru: ${bitrateName(item.bitrate)}..."
        } else {
            "MP4 ban rahi hai..."
        }
        Store.save()
        Notif.update(appCtx, item.message)
        AppLog.add(
            item.id,
            "Convert shuru: $desc | bitrate=${bitrateName(item.bitrate)} | khali jagah=${freeMb()} MB"
        )

        val out = File(dir, base + "_out.mp4")
        try {
            if (!runFfmpeg(item, pre, out)) {
                item.status = Status.FAILED
                item.message = "Files: $desc\n" + item.message
                Store.save()
                return
            }
            val finalName = out.name.removePrefix(item.id + "_").removeSuffix("_out.mp4") + ".mp4"
            val where = saveToMovies(out, finalName)
            item.title = finalName.removeSuffix(".mp4")
            val notes = listOfNotNull(note, item.convNote.ifBlank { null })
            item.message = if (notes.isNotEmpty()) notes.joinToString(" ") + " " + where else where
            item.percent = 100f
            item.status = Status.DONE
            dir.listFiles { f -> f.isFile && f.name.startsWith(item.id) }?.forEach { it.delete() }
        } catch (e: Exception) {
            item.status = Status.FAILED
            item.message = (e.message ?: e.toString()).takeLast(1500)
            AppLog.add(item.id, "Save/convert ERROR: " + (e.message ?: e.toString()))
        }
        Store.save()
    }

    private fun runFfmpeg(item: Item, pre: List<String>, out: File): Boolean {
        cancelEnc = false
        item.convNote = ""

        if (item.bitrate > 0) {
            if (out.exists()) out.delete()
            if (ffmpegOnce(item, pre, out, false, item.bitrate)) return true
            item.convNote = if (cancelEnc) {
                "Encode chhor diya, original quality mein save hui."
            } else {
                "Re-encode fail hua, original quality mein save hui."
            }
            AppLog.add(item.id, item.convNote)
            cancelEnc = false
            item.percent = 0f
            item.message = "Original quality mein convert ho raha hai..."
        }

        for (adts in listOf(true, false)) {
            if (out.exists()) out.delete()
            if (ffmpegOnce(item, pre, out, adts, 0)) return true
        }
        return false
    }

    private fun ffmpegOnce(
        item: Item, pre: List<String>, out: File, adts: Boolean, bitrate: Int
    ): Boolean {
        val args = mutableListOf("-y")
        args += pre
        val nIn = pre.count { it == "-i" }
        for (i in 0 until nIn) {
            args += listOf("-map", "$i:v?", "-map", "$i:a?")
        }
        if (nIn > 1) args += "-shortest"
        args += "-dn"
        if (bitrate == 0) {
            args += listOf("-c", "copy")
            if (adts) args += listOf("-bsf:a", "aac_adtstoasc")
        } else {
            val vb = if (bitrate == 1) "2500k" else "1000k"
            val buf = if (bitrate == 1) "5000k" else "2000k"
            val ab = if (bitrate == 1) "128k" else "96k"
            args += listOf(
                "-c:v", "libx264", "-preset", "veryfast",
                "-b:v", vb, "-maxrate", vb, "-bufsize", buf,
                "-pix_fmt", "yuv420p",
                "-c:a", "aac", "-b:a", ab
            )
        }
        args += listOf("-movflags", "+faststart", out.absolutePath)

        var durSec = 0.0
        var lastPct = -1
        val (code, tail) = ffRun(
            args,
            2500,
            { line ->
                if (durSec == 0.0) {
                    val d = reDur.find(line)
                    if (d != null) {
                        durSec = d.groupValues[1].toDouble() * 3600 +
                            d.groupValues[2].toDouble() * 60 +
                            d.groupValues[3].toDouble()
                    }
                }
                if (bitrate > 0 && durSec > 0.0) {
                    val mt = reTime.find(line)
                    if (mt != null) {
                        val t = mt.groupValues[1].toDouble() * 3600 +
                            mt.groupValues[2].toDouble() * 60 +
                            mt.groupValues[3].toDouble()
                        val pct = (t / durSec * 100.0).coerceIn(0.0, 100.0)
                        val sp = reSpeed.find(line)?.groupValues?.get(1) ?: "?"
                        item.percent = pct.toFloat()
                        item.message = "Encode: ${pct.toInt()}% (speed ${sp}x)"
                        if (pct.toInt() != lastPct) {
                            lastPct = pct.toInt()
                            Notif.update(appCtx, "Encode: $lastPct% (speed ${sp}x)")
                        }
                    }
                }
            },
            { pr -> ffProcess = pr }
        )
        ffProcess = null
        AppLog.add(
            item.id,
            "ffmpeg bitrate=$bitrate adts=$adts exit=$code\nCMD: " + args.joinToString(" ") +
                "\nOUT: " + tail
        )
        if (code != 0) item.message = "ffmpeg error ($code): " + tail.takeLast(900)
        return code == 0 && out.exists() && out.length() > 0
    }

    private fun saveToMovies(file: File, name: String): String {
        val folder = Prefs.safeFolder()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + folder)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = appCtx.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Movies mein file nahi ban saki")
            resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "Save ho gayi: Movies/$folder/$name"
        } else {
            val dest = File(appCtx.getExternalFilesDir(null) ?: appCtx.filesDir, name)
            file.copyTo(dest, overwrite = true)
            return "Save ho gayi: " + dest.absolutePath
        }
    }

    // ---------- yt-dlp update ----------

    private fun doUpdate(): String {
        return try {
            val r = YoutubeDL.getInstance()
                .updateYoutubeDL(appCtx, YoutubeDL.UpdateChannel.NIGHTLY)
            val v = YoutubeDL.getInstance().version(appCtx)
            ytVersion = v.toString()
            appCtx.getSharedPreferences("vg", Context.MODE_PRIVATE)
                .edit().putLong("lastUpdate", System.currentTimeMillis()).apply()
            when (r) {
                YoutubeDL.UpdateStatus.DONE -> "Update ho gaya. Version: $v"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Pehle se naya hai. Version: $v"
                else -> "Version: $v"
            }
        } catch (e: Exception) {
            "Update fail: " + (e.message ?: e.toString()).takeLast(200)
        }
    }

    fun updateYtDlp(ctx: Context) {
        if (updating) return
        updating = true
        updateMsg = "Update ho raha hai..."
        Thread {
            updateMsg = doUpdate()
            updating = false
        }.start()
    }
}
