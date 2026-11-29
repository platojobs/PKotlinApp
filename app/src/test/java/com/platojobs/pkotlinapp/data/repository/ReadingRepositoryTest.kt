package com.platojobs.pkotlinapp.data.repository

import com.platojobs.pkotlinapp.data.local.HourCountRow
import com.platojobs.pkotlinapp.data.local.MetricCountRow
import com.platojobs.pkotlinapp.data.local.ReadingDao
import com.platojobs.pkotlinapp.data.local.ReadingEntity
import com.platojobs.pkotlinapp.data.local.ReadingMetricRow
import com.platojobs.pkotlinapp.domain.reading.Reading
import com.platojobs.pkotlinapp.domain.reading.ReadingSample
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用内存版 DAO 验证落库过滤、7 天清理与本地汇总，不依赖 Android 运行时。 */
class ReadingRepositoryTest {

    private val now = 1_760_000_000_000L

    @Test
    fun `record rejects non finite values and keeps unknown metrics as is`() = runBlocking {
        val dao = FakeReadingDao()
        val repository = ReadingRepositoryImpl(dao, now = { now })

        assertFalse(
            repository.record(
                "AA:BB:CC:00:00:01",
                ReadingSample("temperature", Double.NaN, "°C", now),
            ),
        )
        assertEquals(0, dao.stored.size)

        assertTrue(
            repository.record(
                "AA:BB:CC:00:00:01",
                ReadingSample("foo", 12.0, "", now),
            ),
        )
        assertEquals(1, dao.stored.size)
        // 未知指标原样保留（不折叠成 other），并保留原始快照。
        assertEquals("foo", dao.stored.single().metric)
        assertEquals("pending", dao.stored.single().syncState)
    }

    @Test
    fun `cleanup keeps pending rows no matter how old`() = runBlocking {
        val dao = FakeReadingDao()
        val repository = ReadingRepositoryImpl(dao, now = { now })
        val day = 24L * 60L * 60L * 1000L

        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 20.0, "°C", now - 30 * day))
        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 21.0, "°C", now - day))
        assertEquals(2, dao.stored.size)

        repository.cleanup()

        assertEquals(now - Reading.LOCAL_RETENTION_MILLIS, dao.lastCutoff)
        // 两条都尚未同步：即使 30 天前也不能删，离线数据优先保留。
        assertEquals(2, dao.stored.size)
    }

    @Test
    fun `cleanup deletes only synced rows older than seven days`() = runBlocking {
        val dao = FakeReadingDao()
        val repository = ReadingRepositoryImpl(dao, now = { now })
        val day = 24L * 60L * 60L * 1000L

        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 20.0, "°C", now - 8 * day))
        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 21.0, "°C", now - day))
        val oldId = dao.stored.first { it.recordedAt == now - 8 * day }.id
        dao.markSynced(listOf(oldId))

        repository.cleanup()

        assertEquals(now - Reading.LOCAL_RETENTION_MILLIS, dao.lastCutoff)
        assertEquals(1, dao.stored.size)
        assertEquals(now - day, dao.stored.single().recordedAt)
        assertEquals(Reading.SYNC_STATE_PENDING, dao.stored.single().syncState)
    }

    @Test
    fun `summary only counts the requested window`() = runBlocking {
        val dao = FakeReadingDao()
        val repository = ReadingRepositoryImpl(dao, now = { now })
        val day = 24L * 60L * 60L * 1000L

        listOf(18.0, 22.0, 25.0).forEachIndexed { index, value ->
            repository.record(
                "AA:BB:CC:00:00:01",
                ReadingSample("temperature", value, "°C", now - index * 60_000L),
            )
        }
        // 窗口外的旧值不参与统计。
        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 99.0, "°C", now - 2 * day))

        val summary = repository.summary("AA:BB:CC:00:00:01", "temperature", 24)
        assertEquals(3, summary.count)
        assertEquals(18.0, summary.min!!, 0.0)
        assertEquals(25.0, summary.max!!, 0.0)
        assertEquals(65.0 / 3.0, summary.avg!!, 1e-9)
        assertEquals(18.0, summary.last!!, 0.0)
    }

    @Test
    fun `local metrics are sorted by lastAt descending with latest unit`() = runBlocking {
        val dao = FakeReadingDao()
        val repository = ReadingRepositoryImpl(dao, now = { now })

        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 20.0, "°C", now - 60_000L))
        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 21.0, "°C", now - 30_000L))
        repository.record("AA:BB:CC:00:00:01", ReadingSample("heart_rate", 72.0, "bpm", now - 45_000L))

        val metrics = repository.localMetrics("AA:BB:CC:00:00:01")

        // 落库统一为 canonical：temperature 归一为 temperature_celsius。
        assertEquals(listOf("temperature_celsius", "heart_rate"), metrics.map { it.metric })
        assertEquals(2L, metrics.first().count)
        assertEquals("°C", metrics.first().unit)
        assertEquals(now - 30_000L, metrics.first().lastAt)
        assertEquals(now - 60_000L, metrics.first().firstAt)
    }

    @Test
    fun `readingsSince returns ascending rows only after the cutoff`() = runBlocking {
        val dao = FakeReadingDao()
        val repository = ReadingRepositoryImpl(dao, now = { now })
        val day = 24L * 60L * 60L * 1000L

        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 20.0, "°C", now - 8 * day))
        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 21.0, "°C", now - 2 * day))
        repository.record("AA:BB:CC:00:00:01", ReadingSample("temperature", 22.0, "°C", now - day))

        val rows = repository.readingsSince("AA:BB:CC:00:00:01", "temperature", now - 7 * day)

        assertEquals(2, rows.size)
        assertEquals(listOf(now - 2 * day, now - day), rows.map { it.recordedAt })
    }

    /** 只实现仓储真正调用的方法，其余保持最小可用。 */
    private class FakeReadingDao : ReadingDao {
        val stored = mutableListOf<ReadingEntity>()
        var lastCutoff: Long? = null
        private val metrics = MutableStateFlow<List<String>>(emptyList())

        override suspend fun insert(reading: ReadingEntity): Long {
            if (stored.any { it.id == reading.id }) return -1
            stored += reading
            metrics.value = stored.map { it.metric }.distinct().sorted()
            return stored.size.toLong()
        }

        override fun observeMetrics(deviceId: String): Flow<List<String>> = metrics

        override fun observeLatestPerDevice(): Flow<List<ReadingEntity>> = MutableStateFlow(
            stored.groupBy { it.deviceId }.values.mapNotNull { rows ->
                rows.maxByOrNull { it.recordedAt }
            },
        )

        override fun observeRecent(
            deviceId: String,
            metrics: List<String>,
            limit: Int,
        ): Flow<List<ReadingEntity>> = MutableStateFlow(
            stored.filter { it.deviceId == deviceId && it.metric in metrics }
                .sortedByDescending { it.recordedAt }
                .take(limit),
        )

        override suspend fun getRecent(
            deviceId: String,
            metrics: List<String>,
            limit: Int,
        ): List<ReadingEntity> = stored
            .filter { it.deviceId == deviceId && it.metric in metrics }
            .sortedByDescending { it.recordedAt }
            .take(limit)

        override suspend fun getSince(
            deviceId: String,
            metrics: List<String>,
            from: Long,
        ): List<ReadingEntity> = stored
            .filter { it.deviceId == deviceId && it.metric in metrics && it.recordedAt >= from }
            .sortedBy { it.recordedAt }

        override suspend fun getBetween(
            deviceId: String,
            metrics: List<String>,
            from: Long,
            to: Long,
        ): List<ReadingEntity> = stored
            .filter {
                it.deviceId == deviceId && it.metric in metrics &&
                    it.recordedAt >= from && it.recordedAt <= to
            }
            .sortedWith(compareBy({ it.recordedAt }, { it.id }))

        override suspend fun metricAggregates(deviceId: String): List<ReadingMetricRow> =
            stored.filter { it.deviceId == deviceId }
                .groupBy { it.metric }
                .map { (metric, rows) ->
                    val latest = rows.maxWith(compareBy({ it.recordedAt }, { it.id }))
                    ReadingMetricRow(
                        metric = metric,
                        unit = latest.unit,
                        count = rows.size.toLong(),
                        firstAt = rows.minOf { it.recordedAt },
                        lastAt = rows.maxOf { it.recordedAt },
                    )
                }
                .sortedWith(compareByDescending<ReadingMetricRow> { it.lastAt }.thenBy { it.metric })

        override suspend fun pending(limit: Int): List<ReadingEntity> = stored
            .filter { it.syncState == Reading.SYNC_STATE_PENDING }
            .sortedWith(compareBy({ it.recordedAt }, { it.id }))
            .take(limit)

        override suspend fun pendingCount(): Int =
            stored.count { it.syncState == Reading.SYNC_STATE_PENDING }

        override fun observeCountBetween(from: Long, to: Long): Flow<Int> =
            MutableStateFlow(stored.count { it.recordedAt in from..to })

        override fun observeMetricCountsBetween(from: Long, to: Long): Flow<List<MetricCountRow>> =
            MutableStateFlow(
                stored.filter { it.recordedAt in from..to }
                    .groupBy { it.metric }
                    .map { (metric, rows) -> MetricCountRow(metric, rows.size) }
                    .sortedByDescending { it.count },
            )

        override fun observeHourlyCountsBetween(from: Long, to: Long): Flow<List<HourCountRow>> =
            MutableStateFlow(
                stored.filter { it.recordedAt in from..to }
                    .groupBy { hourOf(it.recordedAt) }
                    .map { (hour, rows) -> HourCountRow(hour, rows.size) }
                    .sortedBy { it.hourIndex },
            )

        override fun observeLatestPerDeviceMetric(metrics: List<String>): Flow<List<ReadingEntity>> =
            MutableStateFlow(
                stored.filter { it.metric in metrics }
                    .groupBy { it.deviceId }
                    .values
                    .mapNotNull { rows -> rows.maxByOrNull { it.recordedAt } },
            )

        private fun hourOf(timestamp: Long): Int {
            val calendar = java.util.Calendar.getInstance()
            calendar.timeInMillis = timestamp
            return calendar.get(java.util.Calendar.HOUR_OF_DAY)
        }

        override suspend fun markSynced(ids: List<String>) {
            stored.replaceAll {
                if (it.id in ids) it.copy(syncState = Reading.SYNC_STATE_SYNCED) else it
            }
        }

        override suspend fun markAllPending() {
            stored.replaceAll { it.copy(syncState = Reading.SYNC_STATE_PENDING) }
        }

        override suspend fun deleteOlderThan(cutoff: Long) {
            lastCutoff = cutoff
            // 与 Room 查询语义保持一致：仅删除已同步且超过保留期的记录。
            stored.removeAll {
                it.recordedAt < cutoff && it.syncState == Reading.SYNC_STATE_SYNCED
            }
        }
    }
}
