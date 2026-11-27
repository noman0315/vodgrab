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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class Phase { IDLE, DOWNLOADING, CONVERTING, DONE, FAILED, CANCELLED }

class DownloadState {
    var phase by mutableStateOf(Phase.IDLE)
    var percent by mutableStateOf(0f)
    var message by mutableStateOf("")
}

object Engine {
    var ready by mutableStateOf(false)
    var initError by mutableStateOf<String?>(null)
    val state = DownloadState()
        var updating by mutableStateOf(false)
    var updateMsg by mutableStateOf("")

    fun updateYtDlp(ctx: Context) {
        if (updating) return
        updating = true
        updateMsg = "Update ho raha hai..."
        Thread {
            try {
                val r = YoutubeDL.getInstance()
                    .updateYoutubeDL(ctx, YoutubeDL.UpdateChannel.NIGHTLY)
                val v = YoutubeDL.getInstance().version(ctx)
                updateMsg = when (r) {
                    YoutubeDL.UpdateStatus.DONE -> "Update ho gaya. Version: $v"
                    YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Pehle se naya hai. Version: $v"
                    else -> "Version: $v"
                }
            } catch (e: Exception) {
                updateMsg = "Update fail: " + (e.message ?: e.toString()).takeLast(200)
            }
            updating = false
        }.start()
    }

    @Volatile private var cancelled = false
    @Volatile private var currentId: String? = null
    @Volatile private var ffProcess: Process? = null

    fun init(app: Application) {
        Thread {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                ready = true
            } catch (e: Exception) {
                initError = e.message ?: e.toString()
            }
        }.start()
    }

    fun cancel() {
        cancelled = true
        currentId?.let {
            try { YoutubeDL.getInstance().destroyProcessById(it) } catch (_: Exception) {}
        }
        ffProcess?.destroy()
    }

    suspend fun run(ctx: Context, url: String, height: Int) = withContext(Dispatchers.IO) {
        cancelled = false
        val id = "vg_" + System.currentTimeMillis()
        currentId = id
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "tmp").apply { mkdirs() }

        state.percent = 0f
        state.message = ""
        state.phase = Phase.DOWNLOADING

        try {
            // 1) yt-dlp se download
            val req = YoutubeDLRequest(url)
            req.addOption("-f", "bv*[height<=$height]+ba/b[height<=$height]/b")
            req.addOption("--hls-use-mpegts")
            req.addOption("--restrict-filenames")
            req.addOption("--no-playlist")
            req.addOption("--continue")
            req.addOption("-o", dir.absolutePath + "/" + id + "_%(title).60B.%(ext)s")

            YoutubeDL.getInstance().execute(req, id) { progress, _, line ->
                if (progress >= 0) state.percent = progress.coerceIn(0f, 100f)
                state.message = line
            }

            if (cancelled) { state.phase = Phase.CANCELLED; return@withContext }

            // 2) Download hui file dhundhen
            val src = dir.listFiles { f ->
                f.name.startsWith(id) && !f.name.endsWith(".part") &&
                    !f.name.endsWith(".ytdl") && !f.name.endsWith(".temp")
            }?.maxByOrNull { it.length() }

            if (src == null) {
                state.phase = Phase.FAILED
                state.message = "Download hui file nahi mili."
                return@withContext
            }

            // 3) ffmpeg se MP4
            state.phase = Phase.CONVERTING
            state.message = "MP4 ban rahi hai..."
            val out = File(dir, src.nameWithoutExtension + "_out.mp4")
            val ok = runFfmpeg(ctx, src, out)

            if (cancelled) { state.phase = Phase.CANCELLED; return@withContext }
            if (!ok) { state.phase = Phase.FAILED; return@withContext }

            // 4) Movies/VodGrab mein save
            val finalName = out.name.removePrefix(id + "_").removeSuffix("_out.mp4") + ".mp4"
            val where = saveToMovies(ctx, out, finalName)
            src.delete()
            out.delete()
            state.phase = Phase.DONE
            state.message = where
        } catch (e: Exception) {
            if (cancelled) {
                state.phase = Phase.CANCELLED
            } else {
                state.phase = Phase.FAILED
                state.message = (e.message ?: e.toString()).takeLast(400)
            }
        }
    }

    private fun runFfmpeg(ctx: Context, src: File, out: File): Boolean {
        val bin = File(ctx.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        if (!bin.exists()) {
            state.message = "ffmpeg file nahi mili: ${bin.absolutePath}"
            return false
        }
        val pkgs = File(ctx.noBackupFilesDir, "youtubedl-android/packages")
        val ld = listOf(
            File(pkgs, "python/usr/lib"),
            File(pkgs, "ffmpeg/usr/lib"),
            File(ctx.applicationInfo.nativeLibraryDir)
        ).joinToString(":") { it.absolutePath }

        val cmd = mutableListOf(bin.absolutePath, "-y", "-i", src.absolutePath, "-c", "copy")
        if (src.extension.equals("ts", ignoreCase = true)) {
            cmd += listOf("-bsf:a", "aac_adtstoasc")
        }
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
        if (code != 0) state.message = "ffmpeg error ($code): " + tail.toString().takeLast(400)
        return code == 0 && out.exists() && out.length() > 0
    }

    private fun saveToMovies(ctx: Context, file: File, name: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/VodGrab")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Movies mein file nahi ban saki")
            resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "Save ho gayi: Movies/VodGrab/$name"
        } else {
            val dest = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, name)
            file.copyTo(dest, overwrite = true)
            return "Save ho gayi: " + dest.absolutePath
        }
    }
}
