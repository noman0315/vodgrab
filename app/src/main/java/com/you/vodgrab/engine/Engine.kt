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
import com.you.vodgrab.data.Kind
import com.you.vodgrab.data.Link
import com.you.vodgrab.data.PStatus
import com.you.vodgrab.data.Part
import com.you.vodgrab.data.PartStore
import com.you.vodgrab.data.Prefs
import com.you.vodgrab.data.Site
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
    private const val MARGIN = 8L * 1048576L

    @Volatile private var active: Item? = null
    @Volatile private var request: String? = null
    @Volatile private var partProc: Process? = null
    @Volatile private var serviceOn = false
    @Volatile private var cancelPartEnc = false
    @Volatile private var workerRunning = false

    // ---------- Startup ----------

    fun init(app: Application) {
        appCtx = app.applicationContext
        AppLog.init(appCtx)
        Prefs.init(appCtx)
        Store.load(app)
        PartStore.load(app)
        for (it in Store.items.toList()) {
            if (it.status == Status.DOWNLOADING || it.status == Status.CONVERTING) {
                it.status = Status.PAUSED
                it.message = "The app was closed. Press Resume or Stop & Save."
            }
        }
        Store.save()
        for (p in PartStore.parts.toList()) {
            if (p.status == PStatus.PROCESSING) {
                p.status = PStatus.QUEUED
                p.message = "The app was closed. Processing will restart."
            }
        }
        PartStore.save()
        autoClean()
        Thread {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)

                val prefs = appCtx.getSharedPreferences("vg", Context.MODE_PRIVATE)
                val last = prefs.getLong("lastUpdate", 0L)
                if (Prefs.autoUpdate && System.currentTimeMillis() - last > 12 * 3600 * 1000L) {
                    updating = true
                    updateMsg = "Updating yt-dlp..."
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

    // ---------- Button actions ----------

    fun add(
        url: String, height: Int, bitrate: Int,
        partMode: Int, partSize: Int, fromStart: Boolean
    ): Boolean {
        val info = Link.parse(url)
        if (info.kind == Kind.UNKNOWN || partSize <= 0) return false
        val live = info.kind == Kind.LIVE
        val item = Item(
            id = "vg_" + System.currentTimeMillis(),
            url = url.trim(),
            height = height,
            live = live,
            bitrate = bitrate,
            partMode = partMode,
            partSize = partSize,
            fromStart = fromStart && live && info.site == Site.TWITCH
        )
        Store.items.add(0, item)
        AppLog.add(
            item.id,
            "New item: ${item.url} | ${info.site} ${info.kind} | ${height}p | bitrate=$bitrate | " +
                "partMode=$partMode partSize=$partSize | fromStart=${item.fromStart}"
        )
        Store.save()
        pump()
        return true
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

    fun remove(item: Item) {
        if (item.status == Status.DOWNLOADING || item.status == Status.CONVERTING) return
        scope.launch {
            tmpDir().listFiles { f -> f.isFile && f.name.startsWith(item.id) }?.forEach { it.delete() }
        }
        Store.items.remove(item)
        Store.save()
    }

    // ---------- Part buttons ----------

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

    // ---------- Storage and automatic cleanup ----------

    fun storageInfo(): String {
        var tmp = 0L
        tmpDir().listFiles()?.forEach { if (it.isFile) tmp += it.length() }
        partsDir().listFiles()?.forEach { tmp += it.length() }
        return "Free space: ${freeMb()} MB | Temp files: ${tmp / 1048576L} MB"
    }

    // Deletes temp files that are no longer needed. Returns freed bytes, or -1 if a download is running.
    @Synchronized
    fun autoClean(): Long {
        if (active != null) return -1L
        var freed = 0L

        val keepItems = Store.items
            .filter {
                it.status == Status.QUEUED || it.status == Status.DOWNLOADING ||
                    it.status == Status.PAUSED || it.status == Status.FAILED
            }
            .map { it.id }
        tmpDir().listFiles()?.forEach { f ->
            if (f.isFile && keepItems.none { f.name.startsWith(it) }) {
                freed += f.length()
                f.delete()
            }
        }

        val keepParts = PartStore.parts.filter { it.status != PStatus.DONE }.map { it.id }
        partsDir().listFiles()?.forEach { f ->
            if (keepParts.none { f.name.startsWith(it) }) {
                freed += f.length()
                f.delete()
            }
        }
        return freed
    }

    fun cleanTemp(): String {
        val freed = autoClean()
        return if (freed < 0) {
            "A download is running. Temp files are cleaned automatically when it finishes."
        } else {
            "Temp cleaned: ${freed / 1048576L} MB freed"
        }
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
                autoClean()
                pump()
            }
        }
    }

    private fun tmpDir(): File =
        File(appCtx.getExternalFilesDir(null) ?: appCtx.filesDir, "tmp").apply { mkdirs() }

    private fun partsDir(): File = File(tmpDir(), "parts").apply { mkdirs() }

    private fun freeMb(): Long =
        (appCtx.getExternalFilesDir(null)?.usableSpace ?: 0L) / 1048576L

    // ---------- ffmpeg helpers ----------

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
        if (!bin.exists()) return Pair(-1, "ffmpeg binary not found: " + bin.absolutePath)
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

    // ---------- Progress watcher ----------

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
                        "LIVE recording: ${item.sizeMb} MB (parts: ${item.partNo})"
                    } else {
                        "Downloading: ${item.percent.toInt()}% (${item.sizeMb} MB, parts: ${item.partNo})"
                    }
                    Notif.update(appCtx, text)
                    Thread.sleep(2000)
                }
            } catch (_: InterruptedException) {
            }
        }
        t.isDaemon = true
        t.start()
        return t
    }

    // ---------- Cutting parts ----------

    private fun titleOf(src: File): String =
        src.name.replace(idPrefix, "").replace(extTail, "")

    // The file that is being downloaded (or was just downloaded) for this item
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

    private fun remainingBytes(src: File, dur: Double, item: Item): Long {
        if (dur <= 0.0) return 0L
        val frac = ((dur - item.cutSec) / dur).coerceIn(0.0, 1.0)
        return (src.length() * frac).toLong()
    }

    // Cuts one piece out of src, starting at item.cutSec. Returns the seconds it covers, or null on failure.
    private fun cutOut(item: Item, src: File, lenSec: Long, maxBytes: Long): Double? {
        val no = item.partNo + 1
        val id = item.id + "_p" + String.format(Locale.US, "%03d", no)
        val out = File(partsDir(), "$id.mkv")

        val args = mutableListOf("-y")
        if (item.cutSec > 0.0) args += listOf("-ss", String.format(Locale.US, "%.3f", item.cutSec))
        args += listOf("-i", src.absolutePath)
        if (lenSec > 0) args += listOf("-t", lenSec.toString())
        args += listOf("-map", "0:v?", "-map", "0:a?", "-dn", "-c", "copy")
        if (maxBytes > 0) args += listOf("-fs", maxBytes.toString())
        args += listOf("-f", "matroska", out.absolutePath)

        val (code, tail) = ffRun(args)
        AppLog.add(
            item.id,
            "Part $no cut: start=${item.cutSec}s len=${lenSec}s maxBytes=$maxBytes exit=$code"
        )
        if (code != 0 || !out.exists() || out.length() == 0L) {
            AppLog.add(item.id, "Part $no cut FAILED:\n" + tail.takeLast(700))
            out.delete()
            return null
        }

        var adv = lenSec.toDouble()
        if (lenSec == 0L) {
            adv = probeDur(out)
            if (adv <= 0.0 && maxBytes > 0) {
                val srcDur = probeDur(src)
                if (srcDur > 0.0 && src.length() > 0) {
                    adv = maxBytes.toDouble() * srcDur / src.length().toDouble()
                }
            }
            if (adv <= 0.0) {
                AppLog.add(item.id, "Part $no: could not measure the part length.")
                out.delete()
                return null
            }
        }

        val title = titleOf(src)
        val name = title + "_Part" + String.format(Locale.US, "%03d", no)
        item.partNo = no
        item.title = title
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
        return adv
    }

    // Cuts every full part that is already available. Returns false if a cut failed.
    private fun cutFull(item: Item, src: File, finalPass: Boolean): Boolean {
        while (true) {
            val dur = probeDur(src)
            if (dur <= 0.0) return !finalPass
            if (item.partMode == 1) {
                val n = item.partSize * 60L
                if (dur < item.cutSec + n + 4.0) return true
                val adv = cutOut(item, src, n, 0L) ?: return false
                item.cutSec += adv
            } else {
                val s = item.partSize * 1048576L
                if (remainingBytes(src, dur, item) < s + MARGIN) return true
                val adv = cutOut(item, src, 0L, s) ?: return false
                if (adv < 1.0) return false
                item.cutSec += adv
            }
            Store.save()
        }
    }

    private fun cutReadyLocked(item: Item, dir: File) {
        val src = growingSource(item, dir) ?: return
        cutFull(item, src, false)
    }

    // Cuts all remaining parts, including the last short one. Returns false on failure.
    private fun flushLocked(item: Item, dir: File): Boolean {
        val src = growingSource(item, dir) ?: return true
        val dur = probeDur(src)
        if (dur <= 0.0) {
            AppLog.add(item.id, "Flush: could not read the duration of ${src.name}")
            return false
        }
        if (!cutFull(item, src, true)) return false
        if (dur - item.cutSec >= 3.0) {
            cutOut(item, src, 0L, 0L) ?: return false
            item.cutSec = dur
            Store.save()
        }
        return true
    }

    private fun flushTail(item: Item, dir: File): Boolean =
        synchronized(cutLock) { flushLocked(item, dir) }

    private fun startCutter(item: Item, dir: File): Thread {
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

    // ---------- Parts: local processing (separate worker) ----------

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
            autoClean()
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
        p.message = "Starting..."
        PartStore.save()

        val src = File(p.file)
        if (!src.exists()) {
            p.status = PStatus.FAILED
            p.message = "The cut file is missing: " + p.file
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
                        "Encoding cancelled, saved in original quality. "
                    } else {
                        "Encoding failed, saved in original quality. "
                    }
                    cancelPartEnc = false
                    p.percent = 0f
                    p.message = "Saving in original quality..."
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
                out.delete()
                p.status = PStatus.FAILED
                PartStore.save()
                return
            }
            val where = saveToMovies(out, p.name + ".mp4")
            p.message = note + where
            p.percent = 100f
            p.status = PStatus.DONE
            // Temp files are deleted automatically
            src.delete()
            out.delete()
            AppLog.add(p.itemId, "Part ${p.no} saved: ${p.name}")
        } catch (e: Exception) {
            out.delete()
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
                        p.message = "Processing: ${pct.toInt()}% (speed ${sp}x)"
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

    // ---------- Twitch: find the VOD of a running stream ----------

    private fun findLiveVod(item: Item): String? {
        val login = Regex("twitch\\.tv/([A-Za-z0-9_]+)").find(item.url)?.groupValues?.get(1)
        if (login == null || login.equals("videos", true)) {
            AppLog.add(item.id, "VOD lookup: not a Twitch channel link.")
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
                "VOD lookup ($chan)\nResult: " + (line ?: "(nothing)\n" + r.out.takeLast(500))
            )
            if (line == null) return null
            val parts = line.split("|")
            if (parts.size >= 3 && parts[2].trim() == "is_live") {
                parts[1].trim().removePrefix("v")
            } else {
                null
            }
        } catch (e: Exception) {
            AppLog.add(item.id, "VOD lookup ERROR: " + (e.message ?: e.toString()).takeLast(800))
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

    private fun runYtDlp(item: Item, dir: File, url: String, prefix: String, fromStart: Boolean) {
        val h = item.height
        val req = YoutubeDLRequest(url)
        req.addOption("-f", "b[height<=$h]/b/bv*[height<=$h]+ba")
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

    private fun process(item: Item) {
        val dir = tmpDir()

        if (item.stopOnStart) {
            item.stopOnStart = false
            finishParts(item, dir)
            return
        }

        // Twitch live "from beginning": find the running VOD first
        if (item.live && item.fromStart && item.catchup == 0) {
            item.status = Status.DOWNLOADING
            item.message = "Looking for the VOD of this stream..."
            Store.save()
            val vid = findLiveVod(item)
            if (vid != null) {
                item.vodId = vid
                item.catchup = 1
                item.seg = 1
                item.cutSec = 0.0
            } else {
                item.fromStart = false
                item.startNote = "No running VOD was found (the streamer may have disabled past broadcasts). Recording from now instead."
                AppLog.add(item.id, item.startNote)
            }
            Store.save()
        }

        val catching = item.live && item.fromStart && item.catchup == 1

        // Live: leftovers of the previous segment (after a pause or app restart) become parts first
        if (item.live && !catching && item.seg > 0) {
            if (flushTail(item, dir)) {
                dir.listFiles { f -> f.isFile && f.name.startsWith(item.id + "_s" + item.seg + "_") }
                    ?.forEach { it.delete() }
            }
        }
        if (item.live && !catching) {
            item.seg = item.seg + 1
            item.cutSec = 0.0
        }

        item.status = Status.DOWNLOADING
        item.message = ""
        Store.save()

        AppLog.add(
            item.id,
            "Download started: seg=${item.seg} catchup=${item.catchup} partNo=${item.partNo} " +
                "cutSec=${item.cutSec} | free space=${freeMb()} MB"
        )
        val watcher = startWatcher(item, dir)
        val cutter = startCutter(item, dir)
        try {
            if (catching) {
                AppLog.add(item.id, "From beginning: VOD ${item.vodId}")
                runYtDlp(item, dir, "https://www.twitch.tv/videos/" + item.vodId, item.id + "_s1_", true)

                if (request == null) {
                    synchronized(cutLock) {
                        if (flushLocked(item, dir)) {
                            dir.listFiles { f -> f.isFile && f.name.startsWith(item.id + "_s1_") }
                                ?.forEach { it.delete() }
                        }
                        item.cutSec = 0.0
                        item.catchup = 2
                        item.seg = 2
                    }
                    Store.save()
                    AppLog.add(item.id, "VOD part finished. Continuing with the live stream.")
                    try {
                        runYtDlp(item, dir, liveUrl(item), item.id + "_s2_", false)
                    } catch (e: Exception) {
                        val m = e.message ?: ""
                        val offline = request == null &&
                            (m.contains("not currently live", true) || m.contains("offline", true))
                        if (offline) {
                            AppLog.add(item.id, "The stream has ended. Finishing.")
                        } else {
                            throw e
                        }
                    }
                }
            } else {
                val prefix = if (item.live) item.id + "_s" + item.seg + "_" else item.id + "_"
                runYtDlp(item, dir, item.url, prefix, false)
            }
        } catch (e: Exception) {
            if (request == null) {
                watcher.interrupt()
                cutter.interrupt()
                item.status = Status.FAILED
                item.message = (e.message ?: e.toString()).takeLast(1500)
                AppLog.add(item.id, "yt-dlp ERROR: " + (e.message ?: e.toString()))
                Store.save()
                return
            }
        }
        watcher.interrupt()
        cutter.interrupt()

        when (request) {
            "pause" -> {
                item.status = Status.PAUSED
                val sameFileOnResume = !item.live || (item.fromStart && item.catchup == 1)
                item.message = if (sameFileOnResume) {
                    "Paused. Resume continues from the same point."
                } else {
                    "Paused. Resume starts a new recording segment (the gap is not recoverable)."
                }
                if (!sameFileOnResume) {
                    if (flushTail(item, dir)) {
                        dir.listFiles { f ->
                            f.isFile && f.name.startsWith(item.id + "_s" + item.seg + "_")
                        }?.forEach { it.delete() }
                    }
                }
                Store.save()
            }
            else -> finishParts(item, dir)
        }
    }

    // ---------- Finish ----------

    private fun finishParts(item: Item, dir: File) {
        item.status = Status.CONVERTING
        item.message = "Cutting the last part..."
        Store.save()
        Notif.update(appCtx, "Cutting the last part...")

        val ok = flushTail(item, dir)
        val made = PartStore.parts.count { it.itemId == item.id }

        if (!ok) {
            item.status = Status.FAILED
            item.message = "Could not cut the last part (see the Log). $made parts were created so far."
            Store.save()
            return
        }

        // Temp files are deleted automatically
        dir.listFiles { f -> f.isFile && f.name.startsWith(item.id) }?.forEach { it.delete() }
        item.percent = 100f
        if (made == 0) {
            item.status = Status.STOPPED
            item.message = "Nothing was downloaded yet."
        } else {
            item.status = Status.DONE
            item.message = "Download finished. $made parts created. They are saved from the Parts section."
        }
        Store.save()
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
                ?: throw IllegalStateException("Could not create the file in Movies")
            resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "Saved: Movies/$folder/$name"
        } else {
            val dest = File(appCtx.getExternalFilesDir(null) ?: appCtx.filesDir, name)
            file.copyTo(dest, overwrite = true)
            return "Saved: " + dest.absolutePath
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
                YoutubeDL.UpdateStatus.DONE -> "Updated. Version: $v"
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Already up to date. Version: $v"
                else -> "Version: $v"
            }
        } catch (e: Exception) {
            "Update failed: " + (e.message ?: e.toString()).takeLast(200)
        }
    }

    fun updateYtDlp(ctx: Context) {
        if (updating) return
        updating = true
        updateMsg = "Updating..."
        Thread {
            updateMsg = doUpdate()
            updating = false
        }.start()
    }
}
