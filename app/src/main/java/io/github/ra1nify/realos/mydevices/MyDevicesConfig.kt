package io.github.ra1nify.realos.mydevices

import android.content.Context
import android.content.SharedPreferences
import io.github.ra1nify.realos.service.XposedServiceManager
import io.github.ra1nify.realos.util.RealOSLog as Log
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import org.json.JSONArray

enum class UrlValidationError {
    EMPTY,
    INVALID_URL,
    CLEARTEXT_DISABLED,
    CLEARTEXT_PUBLIC_BLOCKED,
    UNSUPPORTED_SCHEME,
}

sealed interface UrlCheckResult {
    data class Valid(val normalizedHttpUrl: String, val isCleartext: Boolean, val isLan: Boolean) : UrlCheckResult
    data class Invalid(val error: UrlValidationError) : UrlCheckResult
}

/**
 * Local storage for the Home Assistant Device Space integration. Credentials stay in
 * app-private storage; only the master switch reaches remote preferences.
 */
object MyDevicesConfig {

    private const val TAG = "RealOS-MyDevicesConfig"

    private fun local(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(MyDevicesContract.LOCAL_PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        local(context).getBoolean(MyDevicesContract.KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        local(context).edit().putBoolean(MyDevicesContract.KEY_ENABLED, enabled).apply()
        syncEnabledToRemote(context, enabled)
        Log.i(TAG, "setEnabled=$enabled")
    }

    fun syncEnabledToRemote(context: Context, enabled: Boolean = isEnabled(context)) {
        if (!XposedServiceManager.writeRemotePreferences(MyDevicesContract.REMOTE_PREFS) {
                it.putBoolean(MyDevicesContract.KEY_ENABLED, enabled)
            }
        ) {
            Log.w(TAG, "Remote write failed; MyDevices keeps previous enabled state")
        }
    }

    fun isSystemControlsEnabled(context: Context): Boolean =
        local(context).getBoolean(MyDevicesContract.KEY_SYSTEM_CONTROLS_ENABLED, false)

    fun setSystemControlsEnabled(context: Context, enabled: Boolean) {
        local(context).edit().putBoolean(MyDevicesContract.KEY_SYSTEM_CONTROLS_ENABLED, enabled).apply()
        syncSystemControlsToRemote(context, enabled)
        Log.i(TAG, "setSystemControlsEnabled=$enabled")
    }

    fun syncSystemControlsToRemote(
        context: Context,
        enabled: Boolean = isSystemControlsEnabled(context),
    ) {
        if (!XposedServiceManager.writeRemotePreferences(MyDevicesContract.REMOTE_PREFS) {
                it.putBoolean(MyDevicesContract.KEY_SYSTEM_CONTROLS_ENABLED, enabled)
            }
        ) {
            Log.w(TAG, "Remote write failed; MyDevices keeps previous system_controls state")
        }
    }

    /** Temporary switch controlling whether cleartext http:// / ws:// is permitted on LAN hosts. */
    fun isAllowLanCleartext(context: Context): Boolean =
        local(context).getBoolean(MyDevicesContract.KEY_ALLOW_LAN_CLEARTEXT, false)

    fun setAllowLanCleartext(context: Context, allow: Boolean) {
        local(context).edit().putBoolean(MyDevicesContract.KEY_ALLOW_LAN_CLEARTEXT, allow).apply()
        Log.i(TAG, "setAllowLanCleartext=$allow")
    }

    fun getBaseUrl(context: Context): String =
        local(context).getString(MyDevicesContract.KEY_BASE_URL, "")?.trim().orEmpty()

    fun setBaseUrl(context: Context, rawUrl: String) {
        val normalized = normalizeInputUrl(rawUrl)
        local(context).edit().putString(MyDevicesContract.KEY_BASE_URL, normalized).apply()
    }

    fun getToken(context: Context): String =
        local(context).getString(MyDevicesContract.KEY_TOKEN, "")?.trim().orEmpty()

    fun setToken(context: Context, token: String) {
        local(context).edit().putString(MyDevicesContract.KEY_TOKEN, token.trim()).apply()
    }

    fun getSelectedEntityIds(context: Context): LinkedHashSet<String> {
        val raw = local(context).getString(MyDevicesContract.KEY_SELECTED_IDS, null)
            ?: return LinkedHashSet()
        return runCatching {
            val arr = JSONArray(raw)
            val result = LinkedHashSet<String>(minOf(arr.length(), MyDevicesContract.MAX_SELECTED_ENTITIES))
            for (i in 0 until minOf(arr.length(), MyDevicesContract.MAX_SELECTED_ENTITIES)) {
                val id = arr.optString(i).trim()
                if (SmartDeviceDomain.fromEntityId(id) != null) {
                    result.add(id)
                }
            }
            result
        }.getOrElse { LinkedHashSet() }
    }

    fun setSelectedEntityIds(context: Context, ids: Set<String>) {
        val clean = JSONArray()
        var count = 0
        for (raw in ids) {
            if (count >= MyDevicesContract.MAX_SELECTED_ENTITIES) break
            val id = raw.trim()
            if (SmartDeviceDomain.fromEntityId(id) != null) {
                clean.put(id)
                count++
            }
        }
        local(context).edit().putString(MyDevicesContract.KEY_SELECTED_IDS, clean.toString()).apply()
    }

    fun toggleEntitySelected(context: Context, entityId: String, selected: Boolean): Boolean {
        val domain = SmartDeviceDomain.fromEntityId(entityId) ?: return false
        val current = getSelectedEntityIds(context)
        if (selected) {
            if (entityId !in current && current.size >= MyDevicesContract.MAX_SELECTED_ENTITIES) {
                return false
            }
            current.add(entityId)
        } else {
            current.remove(entityId)
        }
        setSelectedEntityIds(context, current)
        // Recompute projected snapshot against updated selection immediately.
        val cachedAvailable = getCachedAvailableEntities(context)
        if (cachedAvailable.isNotEmpty()) {
            saveCachedSnapshot(context, cachedAvailable.filter { it.entityId in current })
        }
        return domain.wireName.isNotEmpty()
    }

    fun getCachedAvailableEntities(context: Context): List<SmartDevice> =
        SmartDevice.fromJsonArray(
            local(context).getString(MyDevicesContract.KEY_AVAILABLE_ENTITIES_JSON, null),
            MyDevicesContract.MAX_AVAILABLE_ENTITIES,
        )

    fun saveCachedAvailableEntities(context: Context, entities: List<SmartDevice>) {
        val json = SmartDevice.toJsonArray(entities, MyDevicesContract.MAX_AVAILABLE_ENTITIES)
        local(context).edit().putString(MyDevicesContract.KEY_AVAILABLE_ENTITIES_JSON, json).apply()
    }

    fun getCachedSnapshot(context: Context): List<SmartDevice> =
        SmartDevice.fromJsonArray(
            local(context).getString(MyDevicesContract.KEY_CACHED_SNAPSHOT_JSON, null),
            MyDevicesContract.MAX_SELECTED_ENTITIES,
        )

    fun saveCachedSnapshot(context: Context, snapshot: List<SmartDevice>) {
        val json = SmartDevice.toJsonArray(snapshot, MyDevicesContract.MAX_SELECTED_ENTITIES)
        local(context).edit().putString(MyDevicesContract.KEY_CACHED_SNAPSHOT_JSON, json).apply()
    }

    fun getSelectedControls(context: Context): List<SmartDevice> =
        SmartDevice.fromJsonArray(
            local(context).getString(MyDevicesContract.KEY_SELECTED_CONTROLS_JSON, null),
            MyDevicesContract.MAX_SELECTED_ENTITIES,
        ).filter { it.entityId.startsWith(MyDevicesContract.CONTROL_ID_PREFIX) }

    fun setSelectedControlsForProvider(
        context: Context,
        providerPackage: String,
        selectedForProvider: List<SmartDevice>,
    ) {
        val pkgPrefix = "${MyDevicesContract.CONTROL_ID_PREFIX}$providerPackage/"
        val kept = getSelectedControls(context)
            .filterNot { it.entityId.startsWith(pkgPrefix) }
        val merged = (kept + selectedForProvider).distinctBy { it.entityId }
            .take(MyDevicesContract.MAX_SELECTED_ENTITIES)
        val json = SmartDevice.toJsonArray(merged, MyDevicesContract.MAX_SELECTED_ENTITIES)
        local(context).edit().putString(MyDevicesContract.KEY_SELECTED_CONTROLS_JSON, json).apply()
        Log.i(TAG, "setSelectedControlsForProvider pkg=$providerPackage count=${selectedForProvider.size} total=${merged.size}")
    }

    fun removeSelectedControl(context: Context, entityId: String): Boolean {
        val current = getSelectedControls(context)
        val updated = current.filterNot { it.entityId == entityId }
        if (updated.size == current.size) return false
        val json = SmartDevice.toJsonArray(updated, MyDevicesContract.MAX_SELECTED_ENTITIES)
        local(context).edit().putString(MyDevicesContract.KEY_SELECTED_CONTROLS_JSON, json).apply()
        return true
    }

    fun updateSelectedControlDevices(context: Context, updatedById: Map<String, SmartDevice>) {
        if (updatedById.isEmpty()) return
        val current = getSelectedControls(context)
        if (current.isEmpty()) return
        var changed = false
        val merged = current.map { existing ->
            val next = updatedById[existing.entityId]
            if (next != null && next != existing) {
                changed = true
                next
            } else {
                existing
            }
        }
        if (changed) {
            val json = SmartDevice.toJsonArray(merged, MyDevicesContract.MAX_SELECTED_ENTITIES)
            local(context).edit().putString(MyDevicesContract.KEY_SELECTED_CONTROLS_JSON, json).apply()
        }
    }

    fun redactToken(token: String): String {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length <= 6) return "***"
        return "${trimmed.take(3)}***${trimmed.takeLast(3)}"
    }

    fun normalizeInputUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.startsWith("ws://", ignoreCase = true) ->
                "http://" + trimmed.substring(5)
            trimmed.startsWith("wss://", ignoreCase = true) ->
                "https://" + trimmed.substring(6)
            else -> trimmed
        }
    }

    /** Validates scheme, host, port, and temporary LAN cleartext policy before any network I/O. */
    fun validateServerUrl(rawUrl: String, allowLanCleartext: Boolean): UrlCheckResult {
        val normalized = normalizeInputUrl(rawUrl)
        if (normalized.isEmpty()) return UrlCheckResult.Invalid(UrlValidationError.EMPTY)

        val uri = runCatching { URI(normalized) }.getOrNull()
            ?: return UrlCheckResult.Invalid(UrlValidationError.INVALID_URL)
        val scheme = uri.scheme?.lowercase() ?: return UrlCheckResult.Invalid(UrlValidationError.INVALID_URL)
        val host = uri.host?.trim().orEmpty()
        if (host.isEmpty()) return UrlCheckResult.Invalid(UrlValidationError.INVALID_URL)

        val isCleartext = when (scheme) {
            "https" -> false
            "http" -> true
            else -> return UrlCheckResult.Invalid(UrlValidationError.UNSUPPORTED_SCHEME)
        }
        val isLan = isLanHost(host)

        if (isCleartext) {
            if (!isLan) {
                return UrlCheckResult.Invalid(UrlValidationError.CLEARTEXT_PUBLIC_BLOCKED)
            }
            if (!allowLanCleartext) {
                return UrlCheckResult.Invalid(UrlValidationError.CLEARTEXT_DISABLED)
            }
        }

        val portPart = if (uri.port != -1) ":${uri.port}" else ""
        val hostFormatted = if (':' in host && !host.startsWith("[")) "[$host]" else host
        val basePath = uri.rawPath?.trimEnd('/') ?: ""
        return UrlCheckResult.Valid(
            normalizedHttpUrl = "$scheme://$hostFormatted$portPart$basePath",
            isCleartext = isCleartext,
            isLan = isLan,
        )
    }

    /** Matches localhost, RFC1918, link-local, CGNAT/benchmark LAN ranges, and .local/.lan hostnames. */
    fun isLanHost(rawHost: String): Boolean {
        val host = rawHost.trim().trim('[', ']').lowercase()
        if (host.isEmpty()) return false
        if (host == "localhost" || host == "::1" || host == "127.0.0.1") return true
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home") || host.endsWith(".internal")) {
            return true
        }
        if ('.' !in host && ':' !in host) {
            return true
        }
        val ipv4 = parseIpv4OrNull(host)
        if (ipv4 != null) {
            return isLanIpv4(ipv4)
        }
        if (':' in host) {
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull() as? Inet6Address
            if (addr != null) {
                return addr.isLoopbackAddress || addr.isLinkLocalAddress || addr.isSiteLocalAddress ||
                    ((addr.address[0].toInt() and 0xFE) == 0xFC) // fc00::/7 ULA
            }
        }
        return false
    }

    private fun parseIpv4OrNull(host: String): IntArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val nums = IntArray(4)
        for (i in 0 until 4) {
            val value = parts[i].toIntOrNull() ?: return null
            if (value !in 0..255) return null
            nums[i] = value
        }
        return nums
    }

    private fun isLanIpv4(octets: IntArray): Boolean {
        val b0 = octets[0]
        val b1 = octets[1]
        if (b0 == 10 || b0 == 127) return true
        if (b0 == 192 && b1 == 168) return true
        if (b0 == 172 && b1 in 16..31) return true
        if (b0 == 169 && b1 == 254) return true
        if (b0 == 100 && b1 in 64..127) return true
        // Benchmarking/TUN dev LAN range such as 198.18.x.x used by proxy-tun adapters.
        if (b0 == 198 && (b1 == 18 || b1 == 19)) return true
        return false
    }
}
