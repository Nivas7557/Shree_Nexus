package tv.shree.nexus

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import tv.shree.nexus.engine.CrashLogger
import tv.shree.nexus.engine.MemoryGuardEngine

/**
 * Process-level Application entry point for ShreeNexus TV Suite.
 * Ensures uncaught exception logging and Android ComponentCallbacks2 low-memory / LMKD trim
 * handlers are active immediately at process boot — even before MainActivity attaches or while
 * background sync jobs execute on low-RAM 2K Google TV boxes.
 */
class ShreeNexusApplication : Application() {

    companion object {
        // Shared application-scoped IO dispatcher for non-blocking disposal and cleanup work
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        MemoryGuardEngine.initialize(this)
    }

    // Dispatch process-wide OS trim callbacks into MemoryGuardEngine
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        MemoryGuardEngine.handleTrimMemory(this, level, source = "APP")
    }

    // Dispatch emergency low-memory callback before Android lmkd terminates the process
    override fun onLowMemory() {
        super.onLowMemory()
        MemoryGuardEngine.handleLowMemory(this, source = "APP")
    }
}
