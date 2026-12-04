package io.github.ra1nify.realos.mydevices

import android.content.res.Resources
import io.github.ra1nify.realos.R
import java.util.Locale

/**
 * Formats localized display strings for [SmartDevice] snapshots using either app or module [Resources].
 */
object MyDevicesStatusFormatter {

    fun formatStatus(res: Resources?, device: SmartDevice): String {
        if (res == null) return device.state
        if (!device.isOnline) return res.getString(R.string.mydevices_state_offline)

        return when (device.domain) {
            SmartDeviceDomain.LIGHT -> {
                if (!device.isActive) {
                    res.getString(R.string.mydevices_state_off)
                } else {
                    val pct = device.brightnessPct
                    if (pct != null && pct > 0) {
                        res.getString(R.string.mydevices_state_brightness, pct)
                    } else {
                        res.getString(R.string.mydevices_state_on)
                    }
                }
            }

            SmartDeviceDomain.SWITCH ->
                if (device.isActive) res.getString(R.string.mydevices_state_on)
                else res.getString(R.string.mydevices_state_off)

            SmartDeviceDomain.CLIMATE -> {
                val modeLabel = formatHvacMode(res, device.state)
                val temp = device.targetTemp
                if (device.isActive && temp != null) {
                    res.getString(R.string.mydevices_state_climate_temp, modeLabel, formatDecimal(temp))
                } else {
                    modeLabel
                }
            }

            SmartDeviceDomain.COVER -> {
                val pos = device.coverPosition
                if (!device.isActive) {
                    res.getString(R.string.mydevices_state_closed)
                } else if (pos != null && pos in 1..99) {
                    res.getString(R.string.mydevices_state_cover_pos, pos)
                } else {
                    res.getString(R.string.mydevices_state_open)
                }
            }

            SmartDeviceDomain.LOCK ->
                if (device.isActive) res.getString(R.string.mydevices_state_unlocked)
                else res.getString(R.string.mydevices_state_locked)

            SmartDeviceDomain.SENSOR ->
                if (device.unit.isNotEmpty()) "${device.state} ${device.unit}" else device.state
        }
    }

    fun formatDomainLabel(res: Resources, domain: SmartDeviceDomain): String = when (domain) {
        SmartDeviceDomain.LIGHT -> res.getString(R.string.mydevices_domain_light)
        SmartDeviceDomain.SWITCH -> res.getString(R.string.mydevices_domain_switch)
        SmartDeviceDomain.CLIMATE -> res.getString(R.string.mydevices_domain_climate)
        SmartDeviceDomain.COVER -> res.getString(R.string.mydevices_domain_cover)
        SmartDeviceDomain.SENSOR -> res.getString(R.string.mydevices_domain_sensor)
        SmartDeviceDomain.LOCK -> res.getString(R.string.mydevices_domain_lock)
    }

    fun formatHvacMode(res: Resources, rawMode: String): String = when (rawMode.trim().lowercase(Locale.US)) {
        "cool" -> res.getString(R.string.mydevices_mode_cool)
        "heat" -> res.getString(R.string.mydevices_mode_heat)
        "auto", "heat_cool" -> res.getString(R.string.mydevices_mode_auto)
        "fan_only" -> res.getString(R.string.mydevices_mode_fan_only)
        "dry" -> res.getString(R.string.mydevices_mode_dry)
        "off" -> res.getString(R.string.mydevices_mode_off)
        else -> rawMode
    }

    fun formatDecimal(value: Double): String {
        val rounded = value.toLong()
        return if (value == rounded.toDouble()) {
            rounded.toString()
        } else {
            String.format(Locale.US, "%.1f", value)
        }
    }
}
