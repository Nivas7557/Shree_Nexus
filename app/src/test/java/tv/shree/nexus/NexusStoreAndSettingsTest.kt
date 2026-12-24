package tv.shree.nexus

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import tv.shree.nexus.data.NexusStore
import tv.shree.nexus.model.BrowserNavMode
import tv.shree.nexus.model.LiveTvRemoteAction
import tv.shree.nexus.model.PipCorner
import tv.shree.nexus.model.PlayerRemoteAction

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NexusStoreAndSettingsTest {

    @Test
    fun `settings round trip persists liveTvAutoSkipDead audioLoudnessNorm remote keys and pip config`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = NexusStore(context)

        val initial = store.loadSettings()
        assertTrue(initial.liveTvAutoSkipDead)
        assertTrue(initial.audioLoudnessNormEnabled)

        val customized = initial.copy(
            liveTvAutoSkipDead = false,
            audioLoudnessNormEnabled = false,
            pipAutoEnterOnHome = false,
            videoMiniPopupEnabled = true,
            pipCornerId = PipCorner.TOP_END.id,
            liveKeyUpId = LiveTvRemoteAction.OPEN_GUIDE.id,
            playerKeyOkId = PlayerRemoteAction.SYSTEM_PIP.id,
            browserNavModeId = BrowserNavMode.DPAD_ONLY.id,
            virtualCursorEnabled = false
        )
        store.saveSettings(customized)
        store.flushPendingWritesForTest()

        val reloaded = store.loadSettings()
        assertFalse(reloaded.liveTvAutoSkipDead)
        assertFalse(reloaded.audioLoudnessNormEnabled)
        assertFalse(reloaded.pipAutoEnterOnHome)
        assertTrue(reloaded.videoMiniPopupEnabled)
        assertEquals(PipCorner.TOP_END.id, reloaded.pipCornerId)
        assertEquals(LiveTvRemoteAction.OPEN_GUIDE.id, reloaded.liveKeyUpId)
        assertEquals(PlayerRemoteAction.SYSTEM_PIP.id, reloaded.playerKeyOkId)
        assertEquals(BrowserNavMode.DPAD_ONLY.id, reloaded.browserNavModeId)
        assertFalse(reloaded.virtualCursorEnabled)
    }

    @Test
    fun `app resources resolve ShreeNexus display name`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.applicationInfo.loadLabel(context.packageManager).toString()
        assertEquals("ShreeNexus", appName)
    }
}
