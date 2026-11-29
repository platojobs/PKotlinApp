package com.platojobs.pkotlinapp.ui.common

import android.content.Context
import com.platojobs.pkotlinapp.R
import com.platojobs.pkotlinapp.domain.reading.ReadingMetrics
import java.util.Locale

/**
 * 读数单位的统一展示口径：
 * - 服务端可能返回 `hectopascal` 这类长写，统一收敛为短符号，避免卡片/图表被撑断行；
 * - 数字与单位之间固定一个空格，首页卡片、详情图表、汇总与最近读数共用同一实现。
 */
fun readingUnitLabel(raw: String): String = when (raw.trim().lowercase(Locale.ROOT)) {
    "celsius", "°c" -> "℃"
    "fahrenheit", "°f" -> "℉"
    "percent", "pct", "%" -> "%"
    "hpa", "hectopascal" -> "hPa"
    "kpa", "kilopascal" -> "kPa"
    "pa", "pascal" -> "Pa"
    "ppm" -> "ppm"
    "bpm" -> "bpm"
    "v", "volt" -> "V"
    "mv", "millivolt" -> "mV"
    else -> raw.trim()
}

fun formatReadingNumber(value: Double): String =
    if (value % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        String.format(Locale.getDefault(), "%.1f", value)
    }

fun formatReadingValue(value: Double, unit: String): String =
    formatReadingValue(formatReadingNumber(value), unit)

fun formatReadingValue(number: String, unit: String): String {
    val label = readingUnitLabel(unit)
    return if (label.isBlank()) number else "$number $label"
}

/** 指标 id 的本地化名称；未知指标原样返回，不折叠成「其他」。 */
fun readingMetricLabel(context: Context, metric: String): String {
    val canonical = ReadingMetrics.displayAlias(metric)
        ?: return metric.trim().ifEmpty { context.getString(R.string.readings_metric_other) }
    return context.getString(
        when (canonical) {
            ReadingMetrics.TEMPERATURE -> R.string.readings_metric_temperature
            ReadingMetrics.HUMIDITY -> R.string.readings_metric_humidity
            ReadingMetrics.BATTERY -> R.string.readings_metric_battery
            ReadingMetrics.HEART_RATE -> R.string.readings_metric_heart_rate
            ReadingMetrics.CO2 -> R.string.readings_metric_co2
            ReadingMetrics.PRESSURE -> R.string.readings_metric_pressure
            ReadingMetrics.CADENCE -> R.string.readings_metric_cadence
            ReadingMetrics.WHEEL_SPEED -> R.string.readings_metric_wheel_speed
            ReadingMetrics.WEIGHT -> R.string.readings_metric_weight
            ReadingMetrics.BODY_FAT -> R.string.readings_metric_body_fat
            ReadingMetrics.BMI -> R.string.readings_metric_bmi
            else -> R.string.readings_metric_other
        },
    )
}

/**
 * 兼容性长串（`android/ios · ble-gatt · temperature/humidity/pressure`）
 * 里全是契约/平台原始 token，直接展示像开发日志；这里转成人类可读的短标签。
 */
fun localisedCompatibility(context: Context, raw: String): String {
    if (raw.isBlank()) return raw
    fun tokenLabel(rawToken: String): String {
        val token = rawToken.trim()
        return when (token) {
            "android" -> "Android"
            "ios" -> "iOS"
            "ble-gatt" -> context.getString(R.string.compatibility_ble_gatt)
            else -> if (ReadingMetrics.displayAlias(token) != null) {
                readingMetricLabel(context, token)
            } else {
                token
            }
        }
    }

    return raw.split(" · ").map { part ->
        part.split("/").joinToString(" / ") { tokenLabel(it) }
    }.joinToString(" · ")
}

/** 已注册型号键的本地化名称；未知返回 null，由调用方决定是否标注「未识别的型号」。 */
fun knownDeviceTypeLabel(context: Context, key: String): String? = when (key.trim()) {
    "environmental_sensor" -> context.getString(R.string.device_type_environmental_sensor)
    "heart_rate_monitor" -> context.getString(R.string.device_type_heart_rate_monitor)
    "cycling_speed_cadence" -> context.getString(R.string.device_type_cycling_speed_cadence)
    "smart_scale" -> context.getString(R.string.device_type_smart_scale)
    "nordic_uart" -> context.getString(R.string.device_type_nordic_uart)
    else -> null
}
