package com.platojobs.pkotlinapp.domain.ble

/** 与 Android `BluetoothGatt.GATT_SUCCESS` 一致；领域层不直接依赖 Android 常量。 */
const val GATT_SUCCESS = 0

/**
 * 一次 GATT 特征读取的原始结果；[status] 为系统 `BluetoothGatt.GATT_*`。
 * 失败时 [hex] 为空、[size] 为 0，界面只能据此提示状态码，不能拿旧值冒充成功。
 */
data class GattCharacteristicValue(
    val hex: String,
    val size: Int,
    val status: Int,
    val updatedAt: Long,
) {
    val success: Boolean get() = status == GATT_SUCCESS
}

/** 实况服务卡片的三种展示态：未连接、已连接但服务为空、可展示服务列表。 */
enum class GattServicesState { DISCONNECTED, EMPTY, READY }

/** 读取结果的展示语义；失败永远映射为 [Failed]，不会被当成一次成功读数。 */
sealed interface GattReadDisplay {
    data class Value(val hex: String, val size: Int, val updatedAt: Long) : GattReadDisplay

    data class Failed(val status: Int) : GattReadDisplay
}

/** 一次 GATT 特征写入的结果；失败只保留状态码，不保留写入内容。 */
data class GattWriteResult(
    val status: Int,
    val byteCount: Int,
    val updatedAt: Long,
) {
    val success: Boolean get() = status == GATT_SUCCESS
}

/** 写入结果的展示语义；失败永远映射为 [Failed]。 */
sealed interface GattWriteDisplay {
    data class Value(val byteCount: Int, val updatedAt: Long) : GattWriteDisplay

    data class Failed(val status: Int) : GattWriteDisplay
}

/**
 * 当前连接的实况 GATT 会话（纯 Kotlin，可在 JVM 单测中注入构造）。
 *
 * 语义：
 * - 服务发现只对当前设备生效；换设备时旧服务与旧读数一起丢弃。
 * - 断开即清空，避免把上一台设备的拓扑带到下一次连接。
 * - 读取失败只记录状态码，不保留任何字节。
 */
class GattLiveSession {

    data class Snapshot(
        val deviceMac: String? = null,
        val services: List<GattServiceInfo> = emptyList(),
        val reads: Map<String, GattCharacteristicValue> = emptyMap(),
        val writes: Map<String, GattWriteResult> = emptyMap(),
    )

    var snapshot: Snapshot = Snapshot()
        private set

    fun onServicesDiscovered(mac: String, services: List<GattServiceInfo>) {
        snapshot = if (snapshot.deviceMac == mac) {
            snapshot.copy(services = services)
        } else {
            // 切设备：旧设备的读数不能挂到新设备的特征上。
            Snapshot(deviceMac = mac, services = services)
        }
    }

    fun onRead(uuid: String, value: ByteArray?, status: Int, now: Long) {
        val success = status == GATT_SUCCESS
        val entry = GattCharacteristicValue(
            hex = if (success) value?.let(GattTopology::hex).orEmpty() else "",
            size = if (success) value?.size ?: 0 else 0,
            status = status,
            updatedAt = now,
        )
        snapshot = snapshot.copy(
            reads = snapshot.reads + (GattTopology.normalize(uuid) to entry),
        )
    }

    fun onWrite(uuid: String, byteCount: Int, status: Int, now: Long) {
        val entry = GattWriteResult(
            status = status,
            byteCount = if (status == GATT_SUCCESS) byteCount else 0,
            updatedAt = now,
        )
        snapshot = snapshot.copy(
            writes = snapshot.writes + (GattTopology.normalize(uuid) to entry),
        )
    }

    fun onDisconnected() {
        snapshot = Snapshot()
    }

    companion object {
        /** 未连接时即使还残留着服务，也必须按「未连接」展示。 */
        fun servicesState(
            connected: Boolean,
            services: List<GattServiceInfo>,
        ): GattServicesState = when {
            !connected -> GattServicesState.DISCONNECTED
            services.isEmpty() -> GattServicesState.EMPTY
            else -> GattServicesState.READY
        }

        fun readDisplay(value: GattCharacteristicValue?): GattReadDisplay? = when {
            value == null -> null
            value.success -> GattReadDisplay.Value(value.hex, value.size, value.updatedAt)
            else -> GattReadDisplay.Failed(value.status)
        }

        fun writeDisplay(value: GattWriteResult?): GattWriteDisplay? = when {
            value == null -> null
            value.success -> GattWriteDisplay.Value(value.byteCount, value.updatedAt)
            else -> GattWriteDisplay.Failed(value.status)
        }
    }
}
