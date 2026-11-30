package com.platojobs.pkotlinapp.domain.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** GATT 服务/特征映射：标准 UUID 解读、属性位与原始字节展示都必须确定。 */
class GattTopologyTest {

    private val deviceInfo = "0000180a-0000-1000-8000-00805f9b34fb"
    private val firmwareRevision = "00002a26-0000-1000-8000-00805f9b34fb"
    private val nusService = "6e400001-b5a3-f393-e0a9-e50e24dcca9e"
    private val nusTx = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"

    @Test
    fun `standard uuids get names and short form`() {
        assertEquals("Device Information", GattTopology.serviceName(deviceInfo))
        assertEquals("180A", GattTopology.shortUuid(deviceInfo.uppercase()))
        assertEquals("Firmware Revision String", GattTopology.characteristicName(firmwareRevision))
        assertNull(GattTopology.shortUuid(nusService))
        assertEquals("Nordic UART Service", GattTopology.serviceName(nusService))
        assertEquals("NUS TX", GattTopology.characteristicName(nusTx))
    }

    @Test
    fun `property bits map to readable flags`() {
        assertEquals(setOf(GattProperty.READ), GattTopology.properties(0x02))
        assertEquals(
            setOf(GattProperty.READ, GattProperty.NOTIFY),
            GattTopology.properties(0x02 or 0x10),
        )
        assertEquals(
            setOf(
                GattProperty.BROADCAST,
                GattProperty.WRITE_NO_RESPONSE,
                GattProperty.WRITE,
                GattProperty.INDICATE,
                GattProperty.SIGNED_WRITE,
            ),
            GattTopology.properties(0x01 or 0x04 or 0x08 or 0x20 or 0x40),
        )
        assertEquals(emptySet<GattProperty>(), GattTopology.properties(0))
    }

    @Test
    fun `service snapshot keeps order names and readability`() {
        val service = GattTopology.service(
            serviceUuid = deviceInfo,
            characteristics = listOf(
                firmwareRevision to 0x02,
                "00002a05-0000-1000-8000-00805f9b34fb" to 0x20,
            ),
        )

        assertEquals(deviceInfo, service.uuid)
        assertEquals("Device Information", service.name)
        assertEquals(
            listOf("Firmware Revision String", "Service Changed"),
            service.characteristics.map { it.name },
        )
        assertTrue(service.characteristics[0].readable)
        assertFalse(service.characteristics[1].readable)
        assertEquals(setOf(GattProperty.INDICATE), service.characteristics[1].properties)
    }

    @Test
    fun `unknown uuid keeps empty name but still lists properties`() {
        val service = GattTopology.service(
            serviceUuid = "12345678-1234-1234-1234-123456789abc",
            characteristics = listOf("87654321-4321-4321-4321-cba987654321" to 0x02),
        )
        assertEquals("", service.name)
        assertEquals("", service.characteristics.single().name)
        assertTrue(service.characteristics.single().readable)
    }

    @Test
    fun `hex is uppercase space separated and empty for empty bytes`() {
        assertEquals("0A FF 00", GattTopology.hex(byteArrayOf(0x0A, 0xFF.toByte(), 0x00)))
        assertEquals("", GattTopology.hex(ByteArray(0)))
    }

    @Test
    fun `parse hex accepts spaces commas and 0x prefixes`() {
        assertArrayEquals(
            byteArrayOf(0x0A, 0xFF.toByte()),
            GattTopology.parseHex("0A FF"),
        )
        assertArrayEquals(
            byteArrayOf(0x0A, 0xFF.toByte()),
            GattTopology.parseHex("0aff"),
        )
        assertArrayEquals(
            byteArrayOf(0x0A, 0x0F),
            GattTopology.parseHex("0x0A, 0x0F"),
        )
    }

    @Test
    fun `parse hex rejects empty odd invalid and oversized input`() {
        assertNull(GattTopology.parseHex(""))
        assertNull(GattTopology.parseHex("   "))
        assertNull(GattTopology.parseHex("A"))
        assertNull(GattTopology.parseHex("0A 0"))
        assertNull(GattTopology.parseHex("GG"))
        assertNull(GattTopology.parseHex("AA".repeat(GattTopology.MAX_WRITE_BYTES + 1)))
    }

    @Test
    fun `writable flags follow write properties`() {
        val withResponse = GattTopology.service("180d", listOf("2a39" to 0x08))
            .characteristics.single()
        assertTrue(withResponse.writable)
        assertTrue(withResponse.writableWithResponse)

        val withoutResponse = GattTopology.service("180d", listOf("2a39" to 0x04))
            .characteristics.single()
        assertTrue(withoutResponse.writable)
        assertFalse(withoutResponse.writableWithResponse)

        val notifyOnly = GattTopology.service("180d", listOf("2a37" to 0x10))
            .characteristics.single()
        assertFalse(notifyOnly.writable)
    }
}
