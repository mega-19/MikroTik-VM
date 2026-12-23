package com.mikrotikvm.app

import android.util.Log
import java.io.File
import java.util.concurrent.TimeUnit

object RootShell {
    /** يحوّل أي نص لـ argument آمن داخل su -c. */
    fun q(value: Any?): String {
        val s = value?.toString() ?: ""
        return "'" + s.replace("'", "'\\''") + "'"
    }

    fun command(vararg parts: Any?): String = parts.joinToString(" ") { q(it) }

    fun isRoot(): Boolean = try {
        val process = ProcessBuilder("su", "-c", "id")
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText()
        process.waitFor(10, TimeUnit.SECONDS)
        output.contains("uid=0")
    } catch (_: Exception) {
        false
    }

    fun run(script: String, timeoutMs: Long = 30_000): Pair<Int, String> {
        return try {
            val process = ProcessBuilder("su", "-c", script)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            val result = if (!finished) {
                process.destroyForcibly()
                -1 to output.trim()
            } else {
                process.exitValue() to output.trim()
            }
            Log.d("RootShell", "$script -> ${result.first}: ${result.second.take(160)}")
            result
        } catch (e: Exception) {
            Log.e("RootShell", "$script -> ${e.message}")
            -1 to (e.message ?: "su failed")
        }
    }

    /** يشغّل أمر خلفية (nohup) من غير ما يستنى نهاية العملية الوليدة. */
    fun runBackground(script: String): Boolean {
        return try {
            val process = ProcessBuilder("su", "-c", script)
                .redirectErrorStream(true)
                .start()
            process.outputStream.close()
            process.waitFor(8, TimeUnit.SECONDS)
            Log.d("RootShell", "background launched: $script")
            true
        } catch (e: Exception) {
            Log.e("RootShell", "background failed: $script -> ${e.message}")
            false
        }
    }

    fun runOk(script: String): Boolean = run(script).first == 0

    fun fileExists(path: String): Boolean = runOk("test -e ${q(path)}")

    fun tailFile(path: String, lines: Int = 40): String =
        run("tail -n $lines ${q(path)} 2>/dev/null").second

    fun copyTree(from: File, to: File) {
        // نسخ من مجلد التطبيق لمجلد tmp — يستخدم cp -a بالروت عشان الروابط الرمزية تفضل سليمة.
        runOk("mkdir -p ${q(to.parentFile.absolutePath)}")
        runOk("cp -a ${q(from.absolutePath)} ${q(to.absolutePath)}")
    }
}
