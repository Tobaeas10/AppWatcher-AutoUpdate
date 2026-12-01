package com.anod.appwatcher.autoinstall

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.anod.appwatcher.accounts.AuthAccountInitializer
import com.anod.appwatcher.accounts.PlaySessionCoordinator
import finsky.api.DfeApi
import info.anodsplace.applog.AppLog
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/** Downloads the new version through Play's delivery endpoint and installs it silently via Shizuku. */
class AutoInstallWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params), KoinComponent {

    override suspend fun doWork(): Result {
        val packageName = inputData.getString(KEY_PACKAGE) ?: return Result.failure()
        val versionCode = inputData.getInt(KEY_VERSION, 0)
        if (versionCode <= 0) return Result.failure()

        if (!AutoInstallStore(applicationContext).isEnabled(packageName)) return Result.success()
        if (!ShizukuAccess.isRunning() || !ShizukuAccess.hasPermission()) {
            AppLog.w("Shizuku unavailable, will retry $packageName", TAG)
            return Result.retry()
        }

        val dir = File(applicationContext.cacheDir, "auto_install/$packageName").apply {
            deleteRecursively()
            mkdirs()
        }
        return try {
            val files = get<PlaySessionCoordinator>().withSession {
                get<AuthAccountInitializer>().refreshInSession()
                download(packageName, versionCode, dir)
            }
            val result = ShizukuInstaller(applicationContext).install(files)
            AppLog.i("Auto-install $packageName v$versionCode -> $result", TAG)
            if (result.startsWith("Success")) Result.success() else Result.retry()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e("Auto-install $packageName failed: ${e.message}", e)
            Result.retry()
        } finally {
            dir.deleteRecursively()
        }
    }

    private suspend fun download(packageName: String, versionCode: Int, dir: File): List<File> {
        val response = get<DfeApi>().delivery(
            docId = packageName,
            installedVersionCode = 0,
            updateVersionCode = versionCode,
            offerType = 1
        )
        val data = response.appDeliveryData
        check(data.downloadUrl.isNotBlank()) { "No download url (status ${response.status})" }

        val cookie = data.downloadAuthCookieList.joinToString("; ") { "${it.name}=${it.value}" }
        val urls = buildList {
            add(data.downloadUrl)
            data.splitDeliveryDataList.filter { it.downloadUrl.isNotBlank() }.forEach { add(it.downloadUrl) }
        }
        val client = get<OkHttpClient>()
        return withContext(Dispatchers.IO) {
            urls.mapIndexed { index, url ->
                val target = File(dir, "part$index.apk")
                val request = Request.Builder()
                    .url(url)
                    .header("Cookie", cookie)
                    .header("User-Agent", "AndroidDownloadManager/14 (Linux; U; Android 14)")
                    .build()
                client.newCall(request).execute().use { res ->
                    check(res.isSuccessful) { "Download ${res.code} for part $index" }
                    res.body.byteStream().use { input -> target.outputStream().use { input.copyTo(it) } }
                }
                target
            }
        }
    }

    companion object {
        const val KEY_PACKAGE = "package"
        const val KEY_VERSION = "version"
        private const val TAG = "AutoInstall"
    }
}
