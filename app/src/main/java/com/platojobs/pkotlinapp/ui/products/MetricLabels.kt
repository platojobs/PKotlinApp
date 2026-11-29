package com.platojobs.pkotlinapp.ui.products

import android.content.Context
import com.platojobs.pkotlinapp.R
import com.platojobs.pkotlinapp.domain.catalog.CatalogMetric
import com.platojobs.pkotlinapp.domain.reading.ReadingMetrics
import com.platojobs.pkotlinapp.ui.common.readingUnitLabel

/**
 * 目录指标展示：已知 key 用本地化名称，未知 key 原样展示，不猜测含义。
 * 本机解析器不支持的特征必须带上「当前版本不支持」，不能假装能读。
 *
 * 服务端 key 带单位后缀（`relative_humidity` / `pressure_hpa`），
 * 展示前归一到本地名称与短单位，避免把 `pressure_hpa (hectopascal)` 这种原始字段名抛给用户。
 */
internal fun CatalogMetric.label(context: Context): String {
    val canonical = ReadingMetrics.displayAlias(key)
    val name = if (canonical == null) {
        key
    } else {
        context.getString(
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
    val unitLabel = readingUnitLabel(this.unit)
    return if (unitLabel.isBlank()) name else "$name ($unitLabel)"
}

internal fun CatalogMetric.chipLabel(context: Context): String {
    val name = label(context)
    return if (supportedByApp) {
        name
    } else {
        context.getString(R.string.product_metric_unsupported_chip, name)
    }
}
