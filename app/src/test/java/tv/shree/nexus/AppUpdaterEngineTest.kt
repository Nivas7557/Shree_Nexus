package tv.shree.nexus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.shree.nexus.engine.AppUpdaterEngine

class AppUpdaterEngineTest {

    @Test
    fun olderBetaRelease_isNeverNewerThanCurrentStable() {
        assertFalse(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "1.beta2.100005",
                remoteTag = "v1.beta2.100005",
                localVersion = "1.0.100006",
                localVersionCode = 100006
            )
        )
    }

    @Test
    fun newerBetaRelease_isDetectedFromStableAndBeta() {
        assertTrue(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "1.beta3.100007",
                remoteTag = "v1.beta3.100007",
                localVersion = "1.0.100006",
                localVersionCode = 100006
            )
        )
        assertTrue(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "1.beta2.100003",
                remoteTag = "v1.beta2.100003",
                localVersion = "1.beta1.100002",
                localVersionCode = 100002
            )
        )
    }

    @Test
    fun testingBuild_detectsNewerStableAndBetaOnly() {
        assertTrue(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "1.0.100006",
                remoteTag = "v1.0.100006",
                localVersion = "testing.100005",
                localVersionCode = 100005
            )
        )
        assertFalse(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "1.0.100004",
                remoteTag = "v1.0.100004",
                localVersion = "testing.100005",
                localVersionCode = 100005
            )
        )
        assertTrue(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "1.beta2.100008",
                remoteTag = "v1.beta2.100008",
                localVersion = "testing.100005",
                localVersionCode = 100005
            )
        )
    }

    @Test
    fun devBuildAndSameBuildAndLegacyChecks() {
        assertTrue(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "1.0.100001",
                remoteTag = "v1.0.100001",
                localVersion = "0.0.6",
                localVersionCode = 6
            )
        )
        assertFalse(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "1.0.100003",
                remoteTag = "v1.0.100003",
                localVersion = "1.0.100003",
                localVersionCode = 100003
            )
        )
        assertFalse(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "2.0.30",
                remoteTag = "v2.0.30",
                localVersion = "0.3.9",
                localVersionCode = 39
            )
        )
    }

    @Test
    fun standardSemVerFallbackStillWorks() {
        assertTrue(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "2.1.0",
                remoteTag = "v2.1.0",
                localVersion = "2.0.9",
                localVersionCode = 0
            )
        )
        assertFalse(
            AppUpdaterEngine.isRemoteVersionNewer(
                remoteVersion = "2.0.9",
                remoteTag = "v2.0.9",
                localVersion = "2.1.0",
                localVersionCode = 0
            )
        )
    }
}
