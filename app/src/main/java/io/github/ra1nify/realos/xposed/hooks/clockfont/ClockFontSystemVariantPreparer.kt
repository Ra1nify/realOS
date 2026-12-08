package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.content.Context
import io.github.ra1nify.realos.clockfont.ClockFontSystemVariant
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Prepares SystemUI clock-font variants. */
internal object ClockFontSystemVariantPreparer {

    private const val TAG = "RealOS-ClockFontHost"

    private val preparing = AtomicBoolean(false)
    private val dirty = AtomicBoolean(false)

    /** Bumped by [reset]; a worker whose generation is stale discards its result. */
    private val generation = AtomicInteger(0)

    @Volatile
    private var retryRequest: (() -> Unit)? = null

    fun prepare(
        context: Context,
        entries: List<ClockFontEntry>,
        profile: ClockFontSystemVariant.Profile,
        profileTag: String,
        readBytes: (ClockFontEntry) -> ByteArray?,
        onPrepared: () -> Unit,
        warn: (String, String) -> Unit,
        retry: () -> Unit
    ) {
        if (entries.isEmpty()) return
        retryRequest = retry
        if (!preparing.compareAndSet(false, true)) {
            dirty.set(true)
            return
        }
        val workerGeneration = generation.get()

        Thread(
            {
                try {
                    runPrepare(
                        context,
                        entries,
                        profile,
                        profileTag,
                        readBytes,
                        onPrepared,
                        warn,
                        workerGeneration
                    )
                } finally {
                    preparing.set(false)
                    if (generation.get() == workerGeneration) {
                        val next = retryRequest
                        retryRequest = null
                        if (dirty.getAndSet(false)) runCatching { next?.invoke() }
                    }
                }
            },
            "RealOS-ClockFontSysVariant"
        ).apply { isDaemon = true }.start()
    }

    /** Runs one preparation pass; a stale [workerGeneration] aborts without publishing. */
    private fun runPrepare(
        context: Context,
        entries: List<ClockFontEntry>,
        profile: ClockFontSystemVariant.Profile,
        profileTag: String,
        readBytes: (ClockFontEntry) -> ByteArray?,
        onPrepared: () -> Unit,
        warn: (String, String) -> Unit,
        workerGeneration: Int
    ) {
        var preparedCount = 0
        var failed = 0
        for (entry in entries) {
            if (generation.get() != workerGeneration) return
            val file = ClockFontSystemVariantFiles.file(context, profileTag, entry.id)
            if (file.isFile && file.length() > 0) {
                preparedCount++
                continue
            }
            val bytes = readBytes(entry)
            if (bytes == null) {
                failed++
                continue
            }
            if (bytes.size > ClockFontSystemVariantFiles.MAX_BYTES) {
                warn(
                    "sys-size:${entry.id}",
                    "system variant skipped for ${entry.id}: size=${bytes.size}"
                )
                failed++
                continue
            }
            val normalized = ClockFontSystemVariant.normalize(bytes, profile)
            if (normalized == null ||
                !ClockFontSystemVariantFiles.writeAtomically(file, normalized)
            ) {
                failed++
                continue
            }
            preparedCount++
        }
        if (generation.get() != workerGeneration) return

        if (preparedCount > 0) {
            runCatching { onPrepared() }
            Log.i(
                TAG,
                "HookPoint[clockfont_system_variant] state=FOUND " +
                    "prepared=$preparedCount failed=$failed total=${entries.size}"
            )
        } else if (failed > 0) {
            Log.w(
                TAG,
                "HookPoint[clockfont_system_variant] state=ERROR " +
                    "prepared=0 failed=$failed total=${entries.size}"
            )
        }
    }

    fun reset() {
        generation.incrementAndGet()
        preparing.set(false)
        dirty.set(false)
        retryRequest = null
    }
}
