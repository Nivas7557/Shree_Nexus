package tv.shree.nexus.engine

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Selection
import android.util.Log
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import androidx.core.content.ContextCompat
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.lang.ref.WeakReference
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dynamic pairing credentials advertised by [TvRemoteBridge] to the TV UI so the user can
 * pair an external mobile TV Remote Simulator over Wi-Fi TCP or Bluetooth SPP.
 */
data class PairingInfo(
    val ip: String,
    val wifiPort: Int,
    val pairCode: String,
    val btUuid: String
)

/**
 * Unified external Android TV Remote Simulator bridge supporting:
 * 1. Exported BroadcastReceiver (`shree.remote.sim.ACTION_REMOTE_KEY`)
 * 2. Dynamic Wi-Fi TCP ServerSocket (`ServerSocket(0)`) with `PAIR:<pin>` verification
 * 3. Dynamic Bluetooth SPP RFCOMM Server (`TVRemoteBridge`, UUID derived from `TVREMOTE-<pin>`)
 *
 * Parses newline-delimited UTF-8 `PAIR:<pin>`, `KEY:<keyCode>:<longPress>:<textChar>`, and
 * `TEXT:<textChar>` lines and dispatches key events cleanly to the active Compose root,
 * open Dialog window, or EditText.
 */
object TvRemoteBridge {
    private const val TAG = "TvRemoteBridge"

    // Exact BroadcastReceiver protocol constants shared with the external Android TV Remote Simulator app
    const val ACTION_REMOTE_KEY = "shree.remote.sim.ACTION_REMOTE_KEY"
    const val EXTRA_KEY_CODE = "key_code"
    const val EXTRA_REMOTE_ACTION = "remote_action"
    const val EXTRA_LONG_PRESS = "long_press"
    const val EXTRA_TEXT_CHAR = "text_char"

    const val BT_SERVICE_NAME = "TVRemoteBridge"

    internal data class ParsedRemoteCommand(
        val keyCode: Int = 0,
        val longPress: Boolean = false,
        val textChar: String? = null,
        val remoteAction: String = ""
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val isAttached = AtomicBoolean(false)
    private val btServerRunning = AtomicBoolean(false)

    @Volatile
    private var attachedActivityRef: WeakReference<Activity>? = null

    @Volatile
    private var attachedAppContext: Context? = null

    @Volatile
    private var broadcastReceiver: BroadcastReceiver? = null

    @Volatile
    private var tcpServerSocket: ServerSocket? = null

    @Volatile
    private var btServerSocket: BluetoothServerSocket? = null

    @Volatile
    internal var activePairCode: String = ""
        private set

    @Volatile
    internal var activeBtUuid: UUID = deriveBluetoothUuid("0000")
        private set

    @Volatile
    internal var currentPairingInfo: PairingInfo? = null
        private set

    @Volatile
    private var pairingReadyCallback: ((PairingInfo) -> Unit)? = null

    private val activeTcpSockets = CopyOnWriteArrayList<Socket>()
    private val activeBtSockets = CopyOnWriteArrayList<BluetoothSocket>()
    private val dialogWindowRoots = CopyOnWriteArrayList<WeakReference<View>>()

    @Volatile
    private var composeKeyboardModeCallback: (() -> Unit)? = null

    @Volatile
    private var composeEnsureFocusCallback: (() -> Unit)? = null

    @Volatile
    private var activeComposeTextHandler: ((String) -> Boolean)? = null

    // Derive deterministic dynamic Bluetooth SPP UUID from 4-digit pairing PIN
    internal fun deriveBluetoothUuid(pin: String): UUID =
        UUID.nameUUIDFromBytes(("TVREMOTE-" + pin).toByteArray(Charsets.UTF_8))

    // Register Compose callbacks so remote D-Pad input exits touch mode and restores focus cleanly
    fun registerComposeHooks(
        onRequestKeyboardMode: () -> Unit,
        onEnsureComposeFocus: () -> Unit
    ) {
        composeKeyboardModeCallback = onRequestKeyboardMode
        composeEnsureFocusCallback = onEnsureComposeFocus
    }

    // Clear Compose callbacks when root composition leaves
    fun unregisterComposeHooks() {
        composeKeyboardModeCallback = null
        composeEnsureFocusCallback = null
    }

    // Track the topmost active Compose Dialog decor/root view so remote keys reach modals above MainActivity
    fun registerDialogWindowRoot(rootView: View) {
        dialogWindowRoots.removeAll { it.get() == null || it.get() === rootView }
        dialogWindowRoots.add(WeakReference(rootView))
        ensureComposeTreeFocusable(rootView)
    }

    // Remove a Compose Dialog root view when the modal closes
    fun unregisterDialogWindowRoot(rootView: View) {
        dialogWindowRoots.removeAll { it.get() == null || it.get() === rootView }
    }

    // Allow active Compose text editors to receive direct QWERTY text_char payloads from the simulator
    fun registerActiveComposeTextHandler(handler: (String) -> Boolean) {
        activeComposeTextHandler = handler
    }

    // Clear the active Compose text editor callback when editing ends or leaves composition
    fun unregisterActiveComposeTextHandler(handler: (String) -> Boolean) {
        if (activeComposeTextHandler === handler) {
            activeComposeTextHandler = null
        }
    }

    // Attach BroadcastReceiver, dynamic Wi-Fi TCP server, and dynamic Bluetooth SPP server to MainActivity
    fun attach(
        activity: Activity,
        onPairingReady: ((PairingInfo) -> Unit)? = null
    ) {
        pairingReadyCallback = onPairingReady
        if (isAttached.getAndSet(true)) {
            attachedActivityRef = WeakReference(activity)
            attachedAppContext = activity.applicationContext
            activity.window?.decorView?.let { ensureComposeTreeFocusable(it) }
            currentPairingInfo?.let { existing ->
                mainHandler.post { pairingReadyCallback?.invoke(existing) }
            }
            return
        }

        val pin = (1000..9999).random().toString()
        val btUuid = deriveBluetoothUuid(pin)
        activePairCode = pin
        activeBtUuid = btUuid
        currentPairingInfo = null

        attachedActivityRef = WeakReference(activity)
        attachedAppContext = activity.applicationContext
        activity.window?.decorView?.let { ensureComposeTreeFocusable(it) }

        registerRemoteBroadcastReceiver(activity)
        startTcpServer(pin, btUuid)
        startBluetoothServerIfPermitted(activity, btUuid)
    }

    // Restart Bluetooth SPP server with the active pairing UUID once BLUETOOTH_CONNECT is granted
    fun onBluetoothPermissionGranted(activity: Activity) {
        if (!isAttached.get()) return
        attachedActivityRef = WeakReference(activity)
        startBluetoothServerIfPermitted(activity, activeBtUuid)
    }

    // Cleanly tear down receiver, sockets, and cached window references on Activity destruction
    fun detach(activity: Activity) {
        val current = attachedActivityRef?.get()
        if (current != null && current !== activity) return
        if (!isAttached.getAndSet(false)) return

        unregisterRemoteBroadcastReceiver(activity)
        stopTcpServer()
        stopBluetoothServer()
        dialogWindowRoots.clear()
        composeKeyboardModeCallback = null
        composeEnsureFocusCallback = null
        activeComposeTextHandler = null
        pairingReadyCallback = null
        currentPairingInfo = null
        activePairCode = ""
        attachedActivityRef = null
        attachedAppContext = null
    }

    // Register exported broadcast receiver on API 33+ for local/mobile simulator testing
    private fun registerRemoteBroadcastReceiver(activity: Activity) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ACTION_REMOTE_KEY) return
                val keyCode = intent.getIntExtra(EXTRA_KEY_CODE, 0)
                val remoteAction = intent.getStringExtra(EXTRA_REMOTE_ACTION).orEmpty()
                val longPress = intent.getBooleanExtra(EXTRA_LONG_PRESS, false)
                val textChar = intent.getStringExtra(EXTRA_TEXT_CHAR)
                val resolvedKeyCode = if (keyCode != 0) keyCode else resolveActionKeyCode(remoteAction)
                val resolvedLongPress = longPress || remoteAction.equals("LONG_OK", ignoreCase = true)
                dispatchRemoteCommand(
                    ParsedRemoteCommand(
                        keyCode = resolvedKeyCode,
                        longPress = resolvedLongPress,
                        textChar = textChar,
                        remoteAction = remoteAction
                    )
                )
            }
        }
        broadcastReceiver = receiver
        val filter = IntentFilter(ACTION_REMOTE_KEY)
        runCatching {
            ContextCompat.registerReceiver(
                activity,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        }.onFailure { err ->
            Log.w(TAG, "Failed to register ACTION_REMOTE_KEY receiver: ${err.message}")
        }
    }

    // Unregister the broadcast receiver safely on detach
    private fun unregisterRemoteBroadcastReceiver(activity: Activity) {
        val receiver = broadcastReceiver ?: return
        broadcastReceiver = null
        runCatching { activity.unregisterReceiver(receiver) }
    }

    // Start background daemon ServerSocket(0) on a free OS port and emit dynamic PairingInfo to UI
    private fun startTcpServer(pin: String, btUuid: UUID) {
        val thread = Thread({
            var server: ServerSocket? = null
            try {
                server = ServerSocket(0)
                tcpServerSocket = server
                val wifiPort = server.localPort
                val localIp = resolveLocalIpv4Address()
                val info = PairingInfo(
                    ip = localIp,
                    wifiPort = wifiPort,
                    pairCode = pin,
                    btUuid = btUuid.toString()
                )
                currentPairingInfo = info
                mainHandler.post { pairingReadyCallback?.invoke(info) }

                while (isAttached.get() && !server.isClosed) {
                    val client = try {
                        server.accept()
                    } catch (_: IOException) {
                        break
                    }
                    activeTcpSockets.add(client)
                    Thread({
                        try {
                            readStream(client.getInputStream())
                        } finally {
                            activeTcpSockets.remove(client)
                            runCatching { client.close() }
                        }
                    }, "TvRemoteTcpClient").apply {
                        isDaemon = true
                        start()
                    }
                }
            } catch (e: IOException) {
                if (isAttached.get()) {
                    Log.w(TAG, "Dynamic TCP pairing server stopped: ${e.message}")
                    val fallbackInfo = PairingInfo(
                        ip = resolveLocalIpv4Address(),
                        wifiPort = 0,
                        pairCode = pin,
                        btUuid = btUuid.toString()
                    )
                    currentPairingInfo = fallbackInfo
                    mainHandler.post { pairingReadyCallback?.invoke(fallbackInfo) }
                }
            } finally {
                runCatching { server?.close() }
                if (tcpServerSocket === server) {
                    tcpServerSocket = null
                }
            }
        }, "TvRemoteTcpServer")
        thread.isDaemon = true
        thread.start()
    }

    // Discover non-loopback local IPv4 address for Wi-Fi / Ethernet pairing display
    internal fun resolveLocalIpv4Address(): String {
        return runCatching {
            var fallbackAddr: String? = null
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "0.0.0.0"
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val ifaceName = iface.name.lowercase()
                val isLanPreferred = ifaceName.startsWith("wlan") ||
                    ifaceName.startsWith("eth") ||
                    ifaceName.startsWith("ap")
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (isLanPreferred && addr.isSiteLocalAddress) {
                            return host
                        }
                        if (fallbackAddr == null && addr.isSiteLocalAddress) {
                            fallbackAddr = host
                        } else if (fallbackAddr == null) {
                            fallbackAddr = host
                        }
                    }
                }
            }
            fallbackAddr ?: "0.0.0.0"
        }.getOrDefault("0.0.0.0")
    }

    // Close TCP ServerSocket and all connected Wi-Fi simulator sockets
    private fun stopTcpServer() {
        runCatching { tcpServerSocket?.close() }
        tcpServerSocket = null
        activeTcpSockets.forEach { sock -> runCatching { sock.close() } }
        activeTcpSockets.clear()
    }

    // Start Bluetooth RFCOMM SPP listener using the dynamic PIN-derived UUID when BLUETOOTH_CONNECT is granted
    @SuppressLint("MissingPermission")
    private fun startBluetoothServerIfPermitted(activity: Activity, btUuid: UUID) {
        if (!isAttached.get() || btServerRunning.get()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val btManager = runCatching {
            activity.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        }.getOrNull() ?: return
        val adapter = runCatching { btManager.adapter }.getOrNull() ?: return
        val btEnabled = runCatching { adapter.isEnabled }.getOrDefault(false)
        if (!btEnabled) return

        if (!btServerRunning.compareAndSet(false, true)) return
        val thread = Thread({
            var serverSocket: BluetoothServerSocket? = null
            try {
                serverSocket = adapter.listenUsingRfcommWithServiceRecord(BT_SERVICE_NAME, btUuid)
                btServerSocket = serverSocket
                while (isAttached.get()) {
                    val client = try {
                        serverSocket?.accept()
                    } catch (_: IOException) {
                        break
                    } ?: break
                    activeBtSockets.add(client)
                    Thread({
                        try {
                            readStream(client.inputStream)
                        } catch (_: IOException) {
                            // Ignore disconnect from remote phone client
                        } finally {
                            activeBtSockets.remove(client)
                            runCatching { client.close() }
                        }
                    }, "TvRemoteBtClient").apply {
                        isDaemon = true
                        start()
                    }
                }
            } catch (sec: SecurityException) {
                Log.w(TAG, "Bluetooth SPP permission missing: ${sec.message}")
            } catch (io: IOException) {
                if (isAttached.get()) {
                    Log.w(TAG, "Bluetooth SPP listener stopped: ${io.message}")
                }
            } finally {
                runCatching { serverSocket?.close() }
                if (btServerSocket === serverSocket) {
                    btServerSocket = null
                }
                btServerRunning.set(false)
            }
        }, "TvRemoteBtServer")
        thread.isDaemon = true
        thread.start()
    }

    // Close Bluetooth RFCOMM ServerSocket and all connected phone clients
    private fun stopBluetoothServer() {
        btServerRunning.set(false)
        runCatching { btServerSocket?.close() }
        btServerSocket = null
        activeBtSockets.forEach { sock -> runCatching { sock.close() } }
        activeBtSockets.clear()
    }

    // Enforce PAIR:<pin> handshake before accepting KEY:/TEXT: frames on any Wi-Fi or Bluetooth stream
    internal fun readStream(
        inputStream: InputStream,
        expectedPin: String = activePairCode,
        onAuthorizedCommand: (ParsedRemoteCommand) -> Unit = { dispatchRemoteCommand(it) }
    ) {
        val reader = BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8))
        var authorized = false
        while (true) {
            val rawLine = try {
                reader.readLine()
            } catch (_: IOException) {
                null
            } ?: break
            val line = rawLine.trimEnd('\r', '\n')
            if (line.isEmpty()) continue

            if (line.startsWith("PAIR:")) {
                val candidatePin = line.removePrefix("PAIR:").trim()
                authorized = expectedPin.isNotEmpty() && candidatePin == expectedPin
                continue
            }

            if (!authorized) {
                continue
            }

            val parsed = parseWireLine(line) ?: continue
            onAuthorizedCommand(parsed)
        }
    }

    // Parse `KEY:<keyCode>:<longPress(0 or 1)>:<textChar>` and `TEXT:<textChar>` wire lines
    internal fun parseWireLine(rawLine: String): ParsedRemoteCommand? {
        val cleanLine = rawLine.trimEnd('\r', '\n')
        if (cleanLine.isEmpty()) return null

        if (cleanLine.startsWith("KEY:")) {
            val parts = cleanLine.split(":", limit = 4)
            if (parts.size < 3) return null
            val keyCode = parts[1].trim().toIntOrNull() ?: 0
            val longFlagRaw = parts[2].trim()
            val longPress = longFlagRaw == "1" || longFlagRaw.equals("true", ignoreCase = true)
            val rawText = if (parts.size >= 4) unescapeWireText(parts[3]) else null
            val normalizedText = rawText?.takeIf { it.isNotEmpty() }
            if (keyCode == 0 && normalizedText == null) return null
            return ParsedRemoteCommand(
                keyCode = keyCode,
                longPress = longPress,
                textChar = normalizedText,
                remoteAction = "KEY"
            )
        }

        if (cleanLine.startsWith("TEXT:")) {
            val textPayload = unescapeWireText(cleanLine.substringAfter("TEXT:"))
            if (textPayload.isEmpty()) return null
            return ParsedRemoteCommand(
                keyCode = 0,
                longPress = false,
                textChar = textPayload,
                remoteAction = "TEXT"
            )
        }

        return null
    }

    // Unescape optional wire representations of backspace and newline while preserving literal spaces
    private fun unescapeWireText(raw: String): String {
        return when (raw) {
            "\\b" -> "\b"
            "\\n" -> "\n"
            "\\r" -> "\n"
            "\\t" -> "\t"
            else -> raw
        }
    }

    // Map remote_action fallback strings when explicit numeric key_code is omitted
    internal fun resolveActionKeyCode(remoteAction: String): Int {
        return when (remoteAction.uppercase()) {
            "UP" -> KeyEvent.KEYCODE_DPAD_UP
            "DOWN" -> KeyEvent.KEYCODE_DPAD_DOWN
            "LEFT" -> KeyEvent.KEYCODE_DPAD_LEFT
            "RIGHT" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "OK", "LONG_OK" -> KeyEvent.KEYCODE_DPAD_CENTER
            "BACK" -> KeyEvent.KEYCODE_BACK
            "HOME" -> KeyEvent.KEYCODE_HOME
            "MENU" -> KeyEvent.KEYCODE_MENU
            "PLAY_PAUSE" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            else -> 0
        }
    }

    // Post incoming remote command safely onto the Android UI thread for dispatch
    private fun dispatchRemoteCommand(command: ParsedRemoteCommand) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            executeOnUiThread(command)
        } else {
            mainHandler.post { executeOnUiThread(command) }
        }
    }

    // Switch Compose/View hierarchy into keyboard D-Pad mode and deliver text or KeyEvents
    private fun executeOnUiThread(command: ParsedRemoteCommand) {
        val activity = attachedActivityRef?.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return

        // Force Compose into Keyboard/D-Pad mode so directional focus rings activate even on phones
        runCatching { composeKeyboardModeCallback?.invoke() }

        val activeDialogRoot = resolveTopDialogRoot()
        val targetRoot = activeDialogRoot ?: activity.window?.decorView
        if (targetRoot != null) {
            ensureComposeTreeFocusable(targetRoot)
        }

        // 1. Handle direct text_char insertion into a focused EditText or active Compose editor
        val textChar = command.textChar
        if (!textChar.isNullOrEmpty()) {
            val focusedView = activeDialogRoot?.findFocus() ?: activity.currentFocus
            if (focusedView is EditText) {
                handleEditTextChar(focusedView, textChar, activeDialogRoot, activity)
                return
            }
            if (activeComposeTextHandler?.invoke(textChar) == true) {
                return
            }
            // If no key_code accompanied a TEXT: fallback, synthesize character KeyEvents for WebView/views
            if (command.keyCode == 0) {
                dispatchSyntheticTextKeyEvents(textChar, activeDialogRoot, activity)
                return
            }
        }

        // 2. Dispatch standard KeyEvent ACTION_DOWN + ACTION_UP when key_code != 0
        val keyCode = command.keyCode
        if (keyCode != 0) {
            // Ensure Compose tree holds an initial focus anchor before delivering D-Pad navigation keys
            if (isDpadKey(keyCode) && targetRoot != null && targetRoot.findFocus() == null) {
                focusComposeTreeOrFallback(targetRoot, isDialog = activeDialogRoot != null)
            }

            val downTime = SystemClock.uptimeMillis()
            val baseFlags = KeyEvent.FLAG_FROM_SYSTEM or
                if (command.longPress) KeyEvent.FLAG_LONG_PRESS else 0

            val downEvent = KeyEvent(
                downTime,
                downTime,
                KeyEvent.ACTION_DOWN,
                keyCode,
                0,
                0,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                baseFlags
            )
            val upEvent = KeyEvent(
                downTime,
                downTime + 12L,
                KeyEvent.ACTION_UP,
                keyCode,
                0,
                0,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                KeyEvent.FLAG_FROM_SYSTEM
            )

            dispatchKeyPair(downEvent, upEvent, activeDialogRoot, activity)
        }
    }

    // Apply backspace, enter, or direct character insertion onto a focused Android EditText
    private fun handleEditTextChar(
        editText: EditText,
        textChar: String,
        activeDialogRoot: View?,
        activity: Activity
    ) {
        val editable = editText.editableText
        when (textChar) {
            "\b" -> {
                val start = Selection.getSelectionStart(editable).coerceAtLeast(0)
                val end = Selection.getSelectionEnd(editable).coerceAtLeast(0)
                val selMin = minOf(start, end)
                val selMax = maxOf(start, end)
                if (selMax > selMin) {
                    editable.delete(selMin, selMax)
                } else if (selMin > 0) {
                    editable.delete(selMin - 1, selMin)
                }
            }
            "\n", "\r" -> {
                val now = SystemClock.uptimeMillis()
                val enterDown = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0)
                val enterUp = KeyEvent(now, now + 10L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0)
                dispatchKeyPair(enterDown, enterUp, activeDialogRoot, activity)
            }
            else -> {
                val start = Selection.getSelectionStart(editable).coerceAtLeast(0)
                val end = Selection.getSelectionEnd(editable).coerceAtLeast(0)
                val selMin = minOf(start, end)
                val selMax = maxOf(start, end)
                editable.replace(selMin, selMax, textChar)
            }
        }
    }

    // Synthesize KeyEvents for TEXT:<char> fallback lines targeting WebView or Compose inputs
    private fun dispatchSyntheticTextKeyEvents(
        textChar: String,
        activeDialogRoot: View?,
        activity: Activity
    ) {
        val now = SystemClock.uptimeMillis()
        when (textChar) {
            "\b" -> {
                val delDown = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL, 0)
                val delUp = KeyEvent(now, now + 10L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL, 0)
                dispatchKeyPair(delDown, delUp, activeDialogRoot, activity)
            }
            "\n", "\r" -> {
                val enterDown = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0)
                val enterUp = KeyEvent(now, now + 10L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER, 0)
                dispatchKeyPair(enterDown, enterUp, activeDialogRoot, activity)
            }
            else -> {
                val kcm = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
                val events = kcm.getEvents(textChar.toCharArray())
                if (events != null && events.isNotEmpty()) {
                    for (ev in events) {
                        if (activeDialogRoot != null) {
                            activeDialogRoot.dispatchKeyEvent(ev)
                        } else {
                            activity.dispatchKeyEvent(ev)
                        }
                    }
                }
            }
        }
    }

    // Route KeyEvent pair to the topmost open Compose Dialog window first, or MainActivity otherwise
    private fun dispatchKeyPair(
        downEvent: KeyEvent,
        upEvent: KeyEvent,
        activeDialogRoot: View?,
        activity: Activity
    ) {
        if (activeDialogRoot != null && activeDialogRoot.isAttachedToWindow) {
            activeDialogRoot.dispatchKeyEvent(downEvent)
            activeDialogRoot.dispatchKeyEvent(upEvent)
        } else {
            activity.dispatchKeyEvent(downEvent)
            activity.dispatchKeyEvent(upEvent)
        }
    }

    // Return the most recently mounted and still-attached Compose Dialog root view
    private fun resolveTopDialogRoot(): View? {
        for (i in dialogWindowRoots.indices.reversed()) {
            val view = dialogWindowRoots[i].get()
            if (view == null || !view.isAttachedToWindow) {
                dialogWindowRoots.removeAt(i)
            } else if (view.visibility == View.VISIBLE) {
                return view
            }
        }
        return null
    }

    // Mark ComposeView/AndroidComposeView nodes focusable in touch mode so D-Pad keys reach Compose on phones
    private fun ensureComposeTreeFocusable(root: View) {
        if (root.javaClass.name.contains("ComposeView", ignoreCase = true)) {
            if (!root.isFocusable) root.isFocusable = true
            if (!root.isFocusableInTouchMode) root.isFocusableInTouchMode = true
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                ensureComposeTreeFocusable(root.getChildAt(i))
            }
        }
    }

    // Grant focus to the AndroidComposeView or main sidebar fallback when no node holds focus
    private fun focusComposeTreeOrFallback(root: View, isDialog: Boolean) {
        val composeHost = findFirstComposeHost(root)
        if (composeHost != null) {
            composeHost.isFocusable = true
            composeHost.isFocusableInTouchMode = true
            composeHost.requestFocusFromTouch()
            composeHost.requestFocus()
        }
        if (!isDialog) {
            runCatching { composeEnsureFocusCallback?.invoke() }
        }
    }

    // Locate the first AndroidComposeView/ComposeView within a window hierarchy
    private fun findFirstComposeHost(view: View): View? {
        if (view.javaClass.name.contains("AndroidComposeView", ignoreCase = true)) {
            return view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findFirstComposeHost(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return if (view.javaClass.name.contains("ComposeView", ignoreCase = true)) view else null
    }

    // Identify directional D-Pad and center confirm key codes
    private fun isDpadKey(keyCode: Int): Boolean {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_DPAD_CENTER
    }
}
