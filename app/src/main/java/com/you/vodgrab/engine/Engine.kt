package com.you.vodgrab.engine

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.you.vodgrab.data.Item
import com.you.vodgrab.data.Status
import com.you.vodgrab.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

object Engine {
    var ready by mutableStateOf(false)
    var initError by mutableStateOf<String?>(null)
    var updating by mutableStateOf(false)
    var updateMsg by mutableStateOf("")

    private lateinit var appCtx: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val streamPart = Regex(".*\\.f[0-9]+\\..*")

    @Volatile private var active: Item? = null
    @Volatile private var request: String? = null
    @Volatile private var ffProcess: Process? = null

    // ---------- Shuruaat ----------

    fun init(app: Application) {
        appCtx = app.applicationContext
        Store.load(app)
        for (it in Store.items.toList()) {
            if (it.status == Status.DOWNLOADING || it.status == Status.CONVERTING) {
                it.status = Status.PAUSED
                it.message = "App band ho gayi thi. Resume dabayen, wahin se chale ga."
            }
        }
        Store.save()
        Thread {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)

                val prefs = appCtx.getSharedPreferences("vg", Context.MODE_PRIVATE)
                val last = prefs.getLong("lastUpdate", 0L)
                if (System.currentTimeMillis() - last > 12 * 3600 * 1000L) {
                    updating = true
                    updateMsg = "yt-dlp update ho raha hai..."
                    updateMsg = doUpdate()
                    updating = false
                }

                ready = true
                pump()
            } catch (e: Exception) {
                updating = false
                initError = e.message ?: e.toString()
            }
        }.start()
    }

    // ---------- Buttons ke kaam ----------

    fun add(url: String, height: Int) {
        val item = Item(id = "vg_" + System.currentTimeMillis(), url = url, height = height)
        Store.items.add(0, item)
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

    fun remove(item: Item) {
        if (item.status == Status.DOWNLOADING || item.status == Status.CONVERTING) return
        scope.launch {
            tmpDir().listFiles { f -> f.name.startsWith(item.id) }?.forEach { it.delete() }
        }
        Store.items.remove(item)
        Store.save()
    }

    private fun killDownload(item: Item) {
        try {
            YoutubeDL.getInstance().destroyProcessById(item.id)
        } catch (_: Exception) {
        }
    }

    // ---------- Queue ----------

    @Synchronized
    private fun pump() {
        if (!ready || active != null) return
        val next = Store.items.lastOrNull { it.status == Status.QUEUED } ?: return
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

    // ---------- Download ----------

    private fun formatFor(url: String, h: Int): String {
        val u = url.lowercase()
        return if (u.contains("twitch.tv") || u.contains("kick.com")) {
            "b[height<=$h]/b/bv*[height<=$h]+ba"
        } else {
            "bv*[height<=$h]+ba/b[height<=$h]/b"
        }
    }

    private fun runYtDlp(item: Item, dir: File) {
        val req = YoutubeDLRequest(item.url)
        req.addOption("-f", formatFor(item.url, item.height))
        req.addOption("--hls-use-mpegts")
        req.addOption("--restrict-filenames")
        req.addOption("--no-playlist")
        req.addOption("--continue")
        req.addOption("-o", dir.absolutePath + "/" + item.id + "_%(title).60B.%(ext)s")

        YoutubeDL.getInstance().execute(req, item.id) { progress, _, line ->
            if (progress >= 0) item.percent = progress.coerceIn(0f, 100f)
            item.message = line
        }
    }

    private fun process(item: Item) {
        val dir = tmpDir()

        if (item.stopOnStart) {
            item.stopOnStart = false
            finishStop(item, dir)
            return
        }

        item.status = Status.DOWNLOADING
        item.message = ""
        Store.save()

        try {
            try {
                runYtDlp(item, dir)
            } catch (e: Exception) {
                val m = e.message ?: ""
                val oldYtDlp = request == null &&
                    (m.contains("Precondition", true) || m.contains("HTTP Error 400", true))
                if (oldYtDlp) {
                    item.message = "yt-dlp purana lag raha hai. Update karke dobara koshish ho rahi hai..."
                    updating = true
                    updateMsg = doUpdate()
                    updating = false
                    runYtDlp(item, dir)
                } else {
                    throw e
                }
            }
        } catch (e: Exception) {
            if (request == null) {
                item.status = Status.FAILED
                item.message = (e.message ?: e.toString()).takeLast(400)
                Store.save()
                return
            }
        }

        when (request) {
            "pause" -> {
                item.status = Status.PAUSED
                item.message = "Pause hai. Resume dabane par wahin se chale ga."
                Store.save()
            }
            "stop" -> finishStop(item, dir)
            else -> finishNormal(item, dir)
        }
    }

    private fun pickSource(dir: File, id: String): File? =
        dir.listFiles { f ->
            f.name.startsWith(id) &&
                !f.name.endsWith(".part") &&
                !f.name.endsWith(".ytdl") &&
                !f.name.endsWith(".temp") &&
                !f.name.endsWith("_out.mp4") &&
                !streamPart.matches(f.name)
        }?.maxByOrNull { it.length() }

    private fun finishNormal(item: Item, dir: File) {
        val src = pickSource(dir, item.id)
        if (src == null) {
            item.status = Status.FAILED
            item.message = "Download hui file nahi mili."
            Store.save()
            return
        }
        convertAndSave(item, dir, listOf(src), src.nameWithoutExtension, false)
    }

    private fun finishStop(item: Item, dir: File) {
        val src = pickSource(dir, item.id)
        if (src != null) {
            convertAndSave(item, dir, listOf(src), src.nameWithoutExtension, true)
            return
        }

        val parts = (dir.listFiles { f ->
            f.name.startsWith(item.id) && f.name.endsWith(".part") && f.length() > 0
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
        convertAndSave(item, dir, inputs, base, true)
    }

    // ---------- Convert aur save ----------

    private fun convertAndSave(
        item: Item, dir: File, inputs: List<File>, base: String, partial: Boolean
    ) {
        item.status = Status.CONVERTING
        item.message = "MP4 ban rahi hai..."
        Store.save()

        val out = File(dir, base + "_out.mp4")
        try {
            if (!runFfmpeg(item, inputs, out)) {
                item.status = Status.FAILED
                item.message = "Files: " + inputs.joinToString(", ") { it.name } +
                    "\n" + item.message
                Store.save()
                return
            }
            val finalName = out.name.removePrefix(item.id + "_").removeSuffix("_out.mp4") + ".mp4"
            val where = saveToMovies(out, finalName)
            item.title = finalName.removeSuffix(".mp4")
            item.message = if (partial) "Adhoori video. $where" else where
            item.percent = 100f
            item.status = Status.DONE
            dir.listFiles { f -> f.name.startsWith(item.id) }?.forEach { it.delete() }
        } catch (e: Exception) {
            item.status = Status.FAILED
            item.message = (e.message ?: e.toString()).takeLast(300)
        }
        Store.save()
    }

    private fun runFfmpeg(item: Item, inputs: List<File>, out: File): Boolean {
        // Pehle aac fix ke sath, na chale to uske baghair
        for (adts in listOf(true, false)) {
            if (out.exists()) out.delete()
            if (ffmpegOnce(item, inputs, out, adts)) return true
        }
        return false
    }

    private fun ffmpegOnce(item: Item, inputs: List<File>, out: File, adts: Boolean): Boolean {
        val bin = File(appCtx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!bin.exists()) {
            item.message = "ffmpeg file nahi mili: ${bin.absolutePath}"
            return false
        }
        val pkgs = File(appCtx.noBackupFilesDir, "youtubedl-android/packages")
        val ld = listOf(
            File(pkgs, "python/usr/lib"),
            File(pkgs, "ffmpeg/usr/lib"),
            File(appCtx.applicationInfo.nativeLibraryDir)
        ).joinToString(":") { it.absolutePath }

        val cmd = mutableListOf(bin.absolutePath, "-y")
        for (f in inputs) {
            cmd += listOf("-i", f.absolutePath)
        }
        if (inputs.size > 1) {
            cmd += listOf("-map", "0", "-map", "1", "-shortest")
        }
        cmd += listOf("-c", "copy")
        if (adts) cmd += listOf("-bsf:a", "aac_adtstoasc")
        cmd += listOf("-movflags", "+faststart", out.absolutePath)

        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = ld
        val p = pb.start()
        ffProcess = p
        val tail = StringBuilder()
        p.inputStream.bufferedReader().forEachLine { line ->
            tail.append(line).append('\n')
            if (tail.length > 600) tail.delete(0, tail.length - 600)
        }
        val code = p.waitFor()
        ffProcess = null
        if (code != 0) item.message = "ffmpeg error ($code): " + tail.toString().takeLast(350)
        return code == 0 && out.exists() && out.length() > 0
    }

    private fun saveToMovies(file: File, name: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/VodGrab")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = appCtx.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Movies mein file nahi ban saki")
            resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "Save ho gayi: Movies/VodGrab/$name"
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
