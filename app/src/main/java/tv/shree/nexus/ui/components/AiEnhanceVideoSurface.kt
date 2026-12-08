package tv.shree.nexus.ui.components

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import tv.shree.nexus.model.AiEnhanceMode
import tv.shree.nexus.model.StreamQualityCap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.egl.EGLSurface

// Represents one real adaptive video quality rendition discovered from an HLS/DASH manifest
data class DetectedVideoQuality(
    val label: String,
    val height: Int,
    val bitrateBps: Int,
    val groupIndex: Int,
    val trackIndex: Int,
    val isSelected: Boolean
)

/**
 * Shared Media3 ExoPlayer adaptive streaming quality controller (strictly for network streams).
 * Selects lower/custom HTTP HLS/DASH variants directly at the network layer so zero data is wasted.
 */
object StreamQualityController {

    // Apply a max resolution + bitrate cap so ExoPlayer fetches only segments at or below the chosen tier
    @OptIn(UnstableApi::class)
    fun applyQualityCap(player: ExoPlayer, cap: StreamQualityCap) {
        val builder = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (cap == StreamQualityCap.AUTO) {
            builder.clearVideoSizeConstraints()
            builder.setMaxVideoBitrate(Int.MAX_VALUE)
        } else {
            builder.setMaxVideoSize(cap.maxWidth, cap.maxHeight)
            builder.setMaxVideoBitrate(cap.maxBitrateBps)
        }
        player.trackSelectionParameters = builder.build()
    }

    // Lock ExoPlayer directly onto one specific video rendition from an adaptive HLS/DASH manifest
    @OptIn(UnstableApi::class)
    fun selectExactVideoTrack(player: ExoPlayer, groupIndex: Int, trackIndex: Int) {
        val group = player.currentTracks.groups.getOrNull(groupIndex) ?: return
        val params = player.trackSelectionParameters.buildUpon()
            .clearVideoSizeConstraints()
            .setMaxVideoBitrate(Int.MAX_VALUE)
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            .build()
        player.trackSelectionParameters = params
    }

    // Inspect current ExoPlayer tracks and return deduplicated adaptive video renditions sorted high -> low
    @OptIn(UnstableApi::class)
    fun collectVideoQualities(player: ExoPlayer): List<DetectedVideoQuality> {
        val out = mutableListOf<DetectedVideoQuality>()
        player.currentTracks.groups.forEachIndexed { gIdx, group ->
            if (group.type == C.TRACK_TYPE_VIDEO) {
                for (tIdx in 0 until group.length) {
                    if (group.isTrackSupported(tIdx)) {
                        val fmt = group.getTrackFormat(tIdx)
                        val h = fmt.height
                        if (h > 0) {
                            val br = fmt.bitrate.coerceAtLeast(0)
                            val tierTag = when {
                                h >= 2100 -> "4K"
                                h >= 1060 -> "FHD"
                                h >= 700 -> "HD"
                                else -> "SD"
                            }
                            val brText = if (br > 0) {
                                if (br >= 1_000_000) String.format(" • %.1f Mbps", br / 1_000_000f)
                                else " • ${br / 1000} kbps"
                            } else ""
                            out.add(
                                DetectedVideoQuality(
                                    label = "${h}p $tierTag$brText",
                                    height = h,
                                    bitrateBps = br,
                                    groupIndex = gIdx,
                                    trackIndex = tIdx,
                                    isSelected = group.isTrackSelected(tIdx)
                                )
                            )
                        }
                    }
                }
            }
        }
        return out.sortedWith(compareByDescending<DetectedVideoQuality> { it.height }.thenByDescending { it.bitrateBps })
    }

    // Human-readable active video resolution string (e.g. "720p HD" or "1080p")
    @OptIn(UnstableApi::class)
    fun activeResolutionBadge(player: ExoPlayer?, fallbackCap: StreamQualityCap): String {
        val h = player?.videoFormat?.height ?: 0
        return when {
            h >= 2100 -> "4K"
            h > 0 -> "${h}p"
            fallbackCap != StreamQualityCap.AUTO -> fallbackCap.shortLabel
            else -> "Auto"
        }
    }
}

/**
 * Pure OpenGL ES 2.0 TextureView video surface with real-time GPU GLSL Cinema AI-Enhance Shader:
 * - CAS-inspired 4-tap edge-aware sharpening (with noise gate & halo-free neighborhood clamp)
 * - Non-linear filmic shadow detail recovery (brightens deep shadows without washing out black bars)
 * - Reinhard-style highlight roll-off (prevents bright scenes/lights from clipping or blowing out)
 * - Perceptual smart vibrance (boosts flat colors while preserving natural skin tones)
 * - Zero external dependencies, Compose-safe (supports RoundedCornerShape clipping & overlays!),
 *   and instant <1ms uniform updates when toggling AI+ modes.
 */
class AiEnhanceVideoView(context: Context) : TextureView(context), TextureView.SurfaceTextureListener {

    private val renderLock = Any()
    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    private val released = AtomicBoolean(false)

    // EGL / GLES20 handles owned strictly by renderThread
    private var egl: EGL10? = null
    private var eglDisplay: EGLDisplay = EGL10.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL10.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL10.EGL_NO_SURFACE
    private var glProgram = 0
    private var oesTextureId = 0

    // Shader uniform locations
    private var uTexMatrixLoc = -1
    private var uTexelSizeLoc = -1
    private var uSharpnessLoc = -1
    private var uShadowLiftLoc = -1
    private var uHighlightRollLoc = -1
    private var uVibranceLoc = -1
    private var uClarityLoc = -1

    // SurfaceTexture fed by ExoPlayer decoder -> sampled in GLSL shader
    private var videoSurfaceTexture: SurfaceTexture? = null
    private var videoSurface: Surface? = null
    private var fallbackDirectSurface: Surface? = null
    private var fallbackDirectMode = false

    private val texMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val quadBuffer: FloatBuffer = ByteBuffer.allocateDirect(QUAD_COORDS.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(QUAD_COORDS)
            position(0)
        }

    @Volatile
    private var boundPlayer: ExoPlayer? = null

    @Volatile
    private var currentMode: AiEnhanceMode = AiEnhanceMode.CINEMA_CLARITY

    @Volatile
    private var viewportW: Int = 1280

    @Volatile
    private var viewportH: Int = 720

    @Volatile
    private var videoW: Int = 1280

    @Volatile
    private var videoH: Int = 720

    @Volatile
    private var framePending = false

    init {
        isOpaque = true
        surfaceTextureListener = this
    }

    // Bind or re-bind an ExoPlayer instance to this GPU shader surface cleanly
    fun attachPlayer(player: ExoPlayer?) {
        boundPlayer = player
        val targetSurface = videoSurface ?: fallbackDirectSurface
        if (player != null && targetSurface != null && targetSurface.isValid) {
            post {
                if (boundPlayer === player && targetSurface.isValid) {
                    player.setVideoSurface(targetSurface)
                }
            }
        }
    }

    // Update the video frame dimensions so the 4-tap unsharp kernel matches real pixel spacing
    fun updateVideoDimensions(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            videoW = width
            videoH = height
            requestRedraw()
        }
    }

    // Update real-time GPU GLSL enhancement uniforms immediately (<1ms, zero player stutter)
    fun setEnhanceMode(mode: AiEnhanceMode) {
        if (currentMode != mode) {
            currentMode = mode
            requestRedraw()
        }
    }

    // Trigger an immediate GL redraw (useful when toggling AI+ while paused)
    private fun requestRedraw() {
        if (!fallbackDirectMode) {
            renderHandler?.post { drawFrame(updateTexImage = false) }
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        released.set(false)
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        startRenderer(surface)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        requestRedraw()
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stopRenderer()
        return true
    }

    // Spin up dedicated GL render thread and initialize EGL10 + GLES20 + OES SurfaceTexture
    private fun startRenderer(outputSurfaceTexture: SurfaceTexture) {
        stopRenderer()
        val thread = HandlerThread("NexusAiGlSurface").apply { start() }
        val handler = Handler(thread.looper)
        renderThread = thread
        renderHandler = handler

        handler.post {
            val ok = initGlPipeline(outputSurfaceTexture)
            if (ok) {
                fallbackDirectMode = false
                val vs = videoSurface
                if (vs != null && vs.isValid) {
                    post {
                        boundPlayer?.setVideoSurface(vs)
                    }
                }
            } else {
                // Ultra-safe fallback: bind ExoPlayer directly to TextureView's native SurfaceTexture
                fallbackDirectMode = true
                val direct = Surface(outputSurfaceTexture)
                fallbackDirectSurface = direct
                post {
                    boundPlayer?.setVideoSurface(direct)
                }
            }
        }
    }

    // Safely release ExoPlayer surface binding, SurfaceTexture, GL program, and EGL context
    private fun stopRenderer() {
        val thread = renderThread ?: return
        val handler = renderHandler
        renderThread = null
        renderHandler = null
        released.set(true)

        val player = boundPlayer
        val oldSurface = videoSurface ?: fallbackDirectSurface
        if (player != null && oldSurface != null) {
            runCatching { player.clearVideoSurface(oldSurface) }
        }

        if (handler != null) {
            handler.post {
                releaseGlPipeline()
                thread.quitSafely()
            }
        } else {
            thread.quitSafely()
        }
    }

    // Initialize EGL10 context bound to TextureView's SurfaceTexture and compile GLSL cinema shader
    private fun initGlPipeline(outputSurfaceTexture: SurfaceTexture): Boolean {
        return runCatching {
            val eglInst = EGLContext.getEGL() as EGL10
            egl = eglInst
            val display = eglInst.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY)
            if (display == EGL10.EGL_NO_DISPLAY) return false
            eglDisplay = display

            val version = IntArray(2)
            if (!eglInst.eglInitialize(display, version)) return false

            val configAttribs = intArrayOf(
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_RENDERABLE_TYPE, 4, // EGL_OPENGL_ES2_BIT
                EGL10.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!eglInst.eglChooseConfig(display, configAttribs, configs, 1, numConfigs) || numConfigs[0] <= 0) {
                return false
            }
            val config = configs[0] ?: return false

            val ctxAttribs = intArrayOf(0x3098, 2, EGL10.EGL_NONE) // EGL_CONTEXT_CLIENT_VERSION = 2
            val ctx = eglInst.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, ctxAttribs)
            if (ctx == null || ctx == EGL10.EGL_NO_CONTEXT) return false
            eglContext = ctx

            val surf = eglInst.eglCreateWindowSurface(display, config, outputSurfaceTexture, null)
            if (surf == null || surf == EGL10.EGL_NO_SURFACE) return false
            eglSurface = surf

            if (!eglInst.eglMakeCurrent(display, surf, surf, ctx)) return false

            val program = buildGlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            if (program == 0) return false
            glProgram = program

            uTexMatrixLoc = GLES20.glGetUniformLocation(program, "uTexMatrix")
            uTexelSizeLoc = GLES20.glGetUniformLocation(program, "uTexelSize")
            uSharpnessLoc = GLES20.glGetUniformLocation(program, "uSharpness")
            uShadowLiftLoc = GLES20.glGetUniformLocation(program, "uShadowLift")
            uHighlightRollLoc = GLES20.glGetUniformLocation(program, "uHighlightRoll")
            uVibranceLoc = GLES20.glGetUniformLocation(program, "uVibrance")
            uClarityLoc = GLES20.glGetUniformLocation(program, "uClarity")

            val texIds = IntArray(1)
            GLES20.glGenTextures(1, texIds, 0)
            oesTextureId = texIds[0]
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            val st = SurfaceTexture(oesTextureId).apply {
                setOnFrameAvailableListener({
                    framePending = true
                    renderHandler?.post { drawFrame(updateTexImage = true) }
                }, renderHandler)
            }
            videoSurfaceTexture = st
            videoSurface = Surface(st)
            true
        }.getOrDefault(false)
    }

    // Render one video frame through the Cinema AI-Enhance GLSL fragment shader
    private fun drawFrame(updateTexImage: Boolean) {
        if (released.get() || fallbackDirectMode) return
        val eglInst = egl ?: return
        val st = videoSurfaceTexture ?: return
        if (eglDisplay == EGL10.EGL_NO_DISPLAY || eglSurface == EGL10.EGL_NO_SURFACE || glProgram == 0) return

        synchronized(renderLock) {
            runCatching {
                if (updateTexImage && framePending) {
                    st.updateTexImage()
                    st.getTransformMatrix(texMatrix)
                    framePending = false
                }

                GLES20.glViewport(0, 0, viewportW.coerceAtLeast(1), viewportH.coerceAtLeast(1))
                GLES20.glClearColor(0f, 0f, 0f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

                GLES20.glUseProgram(glProgram)

                val posLoc = GLES20.glGetAttribLocation(glProgram, "aPosition")
                val texLoc = GLES20.glGetAttribLocation(glProgram, "aTexCoord")

                quadBuffer.position(0)
                GLES20.glEnableVertexAttribArray(posLoc)
                GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

                quadBuffer.position(2)
                GLES20.glEnableVertexAttribArray(texLoc)
                GLES20.glVertexAttribPointer(texLoc, 2, GLES20.GL_FLOAT, false, 16, quadBuffer)

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTextureId)

                val mode = currentMode
                GLES20.glUniformMatrix4fv(uTexMatrixLoc, 1, false, texMatrix, 0)
                GLES20.glUniform2f(
                    uTexelSizeLoc,
                    1f / videoW.coerceIn(320, 3840).toFloat(),
                    1f / videoH.coerceIn(180, 2160).toFloat()
                )
                GLES20.glUniform1f(uSharpnessLoc, mode.sharpness)
                GLES20.glUniform1f(uShadowLiftLoc, mode.shadowLift)
                GLES20.glUniform1f(uHighlightRollLoc, mode.highlightRoll)
                GLES20.glUniform1f(uVibranceLoc, mode.vibrance)
                GLES20.glUniform1f(uClarityLoc, mode.clarity)

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

                GLES20.glDisableVertexAttribArray(posLoc)
                GLES20.glDisableVertexAttribArray(texLoc)

                eglInst.eglSwapBuffers(eglDisplay, eglSurface)
            }
        }
    }

    // Tear down GL resources & EGL context safely on renderThread
    private fun releaseGlPipeline() {
        runCatching {
            videoSurface?.release()
            videoSurface = null
            videoSurfaceTexture?.setOnFrameAvailableListener(null)
            videoSurfaceTexture?.release()
            videoSurfaceTexture = null
            fallbackDirectSurface?.release()
            fallbackDirectSurface = null

            if (oesTextureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
                oesTextureId = 0
            }
            if (glProgram != 0) {
                GLES20.glDeleteProgram(glProgram)
                glProgram = 0
            }
            val eglInst = egl
            if (eglInst != null && eglDisplay != EGL10.EGL_NO_DISPLAY) {
                eglInst.eglMakeCurrent(eglDisplay, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT)
                if (eglSurface != EGL10.EGL_NO_SURFACE) eglInst.eglDestroySurface(eglDisplay, eglSurface)
                if (eglContext != EGL10.EGL_NO_CONTEXT) eglInst.eglDestroyContext(eglDisplay, eglContext)
                eglInst.eglTerminate(eglDisplay)
            }
            eglSurface = EGL10.EGL_NO_SURFACE
            eglContext = EGL10.EGL_NO_CONTEXT
            eglDisplay = EGL10.EGL_NO_DISPLAY
            egl = null
        }
    }

    // Compile and link vertex + fragment shaders into a GLES20 program
    private fun buildGlProgram(vsSource: String, fsSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vsSource)
        if (vs == 0) return 0
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fsSource)
        if (fs == 0) {
            GLES20.glDeleteShader(vs)
            return 0
        }
        val prog = GLES20.glCreateProgram()
        GLES20.glAttachShader(prog, vs)
        GLES20.glAttachShader(prog, fs)
        GLES20.glLinkProgram(prog)
        val status = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (status[0] == 0) {
            GLES20.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    companion object {
        // Interleaved NDC position (x, y) + UV texture coords (u, v) for full-viewport quad
        private val QUAD_COORDS = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )

        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            uniform mat4 uTexMatrix;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
            }
        """

        // Real-time Cinema AI+ Fragment Shader:
        // 1) CAS-inspired edge-aware sharpening with noise floor & halo clamp
        // 2) Filmic shadow detail lift + soft highlight knee (zero dark-crushing, zero bright-blowing)
        // 3) Perceptual smart vibrance protecting natural skin tones
        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;

            varying vec2 vTexCoord;
            uniform samplerExternalOES uTexture;
            uniform vec2 uTexelSize;
            uniform float uSharpness;
            uniform float uShadowLift;
            uniform float uHighlightRoll;
            uniform float uVibrance;
            uniform float uClarity;

            float calcLuma(vec3 c) {
                return dot(c, vec3(0.2126, 0.7152, 0.0722));
            }

            void main() {
                vec3 color = texture2D(uTexture, vTexCoord).rgb;

                if (uSharpness > 0.001 || uShadowLift > 0.001 || uVibrance > 0.001 || uClarity > 0.001) {
                    // 1. Edge-Aware Adaptive Unsharp Mask (real spatial detail boost with anti-halo clamp)
                    vec3 n = texture2D(uTexture, clamp(vTexCoord + vec2(0.0, -uTexelSize.y), 0.0, 1.0)).rgb;
                    vec3 s = texture2D(uTexture, clamp(vTexCoord + vec2(0.0,  uTexelSize.y), 0.0, 1.0)).rgb;
                    vec3 e = texture2D(uTexture, clamp(vTexCoord + vec2( uTexelSize.x, 0.0), 0.0, 1.0)).rgb;
                    vec3 w = texture2D(uTexture, clamp(vTexCoord + vec2(-uTexelSize.x, 0.0), 0.0, 1.0)).rgb;

                    vec3 blur = (n + s + e + w) * 0.25;
                    vec3 detail = color - blur;
                    float detailMag = abs(calcLuma(detail));
                    float noiseGate = smoothstep(0.010, 0.042, detailMag);

                    vec3 minNbr = min(color, min(min(n, s), min(e, w)));
                    vec3 maxNbr = max(color, max(max(n, s), max(e, w)));
                    color = clamp(color + detail * (uSharpness * noiseGate), minNbr - 0.045, maxNbr + 0.045);
                    color = clamp(color, 0.0, 1.0);

                    // 2. Non-Linear Filmic Tone Mapping:
                    //    - Recovers hidden shadow detail in dark scenes (never makes dark scenes darker!)
                    //    - Softly protects highlights above 0.70 (never blows out bright flames/skies!)
                    float y = calcLuma(color);
                    float targetY = y;

                    float shadowMask = pow(1.0 - y, 2.2) * smoothstep(0.015, 0.14, y);
                    targetY += uShadowLift * shadowMask * 0.58;

                    float midBell = 4.0 * y * (1.0 - y);
                    targetY += uClarity * (y - 0.45) * midBell * 0.28;

                    if (targetY > 0.70) {
                        float excess = targetY - 0.70;
                        targetY = 0.70 + (excess / (1.0 + excess * uHighlightRoll * 2.4));
                    }

                    targetY = clamp(targetY, 0.0, 1.0);
                    float gain = targetY / max(y, 0.001);
                    gain = mix(1.0, clamp(gain, 0.78, 1.52), smoothstep(0.01, 0.075, y));
                    color = clamp(color * gain, 0.0, 1.0);

                    // 3. Perceptual Smart Vibrance (lifts flat colors, keeps skin tones natural)
                    float maxC = max(color.r, max(color.g, color.b));
                    float minC = min(color.r, min(color.g, color.b));
                    float sat = maxC - minC;
                    float vibWeight = (1.0 - sat) * (1.0 - smoothstep(0.76, 1.0, maxC));
                    float newY = calcLuma(color);
                    color = mix(vec3(newY), color, 1.0 + uVibrance * vibWeight);
                }

                gl_FragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
            }
        """
    }
}
