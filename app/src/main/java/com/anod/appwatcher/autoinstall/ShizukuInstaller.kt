package com.anod.appwatcher.autoinstall

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import java.io.File
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku

object ShizukuAccess {
    private const val REQUEST_CODE = 4711

    fun isRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasPermission(): Boolean = runCatching {
        Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Shows Shizuku's grant dialog. Returns false when Shizuku is not running at all. */
    fun requestPermission(): Boolean {
        if (!isRunning()) return false
        if (!hasPermission()) runCatching { Shizuku.requestPermission(REQUEST_CODE) }
        return true
    }
}

class ShizukuInstaller(private val context: Context) {

    /** Installs [files] (base first, then splits) as one session. Installer of record is set to Play. */
    suspend fun install(files: List<File>): String = withContext(Dispatchers.IO) {
        check(ShizukuAccess.isRunning()) { "Shizuku is not running" }
        check(ShizukuAccess.hasPermission()) { "Shizuku permission not granted" }

        val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, InstallService::class.java.name))
            .processNameSuffix("installer")
            .daemon(false)
            .version(1)

        var connection: ServiceConnection? = null
        try {
            val service = withTimeout(15_000) {
                suspendCancellableCoroutine<IInstallService> { cont ->
                    val conn = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                            if (cont.isActive) cont.resume(IInstallService.Stub.asInterface(binder))
                        }

                        override fun onServiceDisconnected(name: ComponentName) = Unit
                    }
                    connection = conn
                    Shizuku.bindUserService(args, conn)
                }
            }
            val pfds = files.map { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
            try {
                service.install(pfds.toTypedArray(), files.map { it.length() }.toLongArray(), "com.android.vending")
            } finally {
                pfds.forEach { runCatching { it.close() } }
            }
        } finally {
            connection?.let { runCatching { Shizuku.unbindUserService(args, it, true) } }
        }
    }
}
