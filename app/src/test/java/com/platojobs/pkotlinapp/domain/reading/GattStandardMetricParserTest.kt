package com.platojobs.pkotlinapp.domain.reading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 标准 GATT 指标（湿度 / 气压 / 体重 / 体脂 / BMI）的黄金字节表。
 *
 * 这些特征此前只出现在服务端目录里并被标注「当前版本不支持」；
 * 本机解析器补齐后，读数必须走真实 BLE 链路落库，非法值一律返回空。
 */
class GattStandardMetricParserTest {

    private val at = 1_760_000_000_000L

    private fun hex(vararg bytes: Int): ByteArray =
        bytes.map { it.toByte() }.toByteArray()

    @Test
    fun `extended metric characteristics are subscribable`() {
        assertTrue(ReadingUuids.HUMIDITY in ReadingUuids.supported)
        assertTrue(ReadingUuids.PRESSURE in ReadingUuids.supported)
        assertTrue(ReadingUuids.WEIGHT in ReadingUuids.supported)
        assertTrue(ReadingUuids.BODY_FAT in ReadingUuids.supported)
        assertTrue(ReadingUuids.BMI in ReadingUuids.supported)
    }

    @Test
    fun `humidity golden cases and rejects out of range`() {
        // 50.00% = 5000 × 0.01。
        val half = GattReadingParser.parseHumidity(hex(0x88, 0x13), at)
        assertEquals(50.0, half!!.value, 0.0)
        assertEquals(ReadingMetrics.HUMIDITY, half.metric)
        assertEquals("%", half.unit)

        // 0% 与 100% 都是合法读数。
        assertEquals(0.0, GattReadingParser.parseHumidity(hex(0x00, 0x00), at)!!.value, 0.0)
        assertEquals(100.0, GattReadingParser.parseHumidity(hex(0x10, 0x27), at)!!.value, 0.0)

        // 100.01% 与截断直接丢弃。
        assertNull(GattReadingParser.parseHumidity(hex(0x11, 0x27), at))
        assertNull(GattReadingParser.parseHumidity(hex(0x88), at))
    }

    @Test
    fun `pressure golden cases use uint32 and hectopascal`() {
        // 1013.25 hPa = 1_013_250 × 0.1 Pa。
        val seaLevel = GattReadingParser.parsePressure(hex(0x02, 0x76, 0x0F, 0x00), at)
        assertEquals(1013.25, seaLevel!!.value, 0.001)
        assertEquals(ReadingMetrics.PRESSURE, seaLevel.metric)
        assertEquals("hPa", seaLevel.unit)

        assertNull(GattReadingParser.parsePressure(hex(0x00, 0x00, 0x00, 0x00), at))
        assertNull(GattReadingParser.parsePressure(hex(0x02, 0x76, 0x0F), at))
    }

    @Test
    fun `weight supports metric and imperial payloads`() {
        // 公制：14000 × 0.005 kg = 70 kg。
        val metric = GattReadingParser.parseWeight(hex(0x00, 0xB0, 0x36), at)
        assertEquals(70.0, metric!!.value, 0.0)
        assertEquals(ReadingMetrics.WEIGHT, metric.metric)
        assertEquals("kg", metric.unit)

        // 英制：15432 × 0.01 lb = 154.32 lb ≈ 69.998 kg。
        val imperial = GattReadingParser.parseWeight(hex(0x01, 0x48, 0x3C), at)
        assertEquals(154.32 * 0.45359237, imperial!!.value, 0.001)

        // 0 kg 与截断丢弃。
        assertNull(GattReadingParser.parseWeight(hex(0x00, 0x00, 0x00), at))
        assertNull(GattReadingParser.parseWeight(hex(0x00, 0xB0), at))
    }

    @Test
    fun `body fat and bmi golden cases`() {
        val fat = GattReadingParser.parseBodyFat(hex(0xB9, 0x00), at)
        assertEquals(18.5, fat!!.value, 0.0)
        assertEquals(ReadingMetrics.BODY_FAT, fat.metric)
        assertEquals("%", fat.unit)
        assertNull(GattReadingParser.parseBodyFat(hex(0xE9, 0x03), at))

        val bmi = GattReadingParser.parseBmi(hex(0xE0, 0x00), at)
        assertEquals(22.4, bmi!!.value, 0.0)
        assertEquals(ReadingMetrics.BMI, bmi.metric)
        assertEquals("kg/m2", bmi.unit)
        assertNull(GattReadingParser.parseBmi(hex(0x00, 0x00), at))
        assertNull(GattReadingParser.parseBmi(hex(0xE0), at))
    }

    @Test
    fun `parse dispatches extended standard metrics`() {
        val humidity = GattReadingParser.parse(ReadingUuids.HUMIDITY, hex(0x88, 0x13), at)
        assertEquals(1, humidity.size)
        assertEquals(50.0, humidity.single().value, 0.0)

        val pressure = GattReadingParser.parse(
            ReadingUuids.PRESSURE,
            hex(0x40, 0x42, 0x0F, 0x00),
            at,
        )
        assertEquals(1000.0, pressure.single().value, 0.0)

        val weight = GattReadingParser.parse(ReadingUuids.WEIGHT, hex(0x00, 0xB0, 0x36), at)
        assertEquals(ReadingMetrics.WEIGHT, weight.single().metric)

        val fat = GattReadingParser.parse(ReadingUuids.BODY_FAT, hex(0xB9, 0x00), at)
        assertEquals(ReadingMetrics.BODY_FAT, fat.single().metric)

        val bmi = GattReadingParser.parse(ReadingUuids.BMI, hex(0xE0, 0x00), at)
        assertEquals(ReadingMetrics.BMI, bmi.single().metric)
    }
}
