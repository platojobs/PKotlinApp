package com.platojobs.pkotlinapp.domain.reading

import com.platojobs.pkotlinapp.domain.rule.MetricThreshold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 指标 id 以契约 x-metric-catalog 为准：别名归一，未知原样保留。 */
class ReadingMetricDisplayAliasTest {

    @Test
    fun mapsServerKeysToCanonicalMetrics() {
        assertEquals(ReadingMetrics.TEMPERATURE, ReadingMetrics.displayAlias("temperature_celsius"))
        assertEquals(ReadingMetrics.HUMIDITY, ReadingMetrics.displayAlias("relative_humidity"))
        assertEquals(ReadingMetrics.PRESSURE, ReadingMetrics.displayAlias("pressure_hpa"))
        assertEquals(ReadingMetrics.HEART_RATE, ReadingMetrics.displayAlias("heart_rate"))
        assertEquals(ReadingMetrics.BATTERY, ReadingMetrics.displayAlias("battery_percent"))
        assertEquals(ReadingMetrics.CO2, ReadingMetrics.displayAlias("co2_ppm"))
        assertEquals(ReadingMetrics.CADENCE, ReadingMetrics.displayAlias("cadence_rpm"))
        assertEquals(ReadingMetrics.WHEEL_SPEED, ReadingMetrics.displayAlias("wheel_speed_kmh"))
        assertEquals(ReadingMetrics.WEIGHT, ReadingMetrics.displayAlias("weight_kg"))
        assertEquals(ReadingMetrics.BODY_FAT, ReadingMetrics.displayAlias("body_fat_percent"))
        assertEquals(ReadingMetrics.BMI, ReadingMetrics.displayAlias("bmi"))
    }

    @Test
    fun acceptsCommonVariantsAndTrims() {
        assertEquals(ReadingMetrics.TEMPERATURE, ReadingMetrics.displayAlias(" temp "))
        assertEquals(ReadingMetrics.TEMPERATURE, ReadingMetrics.displayAlias("Temperature_Celsius"))
        assertEquals(ReadingMetrics.HEART_RATE, ReadingMetrics.displayAlias("heart-rate"))
        assertEquals(ReadingMetrics.HEART_RATE, ReadingMetrics.displayAlias("heartrate"))
        assertEquals(ReadingMetrics.HUMIDITY, ReadingMetrics.displayAlias("relative humidity"))
        // 旧本地数据里的短名也必须命中，不能当未知。
        assertEquals(ReadingMetrics.TEMPERATURE, ReadingMetrics.normalize("temperature"))
        assertEquals(ReadingMetrics.HUMIDITY, ReadingMetrics.normalize("humidity"))
    }

    @Test
    fun unknownKeyReturnsNullAndIsPreserved() {
        assertNull(ReadingMetrics.displayAlias("custom_metric"))
        assertNull(ReadingMetrics.displayAlias(""))
        // 未知指标原样保留，绝不折叠成 other。
        assertEquals("custom_metric", ReadingMetrics.normalize("custom_metric"))
    }

    @Test
    fun thresholdUnitAlsoResolvesServerAliases() {
        assertEquals("℃", MetricThreshold.displayUnit("temperature_celsius"))
        assertEquals("%", MetricThreshold.displayUnit("relative_humidity"))
        assertEquals("hPa", MetricThreshold.displayUnit("pressure_hpa"))
        assertEquals("kg", MetricThreshold.displayUnit("weight_kg"))
        assertEquals("kg/m2", MetricThreshold.displayUnit("bmi"))
        // 未知指标沿用上报单位，不吞掉原始单位。
        assertEquals("kg", MetricThreshold.displayUnit("custom_metric", "kg"))
    }
}
