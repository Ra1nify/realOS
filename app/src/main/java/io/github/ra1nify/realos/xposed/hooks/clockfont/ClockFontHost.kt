package io.github.ra1nify.realos.xposed.hooks.clockfont

import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.graphics.Typeface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.libxposed.api.XposedModule
import io.github.ra1nify.realos.clockfont.ClockFontContract
import io.github.ra1nify.realos.clockfont.ClockFontType
import io.github.ra1nify.realos.util.RealOSLog as Log
import io.github.ra1nify.realos.util.ModuleTeardown
import org.json.JSONArray
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

private typealias Entry = ClockFontEntry

/** Host-side clock-font metadata. */
internal object ClockFontHost : ClockFontTypefaceHost {

    private const val TAG = "RealOS-ClockFontHost"

    /** Provider refresh backoff: 1 s, doubling up to [MAX_BACKOFF_SHIFT] doublings. */
    private const val REFRESH_BACKOFF_BASE_MS = 1_000L
    private const val MAX_BACKOFF_SHIFT = 5

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var module: XposedModule? = null

    @Volatile
    private var remotePrefs: SharedPreferences? = null

    @Volatile
    private var lastRemoteRevision: Long = Long.MIN_VALUE

    /** Host provider observer, released by [invalidate]. */
    @Volatile
    private var providerObserver: ContentObserver? = null

    @Volatile
    private var cachedEntries: List<Entry> = emptyList()

    @Volatile
    private var entriesById: Map<String, Entry> = emptyMap()

    private fun setCachedEntries(entries: List<Entry>) {
        cachedEntries = entries
        entriesById = entries.associateBy { it.id }
    }

    override fun entryById(id: String): ClockFontEntry? = entriesById[id]

    @Volatile
    private var statusBarClockEnabled = false

    @Volatile
    private var foregroundAvoidEnabled = true

    @Volatile
    private var systemClockChangeListener: (() -> Unit)? = null

    private val isObserving = AtomicBoolean(false)
    private val isRefreshing = AtomicBoolean(false)
    private val providerSeedAttempted = AtomicBoolean(false)
    private val refreshFailures = AtomicInteger(0)
    private val warned = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var nextRefreshAt = 0L

    @Volatile
    private var remoteSnapshotLogged = false

    /** True while [cachedEntries] comes from accepted remote metadata. */
    @Volatile
    private var remoteSnapshotActive = false

    override fun hostContext(): Context? = appContext

    override fun hostModule(): XposedModule? = module

    override fun hasRemotePrefs(): Boolean = remotePrefs != null

    override fun hostEntries(): List<ClockFontEntry> = cachedEntries

    override fun prepareSystemVariants() {
        appContext?.let { prepareSystemVariantsAsync(it) }
    }

    @Synchronized
    fun attach(module: XposedModule, context: Context) {
        ModuleTeardown.register("clockfont.host") { invalidate() }
        val app = context.applicationContext ?: context
        appContext = app
        this.module = module
        ensureObserver(app)

        // Re-fetch on every attach: a cached handle never sees later publishes.
        val prefs = runCatching {
            module.getRemotePreferences(ClockFontContract.REMOTE_PREFS)
        }.onFailure {
            warnOnce("remote-prefs", "remote preferences unavailable: ${it.message}")
        }.getOrNull()

        if (prefs == null) {
            warnOnce(
                "remote-snapshot-unavailable",
                "HookPoint[clockfont_remote_snapshot] state=MISSING " +
                    "(remote preferences unavailable)"
            )
            if (!seedFromProviderOnce(app)) refreshAsync(app)
            if (statusBarClockEnabled) prepareSystemVariantsAsync(app)
            return
        }

        remotePrefs = prefs
        statusBarClockEnabled = prefs.getBoolean(
            ClockFontContract.REMOTE_KEY_STATUS_BAR_CLOCK,
            false
        )
        foregroundAvoidEnabled = prefs.getBoolean(
            ClockFontContract.REMOTE_KEY_FOREGROUND_AVOID,
            true
        )
        val rev = prefs.getLong(ClockFontContract.REMOTE_KEY_REVISION, 0L)
        if (rev == lastRemoteRevision && cachedEntries.isNotEmpty()) {
            if (statusBarClockEnabled) prepareSystemVariantsAsync(app)
            return
        }

        val snapshot = parseRemote(prefs)
        if (snapshot != null) {
            if (cachedEntries != snapshot) {
                ClockFontTypefaceFactory.clearCache()
                setCachedEntries(snapshot)
            }
            remoteSnapshotActive = true
            lastRemoteRevision = rev
            if (!remoteSnapshotLogged) {
                remoteSnapshotLogged = true
                Log.i(
                    TAG,
                    "HookPoint[clockfont_remote_snapshot] state=FOUND " +
                        "entries=${snapshot.size} " +
                        "rev=${prefs.getLong(ClockFontContract.REMOTE_KEY_REVISION, 0)}"
                )
            }
            if (statusBarClockEnabled) prepareSystemVariantsAsync(app)
            return
        }

        // Remote metadata is authoritative.
        warnOnce(
            "remote-snapshot-incomplete",
            "HookPoint[clockfont_remote_snapshot] state=MISSING (incomplete remote metadata)"
        )
        seedFromProviderOnce(app)
        refreshAsync(app)
        if (statusBarClockEnabled) prepareSystemVariantsAsync(app)
    }

    /**
     * Re-fetches the remote handle after provider writes. Revision-gated, so an
     * unchanged publish costs one handle fetch and no parse or cache clear.
     */
    private fun refreshRemoteSnapshot(context: Context) {
        val currentModule = module ?: return
        val prefs = runCatching {
            currentModule.getRemotePreferences(ClockFontContract.REMOTE_PREFS)
        }.getOrNull() ?: return
        remotePrefs = prefs
        val statusNow = prefs.getBoolean(
            ClockFontContract.REMOTE_KEY_STATUS_BAR_CLOCK,
            statusBarClockEnabled
        )
        val statusChanged = statusNow != statusBarClockEnabled
        statusBarClockEnabled = statusNow
        val foregroundNow = prefs.getBoolean(
            ClockFontContract.REMOTE_KEY_FOREGROUND_AVOID,
            foregroundAvoidEnabled
        )
        val foregroundChanged = foregroundNow != foregroundAvoidEnabled
        foregroundAvoidEnabled = foregroundNow
        val rev = prefs.getLong(ClockFontContract.REMOTE_KEY_REVISION, 0L)
        val revChanged = rev != lastRemoteRevision
        if (!revChanged && !statusChanged && !foregroundChanged) return
        lastRemoteRevision = rev
        val snapshot = parseRemote(prefs)
        if (snapshot != null) {
            if (cachedEntries != snapshot) {
                ClockFontTypefaceFactory.clearCache()
                setCachedEntries(snapshot)
            }
            remoteSnapshotActive = true
        }
        if (statusBarClockEnabled) prepareSystemVariantsAsync(context)
        if (revChanged || statusChanged || foregroundChanged) systemClockChangeListener?.invoke()
    }

    /** Seeds provider entries once per process. */
    private fun seedFromProviderOnce(context: Context): Boolean {
        if (!providerSeedAttempted.compareAndSet(false, true)) return false
        val result = queryEntries(context)
        if (result == null) {
            Log.w(
                TAG,
                "HookPoint[clockfont_provider_snapshot] state=MISSING (provider unavailable)"
            )
            return false
        }
        mergeProviderEntries(result)
        Log.i(
            TAG,
            "HookPoint[clockfont_provider_snapshot] state=FOUND entries=${result.size}"
        )
        return true
    }

    fun context(): Context? = appContext

    fun isAttached(): Boolean = module != null

    fun isStatusBarClockEnabled(): Boolean = statusBarClockEnabled

    fun isForegroundAvoidEnabled(): Boolean = foregroundAvoidEnabled

    /** Notifies SystemUI to refresh live clocks. */
    fun setSystemClockChangeListener(listener: (() -> Unit)?) {
        systemClockChangeListener = listener
        if (listener != null) appContext?.let { prepareSystemVariantsAsync(it) }
    }

    /** Visible custom values, from the cached snapshot only. */
    fun listValues(): List<String> = cachedEntries.filterNot { it.hidden }.map { it.value }

    fun isCustom(value: String?): Boolean = ClockFontContract.idFromValue(value) != null

    fun isFlex(value: String?): Boolean {
        val id = ClockFontContract.idFromValue(value) ?: return false
        val entry = entriesById[id]
        if (entry != null) return entry.type == ClockFontType.FLEX
        // Fail closed without a snapshot.
        appContext?.let { refreshAsync(it) }
        return false
    }

    fun isDynamicWeight(value: String?): Boolean {
        val id = ClockFontContract.idFromValue(value) ?: return false
        val entry = entriesById[id]
        if (entry != null) return entry.dynamicWeight
        // Fail closed without a snapshot.
        appContext?.let { refreshAsync(it) }
        return false
    }

    fun buildTypeface(
        context: Context?,
        value: String?,
        weight: Int,
        height: Int,
        origin: String,
        normalizeMetrics: Boolean = false
    ): Typeface? = ClockFontTypefaceFactory.build(
        this,
        context,
        value,
        weight,
        height,
        origin,
        normalizeMetrics
    )

    internal fun effectiveHeight(type: ClockFontType, height: Int): Int =
        ClockFontTypefaceFactory.effectiveHeight(type, height)

    @Synchronized
    fun invalidate() {
        providerObserver?.let { registered ->
            runCatching { appContext?.contentResolver?.unregisterContentObserver(registered) }
                .onFailure { Log.w(TAG, "failed to unregister ContentObserver: ${it.message}") }
        }
        providerObserver = null
        isObserving.set(false)
        remotePrefs = null
        lastRemoteRevision = Long.MIN_VALUE
        module = null
        setCachedEntries(emptyList())
        statusBarClockEnabled = false
        foregroundAvoidEnabled = true
        systemClockChangeListener = null
        remoteSnapshotLogged = false
        remoteSnapshotActive = false
        providerSeedAttempted.set(false)
        isRefreshing.set(false)
        refreshFailures.set(0)
        nextRefreshAt = 0L
        ClockFontSystemVariantPreparer.reset()
        ClockFontTypefaceFactory.clearCache()
    }

    /** Returns null when no published snapshot exists. */
    private fun parseRemote(prefs: SharedPreferences): List<Entry>? {
        val version = prefs.getInt(ClockFontContract.REMOTE_KEY_VERSION, 0)
        if (version < ClockFontContract.REMOTE_CONFIG_VERSION) return null
        // Missing entries indicate an incomplete publish.
        val raw = prefs.getString(ClockFontContract.REMOTE_KEY_ENTRIES, null) ?: return null

        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
                    add(
                        Entry(
                            id = id,
                            displayName = item.optString("displayName", id),
                            type = ClockFontType.fromWire(item.optString("type")),
                            dynamicWeight = item.optBoolean("dynamicWeight", true),
                            hidden = item.optBoolean("hidden", false)
                        )
                    )
                }
            }
        }.onFailure {
            warnOnce("remote-parse", "invalid remote clock-font metadata: ${it.message}")
        }.getOrNull()
    }

    /** Prepares SystemUI variants off the render path. */
    private fun prepareSystemVariantsAsync(context: Context) {
        // SystemUI-only preparation.
        if (systemClockChangeListener == null) return
        if (!statusBarClockEnabled) return
        val entries = cachedEntries
        if (entries.isEmpty()) return

        val request: () -> Unit = { prepareSystemVariantsAsync(context) }
        ClockFontSystemVariantPreparer.prepare(
            context = context,
            entries = entries,
            profile = ClockFontTypefaceFactory.stockProfile,
            profileTag = ClockFontTypefaceFactory.profileTag,
            readBytes = { ClockFontTypefaceFactory.readEntryBytes(this, it) },
            onPrepared = { systemClockChangeListener?.invoke() },
            warn = ::warnOnce,
            retry = request
        )
    }

    private fun ensureObserver(context: Context) {
        if (!isObserving.compareAndSet(false, true)) return
        runCatching {
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean, uri: Uri?) {
                    Log.i(TAG, "clock-font provider changed, refreshing cache")
                    ClockFontTypefaceFactory.clearCache()
                    refreshRemoteSnapshot(context)
                    refreshAsync(context)
                }
            }
            context.contentResolver.registerContentObserver(
                ClockFontContract.FONTS_URI,
                true,
                observer
            )
            providerObserver = observer
        }.onFailure {
            isObserving.set(false)
            Log.w(TAG, "failed to register ContentObserver: ${it.message}")
        }
    }

    override fun refreshAsync(context: Context) {
        // Backs off after provider failures so render-path misses cannot spawn threads per frame.
        val now = SystemClock.elapsedRealtime()
        if (now < nextRefreshAt) return
        if (!isRefreshing.compareAndSet(false, true)) return
        Thread({
            try {
                val result = queryEntries(context)
                if (result != null) {
                    refreshFailures.set(0)
                    nextRefreshAt = 0L
                    mergeProviderEntries(result)
                    Log.d(TAG, "refreshed ${result.size} clock font(s) from provider")
                } else {
                    scheduleRefreshBackoff()
                }
            } finally {
                isRefreshing.set(false)
            }
        }, "RealOS-ClockFontRefresh").start()
    }

    private fun scheduleRefreshBackoff() {
        val attempt = refreshFailures.incrementAndGet().coerceAtMost(MAX_BACKOFF_SHIFT)
        val delay = REFRESH_BACKOFF_BASE_MS shl (attempt - 1)
        nextRefreshAt = SystemClock.elapsedRealtime() + delay
    }

    /**
     * Merges provider entries into the host snapshot.
     *
     * Remote metadata stays authoritative: when a remote snapshot exists, provider entries only
     * fill ids it does not describe. Without remote metadata the provider owns the snapshot, so an
     * empty result clears stale entries.
     */
    private fun mergeProviderEntries(provider: List<Entry>) {
        val remoteAuthoritative = remoteSnapshotActive
        if (remoteAuthoritative) {
            if (provider.isEmpty() && cachedEntries.isNotEmpty()) return
            val merged = LinkedHashMap<String, Entry>()
            cachedEntries.forEach { merged[it.id] = it }
            provider.forEach { merged.putIfAbsent(it.id, it) }
            setCachedEntries(merged.values.toList())
            return
        }
        if (cachedEntries == provider) return
        setCachedEntries(provider)
    }

    private fun queryEntries(context: Context): List<Entry>? {
        val uri = ClockFontContract.FONTS_URI
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(
                    ClockFontContract.COLUMN_ID,
                    ClockFontContract.COLUMN_DISPLAY_NAME,
                    ClockFontContract.COLUMN_TYPE,
                    ClockFontContract.COLUMN_DYNAMIC_WEIGHT,
                    ClockFontContract.COLUMN_HIDDEN
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndex(ClockFontContract.COLUMN_ID)
                val nameIndex = cursor.getColumnIndex(ClockFontContract.COLUMN_DISPLAY_NAME)
                val typeIndex = cursor.getColumnIndex(ClockFontContract.COLUMN_TYPE)
                val weightIndex = cursor.getColumnIndex(ClockFontContract.COLUMN_DYNAMIC_WEIGHT)
                val hiddenIndex = cursor.getColumnIndex(ClockFontContract.COLUMN_HIDDEN)
                if (idIndex < 0) return@use emptyList()
                buildList {
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(idIndex) ?: continue
                        val dynamicWeight = if (weightIndex >= 0) cursor.getInt(weightIndex) != 0 else true
                        val hidden = hiddenIndex >= 0 && cursor.getInt(hiddenIndex) != 0
                        add(
                            Entry(
                                id = id,
                                displayName = if (nameIndex >= 0) cursor.getString(nameIndex) ?: id else id,
                                type = if (typeIndex >= 0) {
                                    ClockFontType.fromWire(cursor.getString(typeIndex))
                                } else {
                                    ClockFontType.FIXED
                                },
                                dynamicWeight = dynamicWeight,
                                hidden = hidden
                            )
                        )
                    }
                }
            } ?: emptyList()
        }.onFailure {
            warnOnce("query", "clock-font provider unavailable: ${it.message}")
        }.getOrNull()
    }

    override fun warnOnce(key: String, message: String) {
        if (warned.add(key)) Log.w(TAG, message)
    }
}
