package com.platojobs.pkotlinapp.data.sync

import androidx.room.Room
import com.platojobs.pkotlinapp.data.local.AppDatabase
import com.platojobs.pkotlinapp.data.local.DeviceEntity
import com.platojobs.pkotlinapp.data.local.HouseholdEntity
import com.platojobs.pkotlinapp.data.local.RoomEntity
import com.platojobs.pkotlinapp.domain.sync.SyncRecord
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 契约 0.25.0：`user_device` 增量快照里的 `householdId` / `roomId` 是权威归属。
 * 归属变化必须直接改写本地分桶，而不是只更新别名/在线状态等字段。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RoomSyncLocalStoreOwnershipTest {

    private lateinit var db: AppDatabase
    private lateinit var store: RoomSyncLocalStore

    private var oldHouseholdId = 0L
    private var newHouseholdId = 0L
    private var oldRoomId = 0L
    private var newRoomId = 0L

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            AppDatabase::class.java,
        ).allowMainThreadQueries().build()
        store = RoomSyncLocalStore(db.deviceDao(), db.householdDao(), db.roomDao())

        oldHouseholdId = db.householdDao().insert(
            HouseholdEntity(
                remoteId = OLD_HOUSEHOLD,
                name = "旧家庭",
                isPersonal = false,
                role = "member",
                memberCount = 2,
                deviceCount = 1,
                roomCount = 1,
                sortOrder = 0,
                createdAt = NOW,
            ),
        )
        newHouseholdId = db.householdDao().insert(
            HouseholdEntity(
                remoteId = NEW_HOUSEHOLD,
                name = "新家庭",
                isPersonal = false,
                role = "member",
                memberCount = 2,
                deviceCount = 1,
                roomCount = 1,
                sortOrder = 0,
                createdAt = NOW,
            ),
        )
        oldRoomId = db.roomDao().insert(
            RoomEntity(
                name = "客厅",
                sortOrder = 0,
                createdAt = NOW,
                remoteId = OLD_ROOM,
                householdId = oldHouseholdId,
            ),
        )
        newRoomId = db.roomDao().insert(
            RoomEntity(
                name = "书房",
                sortOrder = 0,
                createdAt = NOW,
                remoteId = NEW_ROOM,
                householdId = newHouseholdId,
            ),
        )
        db.deviceDao().insertOrUpdate(
            DeviceEntity(
                mac = MAC,
                name = "温湿度计",
                lastRssi = -60,
                lastSeenTimestamp = NOW - 60_000,
                id = MAC,
                platform = "android",
                externalId = MAC,
                updatedAt = NOW - 30_000,
                deletedAt = null,
                syncState = "synced",
                householdId = oldHouseholdId,
                roomId = oldRoomId,
                remoteRoomId = OLD_ROOM,
            ),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `user_device snapshot moves device to the new household and room`() = runBlocking {
        store.replaceWithServer(
            record(householdRemoteId = NEW_HOUSEHOLD, roomRemoteId = NEW_ROOM, updatedAt = NOW),
        )

        val device = requireNotNull(db.deviceDao().findByExternalId(MAC))
        assertEquals(newHouseholdId, device.householdId)
        assertEquals(newRoomId, device.roomId)
        assertEquals(NEW_ROOM, device.remoteRoomId)
        // 只是归属变化，不是删除。
        assertNull(device.deletedAt)
        assertNotNull(db.deviceDao().findByExternalId(MAC))
    }

    @Test
    fun `device moved out to an unknown household is hidden but not deleted`() = runBlocking {
        store.replaceWithServer(
            record(householdRemoteId = "remote-not-synced-yet", roomRemoteId = null, updatedAt = NOW),
        )

        val device = requireNotNull(db.deviceDao().findByExternalId(MAC))
        assertNull(device.householdId)
        assertNull(device.roomId)
        assertNull(device.deletedAt)
    }

    @Test
    fun `snapshot without ownership keeps the local household`() = runBlocking {
        store.replaceWithServer(
            record(
                householdRemoteId = null,
                roomRemoteId = null,
                updatedAt = NOW,
                hasOwnership = false,
            ),
        )

        val device = requireNotNull(db.deviceDao().findByExternalId(MAC))
        assertEquals(oldHouseholdId, device.householdId)
        assertEquals(oldRoomId, device.roomId)
    }

    @Test
    fun `local pending room change wins over the incoming snapshot`() = runBlocking {
        db.deviceDao().insertOrUpdate(
            requireNotNull(db.deviceDao().findByExternalId(MAC)).copy(
                pendingRoomPatch = true,
                pendingRoomLocalId = newRoomId,
            ),
        )

        store.replaceWithServer(
            record(householdRemoteId = NEW_HOUSEHOLD, roomRemoteId = NEW_ROOM, updatedAt = NOW),
        )

        val device = requireNotNull(db.deviceDao().findByExternalId(MAC))
        assertEquals(oldHouseholdId, device.householdId)
        assertEquals(oldRoomId, device.roomId)
        assertEquals(true, device.pendingRoomPatch)
    }

    private fun record(
        householdRemoteId: String?,
        roomRemoteId: String?,
        updatedAt: Long,
        hasOwnership: Boolean = true,
    ) = SyncRecord(
        id = MAC,
        platform = "android",
        externalId = MAC,
        name = "温湿度计",
        lastRssi = -50,
        lastSeenTimestamp = NOW,
        updatedAt = updatedAt,
        householdRemoteId = householdRemoteId,
        roomRemoteId = roomRemoteId,
        hasOwnership = hasOwnership,
    )

    private companion object {
        const val MAC = "AA:BB:CC:00:00:02"
        const val OLD_HOUSEHOLD = "h-old"
        const val NEW_HOUSEHOLD = "h-new"
        const val OLD_ROOM = "r-old"
        const val NEW_ROOM = "r-new"
        const val NOW = 1_700_000_000_000
    }
}
