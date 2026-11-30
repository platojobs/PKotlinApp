package com.platojobs.pkotlinapp.domain.ble

/** GATT characteristic 属性位；数值与 Android `BluetoothGattCharacteristic.PROPERTY_*` 一致。 */
enum class GattProperty {
    BROADCAST,
    READ,
    WRITE_NO_RESPONSE,
    WRITE,
    NOTIFY,
    INDICATE,
    SIGNED_WRITE,
}

data class GattCharacteristicInfo(
    val uuid: String,
    val name: String,
    val properties: Set<GattProperty>,
) {
    val readable: Boolean get() = GattProperty.READ in properties

    /** 两种写属性都算可写；是否等响应由 [writableWithResponse] 决定。 */
    val writable: Boolean
        get() = GattProperty.WRITE in properties || GattProperty.WRITE_NO_RESPONSE in properties

    val writableWithResponse: Boolean get() = GattProperty.WRITE in properties
}

data class GattServiceInfo(
    val uuid: String,
    val name: String,
    val characteristics: List<GattCharacteristicInfo>,
)

/**
 * GATT 服务/特征的纯映射：把系统返回的 UUID + 属性位转成可展示、可断言的领域模型。
 *
 * 这里只做本地解读，不缓存服务发现结果；连接断开即清空，避免旧设备的服务串到新设备。
 */
object GattTopology {

    private const val BASE_SUFFIX = "-0000-1000-8000-00805f9b34fb"

    private val SERVICE_NAMES = mapOf(
        "1800" to "Generic Access",
        "1801" to "Generic Attribute",
        "1808" to "Glucose",
        "1809" to "Health Thermometer",
        "180a" to "Device Information",
        "180d" to "Heart Rate",
        "180f" to "Battery Service",
        "1810" to "Blood Pressure",
        "1812" to "Human Interface Device",
        "1816" to "Cycling Speed and Cadence",
        "1818" to "Cycling Power",
        "181a" to "Environmental Sensing",
        "181c" to "User Data",
        "181d" to "Weight Scale",
        "181e" to "Bond Management",
        "1826" to "Fitness Machine",
        "6e400001-b5a3-f393-e0a9-e50e24dcca9e" to "Nordic UART Service",
    )

    private val CHARACTERISTIC_NAMES = mapOf(
        "2a00" to "Device Name",
        "2a01" to "Appearance",
        "2a02" to "Peripheral Privacy Flag",
        "2a04" to "Peripheral Preferred Connection Parameters",
        "2a05" to "Service Changed",
        "2a19" to "Battery Level",
        "2a1c" to "Temperature Measurement",
        "2a24" to "Model Number String",
        "2a25" to "Serial Number String",
        "2a26" to "Firmware Revision String",
        "2a27" to "Hardware Revision String",
        "2a28" to "Software Revision String",
        "2a29" to "Manufacturer Name String",
        "2a2a" to "IEEE 11073-20601 Regulatory Certification Data List",
        "2a35" to "Blood Pressure Measurement",
        "2a37" to "Heart Rate Measurement",
        "2a38" to "Body Sensor Location",
        "2a43" to "Alert Category ID",
        "2a44" to "Alert Notification Control Point",
        "2a46" to "New Alert",
        "2a47" to "Supported New Alert Category",
        "2a48" to "Supported Unread Alert Category",
        "2a49" to "Blood Pressure Feature",
        "2a50" to "PnP ID",
        "2a5b" to "CSC Measurement",
        "2a5c" to "CSC Feature",
        "2a5d" to "Sensor Location",
        "2a6d" to "Pressure",
        "2a6e" to "Temperature",
        "2a6f" to "Humidity",
        "2a9b" to "Body Fat Percentage",
        "2a9c" to "BMI",
        "2a9d" to "Weight Measurement",
        "6e400002-b5a3-f393-e0a9-e50e24dcca9e" to "NUS RX",
        "6e400003-b5a3-f393-e0a9-e50e24dcca9e" to "NUS TX",
    )

    fun normalize(uuid: String): String = uuid.trim().lowercase()

    /** 16 位标准 UUID 取短码（如 `180A`）；自定义 128 位 UUID 返回 null。 */
    fun shortUuid(uuid: String): String? {
        val normalized = normalize(uuid)
        if (normalized.length != 36 || !normalized.endsWith(BASE_SUFFIX)) return null
        return normalized.substring(4, 8).uppercase()
    }

    fun serviceName(uuid: String): String? {
        val normalized = normalize(uuid)
        return SERVICE_NAMES[normalized] ?: SERVICE_NAMES[shortUuid(normalized)?.lowercase()]
    }

    fun characteristicName(uuid: String): String? {
        val normalized = normalize(uuid)
        return CHARACTERISTIC_NAMES[normalized] ?: CHARACTERISTIC_NAMES[shortUuid(normalized)?.lowercase()]
    }

    fun properties(raw: Int): Set<GattProperty> = buildSet {
        if (raw and 0x01 != 0) add(GattProperty.BROADCAST)
        if (raw and 0x02 != 0) add(GattProperty.READ)
        if (raw and 0x04 != 0) add(GattProperty.WRITE_NO_RESPONSE)
        if (raw and 0x08 != 0) add(GattProperty.WRITE)
        if (raw and 0x10 != 0) add(GattProperty.NOTIFY)
        if (raw and 0x20 != 0) add(GattProperty.INDICATE)
        if (raw and 0x40 != 0) add(GattProperty.SIGNED_WRITE)
    }

    /** 服务发现结果 -> 领域快照；特征顺序保持系统返回顺序。 */
    fun service(
        serviceUuid: String,
        characteristics: List<Pair<String, Int>>,
    ): GattServiceInfo = GattServiceInfo(
        uuid = normalize(serviceUuid),
        name = serviceName(serviceUuid).orEmpty(),
        characteristics = characteristics.map { (uuid, raw) ->
            GattCharacteristicInfo(
                uuid = normalize(uuid),
                name = characteristicName(uuid).orEmpty(),
                properties = properties(raw),
            )
        },
    )

    /** 原始字节的十六进制展示；空数组返回空串，不伪造占位值。 */
    fun hex(value: ByteArray): String = value.joinToString(" ") { "%02X".format(it) }

    /** 单次 GATT 写入上限；超过 MTU 协商范围的值直接拒绝，不做截断。 */
    const val MAX_WRITE_BYTES = 512

    /**
     * 解析用户输入的十六进制写入内容：
     * - 允许空格/逗号分隔与 `0x` 前缀，如 `0A FF`、`0aff`、`0x0A,0x0F`；
     * - 空串、奇数长度、非法字符、超过 [MAX_WRITE_BYTES] 一律返回 null。
     */
    fun parseHex(input: String): ByteArray? {
        val tokens = input.trim().split(Regex("[\\s,]+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        val bytes = ArrayList<Byte>()
        tokens.forEach { token ->
            val digits = token.removePrefix("0x").removePrefix("0X")
            if (digits.isEmpty() || digits.length % 2 != 0) return null
            digits.chunked(2).forEach { pair ->
                val value = pair.toIntOrNull(16) ?: return null
                bytes += value.toByte()
                if (bytes.size > MAX_WRITE_BYTES) return null
            }
        }
        return bytes.toByteArray()
    }
}
