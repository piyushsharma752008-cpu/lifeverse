package com.lifeverse.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {

  @Test
  fun checkForUpdate_returnsUpdateAvailableWhenRemoteVersionCodeIsHigher() {
    val json = """
      {
        "versionCode": 4,
        "versionName": "0.6.0",
        "apkUrl": "https://piyushsharma752008-cpu.github.io/lifeverse/LifeVerse.apk",
        "releaseNotes": "Fresh update!",
        "mandatory": false
      }
    """.trimIndent()
    val manager = AppUpdateManager(context = null, httpGet = { json })
    val result = manager.checkForUpdate(currentVersionCode = 3, currentVersionName = "0.5.0-expansion")
    assertTrue(result is AppUpdateState.UpdateAvailable)
    val avail = result as AppUpdateState.UpdateAvailable
    assertEquals(4, avail.manifest.versionCode)
    assertEquals("0.6.0", avail.manifest.versionName)
  }

  @Test
  fun checkForUpdate_returnsUpToDateWhenVersionCodeMatches() {
    val json = """{"versionCode":3,"versionName":"0.5.0-expansion","apkUrl":"https://example.com/app.apk"}"""
    val manager = AppUpdateManager(context = null, httpGet = { json })
    val result = manager.checkForUpdate(currentVersionCode = 3, currentVersionName = "0.5.0-expansion")
    assertTrue(result is AppUpdateState.UpToDate)
    assertFalse(manager.isUpdateAvailable(3, manager.parseManifest(json).getOrThrow()))
  }

  @Test
  fun checkForUpdate_handlesOfflineErrorGracefully() {
    val manager = AppUpdateManager(context = null, httpGet = { error("No internet") })
    val result = manager.checkForUpdate(currentVersionCode = 3, currentVersionName = "0.5.0-expansion")
    assertTrue(result is AppUpdateState.Error)
  }
}
