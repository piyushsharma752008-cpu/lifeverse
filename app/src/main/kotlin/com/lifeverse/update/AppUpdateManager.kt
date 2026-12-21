package com.lifeverse.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

@Serializable
data class AppUpdateManifest(
  val versionCode: Int,
  val versionName: String,
  val apkUrl: String,
  val releaseNotes: String = "",
  val mandatory: Boolean = false,
  val minSupportedVersionCode: Int = 1,
)

sealed interface AppUpdateState {
  data object Idle : AppUpdateState
  data object Checking : AppUpdateState
  data class UpToDate(val currentVersionName: String) : AppUpdateState
  data class UpdateAvailable(val manifest: AppUpdateManifest) : AppUpdateState
  data class Downloading(val progressPct: Int, val manifest: AppUpdateManifest) : AppUpdateState
  data class ReadyToInstall(val apkPath: String, val manifest: AppUpdateManifest) : AppUpdateState
  data class Error(val message: String) : AppUpdateState
}

/**
 * Lightweight, offline-safe in-app self-updater checking a hosted `version.json` manifest,
 * downloading the signed APK into app cache, and launching Android's PackageInstaller.
 */
class AppUpdateManager(
  private val context: Context?,
  private val manifestUrl: String = DEFAULT_MANIFEST_URL,
  private val httpGet: (String) -> String = ::defaultHttpGet,
) {
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  fun parseManifest(rawJson: String): Result<AppUpdateManifest> = runCatching {
    json.decodeFromString<AppUpdateManifest>(rawJson)
  }

  fun isUpdateAvailable(currentVersionCode: Int, manifest: AppUpdateManifest): Boolean =
    manifest.versionCode > currentVersionCode && manifest.apkUrl.isNotBlank()

  fun checkForUpdate(currentVersionCode: Int, currentVersionName: String): AppUpdateState {
    val raw = runCatching { httpGet(manifestUrl) }.getOrElse { err ->
      return AppUpdateState.Error("Offline or update server unreachable (${err.message ?: "network error"}).")
    }
    val manifest = parseManifest(raw).getOrElse { err ->
      return AppUpdateState.Error("Invalid update manifest (${err.message ?: "parse error"}).")
    }
    return if (isUpdateAvailable(currentVersionCode, manifest)) {
      AppUpdateState.UpdateAvailable(manifest)
    } else {
      AppUpdateState.UpToDate(currentVersionName)
    }
  }

  fun downloadUpdateApk(
    manifest: AppUpdateManifest,
    onProgress: (Int) -> Unit,
  ): Result<File> = runCatching {
    val appCtx = requireNotNull(context) { "Android Context required to download APK updates." }
    val updatesDir = File(appCtx.cacheDir, "updates").apply { mkdirs() }
    val destFile = File(updatesDir, "LifeVerse-v${manifest.versionName}.apk")
    val tempFile = File(updatesDir, "LifeVerse-v${manifest.versionName}.apk.part")

    val conn = (URL(manifest.apkUrl).openConnection() as HttpURLConnection).apply {
      connectTimeout = 8_000
      readTimeout = 20_000
      instanceFollowRedirects = true
    }
    conn.connect()
    if (conn.responseCode !in 200..299) {
      error("Download failed (HTTP ${conn.responseCode})")
    }
    val totalBytes = conn.contentLengthLong.coerceAtLeast(1L)
    var downloaded = 0L
    var lastPct = -1

    BufferedInputStream(conn.inputStream).use { input ->
      FileOutputStream(tempFile).use { output ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
          val read = input.read(buffer)
          if (read <= 0) break
          output.write(buffer, 0, read)
          downloaded += read
          val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
          if (pct != lastPct) {
            lastPct = pct
            onProgress(pct)
          }
        }
        output.flush()
      }
    }
    conn.disconnect()
    if (destFile.exists()) destFile.delete()
    if (!tempFile.renameTo(destFile)) {
      tempFile.copyTo(destFile, overwrite = true)
      tempFile.delete()
    }
    onProgress(100)
    destFile
  }

  /**
   * Launches Android's system package installer for [apkFile], or opens the system
   * unknown-sources permission screen first on Android 8+ if not yet allowed.
   * Returns true if the installer activity opened cleanly, false if user must grant permission first.
   */
  fun launchInstaller(apkFile: File): Boolean {
    val appCtx = context ?: return false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
      !appCtx.packageManager.canRequestPackageInstalls()
    ) {
      val settingsIntent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${appCtx.packageName}"),
      ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      appCtx.startActivity(settingsIntent)
      return false
    }

    val contentUri = FileProvider.getUriForFile(
      appCtx,
      "${appCtx.packageName}.fileprovider",
      apkFile,
    )
    val installIntent = Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(contentUri, "application/vnd.android.package-archive")
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    appCtx.startActivity(installIntent)
    return true
  }

  companion object {
    const val DEFAULT_MANIFEST_URL = "https://piyushsharma752008-cpu.github.io/lifeverse/version.json"

    fun defaultHttpGet(urlString: String): String {
      val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
        connectTimeout = 5_000
        readTimeout = 8_000
        instanceFollowRedirects = true
      }
      conn.connect()
      if (conn.responseCode !in 200..299) {
        conn.disconnect()
        error("HTTP ${conn.responseCode}")
      }
      return conn.inputStream.bufferedReader().use { it.readText() }.also {
        conn.disconnect()
      }
    }
  }
}
