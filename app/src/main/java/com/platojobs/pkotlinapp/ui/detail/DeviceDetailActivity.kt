package com.platojobs.pkotlinapp.ui.detail

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.platojobs.pkotlinapp.PKotlinApplication
import com.platojobs.pkotlinapp.R
import com.platojobs.pkotlinapp.data.ble.BleConnectionState
import com.platojobs.pkotlinapp.domain.ble.GattCharacteristicInfo
import com.platojobs.pkotlinapp.domain.ble.GattLiveSession
import com.platojobs.pkotlinapp.domain.ble.GattReadDisplay
import com.platojobs.pkotlinapp.domain.ble.GattServicesState
import com.platojobs.pkotlinapp.domain.ble.GattWriteDisplay
import com.platojobs.pkotlinapp.data.ble.RssiReadState
import com.platojobs.pkotlinapp.data.collection.CollectionLauncher
import com.platojobs.pkotlinapp.data.collection.CollectionStatus
import com.platojobs.pkotlinapp.databinding.ActivityDeviceDetailBinding
import com.platojobs.pkotlinapp.databinding.DialogDeviceEditBinding
import com.platojobs.pkotlinapp.databinding.ItemReadingBinding
import com.platojobs.pkotlinapp.domain.ble.GattProperty
import com.platojobs.pkotlinapp.domain.ble.GattServiceInfo
import com.platojobs.pkotlinapp.domain.ble.GattTopology
import com.platojobs.pkotlinapp.domain.model.displayDeviceTypeName
import com.platojobs.pkotlinapp.domain.model.displayName
import com.platojobs.pkotlinapp.domain.model.deviceLinkStatus
import com.platojobs.pkotlinapp.domain.model.Room
import com.platojobs.pkotlinapp.domain.model.UNKNOWN_RSSI
import com.platojobs.pkotlinapp.domain.model.unrecognizedDeviceTypeKey
import com.platojobs.pkotlinapp.domain.reading.Reading
import com.platojobs.pkotlinapp.domain.reading.ReadingMetrics
import com.platojobs.pkotlinapp.domain.reading.ReadingRange
import com.platojobs.pkotlinapp.domain.reading.ReadingSummary
import com.platojobs.pkotlinapp.domain.rule.MetricThreshold
import com.platojobs.pkotlinapp.ui.chart.ChartBucket
import com.platojobs.pkotlinapp.ui.common.BlePermissions
import com.platojobs.pkotlinapp.ui.common.FileSharing
import com.platojobs.pkotlinapp.ui.common.NotificationPermission
import com.platojobs.pkotlinapp.ui.common.RssiLevel
import com.platojobs.pkotlinapp.ui.common.applyBottomInsetPadding
import com.platojobs.pkotlinapp.ui.common.applyHorizontalInsets
import com.platojobs.pkotlinapp.ui.common.TimeFormat
import com.platojobs.pkotlinapp.ui.common.applyTopInset
import com.platojobs.pkotlinapp.ui.common.deviceLinkStatusText
import com.platojobs.pkotlinapp.ui.common.formatReadingValue
import com.platojobs.pkotlinapp.ui.common.knownDeviceTypeLabel
import com.platojobs.pkotlinapp.ui.common.localisedCompatibility
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class DeviceDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDeviceDetailBinding

    private val mac: String by lazy { intent.getStringExtra(EXTRA_MAC).orEmpty() }
    private val deviceName: String by lazy { intent.getStringExtra(EXTRA_NAME).orEmpty() }
    private val initialRssi: Int by lazy {
        intent.getIntExtra(EXTRA_RSSI, UNKNOWN_RSSI)
    }

    private val viewModel: DeviceDetailViewModel by viewModels {
        DeviceDetailViewModel.factory(
            app = application as PKotlinApplication,
            mac = mac,
            name = deviceName,
        )
    }

    private var receiverRegistered = false
    /** 连接状态与设备信息提示共用的派生状态。 */
    private var connectionUi: ConnectionUi? = null
    private var renderedMetricSignatures: List<String> = emptyList()
    private var renderedRangeChips = false
    private var connectedForCollection = false
    private var settingCollectionSwitch = false
    private var chartUnit: String = ""

    /** Android 13+：开启采集时申请通知权限；拒绝则降级为「无通知但继续采集」。 */
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            Snackbar.make(
                binding.root,
                R.string.collection_notification_denied,
                Snackbar.LENGTH_LONG,
            ).show()
        }
        startCollection()
    }

    /**
     * Android 16 新增的受保护系统广播：
     * - ACTION_KEY_MISSING：绑定信息丢失（要求 BLUETOOTH_CONNECT，旧版本还需要系统签名权限）
     * - ACTION_ENCRYPTION_CHANGE：链路加密状态变化
     * 两者都带 @FlaggedApi，真机上能否收到取决于系统 flag，需真机验证。
     */
    private val securityReceiver = object : BroadcastReceiver() {
        // API 36 的常量是编译期内联字符串，在旧系统上仅作为 action 名称使用，不会崩溃。
        @SuppressLint("MissingPermission", "InlinedApi")
        override fun onReceive(context: Context, intent: Intent) {
            val device: BluetoothDevice? =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
            if (device != null && device.address != mac) return

            when (intent.action) {
                BluetoothDevice.ACTION_KEY_MISSING -> viewModel.onKeyMissing()
                BluetoothDevice.ACTION_ENCRYPTION_CHANGE -> {
                    val enabled = intent.getBooleanExtra(
                        BluetoothDevice.EXTRA_ENCRYPTION_ENABLED,
                        false,
                    )
                    viewModel.onEncryptionChanged(enabled)
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (mac.isBlank()) {
            finish()
            return
        }

        binding = ActivityDeviceDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.root.applyHorizontalInsets()
        binding.toolbar.applyTopInset()
        binding.scrollContent.applyBottomInsetPadding()
        // 200% 字号下标签与值并排会把「云端从未收到上报」这类短语拆到词中间，
        // 大字号时这几行改为标签在上、值整行在下。
        applyLargeFontRows()

        binding.toolbar.setNavigationOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        binding.macText.text = mac

        binding.connectButton.setOnClickListener {
            if (!viewModel.connect()) {
                showError(R.string.error_connect_failed)
            }
        }
        binding.disconnectButton.setOnClickListener { viewModel.disconnect() }
        binding.keyMissingRetryButton.setOnClickListener {
            if (!viewModel.retryAfterRepair()) {
                showError(R.string.error_connect_failed)
            }
        }
        binding.infoRetryButton.setOnClickListener { viewModel.loadInfo() }
        binding.editProfileButton.setOnClickListener { showEditDeviceDialog() }
        binding.removeDeviceButton.setOnClickListener { confirmRemoveDevice() }
        binding.readingsPermissionButton.setOnClickListener { openAppSettings() }
        binding.readingsExportButton.setOnClickListener { viewModel.exportReadings() }
        binding.readingsChart.setOnBucketSelectedListener { bucket -> renderChartSelection(bucket) }
        binding.roomRow.setOnClickListener { showRoomPickerDialog() }
        binding.collectionControls.collectionSwitch.setOnCheckedChangeListener { _, checked ->
            if (settingCollectionSwitch) return@setOnCheckedChangeListener
            viewModel.setBackgroundCollectionEnabled(checked)
            if (checked) {
                requestNotificationThenStartCollection()
            } else {
                CollectionLauncher.stop(this)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                CollectionLauncher.stop(this@DeviceDetailActivity)
                viewModel.disconnect()
                isEnabled = false
                finish()
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.connectionState.collect { state -> renderConnection(state) }
                }
                launch {
                    viewModel.liveGatt.collect { live -> renderGattServices(live) }
                }
                launch {
                    viewModel.rssi.collect { rssiValue -> renderRssi(rssiValue) }
                }
                launch {
                    combine(viewModel.rssiUpdatedAt, viewModel.rssiReadState) { at, state ->
                        at to state
                    }.collect { (at, state) -> renderRssiUpdatedAt(at, state) }
                }
                launch {
                    viewModel.info.collect { state -> renderInfo(state) }
                }
                launch {
                    viewModel.encryption.collect { info -> renderEncryption(info) }
                }
                launch {
                    viewModel.readings.collect { state -> renderReadings(state) }
                }
                launch {
                    viewModel.export.collect { state -> renderExport(state) }
                }
                launch {
                    viewModel.collectionStatus.collect { status -> renderCollectionStatus(status) }
                }
                launch {
                    viewModel.readOnly.collect { readOnly ->
                        // 他人设备不能由本人解绑，服务端会 404。
                        binding.removeDeviceButton.visibility =
                            if (readOnly) View.GONE else View.VISIBLE
                    }
                }
                launch {
                    viewModel.unbind.collect { state -> renderUnbind(state) }
                }
                launch {
                    // 待解绑期间按钮显示状态且不可重复点击；同步成功后页面会随数据行一起消失。
                    viewModel.pendingDelete.collect { renderUnbind(viewModel.unbind.value) }
                }
                launch {
                    combine(viewModel.rooms, viewModel.roomId) { rooms, roomId -> rooms to roomId }
                        .collect { (rooms, roomId) -> renderRoom(rooms, roomId) }
                }
                launch {
                    // 403/离线等房间操作失败统一转成可读提示。
                    viewModel.roomMessages.collect { message ->
                        Toast.makeText(this@DeviceDetailActivity, message, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    // API 36 的 action 常量会被内联；旧系统只是收不到该广播，注册本身是安全的。
    @SuppressLint("InlinedApi")
    override fun onStart() {
        super.onStart()
        // 回到前台且仍连接时恢复 RSSI 轮询；不可见期间不读，避免无谓的 GATT 操作。
        viewModel.setPageVisible(true)
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_KEY_MISSING)
                addAction(BluetoothDevice.ACTION_ENCRYPTION_CHANGE)
            }
            ContextCompat.registerReceiver(
                this,
                securityReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
        }
    }

    override fun onStop() {
        // 页面不可见（含进后台）立即停表；已读到的值与时间保留，回前台继续展示。
        viewModel.setPageVisible(false)
        if (receiverRegistered) {
            runCatching { unregisterReceiver(securityReceiver) }
            receiverRegistered = false
        }
        super.onStop()
    }

    private fun renderConnection(state: BleConnectionState) {
        // 连接状态与设备信息提示共用同一个派生状态，避免两块读不同来源。
        val ui = ConnectionUi.from(state, mac)
        connectionUi = ui
        val connected = ui.phase == ConnectionPhase.CONNECTED

        binding.connectionStatus.text = when (ui.phase) {
            ConnectionPhase.CONNECTED -> getString(R.string.detail_connected)
            ConnectionPhase.CONNECTING -> getString(R.string.detail_connecting)
            ConnectionPhase.KEY_MISSING -> getString(R.string.detail_key_missing_title)
            ConnectionPhase.DISCONNECTED -> getString(R.string.detail_disconnected)
        }
        binding.connectButton.visibility = if (ui.showConnect) View.VISIBLE else View.GONE
        binding.disconnectButton.visibility = if (ui.showDisconnect) View.VISIBLE else View.GONE
        binding.disconnectButton.text = getString(
            if (ui.cancelConnect) R.string.detail_cancel_connecting else R.string.action_disconnect,
        )
        binding.disconnectButton.contentDescription = binding.disconnectButton.text
        binding.rssiRow.visibility = if (ui.rssiVisible) View.VISIBLE else View.GONE
        binding.keyMissingCard.visibility =
            if (ui.phase == ConnectionPhase.KEY_MISSING) View.VISIBLE else View.GONE
        renderInfo(viewModel.info.value)

        // 后台采集开关只在连接态可见；连接成功时若开关已持久化为开启，自动恢复服务。
        renderCollectionSwitch(connected)
        if (connected && !connectedForCollection) {
            connectedForCollection = true
            if (viewModel.backgroundCollection.value) requestNotificationThenStartCollection()
        }
        if (!connected) {
            CollectionLauncher.stop(this)
        }
        connectedForCollection = connected
    }

    private fun renderCollectionSwitch(connected: Boolean) {
        binding.collectionControls.collectionSwitch.visibility = if (connected) View.VISIBLE else View.GONE
        binding.collectionControls.collectionHint.visibility = if (connected) View.VISIBLE else View.GONE
        settingCollectionSwitch = true
        binding.collectionControls.collectionSwitch.isChecked = viewModel.backgroundCollection.value
        settingCollectionSwitch = false
    }

    private fun renderCollectionStatus(status: CollectionStatus) {
        binding.collectionControls.collectionHint.text = if (status.active) {
            getString(R.string.profile_collection_active, status.deviceName, status.count)
        } else {
            getString(R.string.detail_collection_desc)
        }
    }

    /** Android 13+ 先申请通知权限；拒绝后仍启动服务（前台服务可运行，只是通知不可见）。 */
    private fun requestNotificationThenStartCollection() {
        if (NotificationPermission.requiresRuntimePermission()) {
            if (!NotificationPermission.isGranted(this)) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        startCollection()
    }

    private fun startCollection() {
        if (isFinishing || isDestroyed) return
        if (!connectedForCollection) {
            Snackbar.make(
                binding.root,
                R.string.collection_requires_connection,
                Snackbar.LENGTH_LONG,
            ).show()
            return
        }
        val result = CollectionLauncher.start(this, mac, deviceName)
        if (!result.started) {
            viewModel.setBackgroundCollectionEnabled(false)
            settingCollectionSwitch = true
            binding.collectionControls.collectionSwitch.isChecked = false
            settingCollectionSwitch = false
            Snackbar.make(
                binding.root,
                R.string.collection_start_failed,
                Snackbar.LENGTH_LONG,
            ).show()
        } else if (!result.notificationsGranted) {
            Snackbar.make(
                binding.root,
                R.string.collection_notification_denied,
                Snackbar.LENGTH_LONG,
            ).show()
        }
    }

    private fun renderRssi(value: Int?) {
        // 0 / 127 等非负值不是真实读数，按未知档展示，避免出现 0 dBm 满格。
        val display = value ?: initialRssi.takeIf { it != UNKNOWN_RSSI }
        val valid = display?.takeIf { RssiLevel.isValid(it) }
        binding.signalView.setRssi(valid)
        binding.rssiText.text = if (valid == null) {
            getString(R.string.device_rssi_unknown)
        } else {
            getString(R.string.device_rssi_value, valid)
        }
    }

    /** 详情页三要素之一：dBm、格数之外还要给出读数时间。 */
    private fun renderRssiUpdatedAt(timestamp: Long?, readState: RssiReadState) {
        val text = rssiUpdatedAtText(this, timestamp, readState)
        binding.rssiUpdatedAt.visibility = if (text == null) View.GONE else View.VISIBLE
        binding.rssiUpdatedAt.text = text.orEmpty()
    }

    private fun renderInfo(state: DeviceDetailViewModel.InfoState) {
        binding.infoLoading.visibility =
            if (state is DeviceDetailViewModel.InfoState.Loading) View.VISIBLE else View.GONE
        binding.infoContent.visibility =
            if (state is DeviceDetailViewModel.InfoState.Success) View.VISIBLE else View.GONE
        // 设备信息提示只跟随连接状态源，避免「正在连接…」与「当前未连接」同时出现。
        val hint = if (state is DeviceDetailViewModel.InfoState.Idle) {
            connectionUi?.infoHint ?: ConnectionInfoHint.DISCONNECTED
        } else {
            ConnectionInfoHint.NONE
        }
        binding.infoHint.visibility = if (hint != ConnectionInfoHint.NONE) View.VISIBLE else View.GONE
        binding.infoHint.text = when (hint) {
            ConnectionInfoHint.CONNECTING -> getString(R.string.detail_info_connecting_hint)
            ConnectionInfoHint.DISCONNECTED -> getString(R.string.detail_disconnected_hint)
            ConnectionInfoHint.LOADING -> getString(R.string.detail_info_loading)
            ConnectionInfoHint.NONE -> ""
        }
        binding.infoError.visibility =
            if (state is DeviceDetailViewModel.InfoState.Error) View.VISIBLE else View.GONE
        binding.infoRetryButton.visibility =
            if (state is DeviceDetailViewModel.InfoState.Error) View.VISIBLE else View.GONE
        binding.editProfileButton.visibility =
            if (state is DeviceDetailViewModel.InfoState.Success) View.VISIBLE else View.GONE
        binding.infoOfflineHint.visibility = View.GONE

        when (state) {
            is DeviceDetailViewModel.InfoState.Success -> {
                val info = state.info
                val unknown = getString(R.string.detail_unknown_value)
                binding.infoOfflineHint.visibility =
                    if (info.fromLocalCache) View.VISIBLE else View.GONE

                binding.vendorValue.text = info.vendor?.takeIf { it.isNotBlank() } ?: unknown
                // 展示名优先；只有型号键时标注「未识别的型号」；两者都缺失才显示「型号未知」。
                val displayName = info.displayDeviceTypeName()
                val unrecognizedKey = info.unrecognizedDeviceTypeKey()
                binding.deviceTypeValue.text = when {
                    displayName != null -> displayName
                    unrecognizedKey != null -> {
                        // 已注册型号但本地目录缺失时，仍用内置中文名，别把契约 key 抛给用户。
                        val known = knownDeviceTypeLabel(this, unrecognizedKey)
                        if (known != null) {
                            known
                        } else {
                            getString(R.string.detail_device_type_unrecognized, unrecognizedKey)
                        }
                    }
                    else -> getString(R.string.detail_device_type_unknown)
                }
                binding.firmwareValue.text =
                    info.firmwareVersion?.takeIf { it.isNotBlank() } ?: unknown
                // 展示优先级：用户别名 > 广播名 > catalog 型号名 > 扫描时传入的名称。
                binding.aliasValue.text =
                    info.displayName() ?: deviceName.ifBlank { unknown }
                binding.groupValue.text =
                    info.group.ifBlank { getString(R.string.detail_group_empty) }
                binding.lastSeenValue.text = info.lastSeenTimestamp
                    .takeIf { it > 0 }
                    ?.let { TimeFormat.relative(this, it) }
                    ?: getString(R.string.detail_never_scanned)
                // 服务端只读的最近上报时间：口径是「最近一次读数被服务端接收」。
                // 状态档位与首页/房间共用同一份文案，超时档同时给出最近上报时间。
                val linkStatus = deviceLinkStatus(
                    lastSeenAt = info.lastSeenAt,
                    locallyConnected = connectionUi?.phase == ConnectionPhase.CONNECTED,
                    now = System.currentTimeMillis(),
                )
                binding.cloudStatusValue.text = deviceLinkStatusText(
                    this,
                    linkStatus,
                    info.lastSeenAt,
                    info.platform,
                )
                binding.cloudLastSeenValue.text = info.lastSeenAt
                    ?.let { getString(R.string.detail_cloud_last_seen_value, TimeFormat.relative(this, it)) }
                    ?: getString(R.string.detail_cloud_never_reported)
                binding.compatibilityValue.text =
                    info.compatibility?.displayLabel()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { localisedCompatibility(this, it) }
                        ?: unknown
            }

            is DeviceDetailViewModel.InfoState.Error -> {
                binding.infoError.text = getString(
                    R.string.detail_info_error,
                    state.message ?: getString(R.string.error_network),
                )
            }

            else -> Unit
        }
    }

    /** 解绑后本机记录一并删除；设备再次上报时可重新加回，因此用普通确认而非恐吓式文案。 */
    private fun confirmRemoveDevice() {
        if (viewModel.readOnly.value) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.device_remove_title)
            .setMessage(R.string.device_remove_message)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.device_remove_confirm) { _, _ -> viewModel.unbindDevice() }
            .show()
    }

    private fun renderUnbind(state: UnbindState) {
        val pending = viewModel.pendingDelete.value
        val running = state == UnbindState.Running
        binding.removeDeviceButton.isEnabled = !running && !pending
        binding.removeDeviceButton.text = getString(
            when {
                running -> R.string.device_remove_in_progress
                pending -> R.string.device_pending_delete_hint
                else -> R.string.device_remove_action
            },
        )
        when (state) {
            UnbindState.Success -> {
                Toast.makeText(this, R.string.device_remove_queued, Toast.LENGTH_SHORT).show()
                CollectionLauncher.stop(this)
                finish()
            }

            is UnbindState.Error ->
                Toast.makeText(this, state.message, Toast.LENGTH_SHORT).show()

            else -> Unit
        }
    }

    private fun showEditDeviceDialog() {        val current = (viewModel.info.value as? DeviceDetailViewModel.InfoState.Success)?.info
        val dialogBinding = DialogDeviceEditBinding.inflate(layoutInflater)
        dialogBinding.aliasInput.setText(current?.alias.orEmpty())
        dialogBinding.groupInput.setText(current?.group.orEmpty())

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.device_edit_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.device_edit_save) { _, _ ->
                val alias = dialogBinding.aliasInput.text?.toString()?.trim().orEmpty()
                val groupInput = dialogBinding.groupInput.text?.toString()?.trim().orEmpty()
                // 分组保持三态：未改动且本地未知 → null（不向服务端上报）；
                // 用户清空 → ""（显式清除）；其余 → 实际值。
                val initialGroup = current?.group
                val group = if (groupInput == initialGroup.orEmpty()) initialGroup else groupInput
                viewModel.saveProfile(alias = alias, group = group)
            }
            .show()
    }

    private fun renderRoom(rooms: List<Room>, roomId: Long?) {
        binding.roomValue.text = rooms.firstOrNull { it.id == roomId }?.name
            ?: getString(R.string.room_unassigned)
    }

    /** 移入/移出房间：「未分配」即移出；本机还没有房间时提供新建并归入。 */
    private fun showRoomPickerDialog() {
        val rooms = viewModel.rooms.value
        val labels = mutableListOf(getString(R.string.room_unassigned)) + rooms.map { it.name }
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.room_pick_title)
            .setItems(labels.toTypedArray()) { _, which ->
                viewModel.assignRoom(rooms.getOrNull(which - 1)?.id)
            }
            .setNegativeButton(R.string.action_cancel, null)
        if (rooms.isEmpty()) {
            builder.setPositiveButton(R.string.room_create) { _, _ ->
                promptNewRoom { viewModel.createRoomAndAssign(it) }
            }
        }
        builder.show()
    }

    private fun promptNewRoom(onConfirm: (String) -> Unit) {
        val input = EditText(this).apply { hint = getString(R.string.room_name_hint) }
        val container = FrameLayout(this).apply {
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, 0, padding, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.room_create)
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                input.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(onConfirm)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    /** 数据区：权限/空状态/加载三选一，正常路径展示区间与指标 Chip、图表、24h 汇总。 */
    private fun renderReadings(state: ReadingsState) {
        val hasPermission = BlePermissions.hasConnect(this)
        val hasMetrics = hasPermission && state.metrics.isNotEmpty()

        binding.readingsPermissionBlock.visibility = if (hasPermission) View.GONE else View.VISIBLE
        binding.readingsLoadingHint.visibility =
            if (hasPermission && state.loadingMetrics) View.VISIBLE else View.GONE
        binding.readingsEmptyHint.visibility =
            if (hasPermission && !state.loadingMetrics && state.metrics.isEmpty()) {
                View.VISIBLE
            } else {
                View.GONE
            }
        binding.readingsRangeTitle.visibility = if (hasMetrics) View.VISIBLE else View.GONE
        binding.readingsRangeChips.visibility = if (hasMetrics) View.VISIBLE else View.GONE
        binding.readingsChipScroll.visibility = if (hasMetrics) View.VISIBLE else View.GONE
        binding.readingsExportRow.visibility = if (hasMetrics) View.VISIBLE else View.GONE
        binding.readingsOfflineHint.visibility =
            if (hasMetrics && state.offlineLocal) View.VISIBLE else View.GONE
        binding.readingsOfflineHint.setText(
            if (state.offlineOnlyLocal7d) {
                R.string.readings_offline_local_7d
            } else {
                R.string.readings_offline_hint
            },
        )
        if (hasMetrics) {
            renderRangeChips(state.selectedRange)
            renderMetricChips(state.metrics, state.selectedMetric)
        }

        val series = state.series
        val hasBuckets = hasMetrics && series != null && series.buckets.isNotEmpty()
        binding.readingsChart.visibility = if (hasBuckets) View.VISIBLE else View.GONE
        binding.readingsChartSelection.visibility = if (hasBuckets) View.VISIBLE else View.GONE
        if (!hasBuckets) {
            binding.readingsChartSelection.setText(R.string.readings_chart_tap_hint)
        }
        if (series != null) {
            chartUnit = series.unit
            binding.readingsChart.setSeries(
                series.buckets.map {
                    ChartBucket(it.start, it.end, it.min, it.max, it.avg, it.count, it.last)
                },
                series.from,
                series.to,
                series.unit,
                metricLabel(series.metric),
                rangeLabel(state.selectedRange),
            )
        }
        renderChartSelection(binding.readingsChart.currentSelection())
        binding.readingsSeriesEmptyHint.visibility =
            if (hasMetrics && !state.loadingSeries && !hasBuckets) View.VISIBLE else View.GONE

        renderSummary(state.summary)
        renderRecent(state.recent)
    }

    /** 区间 Chip：1 小时 / 24 小时 / 7 天 / 30 天，默认 24 小时。 */
    private fun renderRangeChips(selected: ReadingRange) {
        if (!renderedRangeChips) {
            renderedRangeChips = true
            binding.readingsRangeChips.removeAllViews()
            ReadingRange.entries.forEach { range ->
                val label = rangeLabel(range)
                val chip = Chip(this).apply {
                    id = View.generateViewId()
                    text = label
                    isCheckable = true
                    // Chip 不支持多行（setSingleLine(false) 会抛异常），超长时用省略号。
                    ellipsize = TextUtils.TruncateAt.END
                    contentDescription = label
                    setOnClickListener { viewModel.selectRange(range) }
                }
                binding.readingsRangeChips.addView(chip)
            }
        }
        ReadingRange.entries.forEachIndexed { index, range ->
            val chip = binding.readingsRangeChips.getChildAt(index) as? Chip ?: return@forEachIndexed
            val checked = range == selected
            if (chip.isChecked != checked) chip.isChecked = checked
        }
    }

    private fun renderMetricChips(metrics: List<MetricItem>, selected: String?) {
        val signatures = metrics.map { "${it.metric}|${it.count}|${it.unit}" }
        if (renderedMetricSignatures != signatures) {
            renderedMetricSignatures = signatures
            binding.readingsChips.removeAllViews()
            metrics.forEach { item ->
                val label = resources.getQuantityString(
                    R.plurals.readings_metric_with_count,
                    item.count.toInt(),
                    metricLabel(item.metric),
                    item.count,
                )
                val chip = Chip(this).apply {
                    id = View.generateViewId()
                    text = label
                    isCheckable = true
                    // Chip 不支持多行，超长指标名用省略号兜底。
                    ellipsize = TextUtils.TruncateAt.END
                    contentDescription = label
                    setOnClickListener { viewModel.selectMetric(item.metric) }
                }
                binding.readingsChips.addView(chip)
            }
        }
        for (index in metrics.indices) {
            val chip = binding.readingsChips.getChildAt(index) as? Chip ?: continue
            val checked = metrics[index].metric == selected
            if (chip.isChecked != checked) chip.isChecked = checked
        }
    }

    private fun rangeLabel(range: ReadingRange): String = when (range) {
        ReadingRange.HOUR_1 -> getString(R.string.readings_range_1h)
        ReadingRange.HOUR_24 -> getString(R.string.readings_range_24h)
        ReadingRange.DAY_7 -> getString(R.string.readings_range_7d)
        ReadingRange.DAY_30 -> getString(R.string.readings_range_30d)
    }

    /** 点选回调：展示当前桶的区间（本地时区）、min/max/avg/last 与真实条数；空白取消。 */
    private fun renderChartSelection(bucket: ChartBucket?) {
        if (binding.readingsChart.visibility != View.VISIBLE) {
            binding.readingsChartSelection.visibility = View.GONE
            return
        }
        binding.readingsChartSelection.visibility = View.VISIBLE
        if (bucket == null) {
            binding.readingsChartSelection.setText(R.string.readings_chart_tap_hint)
            return
        }
        val last = if (bucket.last.isFinite()) bucket.last else bucket.avg
        val count = if (bucket.count > 0L) bucket.count.toString() else "—"
        binding.readingsChartSelection.text = getString(
            R.string.readings_chart_bucket_detail,
            bucketTimeLabel(bucket.start, bucket.end),
            formatChartValue(bucket.min),
            formatChartValue(bucket.max),
            formatChartValue(bucket.avg),
            formatChartValue(last),
            count,
        )
    }

    private fun bucketTimeLabel(startMs: Long, endMs: Long): String {
        val dateFormat = SimpleDateFormat(getString(R.string.time_format), Locale.getDefault())
        val timeOnly = SimpleDateFormat(getString(R.string.time_format_time), Locale.getDefault())
        val startText = dateFormat.format(Date(startMs))
        val endText = if (dateFormat.format(Date(endMs)) == startText) {
            timeOnly.format(Date(endMs))
        } else {
            dateFormat.format(Date(endMs))
        }
        return "$startText – $endText"
    }

    private fun formatChartValue(value: Double): String =
        formatReadingValue(value, chartUnit)

    /** 导出：进度显示真实条数；成功后走系统分享，失败给可重试提示。 */
    private fun renderExport(state: ExportState) {
        when (state) {
            ExportState.Idle -> {
                binding.readingsExportButton.isEnabled = true
                binding.readingsExportProgress.visibility = View.GONE
            }

            is ExportState.Running -> {
                binding.readingsExportButton.isEnabled = false
                binding.readingsExportProgress.visibility = View.VISIBLE
                binding.readingsExportProgress.text = getString(
                    R.string.detail_export_running,
                    state.rows,
                )
            }

            is ExportState.Ready -> {
                binding.readingsExportButton.isEnabled = true
                binding.readingsExportProgress.visibility = View.GONE
                viewModel.consumeExport()
                Snackbar.make(
                    binding.root,
                    getString(R.string.detail_export_success, state.rows),
                    Snackbar.LENGTH_LONG,
                ).show()
                shareCsv(state.file)
            }

            is ExportState.Error -> {
                binding.readingsExportButton.isEnabled = true
                binding.readingsExportProgress.visibility = View.GONE
                val message = when (state.kind) {
                    ExportState.ErrorKind.NO_METRIC ->
                        getString(R.string.detail_export_no_metric)

                    ExportState.ErrorKind.TOO_MANY -> getString(
                        R.string.detail_export_too_many,
                        state.detail.toIntOrNull() ?: EXPORT_MAX_ROWS,
                    )

                    ExportState.ErrorKind.FAILED -> getString(
                        R.string.detail_export_error,
                        state.detail.ifBlank { getString(R.string.error_unknown) },
                    )
                }
                viewModel.consumeExport()
                Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG)
                    .setAction(R.string.detail_export_retry) { viewModel.exportReadings() }
                    .show()
            }
        }
    }

    private fun shareCsv(file: File) {
        FileSharing.share(
            activity = this,
            file = file,
            mimeType = "text/csv",
            chooserTitle = getString(R.string.detail_export_share_title),
        )
    }

    private fun renderSummary(summary: ReadingSummary?) {
        val visible = summary != null && summary.count > 0
        binding.readingsSummary.visibility = if (visible) View.VISIBLE else View.GONE
        if (summary == null || !visible) return
        val unit = summary.unit
        binding.readingsSummary.text = getString(
            R.string.readings_summary_line,
            formatMeasure(summary.min, unit),
            formatMeasure(summary.max, unit),
            formatMeasure(summary.avg, unit),
            formatMeasure(summary.last, unit),
        )
    }

    private fun renderRecent(recent: List<Reading>) {
        binding.readingsRecentTitle.visibility = if (recent.isEmpty()) View.GONE else View.VISIBLE
        binding.readingsRecentList.removeAllViews()
        recent.forEach { reading ->
            val row = ItemReadingBinding.inflate(layoutInflater, binding.readingsRecentList, false)
            row.readingValue.text = formatMeasure(reading.value, reading.unit)
            row.readingTime.text = TimeFormat.relative(this, reading.recordedAt)
            binding.readingsRecentList.addView(row.root)
        }
    }

    private fun formatMeasure(value: Double?, unit: String): String {
        if (value == null || !value.isFinite()) return getString(R.string.detail_unknown_value)
        // 与首页卡片/图表共用同一单位映射与空格规则，避免「1012.6hectopascal」这种长串。
        return formatReadingValue(value, unit)
    }

    private fun metricLabel(metric: String): String = when (ReadingMetrics.displayAlias(metric)) {
        ReadingMetrics.TEMPERATURE -> getString(R.string.readings_metric_temperature)
        ReadingMetrics.HUMIDITY -> getString(R.string.readings_metric_humidity)
        ReadingMetrics.BATTERY -> getString(R.string.readings_metric_battery)
        ReadingMetrics.HEART_RATE -> getString(R.string.readings_metric_heart_rate)
        ReadingMetrics.CO2 -> getString(R.string.readings_metric_co2)
        ReadingMetrics.PRESSURE -> getString(R.string.readings_metric_pressure)
        ReadingMetrics.CADENCE -> getString(R.string.readings_metric_cadence)
        ReadingMetrics.WHEEL_SPEED -> getString(R.string.readings_metric_wheel_speed)
        ReadingMetrics.WEIGHT -> getString(R.string.readings_metric_weight)
        ReadingMetrics.BODY_FAT -> getString(R.string.readings_metric_body_fat)
        ReadingMetrics.BMI -> getString(R.string.readings_metric_bmi)
        else -> if (metric.isBlank()) {
            getString(R.string.readings_metric_other)
        } else {
            // 未知 key 回落「其他」，但保留原始 key 供排查。
            getString(R.string.readings_metric_other_with_key, metric)
        }
    }

    private fun openAppSettings() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            ),
        )
    }

    private fun renderEncryption(info: EncryptionInfo?) {
        binding.encryptionText.text = if (info == null) {
            getString(R.string.detail_encryption_idle)
        } else {
            getString(
                R.string.detail_encryption_changed,
                getString(
                    if (info.enabled) {
                        R.string.detail_encryption_enabled
                    } else {
                        R.string.detail_encryption_disabled
                    },
                ),
            )
        }
    }

    private fun showError(messageRes: Int) {
        Snackbar.make(binding.root, messageRes, Snackbar.LENGTH_LONG).show()
    }

    /**
     * 大字号下把设备信息里的「标签 + 值」改成竖排：
     * 横向时标签各占 100dp，值列只剩半屏，
     * 「云端从未收到上报」「未识别的型号」都会被拆到词中间。
     */
    private fun applyLargeFontRows() {
        if (resources.configuration.fontScale < LARGE_FONT_SCALE) return
        val rows = binding.infoContent.children
            .filterIsInstance<LinearLayout>()
            .filter { it.childCount == 2 }
        rows.forEach { row ->
            row.orientation = LinearLayout.VERTICAL
            val label = row.getChildAt(0) as TextView
            val value = row.getChildAt(1) as TextView
            (label.layoutParams as LinearLayout.LayoutParams).apply {
                width = LinearLayout.LayoutParams.WRAP_CONTENT
                marginEnd = 0
                bottomMargin = dp(2)
            }
            label.minWidth = 0
            (value.layoutParams as LinearLayout.LayoutParams).apply {
                width = LinearLayout.LayoutParams.MATCH_PARENT
                weight = 0f
            }
        }
    }

    /**
     * 实况 GATT 服务：只展示系统服务发现返回的拓扑，未连接时不展示任何静态元数据。
     * 可读/可写特征分别提供「读取」「写入」，结果都保留真实状态码。
     */
    private fun renderGattServices(live: LiveGattUi) {
        binding.gattServicesList.removeAllViews()
        val connected = live.connection is BleConnectionState.Connected
        when (GattLiveSession.servicesState(connected, live.services)) {
            GattServicesState.DISCONNECTED -> {
                binding.gattServicesHint.visibility = View.VISIBLE
                binding.gattServicesHint.text = getString(R.string.detail_gatt_services_hint)
            }

            GattServicesState.EMPTY -> {
                binding.gattServicesHint.visibility = View.VISIBLE
                binding.gattServicesHint.text = getString(R.string.detail_gatt_services_empty)
            }

            GattServicesState.READY -> {
                binding.gattServicesHint.visibility = View.GONE
                live.services.forEach { service ->
                    binding.gattServicesList.addView(serviceView(service, live))
                }
            }
        }
    }

    private fun serviceView(service: GattServiceInfo, live: LiveGattUi): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        container.addView(
            TextView(this).apply {
                text = buildString {
                    append(service.name.ifBlank { getString(R.string.detail_gatt_service_unknown) })
                    append('\n')
                    append(displayUuid(service.uuid))
                }
                setTextAppearance(R.style.TextAppearance_App_Body)
                isSingleLine = false
            },
        )
        service.characteristics.forEach { characteristic ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, 0)
            }
            row.addView(
                TextView(this).apply {
                    text = getString(
                        R.string.detail_gatt_character_meta,
                        characteristic.name.ifBlank {
                            getString(R.string.detail_gatt_character_unknown)
                        },
                        displayUuid(characteristic.uuid),
                        characteristic.properties
                            .map { propertyLabel(it) }
                            .joinToString("/")
                            .ifEmpty { "—" },
                    )
                    setTextAppearance(R.style.TextAppearance_App_Caption)
                    isSingleLine = false
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
                },
            )
            if (characteristic.readable) {
                row.addView(
                    actionButton(R.string.detail_gatt_read) {
                        if (!viewModel.readCharacteristic(characteristic.uuid)) {
                            Toast.makeText(
                                this@DeviceDetailActivity,
                                R.string.detail_gatt_read_unavailable,
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
            }
            if (characteristic.writable) {
                row.addView(
                    actionButton(R.string.detail_gatt_write) {
                        showWriteDialog(characteristic)
                    },
                )
            }
            container.addView(row)

            val readDisplay = GattLiveSession.readDisplay(
                live.reads[GattTopology.normalize(characteristic.uuid)],
            )
            if (readDisplay != null) {
                container.addView(readValueView(readDisplay))
            }
            val writeDisplay = GattLiveSession.writeDisplay(
                live.writes[GattTopology.normalize(characteristic.uuid)],
            )
            if (writeDisplay != null) {
                container.addView(writeValueView(writeDisplay))
            }
        }
        return container
    }

    private fun actionButton(textRes: Int, onClick: () -> Unit): MaterialButton =
        MaterialButton(
            this,
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle,
        ).apply {
            setText(textRes)
            minHeight = resources.getDimensionPixelSize(R.dimen.touch_min)
            minWidth = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(4) }
            setOnClickListener { onClick() }
        }

    /** 写入前必须由用户确认字节内容；这里只做格式校验，非法输入不触发任何 BLE 操作。 */
    private fun showWriteDialog(characteristic: GattCharacteristicInfo) {
        val input = EditText(this).apply {
            hint = getString(R.string.detail_gatt_write_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
        }
        val wrapper = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(
                input,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.detail_gatt_write_title)
            .setMessage(
                getString(
                    R.string.detail_gatt_write_message,
                    characteristic.name.ifBlank {
                        getString(R.string.detail_gatt_character_unknown)
                    },
                    displayUuid(characteristic.uuid),
                ),
            )
            .setView(wrapper)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.detail_gatt_write) { _, _ ->
                val payload = GattTopology.parseHex(input.text.toString())
                when {
                    payload == null -> Toast.makeText(
                        this,
                        R.string.detail_gatt_write_invalid,
                        Toast.LENGTH_SHORT,
                    ).show()

                    !viewModel.writeCharacteristic(characteristic.uuid, payload) -> Toast.makeText(
                        this,
                        R.string.detail_gatt_write_unavailable,
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
            .show()
    }

    /** 失败只显示状态码，不显示任何字节。 */
    private fun readValueView(display: GattReadDisplay): TextView = TextView(this).apply {
        text = when (display) {
            is GattReadDisplay.Value -> getString(
                R.string.detail_gatt_value,
                display.hex.ifBlank { "—" },
                display.size,
                TimeFormat.relative(this@DeviceDetailActivity, display.updatedAt),
            )

            is GattReadDisplay.Failed -> getString(
                R.string.detail_gatt_read_failed,
                display.status,
            )
        }
        setTextAppearance(R.style.TextAppearance_App_Caption)
        setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        isSingleLine = false
    }

    /** 写入失败只显示状态码，字节数归零，不展示用户输入的内容。 */
    private fun writeValueView(display: GattWriteDisplay): TextView = TextView(this).apply {
        text = when (display) {
            is GattWriteDisplay.Value -> getString(
                R.string.detail_gatt_write_ok,
                display.byteCount,
                TimeFormat.relative(this@DeviceDetailActivity, display.updatedAt),
            )

            is GattWriteDisplay.Failed -> getString(
                R.string.detail_gatt_write_failed,
                display.status,
            )
        }
        setTextAppearance(R.style.TextAppearance_App_Caption)
        setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        isSingleLine = false
    }

    private fun displayUuid(uuid: String): String =
        GattTopology.shortUuid(uuid)?.let { "$it · $uuid" } ?: uuid

    private fun propertyLabel(property: GattProperty): String = getString(
        when (property) {
            GattProperty.BROADCAST -> R.string.detail_gatt_prop_broadcast
            GattProperty.READ -> R.string.detail_gatt_prop_read
            GattProperty.WRITE -> R.string.detail_gatt_prop_write
            GattProperty.WRITE_NO_RESPONSE -> R.string.detail_gatt_prop_write_no_response
            GattProperty.NOTIFY -> R.string.detail_gatt_prop_notify
            GattProperty.INDICATE -> R.string.detail_gatt_prop_indicate
            GattProperty.SIGNED_WRITE -> R.string.detail_gatt_prop_signed_write
        },
    )

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    companion object {
        private const val EXTRA_MAC = "extra_mac"
        private const val EXTRA_NAME = "extra_name"
        private const val EXTRA_RSSI = "extra_rssi"
        private const val EXPORT_MAX_ROWS = 50_000

        /** 与首页一致：达到该倍率按大字号处理布局。 */
        private const val LARGE_FONT_SCALE = 1.5f

        fun createIntent(
            context: Context,
            mac: String,
            name: String,
            rssi: Int,
        ): Intent = Intent(context, DeviceDetailActivity::class.java).apply {
            putExtra(EXTRA_MAC, mac)
            putExtra(EXTRA_NAME, name)
            putExtra(EXTRA_RSSI, rssi)
        }
    }
}
