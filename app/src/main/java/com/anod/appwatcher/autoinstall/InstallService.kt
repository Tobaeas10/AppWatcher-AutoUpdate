package com.anod.appwatcher.autoinstall

import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import kotlin.system.exitProcess

/**
 * Runs inside the Shizuku user-service process, which has the adb shell uid.
 * It only shells out to `pm`, so no hidden APIs are involved.
 */
class InstallService : IInstallService.Stub() {

    override fun destroy() {
        exitProcess(0)
    }

    override fun install(apks: Array<ParcelFileDescriptor>, sizes: LongArray, installer: String): String {
        val total = sizes.sum()
        val create = run(listOf("pm", "install-create", "-r", "-i", installer, "-S", total.toString()))
        val sessionId = Regex("\\[(\\d+)]").find(create)?.groupValues?.get(1)
            ?: return "Failed: could not create session ($create)"
        try {
            apks.forEachIndexed { index, pfd ->
                val out = run(
                    listOf("pm", "install-write", "-S", sizes[index].toString(), sessionId, "part$index.apk", "-"),
                    stdin = pfd
                )
                if (!out.startsWith("Success")) {
                    run(listOf("pm", "install-abandon", sessionId))
                    return "Failed: write part$index ($out)"
                }
            }
            val commit = run(listOf("pm", "install-commit", sessionId))
            if (!commit.startsWith("Success")) {
                run(listOf("pm", "install-abandon", sessionId))
            }
            return commit
        } catch (e: Exception) {
            runCatching { run(listOf("pm", "install-abandon", sessionId)) }
            return "Failed: ${e.javaClass.simpleName} ${e.message}"
        }
    }

    private fun run(cmd: List<String>, stdin: ParcelFileDescriptor? = null): String {
        val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
        if (stdin != null) {
            FileInputStream(stdin.fileDescriptor).use { input ->
                process.outputStream.use { input.copyTo(it) }
            }
        } else {
            process.outputStream.close()
        }
        val output = process.inputStream.bufferedReader().readText().trim()
        process.waitFor()
        return output
    }
}
