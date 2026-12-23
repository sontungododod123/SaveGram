package com.savegram.app.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.Signature
import android.net.ConnectivityManager
import androidx.test.core.app.ApplicationProvider
import com.savegram.app.data.update.AppUpdater
import com.savegram.app.data.update.CheckResult
import com.savegram.app.data.update.PendingUpdate
import com.savegram.app.data.update.UpdateStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Only a file that Android will really accept may block the app; every other case has to let the person in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@Suppress("DEPRECATION")
class AppUpdaterTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val server = MockWebServer()
    private val apk = ByteArray(50_000) { (it % 251).toByte() }
    private val ownKey = Signature("aa")
    private val apkFile = File(context.cacheDir, "update/10100.apk")

    // What the server says; each test changes one thing.
    private var versionCode = 10_100
    private var sha256 = apk.toByteString().sha256().hex()
    private var apkUrl: String? = null
    private var manifestCode = 200
    private var apkCode = 200

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.url.encodedPath) {
                "/update.json" -> MockResponse(
                    code = manifestCode,
                    body = """{"versionCode":$versionCode,"versionName":"1.1.0","url":"${apkUrl ?: server.url("/app.apk")}",
                        "sha256":"$sha256","size":${apk.size},"notes":"Mới","future":true}""",
                )
                else -> MockResponse.Builder().code(apkCode).body(Buffer().write(apk)).build()
            }
        }
        server.start()
        shadowOf(context.packageManager).getInternalMutablePackageInfo(context.packageName).signatures = arrayOf(ownKey)
        archive()
        metered(false)
    }

    @After fun stop() = server.close()

    private fun archive(name: String = context.packageName, code: Int = 10_100, key: Signature = ownKey) =
        shadowOf(context.packageManager).setPackageArchiveInfo(
            apkFile.path, PackageInfo().apply { packageName = name; versionCode = code; signatures = arrayOf(key) },
        )

    private fun metered(on: Boolean) =
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(
            org.robolectric.shadows.ShadowNetworkInfo.newInstance(
                android.net.NetworkInfo.DetailedState.CONNECTED,
                if (on) ConnectivityManager.TYPE_MOBILE else ConnectivityManager.TYPE_WIFI, 0, true, true,
            ),
        )

    private fun updater(installed: Long = 10_000) =
        AppUpdater(context, OkHttpClient(), server.url("/update.json").toString(), installed)

    private fun AppUpdater.until(step: UpdateStep): PendingUpdate =
        runBlocking { withTimeout(10_000) { pending.first { it?.step == step }!! } }

    /** For cases where nothing should happen: waits until the server was asked, then a little longer. */
    private fun AppUpdater.staysOpen(requests: Int = 1) = runBlocking {
        withTimeout(10_000) { while (server.requestCount < requests) delay(10) }
        delay(300)
        assertNull(pending.value)
    }

    @Test fun downloadsAndOffersANewVersion() {
        val ready = updater().run { check(); until(UpdateStep.READY) }
        assertEquals("1.1.0", ready.manifest.versionName)
        assertArrayEquals(apk, ready.apk.readBytes())
    }

    @Test fun leavesTheAppAloneWhenUpToDateAndCleansUp() {
        apkFile.parentFile!!.mkdirs()
        apkFile.writeBytes(apk)
        updater(installed = 10_100).run { check(); staysOpen() }
        assertFalse(apkFile.exists())
    }

    @Test fun anUnreachableOrOddServerNeverLocksTheApp() {
        manifestCode = 500
        updater().run { check(); staysOpen() }
        manifestCode = 200
        apkUrl = "\"broken json"
        updater().run { check(); staysOpen(requests = 2) }
    }

    @Test fun theButtonAsksAgainAtOnceAndSaysWhatItFound() = runBlocking {
        versionCode = 10_000
        updater().run {
            check()
            staysOpen() // from here on the automatic check waits an hour
            assertEquals(CheckResult.CURRENT, checkNow())
            manifestCode = 500
            assertEquals(CheckResult.FAILED, checkNow())
            assertNull(pending.value)
            manifestCode = 200
            versionCode = 10_100
            assertEquals(CheckResult.NEWER, checkNow())
            withTimeout(10_000) { pending.first { it?.step == UpdateStep.READY } }
        }
        metered(true)
        updater().run {
            assertEquals(CheckResult.NEWER, checkNow())
            // Everything is here already, so mobile data is not needed for it.
            withTimeout(10_000) { pending.first { it?.step == UpdateStep.READY } }
        }
        apkFile.delete()
        updater().run {
            assertEquals(CheckResult.NEWER, checkNow())
            assertEquals(UpdateStep.WAITING, pending.value?.step)
        }
        assertEquals(CheckResult.OFF, AppUpdater(context, OkHttpClient(), "", 1).checkNow())
    }

    @Test fun debugBuildsNeverCheck() {
        AppUpdater(context, OkHttpClient(), "", 1).run { check(); Thread.sleep(200); assertNull(pending.value) }
        assertEquals(0, server.requestCount)
    }

    @Test fun unusableFilesCanBeSkipped() {
        fun rejected(change: () -> Unit) {
            sha256 = apk.toByteString().sha256().hex()
            archive()
            change()
            updater().run {
                check()
                until(UpdateStep.BROKEN)
                skip()
                assertNull(pending.value)
            }
        }
        rejected { sha256 = "00" }
        rejected { archive(name = "com.evil.app") }
        rejected { archive(code = 10_000) } // would ask for the same update again after installing
        rejected { archive(key = Signature("bb")) }
        rejected { apkCode = 404 }
        rejected { apkCode = 200; apkUrl = "not a url" } // must not crash either
    }

    @Test fun retryUsesACorrectedRelease() {
        sha256 = "00"
        updater().run {
            runBlocking {
                // Unconfined runs this inside the state change itself, so the tap comes while the failed attempt is still ending.
                val tap = launch(Dispatchers.Unconfined) {
                    pending.first { it?.step == UpdateStep.BROKEN }
                    sha256 = apk.toByteString().sha256().hex()
                    download()
                }
                check()
                tap.join()
            }
            until(UpdateStep.READY)
        }
    }

    @Test fun mobileDataWaitsForConsent() {
        metered(true)
        updater().run {
            check()
            until(UpdateStep.WAITING)
            Thread.sleep(300)
            assertEquals(1, server.requestCount)
            download()
            until(UpdateStep.READY)
        }
    }
}
