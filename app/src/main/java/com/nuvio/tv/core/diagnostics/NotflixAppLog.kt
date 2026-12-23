package com.nuvio.tv.core.diagnostics

import android.content.Context
import android.util.Log
import com.nuvio.tv.data.repository.withoutPrivateData
import java.io.File
import kotlin.concurrent.thread

/**
 * Everything this app writes to the system log, kept on the device so it outlives the player and the app itself.
 * The system's own `logcat` writes and rotates the files; Android only gives it the lines of this app.
 */
object NotflixAppLog {
    private const val TAG = "NotflixAppLog"
    private const val FILE_KB = 1024
    private const val OLD_FILES = 3

    private var recorder: Process? = null

    fun start(context: Context) {
        val current = File(context.filesDir, "app_log/app.log")
        thread(name = "app-log", isDaemon = true) {
            synchronized(this) {
                // exitValue() throws while the process is still running.
                if (recorder != null && runCatching { recorder?.exitValue() }.isFailure) return@thread
                runCatching {
                    current.parentFile?.mkdirs()
                    recorder = ProcessBuilder(
                        "logcat", "-v", "threadtime", "-r", "$FILE_KB", "-n", "$OLD_FILES", "-f", current.path
                    ).redirectErrorStream(true).start()
                }.onFailure { Log.w(TAG, "The app log cannot be recorded", it) }
            }
        }
    }

    /** Writes the shareable copy: [head] first, then the log from oldest to newest without private data. */
    fun export(context: Context, head: String): File {
        val current = File(context.filesDir, "app_log/app.log")
        val files = (OLD_FILES downTo 1).map { File("${current.path}.$it") } + current
        val out = File(context.cacheDir, "notflix-log.txt")
        out.bufferedWriter().use { writer ->
            writer.appendLine(head).appendLine()
            files.filter { it.exists() }.forEach { file ->
                file.useLines { lines -> lines.forEach { writer.appendLine(cleanLogLine(it)) } }
            }
        }
        return out
    }

    /** Stack frames stay whole: they hold no private data and their names look like web addresses. */
    internal fun cleanLogLine(line: String): String =
        if ("\tat " in line) line else line.withoutPrivateData()
}
