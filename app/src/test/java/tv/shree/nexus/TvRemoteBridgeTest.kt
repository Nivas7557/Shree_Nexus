package tv.shree.nexus

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import tv.shree.nexus.engine.PairingInfo
import tv.shree.nexus.engine.TvRemoteBridge
import java.io.ByteArrayInputStream
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TvRemoteBridgeTest {

    // Verify dynamic pairing generates 4-digit PIN, dynamic ServerSocket(0) port, and PIN-derived BT UUID
    @Test
    fun `dynamic pairing produces valid 4-digit pin, free port, and deterministic bt uuid`() {
        assertEquals("shree.remote.sim.ACTION_REMOTE_KEY", TvRemoteBridge.ACTION_REMOTE_KEY)
        assertEquals("key_code", TvRemoteBridge.EXTRA_KEY_CODE)
        assertEquals("remote_action", TvRemoteBridge.EXTRA_REMOTE_ACTION)
        assertEquals("long_press", TvRemoteBridge.EXTRA_LONG_PRESS)
        assertEquals("text_char", TvRemoteBridge.EXTRA_TEXT_CHAR)
        assertEquals("TVRemoteBridge", TvRemoteBridge.BT_SERVICE_NAME)

        val controller = Robolectric.buildActivity(TestDispatchActivity::class.java).setup()
        val activity = controller.get()
        val latch = CountDownLatch(1)
        var received: PairingInfo? = null

        TvRemoteBridge.attach(activity) { info ->
            received = info
            latch.countDown()
        }
        try {
            val deadline = System.currentTimeMillis() + 3000L
            while (latch.count > 0 && System.currentTimeMillis() < deadline) {
                shadowOf(activity.mainLooper).idle()
                Thread.sleep(20L)
            }
            shadowOf(activity.mainLooper).idle()

            assertNotNull(received)
            val info = received!!
            assertTrue(info.pairCode.length == 4 && info.pairCode.all { it.isDigit() })
            assertTrue(info.pairCode.toInt() in 1000..9999)
            assertTrue(info.wifiPort > 0)
            assertTrue(info.ip.isNotBlank())
            val expectedUuid = UUID.nameUUIDFromBytes(("TVREMOTE-" + info.pairCode).toByteArray(Charsets.UTF_8))
            assertEquals(expectedUuid.toString(), info.btUuid)
        } finally {
            TvRemoteBridge.detach(activity)
        }
    }

    // Verify PAIR:<pin> handshake rejects unauthorized commands and accepts commands only after valid PIN
    @Test
    fun `readStream ignores KEY and TEXT lines until valid PAIR pin handshake`() {
        val streamPayload = """
            KEY:19:0:
            TEXT:x
            PAIR:0000
            KEY:20:0:
            PAIR:4821
            KEY:19:0:
            KEY:23:1:
            TEXT:a
        """.trimIndent() + "\n"

        val accepted = mutableListOf<String>()
        TvRemoteBridge.readStream(
            inputStream = ByteArrayInputStream(streamPayload.toByteArray(StandardCharsets.UTF_8)),
            expectedPin = "4821"
        ) { cmd ->
            accepted.add("${cmd.keyCode}:${cmd.longPress}:${cmd.textChar.orEmpty()}")
        }

        assertEquals(listOf("19:false:", "23:true:", "0:false:a"), accepted)
    }

    // Verify real localhost TCP connection requires PAIR:<pin> before dispatching KeyEvents to Activity
    @Test
    fun `tcp server requires PAIR handshake before dispatching KeyEvents`() {
        val dispatchedEvents = mutableListOf<KeyEvent>()
        val controller = Robolectric.buildActivity(TestDispatchActivity::class.java).setup()
        val activity = controller.get()
        val eventLatch = CountDownLatch(2)
        activity.capturedEvents = dispatchedEvents
        activity.onEventCaptured = { eventLatch.countDown() }

        val pairingLatch = CountDownLatch(1)
        var pairingInfo: PairingInfo? = null
        TvRemoteBridge.attach(activity) { info ->
            pairingInfo = info
            pairingLatch.countDown()
        }
        try {
            val deadline = System.currentTimeMillis() + 3000L
            while (pairingLatch.count > 0 && System.currentTimeMillis() < deadline) {
                shadowOf(activity.mainLooper).idle()
                Thread.sleep(20L)
            }
            shadowOf(activity.mainLooper).idle()
            val info = pairingInfo!!

            Socket("127.0.0.1", info.wifiPort).use { socket ->
                val out = socket.getOutputStream()
                out.write("KEY:19:0:\n".toByteArray(Charsets.UTF_8))
                out.write("PAIR:${info.pairCode}\n".toByteArray(Charsets.UTF_8))
                out.write("KEY:23:1:\n".toByteArray(Charsets.UTF_8))
                out.flush()
                Thread.sleep(80L)
            }

            val waitDeadline = System.currentTimeMillis() + 2000L
            while (eventLatch.count > 0 && System.currentTimeMillis() < waitDeadline) {
                shadowOf(activity.mainLooper).idle()
                Thread.sleep(20L)
            }
            shadowOf(activity.mainLooper).idle()

            assertEquals(2, dispatchedEvents.size)
            assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, dispatchedEvents[0].keyCode)
            assertTrue((dispatchedEvents[0].flags and KeyEvent.FLAG_LONG_PRESS) != 0)
        } finally {
            TvRemoteBridge.detach(activity)
        }
    }

    // Verify UTF-8 KEY and TEXT wire protocol lines parse accurately while preserving spaces
    @Test
    fun `wire line parser decodes KEY and TEXT commands accurately`() {
        val up = TvRemoteBridge.parseWireLine("KEY:19:0:")
        assertNotNull(up)
        assertEquals(19, up!!.keyCode)
        assertFalse(up.longPress)
        assertNull(up.textChar)

        val longOk = TvRemoteBridge.parseWireLine("KEY:23:1:")
        assertNotNull(longOk)
        assertEquals(23, longOk!!.keyCode)
        assertTrue(longOk.longPress)
        assertNull(longOk.textChar)

        val letterA = TvRemoteBridge.parseWireLine("KEY:29:0:a")
        assertNotNull(letterA)
        assertEquals(29, letterA!!.keyCode)
        assertFalse(letterA.longPress)
        assertEquals("a", letterA.textChar)

        val spaceKey = TvRemoteBridge.parseWireLine("KEY:62:0: ")
        assertNotNull(spaceKey)
        assertEquals(62, spaceKey!!.keyCode)
        assertEquals(" ", spaceKey.textChar)

        val textBackspace = TvRemoteBridge.parseWireLine("TEXT:\\b")
        assertNotNull(textBackspace)
        assertEquals(0, textBackspace!!.keyCode)
        assertEquals("\b", textBackspace.textChar)

        val textEnter = TvRemoteBridge.parseWireLine("TEXT:\\n")
        assertNotNull(textEnter)
        assertEquals(0, textEnter!!.keyCode)
        assertEquals("\n", textEnter.textChar)
    }

    // Verify existing BroadcastReceiver behavior remains intact for EditText and long-press KeyEvents
    @Test
    fun `broadcast receiver handles EditText typing backspace and long press KeyEvents`() {
        val dispatchedEvents = mutableListOf<KeyEvent>()
        val controller = Robolectric.buildActivity(TestDispatchActivity::class.java).setup()
        val activity = controller.get()
        activity.capturedEvents = dispatchedEvents

        val editText = EditText(activity).apply {
            isFocusable = true
            isFocusableInTouchMode = true
        }
        activity.setContentView(editText)
        editText.requestFocus()

        TvRemoteBridge.attach(activity)
        try {
            activity.sendBroadcast(
                Intent(TvRemoteBridge.ACTION_REMOTE_KEY)
                    .putExtra(TvRemoteBridge.EXTRA_KEY_CODE, KeyEvent.KEYCODE_A)
                    .putExtra(TvRemoteBridge.EXTRA_REMOTE_ACTION, "KEY")
                    .putExtra(TvRemoteBridge.EXTRA_TEXT_CHAR, "a")
            )
            shadowOf(activity.mainLooper).idle()
            assertEquals("a", editText.text.toString())

            activity.sendBroadcast(
                Intent(TvRemoteBridge.ACTION_REMOTE_KEY)
                    .putExtra(TvRemoteBridge.EXTRA_KEY_CODE, KeyEvent.KEYCODE_DEL)
                    .putExtra(TvRemoteBridge.EXTRA_REMOTE_ACTION, "KEY")
                    .putExtra(TvRemoteBridge.EXTRA_TEXT_CHAR, "\b")
            )
            shadowOf(activity.mainLooper).idle()
            assertEquals("", editText.text.toString())

            editText.clearFocus()
            dispatchedEvents.clear()
            activity.sendBroadcast(
                Intent(TvRemoteBridge.ACTION_REMOTE_KEY)
                    .putExtra(TvRemoteBridge.EXTRA_KEY_CODE, KeyEvent.KEYCODE_DPAD_CENTER)
                    .putExtra(TvRemoteBridge.EXTRA_REMOTE_ACTION, "LONG_OK")
                    .putExtra(TvRemoteBridge.EXTRA_LONG_PRESS, true)
            )
            shadowOf(activity.mainLooper).idle()

            assertEquals(2, dispatchedEvents.size)
            assertEquals(KeyEvent.ACTION_DOWN, dispatchedEvents[0].action)
            assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, dispatchedEvents[0].keyCode)
            assertTrue((dispatchedEvents[0].flags and KeyEvent.FLAG_LONG_PRESS) != 0)
            assertEquals(KeyEvent.ACTION_UP, dispatchedEvents[1].action)
            assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, dispatchedEvents[1].keyCode)
        } finally {
            TvRemoteBridge.detach(activity)
        }
    }

    class TestDispatchActivity : Activity() {
        var capturedEvents: MutableList<KeyEvent>? = null
        var onEventCaptured: (() -> Unit)? = null

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            capturedEvents?.add(event)
            onEventCaptured?.invoke()
            return super.dispatchKeyEvent(event)
        }
    }
}
