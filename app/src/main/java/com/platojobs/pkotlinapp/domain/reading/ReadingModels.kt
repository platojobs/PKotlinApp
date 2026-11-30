package com.platojobs.pkotlinapp.domain.reading

import java.util.UUID
import kotlin.math.pow

/**
 * 指标 id 唯一真值表来自后端 v0.29.0 / 契约 0.24.0 的 `x-metric-catalog`
 * （`PJGoIoT/internal/metrics/metrics.go`）。这里不再维护第二套命名：
 * - 常量就是 canonical id，可直接比较、落库、上传；
 * - 别名归一规则与后端一致：忽略大小写，`-` 与空格视为 `_`，连续 `_` 折叠，首尾 `_` 忽略；
 * - 命中别名返回 canonical；未命中原样保留（只 trim），绝不折叠成 other。
 *
 * [BATTERY] / [CO2] 是契约目录尚未收录、但本机 BLE 与旧规则真实产出的指标：
 * 保留固定 id，避免被当成未知指标而丢掉低电量/环境告警。
 */
object ReadingMetrics {
    const val TEMPERATURE = "temperature_celsius"
    const val HUMIDITY = "relative_humidity"
    const val PRESSURE = "pressure_hpa"
    const val CADENCE = "cadence_rpm"
    const val WHEEL_SPEED = "wheel_speed_kmh"
    const val HEART_RATE = "heart_rate"
    const val WEIGHT = "weight_kg"
    const val BODY_FAT = "body_fat_percent"
    const val BMI = "bmi"

    const val BATTERY = "battery"
    const val CO2 = "co2"

    /** 无指标名的裸数值（NUS 纯数字行）：没有可比的指标身份。 */
    const val OTHER = "other"

    val ALL = listOf(
        TEMPERATURE,
        HUMIDITY,
        PRESSURE,
        CADENCE,
        WHEEL_SPEED,
        HEART_RATE,
        WEIGHT,
        BODY_FAT,
        BMI,
        BATTERY,
        CO2,
        OTHER,
    )

    /** canonical id -> 别名（含 canonical 自身）。与后端 metrics.Variants 等价。 */
    private val aliasesByCanonical: Map<String, List<String>> = mapOf(
        TEMPERATURE to listOf(TEMPERATURE, "temperature", "temp", "temp_c", "temperature_c"),
        HUMIDITY to listOf(HUMIDITY, "humidity", "hum", "rh"),
        PRESSURE to listOf(PRESSURE, "pressure", "press"),
        CADENCE to listOf(CADENCE, "cadence", "rpm", "cadence_per_min"),
        WHEEL_SPEED to listOf(WHEEL_SPEED, "wheel_speed", "speed_kmh", "speed"),
        HEART_RATE to listOf(HEART_RATE, "heart_rate_bpm", "heartrate", "hr", "bpm"),
        WEIGHT to listOf(WEIGHT, "weight", "weight_kilograms"),
        BODY_FAT to listOf(BODY_FAT, "body_fat", "body_fat_rate", "fat_percent"),
        BMI to listOf(BMI, "body_mass_index"),
        BATTERY to listOf(BATTERY, "battery_percent", "battery_level", "batt"),
        CO2 to listOf(CO2, "co2_ppm", "co_2", "carbon_dioxide"),
    )

    private val canonicalByKey: Map<String, String> = buildMap {
        aliasesByCanonical.forEach { (canonical, names) ->
            names.forEach { put(normalizeKey(it), canonical) }
        }
    }

    /** 命中别名返回 canonical id；未知返回 null（调用方应原样保留）。 */
    fun canonicalOrNull(raw: String): String? = canonicalByKey[normalizeKey(raw)]

    /**
     * 落库/上传前的统一入口：命中别名归一为 canonical，未知指标原样保留。
     * 不再返回 [OTHER]，避免把未知指标折叠掉。
     */
    fun normalize(raw: String): String = canonicalOrNull(raw) ?: raw.trim()

    /** 读取旧数据时用于 SQL 过滤：canonical 及其全部历史别名。 */
    fun variants(metric: String): List<String> {
        val canonical = canonicalOrNull(metric) ?: return listOf(metric.trim())
        return aliasesByCanonical[canonical].orEmpty().ifEmpty { listOf(canonical) }
    }

    /** 兼容旧调用名：返回 canonical 或 null。 */
    fun displayAlias(raw: String): String? = canonicalOrNull(raw)

    fun unit(metric: String): String = when (canonicalOrNull(metric)) {
        TEMPERATURE -> "°C"
        HUMIDITY, BATTERY, BODY_FAT -> "%"
        HEART_RATE -> "bpm"
        CO2 -> "ppm"
        PRESSURE -> "hPa"
        CADENCE -> "rpm"
        WHEEL_SPEED -> "km/h"
        WEIGHT -> "kg"
        BMI -> "kg/m2"
        else -> ""
    }

    /** 与后端 normalizeKey 完全一致：trim、小写、分隔符折叠、首尾下划线忽略。 */
    private fun normalizeKey(raw: String): String {
        val lower = raw.trim().lowercase()
        if (lower.isEmpty()) return ""
        val builder = StringBuilder(lower.length)
        var previousSeparator = false
        lower.forEach { ch ->
            when (ch) {
                '-', ' ', '_' -> {
                    if (!previousSeparator) {
                        builder.append('_')
                        previousSeparator = true
                    }
                }

                else -> {
                    builder.append(ch)
                    previousSeparator = false
                }
            }
        }
        return builder.toString().trim('_')
    }
}

/** 支持读数的特征 UUID（小写），同时驱动订阅与目录「本机是否支持」判定。 */
object ReadingUuids {
    const val HEART_RATE = "00002a37-0000-1000-8000-00805f9b34fb"
    const val BATTERY = "00002a19-0000-1000-8000-00805f9b34fb"
    const val TEMPERATURE = "00002a6e-0000-1000-8000-00805f9b34fb"
    const val NUS_TX = "6e400003-b5a3-f393-e0a9-e50e24dcca9e"

    /** 环境类标准特征（Bluetooth SIG）。 */
    const val HUMIDITY = "00002a6f-0000-1000-8000-00805f9b34fb"
    const val PRESSURE = "00002a6d-0000-1000-8000-00805f9b34fb"

    /** 体重秤服务（0x181D）下的标准特征。 */
    const val WEIGHT = "00002a9d-0000-1000-8000-00805f9b34fb"
    const val BODY_FAT = "00002a9b-0000-1000-8000-00805f9b34fb"
    const val BMI = "00002a9c-0000-1000-8000-00805f9b34fb"

    val supported = setOf(
        HEART_RATE,
        BATTERY,
        TEMPERATURE,
        NUS_TX,
        HUMIDITY,
        PRESSURE,
        WEIGHT,
        BODY_FAT,
        BMI,
    )

    fun normalize(uuid: String): String = uuid.trim().lowercase()
}

/** 一条待落库/上报的读数（尚未分配本地 id）。 */
data class ReadingSample(
    val metric: String,
    val value: Double,
    val unit: String,
    val recordedAt: Long,
    val rawSnapshot: String? = null,
)

/** 本地读数记录。 */
data class Reading(
    val id: String,
    val deviceId: String,
    val metric: String,
    val value: Double,
    val unit: String,
    val recordedAt: Long,
    val syncState: String = SYNC_STATE_PENDING,
    val rawSnapshot: String? = null,
) {
    companion object {
        const val SYNC_STATE_PENDING = "pending"
        const val SYNC_STATE_SYNCED = "synced"
        const val RETENTION_DAYS = 7L
        const val LOCAL_RETENTION_MILLIS = RETENTION_DAYS * 24 * 60 * 60 * 1000L

        fun newId(): String = UUID.randomUUID().toString()
    }
}

/** 24h（或指定窗口）汇总；无数据时 [count] 为 0、其余为 null。 */
data class ReadingSummary(
    val metric: String,
    val unit: String,
    val count: Int,
    val min: Double? = null,
    val max: Double? = null,
    val avg: Double? = null,
    val last: Double? = null,
    val windowStart: Long = 0L,
    val windowEnd: Long = 0L,
)

/**
 * GATT notify 解析器。所有异常路径返回空列表，由调用方静默丢弃并记录日志，
 * 绝不向 Room 写入非法值。NUS 一行可能包含多条文本读数。
 */
object GattReadingParser {

    fun parse(characteristicUuid: String, value: ByteArray, recordedAt: Long): List<ReadingSample> =
        when (ReadingUuids.normalize(characteristicUuid)) {
            ReadingUuids.HEART_RATE -> listOfNotNull(parseHeartRate(value, recordedAt))
            ReadingUuids.BATTERY -> listOfNotNull(parseBattery(value, recordedAt))
            ReadingUuids.TEMPERATURE -> listOfNotNull(parseTemperature(value, recordedAt))
            ReadingUuids.HUMIDITY -> listOfNotNull(parseHumidity(value, recordedAt))
            ReadingUuids.PRESSURE -> listOfNotNull(parsePressure(value, recordedAt))
            ReadingUuids.WEIGHT -> listOfNotNull(parseWeight(value, recordedAt))
            ReadingUuids.BODY_FAT -> listOfNotNull(parseBodyFat(value, recordedAt))
            ReadingUuids.BMI -> listOfNotNull(parseBmi(value, recordedAt))
            ReadingUuids.NUS_TX -> parseNus(value, recordedAt)
            else -> emptyList()
        }

    /** 心率测量：flags 首字节，bit0=0 时第 2 字节 uint8，否则第 2-3 字节 uint16（小端）。 */
    fun parseHeartRate(value: ByteArray, recordedAt: Long): ReadingSample? {
        if (value.size < 2) return null
        val flags = value[0].toInt() and 0xFF
        val bpm = if (flags and 0x01 == 0) {
            value[1].toInt() and 0xFF
        } else {
            if (value.size < 3) return null
            // 小端：第二字节为低 8 位，第三字节为高 8 位。
            (value[1].toInt() and 0xFF) or ((value[2].toInt() and 0xFF) shl 8)
        }
        if (bpm !in 1..300) return null
        return ReadingSample(
            metric = ReadingMetrics.HEART_RATE,
            value = bpm.toDouble(),
            unit = ReadingMetrics.unit(ReadingMetrics.HEART_RATE),
            recordedAt = recordedAt,
        )
    }

    /** 电池电量：单字节百分比，0 与 100 都是真实值。 */
    fun parseBattery(value: ByteArray, recordedAt: Long): ReadingSample? {
        if (value.isEmpty()) return null
        val percent = value[0].toInt() and 0xFF
        if (percent !in 0..100) return null
        return ReadingSample(
            metric = ReadingMetrics.BATTERY,
            value = percent.toDouble(),
            unit = ReadingMetrics.unit(ReadingMetrics.BATTERY),
            recordedAt = recordedAt,
        )
    }

    /**
     * 温度统一口径（与 iOS 对齐）：
     * - 2 字节：优先 sint16 × 0.01℃；不在 -50..150℃ 时回退 IEEE-754 半精度；
     * - 4 字节：IEEE-754 float32（小端）；
     * 任何路径结果超出 -50..150℃ 或 NaN/Inf 都丢弃。
     */
    fun parseTemperature(value: ByteArray, recordedAt: Long): ReadingSample? {
        if (value.size < 2) return null
        val celsius = if (value.size == 4) {
            parseFloat32(value)
        } else {
            val scaled = signed16(value) / 100.0
            if (scaled.isFinite() && scaled in MIN_TEMPERATURE..MAX_TEMPERATURE) {
                scaled
            } else {
                val half = halfToFloat(littleEndianUInt16(value))
                if (half.isFinite() && half in MIN_TEMPERATURE..MAX_TEMPERATURE) {
                    half.toDouble()
                } else {
                    return null
                }
            }
        }
        if (!celsius.isFinite() || celsius !in MIN_TEMPERATURE..MAX_TEMPERATURE) return null
        return ReadingSample(
            metric = ReadingMetrics.TEMPERATURE,
            value = celsius,
            unit = ReadingMetrics.unit(ReadingMetrics.TEMPERATURE),
            recordedAt = recordedAt,
        )
    }

    /**
     * 相对湿度 0x2A6F：uint16 小端，分辨率 0.01%，范围 0..100%。
     * 0% 是合法读数；截断或超出范围返回 null。
     */
    fun parseHumidity(value: ByteArray, recordedAt: Long): ReadingSample? {
        if (value.size < 2) return null
        val percent = littleEndianUInt16(value) / 100.0
        if (!percent.isFinite() || percent !in 0.0..100.0) return null
        return readingSample(ReadingMetrics.HUMIDITY, percent, recordedAt)
    }

    /** 气压 0x2A6D：uint32 小端，分辨率 0.1 Pa，统一换算为 hPa 入库。 */
    fun parsePressure(value: ByteArray, recordedAt: Long): ReadingSample? {
        if (value.size < 4) return null
        val hpa = littleEndianUInt32(value) / 1000.0
        if (!hpa.isFinite() || hpa <= 0.0 || hpa > MAX_PRESSURE_HPA) return null
        return readingSample(ReadingMetrics.PRESSURE, hpa, recordedAt)
    }

    /**
     * 体重 0x2A9D：flags 首字节 bit0=1 表示英制（0.01 lb），否则公制（0.005 kg）。
     * 只取体重字段，后续 BMI/身高/用户 ID 忽略；英制统一换算为 kg。
     */
    fun parseWeight(value: ByteArray, recordedAt: Long): ReadingSample? {
        if (value.size < 3) return null
        val flags = value[0].toInt() and 0xFF
        val raw = littleEndianUInt16(value, offset = 1)
        val kg = if (flags and 0x01 == 0) {
            raw * 0.005
        } else {
            raw * 0.01 * POUND_TO_KG
        }
        if (!kg.isFinite() || kg <= 0.0 || kg > MAX_WEIGHT_KG) return null
        return readingSample(ReadingMetrics.WEIGHT, kg, recordedAt)
    }

    /** 体脂率 0x2A9B：uint16 小端，分辨率 0.1%，范围 0..100%。 */
    fun parseBodyFat(value: ByteArray, recordedAt: Long): ReadingSample? {
        if (value.size < 2) return null
        val percent = littleEndianUInt16(value) / 10.0
        if (!percent.isFinite() || percent !in 0.0..100.0) return null
        return readingSample(ReadingMetrics.BODY_FAT, percent, recordedAt)
    }

    /** BMI 0x2A9C：uint16 小端，分辨率 0.1；0 与超范围视为无效。 */
    fun parseBmi(value: ByteArray, recordedAt: Long): ReadingSample? {
        if (value.size < 2) return null
        val bmi = littleEndianUInt16(value) / 10.0
        if (!bmi.isFinite() || bmi <= 0.0 || bmi > MAX_BMI) return null
        return readingSample(ReadingMetrics.BMI, bmi, recordedAt)
    }

    private fun readingSample(metric: String, value: Double, recordedAt: Long): ReadingSample =
        ReadingSample(
            metric = metric,
            value = value,
            unit = ReadingMetrics.unit(metric),
            recordedAt = recordedAt,
        )

    /**
     * Nordic UART TX：按 `\n` 分行逐行解析，一行一条读数；单行失败只丢该行。
     * 支持 `metric=value`（未知 metric 记 other 并保留原文）与纯数字（other，单位空）。
     * 整包超过 256 字节直接丢弃；单行超过 64 字符只丢该行。
     */
    fun parseNus(value: ByteArray, recordedAt: Long): List<ReadingSample> {
        if (value.isEmpty() || value.size > MAX_NUS_BYTES) return emptyList()
        val lines = String(value, Charsets.UTF_8).split('\n')
        val samples = mutableListOf<ReadingSample>()
        lines.forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.length > MAX_NUS_LINE_CHARS) return@forEach
            parseNusLine(line, recordedAt)?.let(samples::add)
        }
        return samples
    }

    private fun parseNusLine(line: String, recordedAt: Long): ReadingSample? {
        val separator = line.indexOf('=')
        if (separator > 0) {
            val rawMetric = line.substring(0, separator).trim()
            if (rawMetric.isEmpty()) return null
            val amount = line.substring(separator + 1).trim().toDoubleOrNull() ?: return null
            if (!amount.isFinite()) return null
            val canonical = ReadingMetrics.canonicalOrNull(rawMetric)
            val metric = canonical ?: rawMetric
            return ReadingSample(
                metric = metric,
                value = amount,
                unit = ReadingMetrics.unit(metric),
                recordedAt = recordedAt,
                // 未知指标原样保留，但仍记一份原始快照便于排查。
                rawSnapshot = if (canonical == null) {
                    line.take(MAX_SNAPSHOT_CHARS)
                } else {
                    null
                },
            )
        }

        val amount = line.toDoubleOrNull() ?: return null
        if (!amount.isFinite()) return null
        return ReadingSample(
            metric = ReadingMetrics.OTHER,
            value = amount,
            unit = "",
            recordedAt = recordedAt,
            rawSnapshot = line.take(MAX_SNAPSHOT_CHARS),
        )
    }

    /** 未知指标的原始字节摘要（大写十六进制，截断避免撑爆数据库）。 */
    fun byteSnapshot(value: ByteArray, maxChars: Int = MAX_SNAPSHOT_CHARS): String =
        value.joinToString(":") { byte ->
            (byte.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0')
        }.take(maxChars)

    private fun littleEndianUInt16(value: ByteArray, offset: Int = 0): Int =
        (value[offset].toInt() and 0xFF) or ((value[offset + 1].toInt() and 0xFF) shl 8)

    private fun littleEndianUInt32(value: ByteArray): Long =
        (value[0].toLong() and 0xFF) or
            ((value[1].toLong() and 0xFF) shl 8) or
            ((value[2].toLong() and 0xFF) shl 16) or
            ((value[3].toLong() and 0xFF) shl 24)

    private fun signed16(value: ByteArray): Int {
        val raw = littleEndianUInt16(value)
        return if (raw >= 0x8000) raw - 0x10000 else raw
    }

    /** float32 小端；使用 [Float.fromBits] 避免依赖平台 ByteBuffer。 */
    private fun parseFloat32(value: ByteArray): Double {
        val bits = (value[0].toInt() and 0xFF) or
            ((value[1].toInt() and 0xFF) shl 8) or
            ((value[2].toInt() and 0xFF) shl 16) or
            ((value[3].toInt() and 0xFF) shl 24)
        return Float.fromBits(bits).toDouble()
    }

    private const val MIN_TEMPERATURE = -50.0
    private const val MAX_TEMPERATURE = 150.0
    private const val MAX_PRESSURE_HPA = 2000.0
    private const val MAX_WEIGHT_KG = 500.0
    private const val MAX_BMI = 100.0
    private const val POUND_TO_KG = 0.45359237
    private const val MAX_NUS_BYTES = 256
    private const val MAX_NUS_LINE_CHARS = 64
    private const val MAX_SNAPSHOT_CHARS = 64
}

/** IEEE-754 half -> float（不使用平台 API，便于 JVM 单测）。 */
internal fun halfToFloat(bits: Int): Float {
    val sign = bits and 0x8000
    val exponent = (bits shr 10) and 0x1F
    val mantissa = bits and 0x03FF
    val magnitude = when {
        exponent == 0 -> mantissa.toFloat() / 1024f * 2f.pow(-14)
        exponent == 0x1F -> if (mantissa == 0) Float.POSITIVE_INFINITY else Float.NaN
        else -> (1f + mantissa.toFloat() / 1024f) * 2f.pow(exponent - 15)
    }
    return if (sign != 0) -magnitude else magnitude
}
