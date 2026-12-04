package io.github.ra1nify.realos.mydevices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartDeviceModelsTest {

    @Test
    fun domainParsingSupportsAllV1DomainsAndRejectsOthers() {
        assertEquals(SmartDeviceDomain.LIGHT, SmartDeviceDomain.fromEntityId("light.living_room_main"))
        assertEquals(SmartDeviceDomain.SWITCH, SmartDeviceDomain.fromEntityId("switch.desk_plug"))
        assertEquals(SmartDeviceDomain.CLIMATE, SmartDeviceDomain.fromEntityId("climate.bedroom_ac"))
        assertEquals(SmartDeviceDomain.COVER, SmartDeviceDomain.fromEntityId("cover.living_room_curtain"))
        assertEquals(SmartDeviceDomain.SENSOR, SmartDeviceDomain.fromEntityId("sensor.temperature"))
        assertEquals(SmartDeviceDomain.LOCK, SmartDeviceDomain.fromEntityId("lock.front_door"))
        assertNull(SmartDeviceDomain.fromEntityId("camera.front"))
        assertNull(SmartDeviceDomain.fromEntityId("invalid"))

        assertTrue(SmartDeviceDomain.LIGHT.isControllableByDefault)
        assertFalse(SmartDeviceDomain.SENSOR.isControllableByDefault)
        assertEquals(SmartActionType.SET_HVAC_MODE, SmartActionType.fromWire("set_hvac_mode"))
    }

    @Test
    fun lightOptimisticActionsUpdateStateAndBrightness() {
        val light = SmartDevice(
            entityId = "light.living_room",
            name = "Living Room",
            domain = SmartDeviceDomain.LIGHT,
            state = "off",
            isOnline = true,
            isActive = false,
            isControllable = true,
            brightnessPct = 40,
        )

        val turnedOn = light.withOptimisticAction(SmartActionType.TURN_ON)
        assertTrue(turnedOn.isActive)
        assertEquals("on", turnedOn.state)

        val dimmed = turnedOn.withOptimisticAction(SmartActionType.SET_BRIGHTNESS, value = "75")
        assertTrue(dimmed.isActive)
        assertEquals(75, dimmed.brightnessPct)

        val dimmedZero = dimmed.withOptimisticAction(SmartActionType.SET_BRIGHTNESS, value = "0")
        assertFalse(dimmedZero.isActive)
        assertEquals("off", dimmedZero.state)
        assertEquals(0, dimmedZero.brightnessPct)
    }

    @Test
    fun climateCoverLockAndSensorOptimisticUpdatesRespectSemantics() {
        val ac = SmartDevice(
            entityId = "climate.bedroom",
            name = "Bedroom AC",
            domain = SmartDeviceDomain.CLIMATE,
            state = "off",
            isOnline = true,
            isActive = false,
            isControllable = true,
            targetTemp = 26.0,
            hvacModes = listOf("off", "cool", "heat"),
        )
        val acCool = ac.withOptimisticAction(SmartActionType.TURN_ON)
        assertTrue(acCool.isActive)
        assertEquals("cool", acCool.state)

        val acTemp = acCool.withOptimisticAction(SmartActionType.SET_TEMPERATURE, value = "22.5")
        assertEquals(22.5, acTemp.targetTemp ?: 0.0, 0.001)

        val cover = SmartDevice(
            entityId = "cover.curtain",
            name = "Curtain",
            domain = SmartDeviceDomain.COVER,
            state = "closed",
            isOnline = true,
            isActive = false,
            isControllable = true,
            coverPosition = 0,
        )
        val coverPartial = cover.withOptimisticAction(SmartActionType.SET_POSITION, value = "60")
        assertTrue(coverPartial.isActive)
        assertEquals("open", coverPartial.state)
        assertEquals(60, coverPartial.coverPosition)

        val lock = SmartDevice(
            entityId = "lock.front",
            name = "Front Door",
            domain = SmartDeviceDomain.LOCK,
            state = "locked",
            isOnline = true,
            isActive = false,
            isControllable = true,
        )
        val unlocked = lock.withOptimisticAction(SmartActionType.UNLOCK)
        assertTrue(unlocked.isActive)
        assertEquals("unlocked", unlocked.state)

        val sensor = SmartDevice(
            entityId = "sensor.temp",
            name = "Temp",
            domain = SmartDeviceDomain.SENSOR,
            state = "24.3",
            isOnline = true,
            isActive = true,
            isControllable = false,
        )
        assertEquals(sensor, sensor.withOptimisticAction(SmartActionType.TOGGLE))
    }

    @Test
    fun offlineDeviceIgnoresOptimisticAction() {
        val offlineLight = SmartDevice(
            entityId = "light.hall",
            name = "Hall",
            domain = SmartDeviceDomain.LIGHT,
            state = "unavailable",
            isOnline = false,
            isActive = false,
            isControllable = true,
        )
        assertEquals(offlineLight, offlineLight.withOptimisticAction(SmartActionType.TOGGLE))
    }
}
