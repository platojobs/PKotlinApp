package com.platojobs.pkotlinapp.domain.ble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GattLiveSessionTest {

    private val heartRate = GattTopology.service("180d", listOf("2a37" to 0x10))
    private val battery = GattTopology.service("180f", listOf("2a19" to 0x02))

    @Test
    fun `disconnected state never renders services`() {
        // 即使残留旧服务，只要没连接就按未连接展示。
        assertEquals(
            GattServicesState.DISCONNECTED,
            GattLiveSession.servicesState(connected = false, services = listOf(heartRate)),
        )
        assertEquals(
            GattServicesState.EMPTY,
            GattLiveSession.servicesState(connected = true, services = emptyList()),
        )
        assertEquals(
            GattServicesState.READY,
            GattLiveSession.servicesState(connected = true, services = listOf(heartRate)),
        )
    }

    @Test
    fun `disconnect clears discovered services and reads`() {
        val session = GattLiveSession()
        session.onServicesDiscovered("AA:BB", listOf(heartRate))
        session.onRead("2a37", byteArrayOf(0x01), GATT_SUCCESS, 1L)
        assertTrue(session.snapshot.services.isNotEmpty())
        assertTrue(session.snapshot.reads.isNotEmpty())

        session.onDisconnected()

        assertEquals(GattLiveSession.Snapshot(), session.snapshot)
    }

    @Test
    fun `switching device drops old services and reads`() {
        val session = GattLiveSession()
        session.onServicesDiscovered("AA:BB", listOf(heartRate))
        session.onRead("2a37", byteArrayOf(0x01), GATT_SUCCESS, 1L)

        session.onServicesDiscovered("CC:DD", listOf(battery))

        assertEquals("CC:DD", session.snapshot.deviceMac)
        assertEquals(listOf(battery), session.snapshot.services)
        assertTrue(session.snapshot.reads.isEmpty())
    }

    @Test
    fun `rediscovering the same device keeps reads`() {
        val session = GattLiveSession()
        session.onServicesDiscovered("AA:BB", listOf(heartRate))
        session.onRead("2a37", byteArrayOf(0x01), GATT_SUCCESS, 1L)

        session.onServicesDiscovered("AA:BB", listOf(heartRate, battery))

        assertEquals(listOf(heartRate, battery), session.snapshot.services)
        assertEquals(1, session.snapshot.reads.size)
    }

    @Test
    fun `successful read keeps raw bytes`() {
        val session = GattLiveSession()
        session.onServicesDiscovered("AA:BB", listOf(heartRate))

        session.onRead("2A37", byteArrayOf(0x10, 0x2A), GATT_SUCCESS, 42L)

        val value = session.snapshot.reads.getValue("2a37")
        assertEquals("10 2A", value.hex)
        assertEquals(2, value.size)
        assertEquals(42L, value.updatedAt)
        assertTrue(value.success)
        assertEquals(
            GattReadDisplay.Value("10 2A", 2, 42L),
            GattLiveSession.readDisplay(value),
        )
    }

    @Test
    fun `failed read overwrites previous success and exposes no bytes`() {
        val session = GattLiveSession()
        session.onServicesDiscovered("AA:BB", listOf(heartRate))
        session.onRead("2a37", byteArrayOf(0x10), GATT_SUCCESS, 1L)

        // 失败回调可能带着旧 value，必须丢弃，不能冒充成功读数。
        session.onRead("2a37", byteArrayOf(0x10, 0x2A), status = 133, now = 2L)

        val value = session.snapshot.reads.getValue("2a37")
        assertFalse(value.success)
        assertEquals(133, value.status)
        assertEquals("", value.hex)
        assertEquals(0, value.size)

        val display = GattLiveSession.readDisplay(value)
        assertTrue(display is GattReadDisplay.Failed)
        assertEquals(133, (display as GattReadDisplay.Failed).status)
    }

    @Test
    fun `no read yet has no display`() {
        assertNull(GattLiveSession.readDisplay(null))
    }

    @Test
    fun `successful write keeps byte count`() {
        val session = GattLiveSession()
        session.onServicesDiscovered("AA:BB", listOf(heartRate))

        session.onWrite("2A39", byteCount = 2, status = GATT_SUCCESS, now = 7L)

        val result = session.snapshot.writes.getValue("2a39")
        assertTrue(result.success)
        assertEquals(2, result.byteCount)
        assertEquals(
            GattWriteDisplay.Value(2, 7L),
            GattLiveSession.writeDisplay(result),
        )
    }

    @Test
    fun `failed write overwrites previous success and drops byte count`() {
        val session = GattLiveSession()
        session.onServicesDiscovered("AA:BB", listOf(heartRate))
        session.onWrite("2a39", byteCount = 2, status = GATT_SUCCESS, now = 1L)

        session.onWrite("2a39", byteCount = 2, status = 133, now = 2L)

        val result = session.snapshot.writes.getValue("2a39")
        assertFalse(result.success)
        assertEquals(133, result.status)
        assertEquals(0, result.byteCount)

        val display = GattLiveSession.writeDisplay(result)
        assertTrue(display is GattWriteDisplay.Failed)
        assertEquals(133, (display as GattWriteDisplay.Failed).status)
        assertNull(GattLiveSession.writeDisplay(null))
    }

    @Test
    fun `disconnect and device switch clear write results`() {
        val session = GattLiveSession()
        session.onServicesDiscovered("AA:BB", listOf(heartRate))
        session.onWrite("2a39", byteCount = 1, status = GATT_SUCCESS, now = 1L)

        session.onServicesDiscovered("CC:DD", listOf(battery))
        assertTrue(session.snapshot.writes.isEmpty())

        session.onWrite("2a19", byteCount = 1, status = GATT_SUCCESS, now = 2L)
        session.onDisconnected()
        assertEquals(GattLiveSession.Snapshot(), session.snapshot)
    }
}
