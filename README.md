# BLE 设备数据面板（PKotlinApp）

[![Android CI](https://github.com/platojobs/PKotlinApp/actions/workflows/android.yml/badge.svg)](https://github.com/platojobs/PKotlinApp/actions/workflows/android.yml)
[![Release](https://img.shields.io/github/v/tag/platojobs/PKotlinApp?label=release)](https://github.com/platojobs/PKotlinApp/tags)

纯 **Kotlin + XML/View** 体系的 BLE 设备数据面板示例工程：BLE 扫描/连接、Room 本地缓存、Retrofit 网络层、本地规则引擎、权限自检，以及类似米家的五模块底部导航。

**不包含 Jetpack Compose**。界面主线是 XML 布局 + ViewBinding，同时按约定保留「Kotlin 代码构建 View」能力（自绘 View 与代码组装 UI）。

---

## 1. 版本目标与技术栈

| 项目 | 取值 |
| --- | --- |
| 语言 | Kotlin 2.2.21 |
| 构建 | Gradle 8.14.3 + AGP 8.13.1 + Kotlin DSL + Version Catalog |
| compileSdk / targetSdk | 36 / 36 |
| minSdk | 24（Android Studio 模板默认值） |
| JDK | 21（编译与 CI 均使用 JDK 21） |
| UI | XML + ViewBinding + Material 3，禁止 Compose |
| 本地存储 | Room 2.8.5（KSP） |
| 网络 | Retrofit 2.11.0 + OkHttp 4.12.0 + Moshi 1.15.2 |
| 同步 | WorkManager 2.10.5 + EncryptedSharedPreferences（Keystore 保护 token） |
| 架构 | MVVM + Repository + 手动 DI（`AppContainer`）+ StateFlow/SharedFlow |

---

## 2. 信息架构与五模块能力（v0.8.0）

底部 `BottomNavigationView` 按米家式信息架构固定五项：**首页 / 智能 / 产品 / 市场 / 我的**。设备管理（搜索 / 排序 / 房间分区 / 分组筛选）属于首页，不再保留独立「设备」Tab；规则入口整体迁移到「智能」。

### 首页 Home（`ui/home`）
- 设备卡片网格：每张卡显示名称、连接状态、最近一条读数（等宽数字）与真实 RSSI 信号条；按**房间**分段展示，房间头可折叠，「未分配」固定最后。
- 顶部保留搜索（别名 / 广播名 / 型号 / MAC）与排序（最近 / 名称 / 信号 / 添加时间）；分组 Chip 保留为辅助筛选，来自 Room 真实 `deviceGroup`。
- 首卡上方一行「今日告警摘要」：条数来自 `RuleEvent` 当日真实触发计数，点击进入「智能」。
- 下方「快捷场景」横向卡：展示本机前 3 个场景，点击即执行并 toast 汇总结果。
- 点设备卡校验蓝牙连接权限后发起连接并进入详情；长按设备卡可移动房间；「扫描添加」弹层复用同一套 `BluetoothLeScanner`。
- 三态：骨架延迟 300ms 且与真实列表同高；无房间时「还没有房间」+「新建房间」，有房间无设备时房间内引导扫描，搜索无结果时回到「没有匹配设备」。

### 智能 Intelligence（`ui/intelligence`，v0.8.0 新增）
- **自动化**：低 RSSI / 断开 / 绑定丢失 / 指标阈值四类本地规则的增删改启停（点按规则卡片编辑，保留启用状态与触发历史），以及最近触发记录；规则命中写 `RuleEvent` 并投递告警通知。
- **场景**：本机有序动作组合，支持 CRUD、一键执行、逐动作进度与结果汇总（详见 §6.8）。
- 原「设备」页的规则与触发记录入口已全部迁移到此处，首页不再出现重复入口。

### 产品 Products（`ui/products`）
- 型号库：厂商、型号、固件版本、GATT 服务表。
- 数据来自 `GET /api/v1/device-types`（类型列表）+ `GET /api/v1/device-types/{type}/catalog`（一次返回型号元数据、固件与配件）；不再拼接历史端点。失败时显示错误空状态并提供重试。
- GATT 服务行由 Kotlin 代码动态组装（非 XML）；catalog 不返回特征列表时不渲染空行。

### 市场 Market（`ui/market`）
- 配件列表：名称、SKU、厂商、兼容性、适用设备类型与描述（数据来自各设备类型的 `catalog.accessories`）。
- 0.3.2 catalog 的 `accessories.vendor` / `compatibility` 直接驱动筛选：厂商与兼容性均取接口真实值，不编造分类；无数据时筛选条隐藏。
- 数据经 `MarketDataSource` 接口抽象，`RemoteMarketDataSource` 走 Retrofit（Base URL 可配置）；未来接真实商品后端只需新增实现并替换注入，不改 UI/ViewModel。
- **不包含购物车、订单、支付等任何假交易能力**，页面有明确免责声明。

### 我的 Profile（`ui/profile`）
- 同步状态：上次同步时间、待同步条数、最近冲突数、最近错误、纯本地模式提示、手动「立即同步」；登录失效时改为「重新登录」入口（需用户确认），数据来自真实同步状态与 Room 统计。
- 权限自检：读取真实的蓝牙扫描/连接/定位授权状态，并跳转系统应用设置。
- 扫描日志：Room 本地记录（扫描会话中每个设备首次出现写一条），可清空。
- 版本与关于：读取 `BuildConfig` 的真实版本号与构建类型。
- 账号：**迁移到新设备**（8 位配对码 + 服务端真实过期倒计时）、**从旧设备接管**（用配对码换同一 `userId` 的 token 并重新标记本机数据待同步）、**导出我的数据**（服务端异步任务 + 10 分钟一次性下载链接，过期重新查询）、**注销账号**（两次确认 + 一次性删除令牌；成功后清空云端与本机数据）。
- 后台采集：显示当前是否正在前台服务中采集（设备名 + 已采集条数）。
- 简单设置：主题（跟随系统 / 浅色 / 深色），写入 SharedPreferences 并即时生效。

---

## 3. 工程结构

```
app/src/main/java/com/platojobs/pkotlinapp/
├── PKotlinApplication.kt          # 创建 AppContainer、应用主题
├── di/AppContainer.kt             # 手动 DI：DB、仓库、网络、BLE、规则引擎
├── domain/
│   ├── model/Models.kt            # 领域模型（含同步字段）
│   ├── repository/Repositories.kt # 仓库接口
│   ├── rule/                      # RuleEngine + 文案接口
│   └── sync/                      # SyncEngine / 同步模型 / 幂等键（纯 Kotlin）
├── data/
│   ├── ble/                       # BleScanner / BleConnectionManager
│   ├── local/                     # Room 实体、DAO、数据库、v1→v6 迁移
│   ├── repository/                # Room 仓库实现
│   ├── remote/                    # DTO、ApiService、SyncApi、ApiClient
│   ├── sync/                      # token 加密存储、远程适配、WorkManager、同步编排
│   ├── prefs/AppSettings.kt       # 主题等设置
│   └── rule/AndroidRuleTextProvider.kt
└── ui/
    ├── MainActivity.kt            # 五模块底部导航 + 预测性返回
    ├── common/                    # 权限、Insets、RSSI、空状态、时间格式化
    ├── home/                      # 首页
    ├── devices/                   # 设备与规则
    ├── products/                  # 型号库
    ├── market/                    # 市场
    ├── profile/                   # 我的
    └── detail/                    # 设备详情（独立 Activity）
```

### 如何新增一个模块

1. 在 `ui/<feature>/` 新建 `XxxFragment`、`XxxViewModel`（factory 从 `PKotlinApplication.container` 取依赖）、适配器与 XML 布局。
2. 在 `menu/bottom_nav_menu.xml` 增加 item，在 `MainActivity` 的标签映射中登记标题与 Fragment 创建逻辑。
3. 数据访问先定义 `domain/repository` 接口，再在 `data/` 写实现，并注入 `AppContainer`。
4. 空状态一律使用代码构建的 `EmptyStateView`，列表使用 ViewBinding + RecyclerView。
5. 若需要新表：在 `data/local/Entities.kt` 加实体、`Daos.kt` 加 DAO、`AppDatabase` 注册并升级版本；schema 输出到 `app/schemas/`。
6. 若新数据需要跨端同步：实现 `SyncLocalStore` 适配与对应 DTO，并扩展 `SyncEngine`；同步字段统一使用 `id / platform / externalId / updatedAt / deletedAt / syncState`。

---

## 4. 双 View 构建约定（分模块口径）

工程同时保留两条 View 构建路径，按场景选用：

| 方式 | 适用场景 | 本工程代表 |
| --- | --- | --- |
| XML 布局 + ViewBinding | 页面骨架、列表项、表单等可静态描述的结构；类型安全、易预览、易改版 | 五个 Fragment、详情页、全部 `item_*.xml` |
| Kotlin 代码构建 View | 需要按状态/数据动态生成，或需要自定义绘制与自定义属性 | `ui/common/EmptyStateView.kt`、`ui/common/RssiSignalView.kt` |

- `EmptyStateView`：完全由 Kotlin 组装 `LinearLayout + ImageView + TextView + MaterialButton`，提供 `setIcon/setTitle/setHint/setAction`，被首页、设备、产品、市场复用。这是「代码建 View」的统一入口。
- `RssiSignalView`：自绘 View，完整实现 `onMeasure` 与 `onDraw`，支持自定义属性 `rsv_activeColor`、`rsv_inactiveColor`、`rsv_barCount`，直接接收真实扫描 RSSI 并在列表/详情中绘制信号格。

约定：**能用 XML 静态描述的上层结构优先 XML；可复用、随数据变化、需要自定义绘制的控件用 Kotlin 构建**。新增 feature 模块时同样遵守，不允许只在一处堆砌两种写法。

---

## 5. BLE 与 Android 16 适配

### 权限模型

| 权限 | 声明 | 运行时申请 |
| --- | --- | --- |
| `BLUETOOTH_SCAN` | `usesPermissionFlags="neverForLocation"` | Android 12+ |
| `BLUETOOTH_CONNECT` | 普通 | Android 12+ |
| `ACCESS_FINE_LOCATION` | `maxSdkVersion="30"` | SDK_INT < 31 |
| `BLUETOOTH` / `BLUETOOTH_ADMIN` | `maxSdkVersion="30"` | 安装期授予 |

所有蓝牙调用集中在 `data/ble/`，因权限由 UI 层保证，调用处使用 `@SuppressLint("MissingPermission")`。

### Android 16 广播（已核实常量存在）

在 **compileSdk 36** 的 `android.jar` / sources 中核实：

- `BluetoothDevice.ACTION_KEY_MISSING` = `"android.bluetooth.device.action.KEY_MISSING"`，标注 `@FlaggedApi`、protected broadcast，条件权限 `BLUETOOTH_CONNECT`（部分场景还要求 `BLUETOOTH_PRIVILEGED`）。
- `BluetoothDevice.ACTION_ENCRYPTION_CHANGE` = `"android.bluetooth.device.action.ENCRYPTION_CHANGE"`，同样为 `@FlaggedApi`，需要 `BLUETOOTH_CONNECT`。

因此代码直接引用系统常量，并通过 `ContextCompat.registerReceiver(..., RECEIVER_NOT_EXPORTED)` 动态注册（系统广播仍可投递）。收到 `ACTION_KEY_MISSING` 时：

1. 界面提示「设备绑定信息丢失，请重新配对」；
2. 将该 MAC 加入 `blockedMacs`，主动断开并**禁止自动重连**；
3. 用户重新配对后可手动点「已重新配对，重试连接」。

> 运行时是否真正投递取决于系统 flag 与权限，**本机无 BLE 真机，未做运行时验证**，详见「已知限制」。

### 其他 Android 16 行为

- **Edge-to-edge**：两个 Activity 调用 `enableEdgeToEdge()`，布局通过 `ui/common/Insets.kt`（`ViewCompat.setOnApplyWindowInsetsListener`）处理状态栏/导航栏/IME 遮挡；工程中不存在 `windowOptOutEdgeToEdgeEnforcement`。
- **预测性返回**：`MainActivity` 与 `DeviceDetailActivity` 均使用 `OnBackPressedCallback`；未重写 `onBackPressed()`，Manifest 也未设置 `enableOnBackInvokedCallback=false`。
- **大屏/横屏**：Manifest 未锁定 `screenOrientation`；列表使用自适应宽度与 RecyclerView，横屏/大屏不会因固定高度崩溃。

---

## 6. 数据层与多设备同步

### Room 与迁移（当前 v25）

数据库 `device_dashboard.db` 当前版本 **25**，共含设备、读数、规则、规则事件、扫描日志、场景、场景动作、房间与场景执行记录等表：

| 表 | 关键字段 |
| --- | --- |
| `devices` | `mac` 主键、`name`（用户别名）、`aliasDirty`（用户是否显式编辑过别名，默认 0）、`advertisedName`（广播名）、`lastRssi`、`lastSeenTimestamp`、`id`（客户端 UUID）、`platform`、`externalId`、`updatedAt`、`deletedAt`、`syncState(pending/synced)`、`deviceType/vendor/firmwareVersion/compatibility`（enrich 缓存）、`deviceTypeName`（catalog 展示名）、`deviceGroup`（云端分组，`NULL`=未上报/未知，`""`=已显式清空）、`roomId`（本机房间归属，`NULL`=未分配）、`markedAt`（场景「标记设备」写入，`NULL`=未标记）、`lastSeenAt`（服务端最后一次接受读数上报的时间，`NULL`=从未上报；服务端只读，不参与 LWW / 上报） |
| `rooms` | 自增 id、`name`、`sortOrder`、`createdAt`；仅本机维护，不参与云端同步 |
| `rules` | 自增 id、`type`、`threshold`（RSSI 规则）、`enabled`、`createdAt`、`lastTriggeredTimestamp`；v10 新增 `metric`、`comparator`、`thresholdValue`、`consecutive`（指标规则；旧规则为 NULL/默认值）；v16 新增 `sceneId`（非空表示场景触发规则）与 `intervalMinutes`（定时场景间隔） |
| `rule_events` | 规则触发记录；v10 新增 `metric`、`value`、`thresholdValue`、`unit`，保存指标命中的触发值与阈值证据 |
| `scenes` | 自增 id、`name`、`createdAt`；v16 新增 `enabled`（默认 1，停用后绑定规则同步禁用） |
| `scene_runs` | 自增 id、`sceneId`（刻意不做外键，删场景后历史仍可查）、`sceneName`、`timestamp`（索引）、`triggerType`、`triggerValue`、`successCount`、`failureCount`、`failureReason`、`detail` |
| `scan_logs` | 扫描日志 |

- `MIGRATION_1_2` 使用 `ALTER TABLE ... ADD COLUMN` 扩展字段，再逐行回填客户端 UUID、`platform=android`、`externalId=规范化大写 MAC`、`updatedAt=lastSeenTimestamp`、`syncState=pending`，**不丢已有设备数据**。
- `MIGRATION_2_3` 新增 4 个 enrich 可空列；`MIGRATION_3_4` 新增 `deviceTypeName` 与 `deviceGroup` 可空列；`MIGRATION_4_5` 新增 `advertisedName` 可空列，历史行保持 null，由展示层回退到别名/型号名；`MIGRATION_5_6` 新增 `aliasDirty INTEGER NOT NULL DEFAULT 0`，历史行默认 0；`MIGRATION_6_7` 新增 `readings`；`MIGRATION_7_8` 新增 `devices.createdAt`；`MIGRATION_8_9` 新增本机场景表。
- `MIGRATION_9_10` 为 `rules` 增加 `metric/comparator/thresholdValue/consecutive`，为 `rule_events` 增加 `metric/value/thresholdValue/unit`。旧 RSSI 规则的 `type` 与 `threshold` **原样保留**（仍走 `rssi < threshold`），只回填 `comparator='<'` 与 `thresholdValue=threshold` 作为语义副本；其它旧规则保持默认值。`RuleMigrationTest` 用真实 SQLite 验证列、回填与旧规则字段不变。
- `MIGRATION_10_11` 新增本机 `rooms` 表，并给 `devices` 增加可空 `roomId`。旧设备全部为 `NULL`（未分配），`deviceGroup` 原样保留；`RoomMigrationTest` 用真实 SQLite 验证设备数量/字段不变与 `roomId` 为 null。
- `MIGRATION_15_16`（场景引擎）：`rules` 增加可空 `sceneId/intervalMinutes`，`scenes` 增加 `enabled INTEGER NOT NULL DEFAULT 1`，`devices` 增加可空 `markedAt`，新建 `scene_runs` 与 `index_scene_runs_timestamp`。旧规则、场景、设备数据原样保留；`SceneEngineMigrationTest` 用真实 SQLite 验证列、默认值与新表写入。
- 迁移后 schema 输出在 `app/schemas/com.platojobs.pkotlinapp.data.local.AppDatabase/25.json`。
- 别名与广播名隔离：扫描只写 `advertisedName`，详情页编辑只写 `name`（alias），两者互不覆盖；列表/详情展示优先级为「用户别名 → 广播名 → catalog 型号名 → 未知设备」。
- **别名清空语义**：`aliasDirty` 只在详情页保存且别名相对初始值发生变化时置 1（一旦置位保持），扫描路径永远不置位。置位后即使 `name` 为空，推送也会显式上报 `"alias":""`；未置位时不报空别名。服务端返回空别名时按「已清空」写回本地（`name=""`），展示层回退到广播名，旧别名不会被拉回复活。
- `DeviceDao` 使用 `@Upsert insertOrUpdate`、`suspend getAllDevices`，并提供待同步查询、待同步计数、按 externalId 标记 synced 等同步专用方法。
- 删除设备改为**墓碑（tombstone）**：写 `deletedAt + syncState=pending`，UI 通过 `deletedAt IS NULL` 过滤，推送成功后再物理删除。

### 多设备同步

后端设备唯一键为 `(user_id, platform, external_id)`。Android 端固定：

- `platform = "android"`
- `externalId = 规范化大写 MAC`（`AA:BB:CC:DD:EE:FF`）
- iOS 端使用 `CBPeripheral.identifier` 作为 `externalId`，两端通过该唯一键对齐。

同步 API（`SyncApi`，字段与 `PJGoIoT/api/openapi.yaml` 对齐，Base URL 见下节）：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `api/v1/auth/anonymous` | 匿名登录，请求体可为空，`201` 返回 `{ userId, token }` |
| `GET` | `api/v1/sync/changes?cursor=<整数>&limit=` | 增量拉取，返回 `{ changes, nextCursor, hasMore }` |
| `POST` | `api/v1/sync/push` | 批量推送，Header 带 `Authorization` 与 `Idempotency-Key` |

契约与本地模型的映射：

- push 请求体为 `{ clientId, devices: [...] }`；`clientId` 使用安装时生成的 installId。
- 设备字段：`alias` ↔ 本地 `name`，`advertisedName` ↔ 本地同名列（与别名独立）；
  `scanRecords[{rssi, at}]` ↔ `lastRssi` / `lastSeenTimestamp`；
  `updatedAt` / `deletedAt` 为 RFC 3339 字符串，本地 Room 存 epoch millis。
- Android 的 `mac` 元数据为小写 MAC，`externalId` 为规范化大写 MAC；iOS 无 `mac`（`externalId` 为 CBPeripheral.identifier）。
- 增量 cursor 是服务端整数序列号，本地以字符串透传。
- push 响应为 `{ applied, conflicts, nextCursor }`；`applied[].status` 为 `applied` / `unchanged`。

实现要点：

- **Token 安全**：匿名 token 仅写入 `EncryptedSharedPreferences`（MasterKey 由 Android Keystore 保护），不落明文数据库、不打印日志。**401 不自动重新登录**：停止同步、保留本地数据与游标，在「我的」页显示「登录已失效」+「重新登录」，由用户确认后才换新匿名账号（旧账号数据不会被删除或覆盖）。
- **重新登录**：清空失效 token、重置游标、把本机记录重新排队推送到新账号；确认框会明确提示这一行为。
- **可缺省字段三态（openapi 0.3.3）**：DTO 用 `Reported<String>?`（`data/remote/SyncApi.kt`）区分 absent / 空串 / 值，Moshi 自定义 adapter 保证 `null` 完全省略、`Reported("")` 序列化为 `"group":""`。
  - `group` 为 `""` 时显式清除；为 `null`（未上报）时完全省略，服务端保持原值；
  - 拉取/冲突响应中被省略的字段解析为 absent，写回 Room 时保留本地值，不会误清空；
  - 扫描只上报 `advertisedName`，用户编辑只上报 `alias`（本地已有别名时再次上报同值，不会覆盖服务端广播名）；
  - `alias` 与前两者不同：它由本地 `aliasDirty` 区分「未编辑」与「显式清空」。未编辑且为空时省略；显式清空时上报 `"alias":""`；拉回空别名会清空本地旧值并按广播名展示。
- **幂等推送**：`IdempotencyKeys.forBatch` 只对**实际会上报**的字段（含 alias/广播名/型号/分组、RSSI、时间）生成稳定的 SHA-256 key；未上报字段不参与哈希，避免同内容重试被算成不同请求而 409。同一 key + 同一请求体重放会命中服务端幂等缓存（`Idempotent-Replayed: true`），同一 key + 不同请求体返回 `409 IDEMPOTENCY_CONFLICT`。
- **冲突处理**：服务端按 LWW 返回 `conflicts`（如 `server_newer`）时以服务端版本覆盖本地，但结果会通过 `SyncOutcome.conflicts` 上报，并显示在「我的」页，**不静默覆盖**。
- **拉取合并**：若本地记录为 `pending` 且 `updatedAt` 更新，则不被较旧的服务端版本覆盖；服务端 tombstone（`op=delete` 或 `payload.deletedAt` 非空）直接删除本地记录，同一批里以**最后一条** `op` 决定行是否存在（后到的 upsert 会让设备复活）。
- **归属增量（契约 0.25.0 / 后端 v0.30.0）**：`/sync/changes` 的 `user_device` 快照权威携带 `householdId`/`roomId`；合并时把 remote id 解析成本地家庭/房间并**重新分桶**，设备被别的成员移出当前家庭后本机列表在同步周期内自动移除（`visibleDevices` 按当前家庭过滤），不是只改字段继续显示在原家庭。快照指向本机尚未同步到的新家庭时先落 `null`（设备行保留、`deletedAt=null`），切到该家庭后由家庭同步补齐，**绝不按删除处理**。本地有未完成的房间/家庭变更时本地意图优先，避免把刚做的移动改回去。后台每 15 分钟周期拉取（`SyncScheduler.ensurePeriodicSync`），多端同时在线无需切家庭或手动刷新。
- **设备解绑（契约 0.22.0，待解绑队列）**：设备详情「移除设备」二次确认后**先落本地 `pendingDelete`**（行保留，卡片与详情显示「待解绑 · 联网后自动重试」），该行**不进入 `/sync/push`**，也不用本地软删冒充服务端删除。每次同步入口（`syncNow` / `coldStartPull` / `relogin`）前先补做未完成的 `DELETE api/v1/my/devices/{platform}/{externalId}`：`204` 与 `404`（已不存在）都视为成功并**物理删除本地行**，其余失败保留 `pendingDelete` 由 WorkManager 联网后按退避自动重试。服务端 tombstone 由服务端维护；账号导出仍保留 tombstone 记录，客户端不隐藏。删除后若服务端收到 `updatedAt` **严格更新**的 push，会视为重新添加并复用同一 `(user_id, platform, external_id)` 行；本地已无旧 tombstone，设备可重新出现。共享设备（非 owner）服务端返回 404，界面基于本地 `shared` 标志隐藏「移除设备」入口。增量落地仍按最后一条 `op` 决定行是否存在：待解绑行不会被「服务端仍存在」的 upsert 覆盖/复活。
- **在线口径（openapi 0.21.0）**：服务端 `presence`（`unknown/online/offline`）由「最后一次被接受的读数上报接收时间」推导，`now - lastSeenAt <= 900s` 为 `online`，与 `recordedAt` 无关；`unknown`（从未上报）单独一档。客户端展示优先级为「本机 BLE 已连接 > 服务端 15 分钟内有上报 > 上报已超时 > 从未上报」，**不写不加限定的「在线」**：首页统计、设备卡片、房间详情汇总与设备行统一使用「本机已连接 / 15 分钟内有上报 / 超时未上报 / 从未上报」，房间详情与设备详情额外给出 `lastSeenAt` 的具体时间（服务端接收时间）。
- **`lastSeenAt` 落库**：随 `/sync/changes` 与 `/my/devices` 增量写入本机 Room（`DeviceDao.applyLastSeenAt` 单列更新）。它是服务端只读字段：即使本地 `pending` 版本在 LWW 中胜出也会单独写入；写它**不置脏、不推进本地 `updatedAt`**，老后端缺该字段时保留本地值。`presence` 只在响应中实时推导，不落库、不参与上报。
- **WorkManager**：`SyncWorker` 在 `NetworkType.CONNECTED` 约束下批量 push，成功后置 `synced`；失败按指数退避重试。
- **冷启动**：`PKotlinApplication.onCreate` 只做容器装配与主题恢复；`MainActivity` 不再等待网络，直接渲染首页骨架/空态；同步、保留清理与周期调度在首帧之后由 `startBackgroundWork()` 投递到 IO 线程（详见 §12 的真实测量数字）。
- **降级**：连续失败 3 次进入纯本地模式并持久化，主界面顶部横幅与「我的」页同步卡片都会提示；本地 Room 功能不受影响，用户可手动同步恢复。
- **测试**：`SyncEngineTest` 覆盖幂等重试、未上报字段不参与幂等键、冲突落败上报、tombstone 删除与拉取合并；`Rfc3339Test` 覆盖 Go 纳秒时间与带时区偏移的解析；`SyncDtoMappingTest` 覆盖三态序列化（absent/空串/值）、别名与广播名隔离、absent 解析、push DTO 字段归一化、iOS 无 MAC、tombstone 与非法 id 回退；`SyncErrorKindTest` 覆盖网络/超时/401/403/409/500/未知分类；`RemoteSyncTokenTest` 覆盖「401 不自动重登、保留 token、其它错误原样抛出」；`OfflineDeviceInfoTest` 覆盖展示优先级与离线分组；`DeviceAliasPersistenceTest` 覆盖显式清空别名落库、扫描不覆盖别名/不置脏；`DeviceMigrationTest` 用真实 SQLite 验证 v3→v4、v4→v5、v5→v6 不丢数据；`DevicePresenceTest` 覆盖 unknown/online/offline 三态、900s 窗口边界与本机连接优先；`RoomDetailTest` 覆盖四档汇总与设备行状态；`DeviceMarkSyncIsolationTest` / `DeviceLastSeenMigrationTest` 验证 `lastSeenAt` 写入不置脏、不推进 `updatedAt`，迁移后历史行保持 `NULL`；`RoomSyncLocalStorePresenceTest` 锁住「字段缺失保留 / 显式 null 清空」两条分支；`DevicePresenceCopyTest` 校验四档文案与服务端接收时间显示；`RemoteDeviceUnbindRepositoryTest` 覆盖 204/404 都视为成功、500 抛错、无 token 不发请求；`SyncDtoMappingTest` 追加 `op=delete` 无 `deletedAt` 时用 `serverTs` 作墓碑与 payload `deletedAt` 优先；`SyncEngineTest` 追加同一批按最后一条 `op` 决定行存在（后到 upsert 复活墓碑）；`RoomSyncLocalStoreOwnershipTest` 覆盖 `user_device` 快照重分桶、未知家庭落 `null` 且不删除、无归属快照保留本地、本地 pending 优先。

同步往返样例（与 `openapi.yaml` 一致）：

```json
// POST /api/v1/auth/anonymous   -> 201
{ "userId": "2a1b...", "token": "<anonymous-token>" }

// POST /api/v1/sync/push
{
  "clientId": "install-uuid",
  "devices": [
    {
      "id": "client-uuid",
      "platform": "android",
      "externalId": "AA:BB:CC:DD:EE:FF",
      "mac": "aa:bb:cc:dd:ee:ff",
      "deviceType": "nordic_uart",
      "alias": "BLE Tracker",
      "group": "",
      "rules": {},
      "scanRecords": [{ "rssi": -55, "at": "2026-11-05T01:00:00Z" }],
      "updatedAt": "2026-11-05T01:00:00Z",
      "deleted": false
    }
  ]
}
// -> 200
{
  "applied": [
    { "id": "client-uuid", "platform": "android", "externalId": "AA:BB:CC:DD:EE:FF",
      "mac": "aa:bb:cc:dd:ee:ff", "status": "applied", "serverSeq": 1 }
  ],
  "conflicts": [],
  "nextCursor": 1
}

// GET /api/v1/sync/changes?cursor=0
{
  "changes": [
    {
      "seq": 1,
      "entity": "user_device",
      "entityId": "<user-id>:android:AA:BB:CC:DD:EE:FF",
      "op": "upsert",
      "payload": {
        "id": "client-uuid",
        "platform": "android",
        "externalId": "AA:BB:CC:DD:EE:FF",
        "mac": "aa:bb:cc:dd:ee:ff",
        "alias": "BLE Tracker",
        "scanRecords": [{ "rssi": -55, "at": "2026-11-05T01:00:00Z" }],
        "updatedAt": "2026-11-05T01:00:00Z",
        "deletedAt": null,
        "deviceType": "nordic_uart",
        "vendor": "Nordic Semiconductor",
        "firmwareVersion": "nRF Connect SDK v2.9.0",
        "compatibility": {
          "platforms": ["android", "ios"],
          "protocol": "ble-gatt"
        }
      },
      "serverTs": "2026-11-05T01:00:00.123456789Z"
    }
  ],
  "nextCursor": 1,
  "hasMore": false
}
```

### 设备 enrich 字段（openapi 0.3.2）

`GET /my/devices/android/{externalId}` 的 `UserDevice` 从 0.3.2 起返回：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `deviceType` | string \| null | 型号键（如 `nordic_uart`）；未注册型号为 null |
| `vendor` | string \| null | 厂商，优先公共设备库，其次型号库 |
| `firmwareVersion` | string \| null | 固件版本，无关联时为 null |
| `compatibility` | object \| null | `platforms` / `minAppVersion` / `protocol` / `features` |

客户端约定：

- 设备详情**优先使用云端 enrich**；字段为 null 时展示「未知」，不显示 `null` 或空串。型号展示顺序：catalog 中文名 → 型号键 +「（未识别的型号）」→ 「型号未知」；未注册型号仍展示 alias/广播名、分组与最后出现时间。
- 名称展示顺序：用户别名（`name`）→ 广播名（`advertisedName`）→ catalog 型号名；扫描只写广播名，用户编辑只写别名。
- 成功结果写入 Room（v3 迁移缓存 `deviceType/vendor/firmwareVersion/compatibility`，v4 迁移追加 `deviceTypeName/deviceGroup`，v5 迁移追加 `advertisedName`）；断网或网络失败时读取本地缓存降级，并标注「网络不可用，以下为本地缓存数据」。
- 离线时型号优先显示缓存的 catalog 展示名；只有型号键时回退为「`nordic_uart`（未识别的型号）」，两者都没有才显示「型号未知」。
- 分组随 `UserDevice.group` 落库到 `deviceGroup`；设备详情「编辑别名与分组」在本地即时生效，离线展示与设备列表分组统计都读取该值。扫描写入不会覆盖已缓存的分组/enrich/别名。
- push 的 `PushDevice` 新增**可选** `deviceType`：只有本地缓存或 catalog 能匹配到型号时才填写；未匹配时字段不序列化（Moshi 默认省略 null），服务端沿用旧值，不会把型号清空。`alias/advertisedName/group` 同理：未上报即省略，`group=""` 才是显式清除。
- `catalog.firmwares` / `catalog.accessories` 的 `vendor` / `compatibility` 用于产品展示与市场真实维度筛选。

### 契约端到端联调（e2eContract）

本地手动执行方式如下；GitHub Actions 也会在 push / PR 时自动跑同一脚本（见「CI 里的契约联调」）。前置条件：

- Go 1.22+（本机实测 Go 1.27.3）；
- JDK 21；
- 与本仓库同级的 `PJGoIoT` 目录（也可用 `PJGOIOT_DIR=/path/to/PJGoIoT` 指定）。

脚本会固定到后端 `v0.30.0`：HEAD 已在该 tag 时直接使用；否则自动创建临时 worktree 物化该版本（不改动你的工作区），退出时清理。可用 `E2E_BACKEND_REF` 覆盖版本。测试还会比对 `health.version`，确保实际运行的二进制也是该版本。

```bash
./scripts/e2e-contract.sh
```

脚本行为：

1. 从 `${PJGOIOT_DIR:-../PJGoIoT}` 构建并启动 `STORE=fixture` 的 Go 服务，默认端口 `8080`；
   若 8080 已被占用则自动改用 `18080` 并打印说明；
2. 轮询 `/api/v1/health` 直到 200（最多 30 秒）；
3. 执行 `./gradlew :app:e2eContract -Pe2eBaseUrl=http://127.0.0.1:<port>`；
4. 结束后关闭服务，失败时打印 Go 服务日志最后 60 行并返回非零退出码。

JVM 测试用 OkHttp 直连本地服务，不依赖模拟器，覆盖：

- `/api/v1/health` 200 且 `store=fixture`；
- 匿名登录返回 UUID `userId` 与非空 token；
- 未带 token 访问 changes / push 返回 `401 UNAUTHORIZED`；
- 一次 push 两条设备（android + ios 同型号），校验 `applied` 与 `platform/externalId`；
- changes 校验 `seq/entity/entityId/op/payload/serverTs` 形状、RFC 3339 时间、`nextCursor/hasMore`；
- 同一 `Idempotency-Key` + 同一请求体重放：`Idempotent-Replayed: true`，且不产生新 change；
- LWW 冲突：旧 `updatedAt` 推送返回 `server_newer` 冲突，服务端数据不被覆盖、不产生新 change；
- 同一 key + 不同请求体返回 `409 IDEMPOTENCY_CONFLICT`；
- 跨用户访问他人设备返回 `404 NOT_FOUND`，且 changes 按用户隔离；
- UserDevice enrich：`deviceType/vendor/firmwareVersion/compatibility` 均返回且可解析；
- 未注册型号：4 个 enrich 字段为 null、接口仍 200，alias/group 保留，不返回 500；
- 可选 `deviceType`：匹配到才序列化，未匹配时字段被省略；再次推送不带该字段时服务端保留旧值；
- 别名/广播名隔离：只推 `advertisedName` 不改 alias，只推 `alias` 不改广播名；
- 分组三态：`group=""` 显式清除；后续不带 `group` 的同步不会把已清空分组复活；
- 冲突响应缺省字段解析为 absent（不会回填空串清掉本地数据）；
- catalog：`firmwares` / `accessories` 均带 `vendor` 与 `compatibility`，未注册型号 catalog 返回 404；
- 生产 Retrofit `SyncApi` 的匿名登录、changes 解析与 push（`toPushDto` 映射）实际调用通过。

本机实跑结果（2026-11-27，PJGoIoT v0.26.0）：全部用例通过；另验证了 8080 被占用时自动回退 18080。

### CI 里的契约联调

GitHub Actions 的 `e2e-contract` job 与 `verify` job **并行**执行，不会阻塞 debug / lint / 单测；仅在 `push` 与 `pull_request` 触发。

job 做了这些事：

1. checkout 本仓库，并用 `actions/checkout@v7` 的 `path` 把 `platojobs/PJGoIoT` 放到 `PJGoIoT/`；脚本检测到默认分支 HEAD 不在 `v0.26.0` 时会自动用临时 worktree 物化该 tag；
2. `actions/setup-go@v7` 按 `PJGoIoT/go.mod` 安装 Go 1.22+，`actions/setup-java@v6` 安装 JDK 21；
3. 以 `PJGOIOT_DIR=${{ github.workspace }}/PJGoIoT` 执行 `./scripts/e2e-contract.sh`（脚本自带 8080 → 18080 端口回退与 health 轮询）；
4. 无论成败上传 `app/build/reports/tests/e2eContract` 与 `app/build/test-results/e2eContract`；
5. 失败时额外上传 `e2e-logs/go-service.log`（CI 使用 `E2E_LOG_LEVEL=info`，本地默认 `warn`）。

这个 job 专门防「契约漂移当场变红」，覆盖：

- **字段漂移**：push 请求体 / `applied` / `conflicts` / changes 元素字段与 openapi 不一致时，生产 Retrofit DTO 解析会失败；
- **幂等契约**：同 key + 同体重放不产生新 change，同 key + 异体必须 409；
- **游标类型**：`nextCursor` 按整数游标解析与回传，字符串游标会直接失败；
- **时间格式**：`serverTs` 必须是 RFC 3339，Go 纳秒精度也要能解析；
- **复合键**：`platform + externalId`（Android 大写 MAC）查询与 changes 回放；
- **enrich 字段**：`UserDevice.deviceType/vendor/firmwareVersion/compatibility` 与 catalog 的 `vendor/compatibility` 缺失或改类型会红；
- **可选字段语义**：未注册型号字段必须为 null（不能 `500` 或假值），未上报 `deviceType/group/alias/advertisedName` 时服务端不得清空旧值；`group=""` 必须显式清除；
- **别名/广播名**：`advertisedName` 与 `alias` 独立，推广播名不改别名，反之亦然；
- **鉴权**：缺 token 返回 401、跨用户访问返回 404。

CI action 已升级到当前推荐 major：`checkout@v7`、`setup-java@v6`、`setup-go@v7`、`setup-gradle@v6`、`upload-artifact@v7`，用于消除 Node 20 / 弃用告警。

本地复现失败：

```bash
./scripts/e2e-contract.sh
```

若想主动验证「漂移会红」，可在 `../PJGoIoT` 临时修改某个响应字段（例如把 `nextCursor` 改成字符串），再执行上面的命令；测试失败后脚本会打印 Go 服务日志最后 60 行并以非零码退出。恢复后端改动后重跑即可。
`e2eContract` task 设置了 `outputs.upToDateWhen { false }`，因此不会因为 UP-TO-DATE 而假通过。

CI run 链接（`main` @ `cb8d046`，2026-11-05，action 升级后）：

- 整轮运行：<https://github.com/platojobs/PKotlinApp/actions/runs/41902523671>（`verify` 与 `e2e-contract` 均 success）
- `e2e-contract` job：<https://github.com/platojobs/PKotlinApp/actions/runs/41902523671/job/126828424666>
- `verify` job：<https://github.com/platojobs/PKotlinApp/actions/runs/41902523671/job/126828424829>

### 网络配置（BASE_URL）

不硬编码公网地址，`BuildConfig.API_BASE_URL` 按以下优先级生成：

1. Gradle 属性：`./gradlew assembleDebug -PapiBaseUrl=http://192.168.1.10:8080/`
2. `local.properties`：`apiBaseUrl=http://10.0.2.2:8080/`
3. 默认值：`http://10.0.2.2:8080/`（Android 模拟器访问宿主机的本地 Go 服务）

Debug / Release 都可通过 `apiBaseUrl` 切换；发布前请传入正式域名并确认 HTTPS。Debug 构建通过 `app/src/debug/AndroidManifest.xml` 允许明文 HTTP（便于连接局域网 Go 服务），Release 不放开明文，必须使用 `https://` 地址。产品、市场、设备详情与同步接口均使用该 Base URL，本地没有后端时这些网络页面会显示错误空状态并提供重试，不会崩溃或展示假数据。

### 断网降级

- 产品 / 市场：请求失败显示错误文案 + `EmptyStateView` 重试，不展示假数据。
- 设备详情：设备信息失败时读取 Room 缓存并提示「网络不可用，以下为本地缓存数据」；名称按「别名 → 广播名 → 型号名」展示；型号优先显示缓存的 catalog 展示名，缺失时回退型号键并标注「未识别的型号」；分组按 `deviceGroup` 真实值展示，不再一律显示「未分组」。连接状态与 RSSI 仍来自真实 BLE。
- 设备编辑：详情页「编辑别名与分组」直接写 Room 并排队同步；断网时保存也会立即在详情与设备列表生效，重连后推送。清空分组会存为 `""` 并在下次同步显式上报，扫描不会把它复活；清空别名会置 `aliasDirty` 并上报 `"alias":""`，扫描/拉回都不会复活旧别名。
- 设备列表：每行展示「分组：X / 未分组」，标题旁统计「共 N 台设备 · M 个分组」，数据全部来自 Room，离线一致。
- 同步：连续失败 3 次进入纯本地模式，主界面横幅 +「我的」同步卡片提示；Room 数据（首页、设备、日志）不依赖网络。
- 首页 / 设备 / 我的：本地 Room 数据不依赖网络，断网仍可用。
- 离线行为由单测（Room、分组三态、读数、图表、告警、导出、深色模式）与两套 e2e 覆盖；真机走查截图在 `docs/screenshots/`。

### 6.1 数据采集与长周期图表（readings，v0.5.0）

设备连接并发现 GATT 服务后，App 会订阅以下 notify/indicate 特征，并把解析成功的读数写入 Room、随后随同步批次推送到服务端：

| 特征 UUID | 指标 | 统一解析规则（与 iOS 对齐） | 单位 |
| --- | --- | --- | --- |
| `0x2A37` 心率测量 | `heart_rate` | 首字节 flags；bit0=0 取第 2 字节 uint8；bit0=1 取第 2-3 字节 uint16 **小端**（低位在前）；只接受 1..300 | `bpm` |
| `0x2A19` 电池电量 | `battery` | 单字节百分比，**0 与 100 均合法**；101..255 丢弃 | `%` |
| `0x2A6E` 温度 | `temperature` | **2 字节**：优先 sint16 × 0.01℃，落在 −50..150℃ 时采用；否则回退 IEEE-754 半精度。**4 字节**：float32（小端）。所有路径 NaN/Inf 或超出 −50..150℃ 都丢弃 | `°C` |
| `0x2A6F` 湿度（v0.32.26） | `relative_humidity` | uint16 **小端** × 0.01%，0% 与 100% 均合法；超出 0..100% 或长度不足 2 字节丢弃 | `%` |
| `0x2A6D` 气压（v0.32.26） | `pressure` | uint32 **小端**，分辨率 0.1 Pa，统一除以 1000 换算为 hPa；≤0 或 >2000 hPa 丢弃 | `hPa` |
| `0x2A9D` 体重（v0.32.26） | `weight` | flags 首字节 bit0=1 为英制 0.01 lb，否则公制 0.005 kg；只取体重字段，英制统一换算为 kg；≤0 或 >500 kg 丢弃 | `kg` |
| `0x2A9B` 体脂（v0.32.26） | `body_fat` | uint16 **小端** × 0.1%，0..100% 合法；越界或截断丢弃 | `%` |
| `0x2A9C` BMI（v0.32.26） | `bmi` | uint16 **小端** × 0.1；≤0 或 >100 丢弃 | `kg/m2` |
| `6E400003-B5A3-F393-E0A9-E50E24DCCA9E` NUS TX | 由文本决定 | 按 `\n` **逐行解析**，trim 后每行独立成一条读数；支持 `metric=value` 与纯数字；未知指标记 `other` 并保留原文快照。整包 ≤256 字节，**单行 ≤64 字符**，单行失败只丢该行 | 按指标 |

**黄金字节表**（同一输入必须得到唯一输出，已固化在 `GattReadingParserTest` / `GattStandardMetricParserTest`）：

| 特征 | 输入 hex | 输出 |
| --- | --- | --- |
| 心率 | `00 48` | `heart_rate` 72 bpm |
| 心率 | `00 00` | 丢弃（0 不合法） |
| 心率 | `01 2C 01` | `heart_rate` 300 bpm（小端 uint16） |
| 心率 | `01 2D 01` | 丢弃（301 超范围） |
| 电池 | `64` / `00` | `battery` 100% / 0% |
| 电池 | `65` | 丢弃 |
| 温度 | `2A 08` | `temperature` 20.90℃（sint16 × 0.01） |
| 温度 | `70 FE` | `temperature` −4.00℃ |
| 温度 | `00 00 C0 3F` | `temperature` 1.5℃（float32） |
| 温度 | `FF FF` | `temperature` −0.01℃（优先 sint16，不按 half NaN 丢弃） |
| 温度 | `00 4A` / `00 4D` | **两端实测已确认**：12.0℃ / 20.0℃（iOS 用 `Float16(bitPattern:)` 真解码，Android 同口径半精度回退） |
| 湿度 | `88 13` / `00 00` / `10 27` | `relative_humidity` 50% / 0% / 100% |
| 湿度 | `11 27` / `88` | 丢弃（100.01% / 截断） |
| 气压 | `02 76 0F 00` | `pressure` 1013.25 hPa（uint32 × 0.1 Pa） |
| 气压 | `00 00 00 00` / `02 76 0F` | 丢弃（0 / 截断） |
| 体重 | `00 B0 36` / `01 48 3C` | `weight` 70 kg（公制 0.005 kg）/ ≈69.998 kg（英制 0.01 lb 换算） |
| 体重 | `00 00 00` / `00 B0` | 丢弃（0 / 截断） |
| 体脂 | `B9 00` / `E9 03` | `body_fat` 18.5% / 丢弃（100.1% 越界） |
| BMI | `E0 00` / `00 00` | `bmi` 22.4 / 丢弃（0） |
| NUS | `temperature=23.5\nbattery=88\nxx` | 2 条读数（第 3 行丢弃） |
| 任意 | 空字节 | 丢弃，不崩溃 |

解析失败（空字节、长度不足、超长、非数字、NaN/Inf、超出合理范围）**静默丢弃**：只写一条 `Log.w("BleReadings", …)` 本地日志（含特征 UUID、长度和十六进制快照），不写 Room、不影响连接状态、不崩溃；NUS 部分行失败时其余合法行照常入库。可读特征在订阅后还会主动 `readCharacteristic` 一次，获取电池/温度初始值。

**本地存储（Room v7）**

- 新增 `readings` 表：`id`（UUID 主键）、`deviceId`（外键指向 `devices.mac`，`ON DELETE CASCADE`）、`metric`、`value`、`unit`、`recordedAt`、`syncState`（`pending`/`synced`）、`rawSnapshot`。
- 索引：`deviceId`、`syncState`、`(deviceId, metric, recordedAt)`；`MIGRATION_6_7` 只 `CREATE TABLE` + 索引，不重建既有表。
- 指标白名单：`temperature` / `humidity` / `battery` / `heart_rate` / `co2` / `pressure` / `other`；未知指标入库前归一为 `other`，并保留原始字节/文本摘要。
- 保留期：客户端本地 **7 天**，在 `Application.onCreate` 与每次读数同步完成后执行清理；服务端保留 **90 天**。清理条件为 `recordedAt < cutoff AND syncState = 'synced'`，**pending 记录无论多旧都保留**，避免离线超过 7 天的数据被误删；同步成功后再按保留期清理。

**同步策略**

- 读数使用独立的 `ReadingSyncer`，复用同一个 `POST /api/v1/sync/push`：每批最多 **200** 条，成功后将对应行标为 `synced`，循环直到不足一批。
- 幂等：批次 `Idempotency-Key` 由按 `id` 排序后的 `id/deviceId/metric/value/unit/recordedAt` 做 SHA-256（前缀 `readings-`）；失败重试复用同一幂等体，服务端再按 `id` 去重，重复 id 计入 `skippedReadings` 而不报错。
- 断网时读数继续本地累积（`pending`），网络恢复后由常规同步/重试路径补传；设备与读数可以同批推送，服务端响应新增 `appliedReadings` / `skippedReadings`。
- 远端查询：`GET /api/v1/my/devices/{platform}/{externalId}/readings`（倒序游标分页、可按 metric/时间过滤）、`/readings/summary?metric=&hours=24`（min/max/avg/last）、`/readings/series?metric=&from=&to=&bucket=`（长周期分桶）与 `/readings/metrics`（指标清单）。详情页 24h 汇总优先远端，失败或为空时回退本地并显示「离线：本地数据」。

**详情页「数据」区**

- 指标 Chip 来源为服务端 `GET .../readings/metrics`，展示「指标名 · N 条」并按 `lastAt` 倒序；`unit` 取该指标最新一条读数。网络失败时才回退本地聚合，无指标时显示「连接设备后开始采集」，没有蓝牙连接权限时显示提示并提供「去应用设置」。
- 区间 Chip：**1 小时 / 24 小时 / 7 天 / 30 天**，默认 24 小时；切换后立即重新查询并重绘。长周期使用自绘 `ReadingChartView`：按桶 `start` 的真实时间比例定位 X 轴，桶间缺口断线，每个桶画 avg 折线并用浅色带标出 min–max；几何计算全部在纯 Kotlin `ReadingChartGeometry`，不依赖 Android 运行时。
- **图表点选（v0.11.0）**：点按或长按图表选中最近桶，图表下方展示该桶区间（本地时区）、min/max/avg/last 与真实条数；点空白取消并恢复提示。选中态只复用现有图表语义色（`chart_point` / `chart_line`），不改 Y 轴、不引入新色值（`ChartColorAuditTest` 继续守护）。整图 `contentDescription` 默认播报「指标，区间，最低 X，最高 Y，共 N 个数据点」，选中后更新为当前桶摘要。命中判定为纯函数 `ReadingChartGeometry.hitTest`（最近桶 / 阈值内命中 / 空白返回 null），单测覆盖。
- 汇总行固定展示**最近 24 小时**的最小/最大/平均/最新，不随区间切换；单位与当前选中指标一致。「最近记录」展示最新 10 条（值 + 相对时间）。所有数值均来自真实 Room/远端数据，不放演示假数据。

**区间与分桶（v0.5.0）**

| 区间 | bucket | 理论桶数（≤500） | 说明 |
| --- | --- | --- | --- |
| 1 小时 | `1m` | 60 | 分钟级细节 |
| 24 小时 | `1h` | 24 | 默认区间 |
| 7 天 | `1h` | 168 | 小时级趋势 |
| 30 天 | `1d` | 30 | 日级趋势 |

- 请求：`GET /api/v1/my/devices/{platform}/{externalId}/readings/series?metric=&from=&to=&bucket=`，`from`/`to` 为 **UTC RFC3339**。若首选粒度会超过 500 桶，`ReadingRange.chooseBucket` 会自动退到更粗的粒度（`1m → 1h → 1d`）。
- **UTC 网格**：`1m` 对齐整分钟、`1h` 对齐整点、`1d` 对齐 UTC 零点，与服务端 `BucketStart` 完全一致，因此离线本地分桶与在线图表落在同一时间轴。
- **服务端只返回有数据的桶**（空桶不返回、不补零）。客户端必须按 `start` 的真实时间比例定位，绝不能按数组下标等距绘制；当 `bucket.start > previous.end` 时视为缺口，折线**断开**，不得跨越空桶连线。这是长周期图最常见的画错点，`ReadingChartGeometryTest` 有专门用例固化。
- 网络失败时回退本地（Room 仅保留 7 天）：本地读数按同一 UTC 网格聚合，30 天区间标注「离线：仅本地 7 天数据」，数据集中在时间轴右侧；其余区间标注「离线：本地数据」。
- Y 轴按区间内真实 min/max 自适应；单桶或同值时自动展开固定范围，标签带当前指标单位。

### 6.2 告警通知（v0.6.0）

- 规则引擎命中 `LOW_RSSI` / `DISCONNECTED` / `BOND_LOST` 后，通过 `RuleAlertSink` 投递本地通知；Android 8+ 使用单独渠道 **「设备告警」**（`device_alerts`），通知点击直接打开对应设备详情。
- **权限**：Android 13+ 动态申请 `POST_NOTIFICATIONS`（新增规则或打开「我的」告警开关时触发）；拒绝后「我的」显示「系统通知权限未授予」与「去设置授予通知权限」按钮，不阻断规则记录、扫描、同步等功能。
- **节流**：同一设备 + 同一规则在窗口内只通知一次，默认 **5 分钟**，可在「我的」选择 **1 / 5 / 30 分钟**。窗口与「恢复待发」状态落 `SharedPreferences`（`alert_notification_state`），进程重启后仍去重。
- **恢复**：信号回落到阈值内时发一条「告警已恢复」，每次告警只发一次；关闭开关或权限缺失时不投递，但规则事件仍写入 Room。
- 通知正文只含设备名、指标、当前值、阈值与触发时间（例如「客厅温度计 · 信号强度 -85 dBm（阈值 -70 dBm）· 10:32」），**不放 token / 账号**。

### 6.3 读数 CSV 导出（v0.6.0）

- 详情「数据」区新增「导出 CSV」：导出 **当前设备 + 当前指标 + 当前区间**。区间跨度 **≤7 天**直接读 Room；**>7 天**走服务端 `GET .../readings?limit=100&cursor=...` 分页直到 `hasMore=false`，最多 **5 万条**，超限提示「请缩短区间后重试」。
- 文件：UTF-8 **BOM**，表头固定 `recordedAt,metric,value,unit`，时间为 **ISO8601 UTC**（`2026-01-01T04:00:00Z`），逗号/引号/换行按 RFC 4180 转义；空数据仍输出表头。
- 路径：只写 `cacheDir/exports/`，文件名 `readings_<MAC>_<metric>_<range>_<UTC时间>.csv`；通过 `FileProvider`（`${applicationId}.fileprovider`）生成 `content://` URI，用 `ACTION_SEND` 系统分享，不落应用私有目录之外。
- UI：导出期间显示**真实累计条数**（「正在导出… N 条」）；失败给出明确原因与「重试」操作，不静默失败。

### 6.4 设备列表检索与排序（v0.6.0）

- 搜索框即时过滤：别名、广播名、型号展示名、MAC（大小写不敏感；MAC 可忽略冒号，如 `aabbcc112233`）。
- 排序 Chip：**最近出现（默认） / 名称 / 信号强度 / 添加时间**，选择写入 `AppSettings`，重启后保持；「添加时间」来自 Room 新增的 `devices.createdAt`（只写一次，升级时用 `lastSeenTimestamp` 回填）。
- 分组 Chip 来自真实 `deviceGroup` 值（去重升序），存在空分组时追加「未分组」；与搜索可叠加。
- 空结果分两种：**没有设备** → 引导「去扫描」（切到首页扫描 Tab）；**筛选无结果** → 「没有匹配的设备」+ 一键「清除筛选」。

### 6.5 深色模式（v0.6.0）

- 「我的」主题三态保持不变：**跟随系统 / 浅色 / 深色**，切换通过 `AppCompatDelegate` 立即重建界面。
- 图表折线、数据点、网格、坐标轴、min–max 区间带，以及 Chip、卡片、次要文字的颜色全部来自主题资源；深色值集中在 `values-night/colors.xml`，代码中**不出现** `#FFF` / `#000` / `Color.rgb(...)` 等硬编码。
- `ChartColorAuditTest` 扫描 `ui/chart` 源码与布局，断言无颜色字面量，并校验日间/夜间资源成对存在；深色下网格 `#3A4152`、坐标轴 `#8B93A7`、折线 `#A8B4FF`，对比度满足可读性。

**限制**：模拟器无法验证真实 BLE notify 投递与厂商固件字节格式；解析规则由单测覆盖，真实心率带/温湿度计/NUS 设备需真机自测。

### 6.6 账号迁移与注销（v0.7.0）

对齐 PJGoIoT openapi 0.6.0。

- **迁移到新设备**：`POST /auth/pairing-code`（需 Bearer）返回 8 位码与 `expiresAt`。客户端只以服务端 `expiresAt` 驱动倒计时（每秒刷新），**不自行推算 10 分钟**；到 0 显示「已过期，请重新生成」。支持复制到剪贴板；「重新生成」会调用同一接口，**新码立即使旧码失效**，界面先弹确认并提示这一点。
- **从旧设备接管**：输入 8 位码 → `POST /auth/pairing-code/claim`（无需鉴权）→ 用返回的 `{userId, token}` 替换本机 token。接管成功后**保留本地设备与读数**，把 Room 中 `sync_state` 全量重置为 `pending`（`deviceDao.markAllPending()` + `readingDao.markAllPending()`），清空同步游标并重置同步状态，让新账号拿到本机已有数据。
- **输入约束**：`PairingCodeFormat` 统一 `ALPHABET = ABCDEFGHJKLMNPQRSTUVWXYZ23456789`（剔除易混的 `0/O/1/I`），输入自动大写、过滤非法字符、截断到 8 位；不足 8 位时「接管」按钮不可用，不做「任意输入」的模糊校验。
- **错误处理**：`404` 统一文案「码无效或已过期」，**不区分**过期/已用/不存在/格式错误；`429` 显示「尝试过于频繁，请稍后再试」并在可取得 `Retry-After` 时展示剩余冷却秒数；网络错误给可重试提示；`401` 提示重新登录。
- **导出我的数据**：`GET /me/export` 按 `hasMore` / `nextCursor` 循环拉全，**cursor 只透传、不解析**（`AccountExportPager` 仅在 `hasMore=false`、空游标或游标重复时停止）；多页 `devices` 按 `id`/`externalId` 去重，`readings` 顺序拼接；结果为带缩进的 JSON，写 `cacheDir/exports/account_export_<userId>_<UTC时间>.json`，经 `FileProvider` + `ACTION_SEND` 分享。导出期间显示真实「已拉 N 条 / 第 M 页」，失败可重试。
- **注销账号**：二次确认对话框写明「设备与读数将永久删除且不可恢复」；确认后 `DELETE /api/v1/me`（成功 204）。成功后依次清 token（`EncryptedSharedPreferences` 整块清空）、游标、同步状态、`Room.clearAllTables()`，回到初始匿名状态并提示；`401` 与网络错误分别提示，**不静默失败**。

### 6.7 后台采集（前台服务，v0.7.0）

- 设备详情连接成功后显示「后台采集」开关；开启后由**前台服务**保持 BLE notify 采集，状态在 `CollectionSession`（`StateFlow`），通知常驻。
- 通知渠道 **「数据采集」**（`reading_collection`，ID `2001`），标题「正在后台采集」，正文「设备名 · 已采集 N 条」，带「停止」动作；点击通知进入该设备详情。通知为 `ongoing` + `onlyAlertOnce`，不会重复打扰。
- **权限与 manifest**：manifest 声明 `FOREGROUND_SERVICE` 与 `FOREGROUND_SERVICE_CONNECTED_DEVICE`，服务 `foregroundServiceType="connectedDevice"`；Android 14+（API 34+）必须有 `CONNECTED_DEVICE` 类型权限，否则启动失败并回滚开关 + 提示，不崩溃。Android 13+ 需要 `POST_NOTIFICATIONS`：**拒绝通知权限不阻断采集**，只在界面上提示「通知不可见」。
- **启动限制**：Android 12+ 禁止从后台静默启动前台服务，本功能只从用户点击开关（界面可见时）触发；开关状态写入 `AppSettings.backgroundCollectionEnabled`，重启后保持。
- **停止**：手动关闭开关、断开连接、退出详情页、连接变为 `Idle/Disconnected/KeyMissing`、或切换到另一台设备时，服务与通知都会被正确停止/清理。

### 6.8 场景（本机执行，v0.8.0；v0.24.0 起参与匿名账号同步）

**场景保存在本机 Room，并随匿名账号同步到服务端**：联网时首次上传并写回 `remoteId`，离线改动先标记为待同步，恢复网络后上传（未同步场景以「仅本机」badge 明示）。账号注销会清空本机场景与云端数据；迁移到新设备后，同步完成即可恢复场景。

- 数据模型：`scenes(id, name, createdAt)` + `scene_actions(id, sceneId, position, type, deviceMac, muteMinutes)`，`sceneId` 外键 `CASCADE`，Room v9（`MIGRATION_8_9`）。
- 动作集合只包含真实可执行能力：连接指定设备、断开指定设备、开始后台采集、停止后台采集、静音告警 10/30/60 分钟、刷新同步。界面下拉的设备来自本机已保存设备；静音时长限定三档，杜绝「播放音乐」这类假动作。
- 执行语义：按 `position` 顺序逐个执行；**任一动作失败不阻断后续动作**，全部执行完汇总为成功/失败计数。每个动作都反馈成功或失败原因，例如「缺少蓝牙连接权限」「设备未连接，无需断开」「请先连接设备」「已在后台采集中，未重复执行」「当前未在后台采集」。
- 进度：执行中当前场景行显示「正在执行 动作名（i/n）」并禁用重复点击；首页快捷场景卡同样禁用重复执行。
- 结果：全部成功 toast「「场景名」执行成功（N 个动作）」；存在失败时在智能页弹窗逐条列出成功/失败与原因；部分成功与全部失败的口径见 `SceneRunResult.summary()`。
- 真实执行：`SceneRuntimeImpl` 直接调用 `BleConnectionManager.connect`、`CollectionLauncher.start/stop`（前台服务 + `CollectionSession`）、`AppSettings.muteAlertsFor`（告警投递实时读取静音截止时间）与 `SyncScheduler.scheduleNow`。

### 6.9 指标阈值规则与推荐模板（v0.11.0）

- **指标阈值规则**：条件为「已有指标（`temperature` / `humidity` / `battery` / `heart_rate` / `co2` 等）+ 比较符（`>` / `<` / `>=` / `<=`）+ 阈值 + 连续 N 条（1–30，默认 1）」。规则与读数入库链路共用现有 `RuleEngine`：`BleConnectionManager` 每写入一条读数后调用 `onReading`，后台采集同样生效。
- **防抖**：同一 `ruleId + mac` 维护连续计数；任一条读数不满足即清零并进入恢复分支，达到 N 条才触发。通知沿用既有节流窗口（同一 `ruleId + mac`），1 分钟冷却内重复命中只记录一次事件。
- **恢复**：只有该规则此前确实触发过（`activeAlerts`）才调用 `onMetricRecovered`；`AlertNotifier` 再按「触发通知是否真的投递」过滤，关闭通知或权限缺失时不会补发恢复。
- **命中记录**：指标事件带 `metric/value/thresholdValue/unit/timestamp/mac`，消息文案展示 `℃` / `%` / `bpm`（不显示裸数字），例如「客厅温度计 · 温度 31.2℃ > 阈值 30℃」。事件进「智能 → 最近触发」，与 RSSI/断开规则共用同一列表。
- **推荐规则**：智能页新增「推荐规则」入口，按每台设备**真实出现过的本地指标**生成模板（温度 > 30℃、湿度 > 70%、电量 < 20%、心率 > 120、CO₂ > 1000 ppm），只列真实存在的指标；已存在同指标 + 比较符 + 阈值的规则不再重复推荐。点击条目即写入 Room、刷新规则列表并立即生效，不做只展示不落库的假入口。无任何真实读数时显示「连接到设备并采集到读数后可创建推荐规则」；有读数但模板都已创建时显示「当前指标都已创建规则」。
- **手动新增**：新增规则弹窗增加「指标阈值」类型，指标下拉只列已采集到的真实指标；比较符四档、阈值支持小数、连续条数限定 1–30，校验失败给出明确错误。
- **编辑规则**（v0.32.18）：点按规则卡片打开同一弹窗并预填当前值；保存只更新类型与参数字段，保留 id、启用状态、创建时间与触发历史。指标规则改成 RSSI/断连类型时清空指标字段，反向切换写入完整参数。
- **迁移**：Room v10（`MIGRATION_9_10`），旧规则 `type/threshold` 不变并回填指标字段副本，`RuleMigrationTest` + `RuleEngineTest` 覆盖「升级后旧规则仍能触发」。

### 6.10 中英双语、200% 字号与无障碍（v0.12.0）

- **双语资源**：默认 `res/values/strings.xml` 为中文，`res/values-en/strings.xml` 为英文；复数走 `<plurals>`（时间、动作数、读数条数、分桶数、连续条数），所有格式化占位符统一命名参数（`%1$s` / `%2$d`），不存在裸 `%s`。`BilingualAuditTest` 解析两份 XML，断言 key 集合完全一致、占位符个数与类型一致、无空值，并扫描 `ui/` 下 Kotlin 源码不允许出现中文字面量（注释与日志除外）。
- **术语**：英文统一 Device / Reading / Sync / Scan / Group / Alert / **Transfer Code** / Bucket，8 位接管码绝不写作 “pairing code”，由 `BilingualAuditTest` 断言。
- **格式化**：界面上的日期与数字使用 `Locale.getDefault()`（如设备详情读数、图表 Y 轴）；CSV 导出仍固定 `Locale.US`，保证文件小数点与表头跨语言稳定。
- **200% 字号**：`fontScale ≥ 1.5` 时首页设备卡片由 2 列降为 1 列，卡片文字取消 `maxLines=1`/省略，随内容换行；设备详情标签改为 `wrap_content + minWidth 100dp`；规则新增/编辑弹窗放入 `NestedScrollView`；图表高度 160dp → 220dp 且 Y 轴刻度从 5 段缩为 3 个（上下界 + 中位），左侧标签区宽度按最大标签实测宽度自适应；市场筛选 Chip 从横向滚动改为可换行 `ChipGroup`（`maxLines=2`、不省略）。
- **无障碍**：扫描、添加设备、规则开关、导出、注销的触控区 ≥48dp；规则开关补 `stateDescription`（「已启用 / 已停用」）；图标补 `contentDescription`；图表整图播报「温度，最近 24 小时，最低 X 最高 Y，共 N 个数据点」，点选后更新为当前桶摘要。文字配色按 WCAG 计算全部 ≥4.5:1（`text_tertiary` 由 `#667085` 调深到 `#5F6A7D` 以覆盖 `surface_sunken` 组合），`BilingualAuditTest` 同时审计浅色/深色配色与触控尺寸。
- **验证**：`FontScaleLayoutTest` 使用 Robolectric 在 `fontScale=2.0` 实测设备卡片、规则行与规则弹窗（高度 >0、不超父宽、弹窗可滚动），并断言图表刻度数为 3。

### 6.11 房间（v0.13.0）

- **数据模型**：`rooms(id, name, sortOrder, createdAt)` + `devices.roomId`（可空，`NULL` = 未分配），Room v11（`MIGRATION_10_11`）。`deviceGroup` 作为兼容字段保留，继续服务云同步与分组 Chip，但不再承担首页分区。
- **迁移**：旧设备数量与字段原样保留，`roomId` 全部为 `NULL`，`deviceGroup` 不丢失；`RoomMigrationTest` 用真实 SQLite 覆盖 v10 → v11。
- **首页分区**：房间按 `sortOrder → createdAt → id` 顺序渲染；每段一个可折叠房间头（房间名 + `共 N 台设备`），房间内设备继续使用当前排序；「未分配」固定最后，没有未分配设备时不渲染空分区。
- **交互取舍**（避免搜索 / 排序 / 分组 Chip 与房间分区打架）：
  - **搜索**：输入非空时平铺设备结果并隐藏房间头，折叠状态不参与过滤；清空搜索后恢复房间分区。
  - **排序**：排序只在每个房间内部生效，不跨房间重排；房间顺序由 `sortOrder` 决定。
  - **分组 Chip**：仍按 `deviceGroup` 过滤设备，激活时隐藏无匹配设备的房间；不改变设备所属房间，可与搜索叠加。
- **房间管理**：首页设备区标题右侧「房间管理」；支持新建、点击行重命名、删除（二次确认文案写明「房间内设备会回到未分配」）。删除时先把设备 `roomId` 清空再删房间，设备落点为「未分配」。
- **设备移入移出**：列表长按设备打开「移动到房间」（首项「未分配」即移出）；详情页「房间」行同样可改；本机还没有房间时，详情页可直接新建并归入当前设备。
- **空态**：无房间且无设备 →「还没有房间」+「新建房间」；有房间但无设备 → 保留房间分区，房间头显示「该房间暂无设备」，点标题进入扫描；搜索无结果 → 沿用「没有匹配设备」空态。
- **同步边界**：房间仅本机维护，不参与云端同步；扫描、编辑与云端拉取都用 `existing?.roomId` 保留本机归属，不会被同步覆盖。

### 6.12 家庭、邀请码与房间共享（v0.14.0）

- **数据模型**：Room v12（`MIGRATION_11_12`）新增 `households(id, remoteId 唯一, name, isPersonal, role, memberCount, deviceCount, sortOrder, createdAt)`；`rooms` 增加可空 `remoteId`、`householdId`；`devices` 增加可空 `householdId`、`remoteRoomId`、`pendingRoomPatch`、`pendingRoomLocalId`、`pendingHouseholdRemoteId`、`shared`。
- **设备归属映射取舍**：选择反规范化 `devices.remoteRoomId`（+ 本机 `roomId` 外键）而不是独立映射表。理由：房间归属是设备上的单一可选属性，服务端 `PATCH /my/devices` 本来就按设备粒度更新；映射表会让同一事实存在两份来源，需要额外一致性与级联清理，而收益只是未来可能的多房间归属——当前契约没有这个需求。
- **拉取时机**：登录后 `HouseholdSyncer` 挂在 `SyncManager` 的冷启动、手动同步与切换账号三条路径；`GET /households` 落库并持久化当前家庭（`SyncPrefs.current_household`），失效时回落到个人家庭。切换家庭只拉该家庭的房间与设备，不影响其他家庭缓存。
- **迁移合并策略（不静默丢弃本机房间）**：首次接入时把没有 `remoteId` 的本机房间按 `sortOrder` 处理——先按规范化名称（`trim` + 小写 + 合并连续空白）认领尚未被占用的服务端同名房间，认领后保留本机 `id`，因此设备归属原样保留；仍匹配不到的房间**按本地顺序逐条上传**到服务端，绝不删除；剩余服务端房间插入本机；只有「曾映射过 remoteId 而服务端已删除」的房间才在本机移除，房间内设备回到未分配。该策略是幂等的，`planRoomMerge` 单测覆盖认领、上传、插入、移除与大小写/空白不重复认领；`HouseholdMigrationTest` 用真实 SQLite 验证 v11 → v12 房间与设备归属不丢。
- **上报方式**：设备房间归属只走 `PATCH /my/devices/{platform}/{externalId}`（`roomId` 三态：缺失不改、`""` 清除、非空覆盖；householdId 同理），**不塞进 `POST /sync/push`**，避免与 LWW 的 `updatedAt` 版本比较互相覆盖。本机先乐观更新并写 `pendingRoomPatch`，网络失败保留 pending 下次同步重试；403/404 等 4xx 清除 pending 并回读服务端快照撤销乐观更新。冷启动拉取时 `applyServerMeta` 对 `pending` 设备只用 `CASE` 更新房间元数据、保留 `syncState`，不会把未上传的本地编辑洗掉。
- **共享设备**：家庭成员拥有的设备以 `shared:<platform>:<externalId>` 合成一条只读记录，展示真实别名/房间数据，不参与 push 与房间修改；服务端不再返回该设备时（被移除或退出家庭）自动清理，避免列表残留。
- **家庭管理（我的）**：展示当前家庭与角色（所有者/成员）与成员列表；创建家庭；生成邀请码展示 8 位码与服务端 `expiresAt` 倒计时、复制、过期后重新生成；加入家庭输入框复用配对码那套规范化（`ABCDEFGHJKLMNPQRSTUVWXYZ23456789`、自动大写、过滤、截断 8 位）与 404/429 文案。
- **首页切换**：仅当家庭数 > 1 时在搜索框上方显示可见的横向家庭 Chip（不做隐藏长按）；单家庭不渲染切换控件。切换只改变当前家庭，不写死列表数据。
- **房间来源**：服务端房间为权威来源，本机 `rooms` 作为离线缓存；线下新增房间先落本机并在联网时上传，未获得 `remoteId` 的房间头标记「未同步」；成员设备的真实房间同样按 `remoteRoomId → roomId` 映射展示。
- **权限降级**：403 映射「你没有修改该家庭或房间的权限」，404「家庭或房间不存在，可能已被移除」，429「尝试次数过多」，网络错误「网络不可用，已保留本机数据」；不展示原始错误码、不整页报错，操作失败后列表保持可用。
- **离线**：家庭接口不可用时保留本机房间与设备，状态卡显示「未同步：当前显示本机缓存，联网后自动更新」，不白屏、不清空家庭列表（服务端返回空列表时也保留本机数据）。

### 6.13 家庭管理能力与整段房间排序（v0.15.0）

- **数据模型**：Room v13（`MIGRATION_12_13`）为 `households` 增加 `roomCount INTEGER NOT NULL DEFAULT 0`；该字段只存服务端 `GET /households` 返回的真实计数，UI 不数本地缓存。
- **新增接口接法**（后端 PJGoIoT v0.13.0 / openapi 0.9.0）：
  - `DELETE /households/{id}/members/{userId}`：owner 移除成员；成功后本地刷新家庭计数并重拉设备，被移除成员的共享设备因不再返回而清理。
  - `POST /households/{id}/leave`：成员退出；owner 还有其他成员时服务端返回 409。成功后本地删除该家庭的房间、共享设备与设备归属，清除当前家庭偏好，回落到个人家庭。
  - `GET /households/{id}/invitations` / `DELETE /households/{id}/invitations/{invitationId}`：列表只消费 `codeHashPrefix`、`status`、`attempts`、`expiresAt`、`createdAt`，**不请求也不展示明文**；撤销只对未使用且未过期的码有效。
  - `PUT /households/{id}/rooms/order`：整段集合顺序提交（`roomIds` 为完整列表），服务端按数组下标重写 `sortOrder`。
  - `DELETE /households/{id}`：owner 解散非个人家庭（204）。服务端级联删除成员/房间/邀请码，设备回到各自个人家庭并清空房间；成功后本地删除该家庭、共享设备与房间，清空当前家庭偏好并回落个人家庭，随后重拉设备。个人家庭与非 owner 不出现「解散家庭」入口，重复删除按 404 处理。
  - `PATCH /my/devices` 的 `householdId` 同时承担跨家庭迁移：首页长按设备 →「移入家庭」选择目标家庭；本地先清空旧房间与房间引用并归入目标家庭，再按契约 PATCH `householdId` + `roomId=""`。离线或设备尚未 push 时保留本机归属与 pending，下一次同步自动重试；403/404 回滚到迁移前家庭并给出可读提示，设备不会停在目标家庭而消失。
- **新设备归属**：共享家庭里扫描/保存的新设备落库后调用 `adoptNewDevice` 自动归当前家庭（当前为非个人家庭且设备尚未归属时），不再停留在「未分配」；设备 push 成功后由家庭同步阶段补 PATCH 家庭。`RoomSyncLocalStore.replaceWithServer` 保留 `householdId`、房间与 pending 字段，避免 push/拉取把归属抹掉。
- **错误判定**：HTTP 409 映射为 `HouseholdConflictException`（保留 `error.code`），重排集合不一致再转换为 `RoomSetMismatchException`；分类统一为 `HouseholdErrorKind.CONFLICT`。后端 v0.13.0 未提供 `ROOM_SET_MISMATCH`，因此绝不解析 `message`，只依据 HTTP 状态与 `error.code` 做机读判断，未来后端补码时可平滑替换。
- **409 重试策略**：本地先按用户操作乐观落顺序（离线也保留）；若存在未上传房间先补传，再整段 PUT。收到 409 时立即重新拉取服务端房间集合覆盖本地并抛 `RoomSetMismatchException`，UI 提示「房间列表已变化，已刷新」，用户看到的即为最新顺序，不需要盲目重试；网络错误则保留本地顺序并标记「未同步」。
- **权限与可见性**：`householdCapabilities()` 统一计算入口——owner 可见重命名、签发/撤销邀请码、移除成员、解散家庭（`canDeleteHousehold`）；member 全部隐藏，仅保留「退出家庭」；owner 且 `memberCount > 1` 时退出按钮被拦截，展示「请先转让所有权或移除其他成员」。成员行仅 owner 可长按移除，二次确认文案说明对方设备会回到其个人家庭。
- **计数**：首页家庭 Chip 使用服务端 `deviceCount`，家庭卡片使用 `memberCount/deviceCount/roomCount`；服务端数字是唯一来源。

### 6.14 所有权转让、产品目录与「我的」三入口（v0.16.0）

- **后端契约（PJGoIoT v0.14.0）**：`POST /households/{id}/transfer-ownership`（请求体 `{userId}`，成功返回 Household，调用者 `role` 立即变为 `member`、`ownerUserId` 指向接任者）；成员列表每条带 `isSelf`。`isSelf` 只用于本机判定「这一行是我」，不再用用户名或 id 猜测。
- **老后端降级**：成员列表所有条目都缺 `isSelf` 时把 `transferCapable` 置 false 并隐藏入口；若仍触发转让并收到 405，同样静默置 false 刷新列表，不弹错误。
- **转让入口**：owner 长按其他成员行，菜单并列「移除成员」「转让所有权」；`isSelf` 为真或非 owner 时两个入口都不出现。二次确认文案明确「你降为普通成员、失去改名/邀请码/移除成员权限」。
- **失败处理**：403/404/409 统一走到可读提示并立刻刷新家庭与成员列表，不停在旧角色；转让成功后重新拉取成员与家庭，`householdCapabilities()` 随 `role` 收起管理入口。
- **产品目录（服务端唯一真值）**：产品页与市场兼容性全部读 `GET /catalog/device-types`，按真实 `deviceType` 分组为 健康 / 环境 / 网关·中继 / 其他，Chip 数量来自目录条目；条目进入 `ProductDetailActivity`，展示目录声明的说明、指标、限制、GATT 服务与「我的设备」中同 `deviceType` 的条目。本地只保留 Room 缓存，不存在第二份写死清单。
- **条件请求与离线**：缓存同时存 `ETag` / `Last-Modified`，下次请求用 `If-None-Match` / `If-Modified-Since`；304 复用缓存并刷新使用时间。断网时显示缓存并标注目录更新时间；无缓存且失败时给可读错误与重试，绝不用旧清单冒充服务端数据。
- **指标不造假**：目录声明但本机解析器未实现的指标（如骑行踏频 2a5b、轮速 2a5c）如实标注「当前版本不支持」，不假装能读；v0.32.26 起湿度 2a6f、气压 2a6d、体重 2a9d、体脂 2a9b、BMI 2a9c 已由本机解析器实现，目录不再显示为不支持。
- **三态复用**：产品列表与详情统一使用现有 `ThreeStateHost`，未新增第二套空/错/加载组件。
- **帮助中心**：本地结构化 FAQ（配对/Transfer Code、连接失败、读数不刷新、同步冲突、退出家庭），每条点击展开；答案与真实行为一致（例如 owner 有其他成员时退出返回 409、已同步读数保留 7 天、冲突以服务端为准）。
- **意见反馈**：表单为类型下拉 + 描述 + 可选联系方式；提交走 `POST /feedback`，草稿状态机落 Room（v17），失败保留草稿并按有界退避自动重试，429 不自动重试。
- **关于**：版本号与构建类型取自 `BuildConfig`，并提供开源许可、隐私政策、数据安全的现有文档入口（浏览器打开）。

### 6.15 家庭结构增量同步与「设备与服务市场」（v0.17.0）

- **后端契约（PJGoIoT v0.15.0 / openapi 0.11.0）**：`change_log` 新增 `household` 与 `room` 两个 entity，`payload` 与设备共用联合体结构（`name`、`ownerUserId`、`role`、`memberCount`、`sortOrder`、`deleted`）。`household` 更新家庭名、接收者本人角色与成员数；`room` 按 `sortOrder` 新增/改名/删除。
- **未知 entity 必须跳过但游标前进**：`SyncChangeDto` 的 `payload` 仍是宽松 DTO，解析层 `toSyncChangeEntry()` 按 `entity` **显式分派**，绝不用「能解析成设备就当设备」的启发式。未知 entity 返回 null，`nextCursor` 无条件写入；否则服务端每新增一种 entity，旧客户端都会卡在同一条变更上。`SyncUnknownEntityTest` 用固定 JSON（含未知 `automation_rule`）锁定「设备 + 3 条结构、未知被丢弃、cursor=9」。
- **household upsert**：存在则更新本地名称、接收者角色、成员数；本地没有该家庭（刚被邀请加入）时置 `baselineRequired` 并在同一次应用内跑一遍 `GET /households` 全量基线——后端不回放历史，增量补不出房间和成员。
- **household delete**：整段移除该家庭的房间、共享设备、设备归属与家庭行，当前家庭失效时回落个人家庭；不做逐房间 delete。
- **room upsert**：不存在则按 `remoteId/householdId/sortOrder` 插入；存在则更新名称与顺序。**room delete**：删除本地房间并清空该房间下设备的 `roomId/remoteRoomId`，设备本身保留（回到「未分配」而不是被静默删除）。
- **pending 房间编辑优先**：Room v15（`MIGRATION_14_15`）为 `rooms` 增加 `pendingEdit`（默认 0）、`serverName`、`serverSortOrder`。重命名/重排在本地先落库并置 `pendingEdit`；此时收到同房间 `upsert` 只把服务端值写进 `serverName/serverSortOrder` 暂存，不覆盖界面；下次同步 `flushPendingRoomEdits` 先上传本地值，成功后清 pending 并采用服务端回读值。重排 409 时先放弃 pending 再合并服务端，避免死循环。`HouseholdStructuralSyncTest` 固定「本地 pending 优先、服务端值落库待合并」。
- **成员移除语义**：被移除后不再收到后续结构变更（服务端按当前成员扇出），但离开前的历史行仍在 `change_log` 里可读。客户端把这种情况当正常语义，不做「脏数据」清理。
- **410 不变**：结构变更与设备变更共享同一保留期；收到 `410 RESYNC_REQUIRED` 仍走清游标 → `cursor=0` 全量重拉，pending 编辑保留并在重拉后继续合并。
- **市场改为真实内容**：删除虚构商品列表与 `MarketAdapter`，页面改为「设备与服务市场」。兼容性由 `ProductCatalog` 的服务 UUID 与 `ReadingUuids.supported` 推导可解析指标、所需 GATT 服务与已知限制（NUS 必须按 `metric=value` 逐行输出、无解析指标、无 GATT 服务、固件未知），不写第二份真值。选购指南按 健康监测 / 环境采集 / 多设备组网 给出推荐类型与 `ScenarioEvidence`（依据是真实能力，不是营销话术），无匹配时如实返回空。服务入口三条：配对向导直达扫描弹窗、连接排障打开帮助中心排障条目、采集省电直达「我的」采集卡。
- **示例数据默认隐藏**：市场条目（来自 `GET /markets`）只在用户打开开关后展示，并固定标注「示例数据，不代表真实在售」，不显示库存/价格/销量；开关默认关闭且持久化。
- **三态复用**：市场页仍使用现有 `ThreeStateHost`，未新增第二套加载/空/错误组件。

### 6.16 场景执行闭环与首页真实聚合（v0.18.0）

- **触发条件落在规则模型上**：场景触发就是 `rules` 表里 `sceneId` 非空的一行，`RuleEngine` 加载全部启用规则，因此低 RSSI / 断连 / 指标阈值与普通自动化共用阈值、连续读数防抖和 60 秒冷却。编辑器只写这些字段，不引入引擎读不懂的第二份配置。
- **引擎到动作的通道**：场景规则命中时 `RuleEngine` 不调用 `RuleAlertSink`，而是回调 `RuleTriggerObserver`（实现为 `SceneTriggerRunner`）；后者加载场景、执行动作、写一条 `scene_runs`。`SceneEngineLoopTest` 用真实的 `RuleEngine` + `SceneTriggerRunner` + `SceneExecutor` 构造越界读数，断言「通知只发一次、设备被真的标记、执行记录只有一条、普通告警 0 条」，冷却期内再次越界不新增记录，停用场景后不再执行。
- **执行记录不是界面伪造**：`scene_runs` 只由 `SceneTriggerRunner` 在动作完成后写入（时间、场景名、触发类型/值、成功/失败动作数、失败原因、动作明细）；界面只读该表并提供清空，没有「运行成功」这类前端直接拼出的行。
- **定时触发**：`RuleType.SCHEDULE` + `rules.intervalMinutes`，`RuleEngine.onScheduleTick()` 按间隔与上次触发时间判定；`SceneScheduleWorker` 每 15 分钟、冷启动各调用一次。WorkManager 最小周期即 15 分钟，低于该值不会被系统接受。
- **动作真实副作用**：本地通知走 `NotificationChannel` 并检查 `POST_NOTIFICATIONS`；记录日志写入执行记录的 `detail`；标记设备写 `devices.markedAt`（首页设备卡展示「已标记」）并在设备不存在时如实失败。
- **启停与去重**：停用场景同时把绑定规则 `enabled=0`，手动运行仍允许；场景级 60 秒冷却叠加规则冷却，同一场景不会在冷却窗口内重复执行。
- **今日概览走 SQL**：`readings` 按 `[本地零点, 次日零点)` 做 `COUNT`、`GROUP BY metric`、`GROUP BY` 相对小时；越界次数来自 `rule_events.metric IS NOT NULL`，最近告警来自窗口内最新事件。`HomeAggregationTest` 用真实 Room 验证「昨天读数不进入今日窗口」「按指标 3/1」「10 点与 15 点各 3/1」。
- **设备状态与最近活动**：在线/离线/未分配房间是 SQL `COUNT`（在线口径 = 最近 15 分钟出现）；低电量用 `GROUP BY deviceId + MAX(recordedAt)` 的每设备最新电量，再按阈值 20 过滤。最近同步取 `SyncStatus.lastSyncAt`，最近场景触发取 `scene_runs` 最新行；没有记录就显示「暂无」文案，不填假数据。
- **下钻与下拉刷新**：点击状态卡片的四个格子会把设备列表平铺成对应集合，再点同一格取消；`SwipeRefreshLayout` 下拉调用一次 `manualSync()` 并重算今日窗口与在线阈值（跨零点也能切到新的一天）。
- **Room v16（`MIGRATION_15_16`）**：`rules` 加 `sceneId/intervalMinutes`，`scenes` 加 `enabled DEFAULT 1`，`devices` 加 `markedAt`，新建 `scene_runs` 与 timestamp 索引；`SceneEngineMigrationTest` 在真实 SQLite 上验证旧规则/场景/设备保留、默认值与新表可写。

### 6.17 意见反馈接成真链路（v0.19.0）

- **后端契约（PJGoIoT v0.16.0 / openapi 0.12.0）**：`POST /api/v1/feedback` 接收 `kind`（bug/feature/experience/other）、`body`（≤4000）、可选 `contact`（≤200）、可选 `diagnostics`（≤8000）与必填 `context`（platform=android、appVersion、buildType、osVersion、deviceModel），返回 `201 {feedbackId, createdAt}`；`GET /api/v1/feedback/mine?cursor=&limit=` 只返回本人，倒序游标分页 `{items,nextCursor,hasMore}`，状态为 `submitted/received/closed`，**响应不含 contact 与 diagnostics**。
- **草稿同步状态机**：`feedback_drafts.state` 走 `pending → sending → sent / failed`；新增 `retryCount`、`lastError`、`lastErrorCode`、`lastErrorRetryAfterSeconds`、`remoteFeedbackId`、`lastAttemptAt`。**只有 2xx 且拿到非空 `feedbackId` 才写 sent**；2xx 缺 ID、409、429、网络错误一律保持未发送并记录真实原因。旧版本「一律未发送」的行为已移除，但也不会反向伪装成功。
- **幂等与重试边界**：每次提交/重试都复用草稿本地 ID 作为 `Idempotency-Key`（`FeedbackDraft.idempotencyKey`），服务端按同 key 重放返回同一 ID 并带 `Idempotent-Replayed: true`，断网重试不会产生多条记录；同 key 不同内容由服务端返回 409 `IDEMPOTENCY_CONFLICT`，客户端标记为不可自动重试。失败后后台最多安排一次有界指数退避（10s 起、5 分钟封顶、自动重试上限 5 次）；429 只按 `Retry-After` 提示用户手动重试，不自动狂重试；达到上限后草稿永久保留，绝不静默删除，前台可无限手动重试。
- **提交上下文自动填充**：`appVersion ← BuildConfig.VERSION_NAME`、`buildType ← BuildConfig.BUILD_TYPE`、`osVersion ← Android 系统版本（含 API level）`、`deviceModel ← Build.MODEL`，平台固定 `android`，不硬编码。
- **待发队列如实展示**：反馈弹窗持续观察 `feedback_drafts`，未发送显示「待发送」、失败显示「发送失败：<服务端可读原因>」、重试中显示「待发送（第 N 次重试）」；429 附「建议 N 秒后再试」。
- **我的反馈列表**：新增 `FeedbackHistoryActivity`，调 `GET /feedback/mine`，`SwipeRefreshLayout` 下拉刷新、RecyclerView 触底按游标加载更多（底部加载中/失败可点重试），空/加载/错误态复用 `ThreeStateHost`；行展示类型、正文、真实状态与时间，列表 DTO 不声明 contact/diagnostics。
- **Room v17（`MIGRATION_16_17`）**：`feedback_drafts` 增加上述 6 列（缺省值保证旧草稿保持 pending）；`FeedbackSyncMigrationTest` 在真实 SQLite 上验证旧草稿内容/state 保留、新增列默认值与可写性。
- **测试**：`FeedbackStoreTest`（pending→sending→sent、失败保留、幂等键复用、429 不自动重试、超过重试上限仍不删除、退避上限、上下文自动填充）、`FeedbackDtoContractTest`（请求/响应字段对齐、列表 DTO 无隐私字段、旧分类回落 other）、`FeedbackSyncMigrationTest`（v16→v17 真实 SQLite）；fixture e2e 补提交 201、同 key 重放同 ID、同 key 不同内容 409、缺 context 400、本人列表、游标分页与跨账号不可见。单测全绿、`lintDebug` 0 issue、`assembleDebug`、fixture e2e 全绿，tag `v0.19.0`（`versionCode = 27`）。

### 6.18 推送令牌注册生命周期（v0.29.0）

- **后端契约（PJGoIoT v0.23.0 / openapi 0.18.0）**：`POST /api/v1/push/devices` 接收 `{platform:"android", token, appVersion?, deviceModel?}`，Bearer 鉴权，按 `(user_id, token)` 幂等 upsert 并把 `inactive` 重置为 `active`；缺 platform/token 返回 `400 PUSH_DEVICE_INVALID`。`DELETE /api/v1/push/devices/{deviceId}` 只置 `inactive` 不硬删，404（不存在或属于他人）按已清理处理。
- **触发点**：匿名登录/会话就绪后注册（`RemoteSyncDataSource` 写入新 session 后回调）；配对码领取成功（`AccountService.claimPairing`）后注册；应用启动在 `coldStartPull` 之后对未注册成功项补齐；FCM token 刷新预留 `onTokenChanged()`；登出与删除账号前先调 `unregisterAll()`（逐条 DELETE 再清本地），DELETE 失败不阻塞本地退出。
- **本地表 / 迁移**：Room v22（`MIGRATION_21_22`）新增 `push_devices(id, token UNIQUE, remoteDeviceId, status, lastError, retryCount, nextRetryAt, platform, createdAt, updatedAt)`，按 `token` 唯一、按 `status` 索引；`PushDeviceMigrationTest` 在真实 SQLite 上验证旧设备/场景数据原样保留、新表默认值与可写性。状态为 `unconfigured/pending/registered/rejected/inactive`；token 轮换时旧行注销后置 `inactive`。
- **失败路径**：网络/5xx 指数退避（30s 起、每次翻倍、6h 封顶），`retryCount/nextRetryAt/lastError` 落库，重启后由启动补齐继续；400 与其它明确拒绝为终态，记录可读原因且不自动重试；401/403 保留 pending、等待重新登录后由会话就绪再次注册；空 token / 取 token 失败同样不虚构、不进服务端；注销 404 视为已不存在。
- **权限与注册解耦**：Android 13+ `POST_NOTIFICATIONS` 运行时申请只影响通知展示，注册流程不读取权限结果；用户拒绝时仍会完成服务端注册，界面如实提示「未授权通知，告警与推送都不会展示」。
- **未配置推送服务**：工程没有 `google-services.json`，默认 `UnavailablePushTokenProvider` 返回 `NotConfigured`，注册停在「未配置」且用空 token 占位行记录原因；界面显示「未配置推送服务，告警目前只在本机提醒」，不会显示成「已开启」。接入点集中在 `AppContainer.createPushTokenProvider()`，放入 google-services.json 并接 Firebase Messaging 后替换即可。
- **接收与跳转预留**：`PushMessageHandler` 解析 data 中的 `alertId/kind/severity/mac`，设备类告警（`device_*`/`rule_*`/`metric_*`/`low_rssi`）跳设备详情，场景类（`scene_*`）跳场景页，未知 kind 带 mac 仍可进设备详情；`PushIntentRouter` 生成对应 Intent，当前无真实推送，解析与路由由单测覆盖。
- **测试**：`PushRegistrationRepositoryTest`（注册、幂等重注册、token 轮换、网络退避、400 终态、权限拒绝、注销、注销失败仍清本地、空 token、provider 失败、未登录跳过、状态恢复）、`PushMessageHandlerTest`（解析、设备/场景路由与回落）、`PushDeviceMigrationTest`（v21→v22）；fixture 与真 Postgres e2e 均补「注册 → 同 token 幂等 → 跨用户 404 → 注销 204 幂等 → inactive 重置 active」，并覆盖缺 token/platform 的 400 `PUSH_DEVICE_INVALID`。

### 6.19 实况 GATT 服务发现、读取与确认写入（v0.32.27–v0.32.28）

- **来源**：连接成功后由系统 `onServicesDiscovered` 返回的 `BluetoothGatt.services` 构建实况拓扑；未连接时不展示任何静态 GATT 元数据，避免把目录说明当成设备事实。
- **展示**：设备详情新增「设备服务（实况）」卡片，按系统顺序列出服务与特征；标准 16/128 位 UUID 解析为可读名称（Device Information / Heart Rate / Environmental Sensing / NUS 等），未知 UUID 如实显示原始值。
- **属性**：直接映射系统属性位（读 / 写 / 写（无响应） / 通知 / 指示 / 广播 / 签名写），不做能力推断。
- **读取**：带 READ 属性的特征提供「读取」，与订阅后的初始读取共用同一条串行 GATT 队列；结果保留原始十六进制、字节数与时间，失败显示真实 `status`，不用旧值冒充成功。
- **写入（v0.32.28）**：带 WRITE / WRITE_NO_RESPONSE 的特征提供「写入」，弹窗确认后输入十六进制字节（支持空格、逗号与 `0x` 前缀，1–512 字节）；有 WRITE 走默认写，否则走无响应写，写入与读取共用串行队列。成功显示真实字节数，失败只显示 `status` 且字节数归零，不把用户输入当成功结果。
- **生命周期**：断开、切换设备、绑定丢失时清空服务、读取与写入结果，避免旧设备拓扑串到新设备。
- **测试**：`GattTopologyTest` 覆盖 UUID 命名、属性位、十六进制解析/格式化与可写判定；`GattLiveSessionTest` 覆盖未连接不展示、断开/换设备清空、读/写失败覆盖旧成功值等 10 条判定。真机上的服务发现、读取与写入仍列在 §10 自测项。

---

## 7. 构建与运行

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home

./gradlew assembleDebug        # Debug APK
./gradlew lintDebug            # Lint
./gradlew testDebugUnitTest    # 单元测试（当前 504 个）
./gradlew assembleRelease      # 签名 Release APK
./gradlew bundleRelease        # 签名 Release AAB

./scripts/e2e-contract.sh      # 契约联调（需本地 PJGoIoT；CI 的 e2e-contract job 自动执行）
```

单元测试统一锁定 `@Config(sdk=[33])`。Robolectric 需要的 `android-all-instrumented` 工件由 Gradle 显式依赖（`robolectricAndroidAll`）解析，并复制到 `build/robolectric-android-all`，测试任务设置 `robolectric.offline=true` 与 `robolectric.dependency.dir`，因此运行时不再临时联网下载工件，CI 网络抖动不会造成假红。

Debug 包路径：`app/build/outputs/apk/debug/app-debug.apk`

### Lint 基线

`lintDebug` 当前为 **0 error / 11 warning**（`PluralsCandidate` 7、`SetTextI18n` 4，均为文案格式化提示）。未使用 `abortOnError=false` 之类的全局屏蔽；历史 warning 已按类型直接修复。

仅 `app/lint.xml` 显式忽略 4 个「版本提示」类检查，原因如下：

| 检查项 | 保留原因 |
| --- | --- |
| `GradleDependency` / `NewerVersionAvailable` | 依赖升级需单独回归（Material、Retrofit、OkHttp 等），不在 bugfix 版本里批量升级 |
| `AndroidGradlePluginVersion` | AGP 升级需同步验证 KSP/Compose 无关插件链，单独排期 |
| `OldTargetApi` | `targetSdk 36` 是本轮验收基线；37 的行为变更需专项验证后再升 |

其余检查（含 `UnusedResources`、`InlinedApi`、`DataExtractionRules`）均按 lint 建议在代码/资源中处理，不使用配置抑制。

### 相关文档

- [常见问题排查](docs/troubleshooting.md)：JDK、SDK、后端、端口、keystore、BASE_URL。
- [发布说明](docs/releasenotes.md)：每个 tag 一句话。
- [RSSI 分档规范](docs/rssi-signal-tiers.md)：跨端阈值与边界。
- [截图](docs/screenshots/)：按版本分目录，文件本身即验收证据。

---

## 8. Release 签名与混淆

签名信息只从仓库根目录的 `keystore.properties` 读取，文件与密钥库均被 `.gitignore` 覆盖：

```bash
./scripts/make-upload-keystore.sh   # 交互生成；CI 用 --non-interactive + 环境变量密码
```

四个字段（`storeFile / storePassword / keyAlias / keyPassword`）缺失或密钥不存在时，`preReleaseBuild` 直接失败，不会产出未签名包。

release 配置固定为 `isDebuggable = false`、`isMinifyEnabled = true`、`isShrinkResources = true`；`proguard-rules.pro` 保留 Retrofit / Moshi / Room / WorkManager 反射类，其余业务类重命名。

```bash
$ANDROID_HOME/build-tools/36.0.0/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

完整步骤与校验见 [`docs/release-build.md`](docs/release-build.md)。自签名证书只用于验证链路，不能用于 Play 上传。

---

## 9. 持续集成

`.github/workflows/android.yml`：

- **verify job**（push main / pull_request）：JDK 21（Temurin）、`./gradlew assembleDebug lintDebug testDebugUnitTest`，要求 lint 0 error / 0 warning；上传 Lint 与单测报告。
- **e2e-contract job**（与 verify 并行）：checkout 本仓库与 `platojobs/PJGoIoT`，启动 `STORE=fixture` 的 Go 后端，跑 `:app:e2eContract`；失败上传测试报告与 Go 服务日志。
- **e2e-postgres job**（与 fixture e2e 并行，不阻塞主流程）：Docker 起真 Postgres + API，跑 `scripts/e2e-postgres.sh`（含 410 分支），失败上传 Postgres 服务日志，见 §15。
- **release job**（仅 `v*` tag 或手动 `workflow_dispatch`）：runner 上用 `openssl rand` 现场生成一次性自签名密钥并执行 `assembleRelease bundleRelease`，随后校验 `apksigner verify`、`mapping.txt` 存在与 `application-debuggable` 缺失，上传已签名 APK/AAB/mapping。密码不写入仓库、不上传 artifacts；该证书只用于验证签名链路，**不能用于 Play 上传**。详见 `docs/release-build.md`。

### 9.1 排障：没有 `workflow` scope 时如何推送 workflow 变更

OAuth 凭据缺少 `workflow` scope 时，GitHub 会拒绝任何包含 `.github/workflows/` 改动的推送，报错：

```text
! [remote rejected] main -> main (refusing to allow an OAuth App to create or update
workflow `.github/workflows/android.yml` without `workflow` scope)
```

首选补充授权：`gh auth refresh -s workflow`（需要能访问 `github.com/login/device/code`，在浏览器完成设备授权）。

如果设备授权端点不可达（例如代理下 `dial tcp ...:443: i/o timeout`），改用 **SSH over 443** 推送，不修改任何全局 git config，也不改 remote：

```bash
GIT_SSH_COMMAND="ssh -i ~/.ssh/id_ed25519_github_platojobs_platojobsdemacbook-air \
  -o IdentitiesOnly=yes -o ConnectTimeout=15" \
  git push ssh://git@ssh.github.com:443/platojobs/PKotlinApp.git main v0.10.0
```

说明：SSH key 已登记在 GitHub 账号时，SSH 推送不受 OAuth App 的 `workflow` scope 限制；`ssh.github.com:443` 用于绕过 22 端口封锁。推送后可用 `git fetch origin main && git show origin/main:.github/workflows/android.yml | head` 确认远端 workflow 已更新。

---

## 10. 已知限制与真机自测项

以下 BLE/系统行为仍需在真实 Android 设备上自测；同步契约已在 JVM 层对 `STORE=fixture` 的 Go 后端跑通。

- [ ] BLE 扫描能否发现真实设备、RSSI 是否随距离变化。
- [ ] 点击设备 `connectGatt()` 后的连接状态流转与 `readRemoteRssi` 轮询。
- [ ] Android 16 `ACTION_KEY_MISSING` / `ACTION_ENCRYPTION_CHANGE` 是否实际投递（受系统 flag 与权限影响）。
- [ ] 绑定丢失后禁止自动重连、重新配对后手动重试的完整流程。
- [ ] 各机型上的权限弹窗、拒绝后跳系统设置的行为。
- [ ] 连接真实设备后的 GATT 服务发现列表、属性位与「读取」结果是否与 nRF Connect 一致。
- [ ] 对可写特征写入 1–512 字节后，设备侧行为与读回值是否符合预期，写失败时是否只显示真实状态码。
- [ ] 横屏、大屏、折叠屏的 Edge-to-edge 与列表布局表现。
- [ ] WorkManager 在网络恢复后自动推送、断网连续失败进入纯本地模式。
- [ ] 首启三步引导在真机上的系统权限弹窗顺序（Android 11 / 12 / 13+），以及拒绝后「仅本机可用」降级页与设置回跳。
- [ ] 冷启动首帧与首页内容出现时间（`am start -W` + `Displayed`），对比 §12 的模拟器数字。
- [ ] v1 → v6 全链路 Room 迁移在已有数据的真实设备上执行（本机仅验证 schema 与构建）。

其他限制：

- **同步契约已在 fixture 后端验证**：`scripts/e2e-contract.sh` 跑通匿名登录、push、changes、幂等重放、LWW 冲突、401、跨用户 404，以及配对码生成/重新生成失效/claim/404 文案/导出分页/注销后 token 失效；生产存储、正式域名与真机 WorkManager 仍需后续验证。本地没有 Go 服务时同步会失败并降级，不影响本地功能。
- 匿名 token 使用 `EncryptedSharedPreferences`（Keystore 包装）；该 API 已被 AndroidX 标记为 deprecated，但当前功能可用，后续可平滑替换为自实现 Keystore 封装。
- 未实现真实 OTA；GATT 服务发现、读取与确认后写入已按实况实现（v0.32.27–v0.32.28），写入仅限标准 WRITE / WRITE_NO_RESPONSE 属性，不提供自定义通道或固件传输。
- 产品 / 市场 / 设备详情依赖同一可配置 Base URL，本地后端未启动时显示真实错误空状态。

---

## 11. 首次使用与权限前置（v0.9.0）

首启引导只在**首次安装**或**用户尚未走完**时出现；跳过也会持久化完成状态，中途返回则不写，下次启动继续展示。

- 入口：`MainActivity.onCreate` 读取 `AppSettings.onboardingCompleted`，未完成且非 Activity 重建时启动 `OnboardingActivity`（`ui/onboarding/OnboardingActivity.kt`）。
- 三步说明（均为真实用途，不是套话）：
  1. **蓝牙 / 附近的设备**：扫描发现设备广播；连接后读取心率、电量、温度等读数。Android 12+ 只申请「附近的设备」，扫描不用于定位。
  2. **通知**：规则命中（信号低于阈值、设备断开、绑定丢失）时发送本地告警；后台采集时显示常驻通知。拒绝后规则仍记录，但不提醒。
  3. **位置**：仅 Android 11 及以下因系统限制必须授权才能扫描 BLE；App 不调用定位 API、不读取/上传位置。Android 12+ 明确显示「当前系统不需要位置权限」，不申请。
- 先说明后申请：前两步的「继续」只翻页，最后一步「继续」才调用 `RequestMultiplePermissions`；扫描/连接前的补授权也先弹 `PermissionRationale` 说明框（`ui/common/PermissionRationale.kt`），点「继续」才弹系统框。
- 拒绝后不是死路：结果页展示三项真实授权状态；缺少扫描/连接时显示「仅本机可用：无法扫描或连接设备，不能从设备读取实时读数」，并给出「设置 → 应用 → BLE 设备面板 → 权限」路径与「打开应用设置」按钮；返回后自动刷新状态。仅缺通知时只提示告警不提醒，不判定为仅本机。
- 首页空态统一：无设备时只有「还没有设备」+「开始扫描」一套文案（`home_devices_empty_*`），扫描弹窗复用同一句提示；已删除旧的 `home_empty_*` / `devices_empty_*` 重复文案。
- 测试：`OnboardingPolicyTest`（扫描缺失→仅本机、仅通知缺失→非仅本机、全授权→能力完整）；`AppSettingsTest` 覆盖 `onboardingCompleted` 默认值与持久化；`TerminologyAuditTest` 校验高频文案。真机走查记录见 `docs/screenshots/`。

## 12. 启动性能

v0.9.0 的优化结论：移除 `awaitInitialSync()`，首帧只出应用壳 + 骨架，同步/清理/调度在首帧后投递 IO。同一模拟器、同协议下 `am start -W` TotalTime 中位数从 1098.5 ms 降到 818 ms（−25.5%），App 侧首帧 256–374 ms，其余为模拟器进程启动与软件渲染。

复测方法：

```bash
adb shell cmd package compile -m speed -f com.platojobs.pkotlinapp
adb shell am force-stop com.platojobs.pkotlinapp
adb shell am start -W -n com.platojobs.pkotlinapp/.ui.MainActivity
```

模拟器数字不代表真机结论；诊断日志只在 debug 构建保留。

## 13. 上架材料与术语

| 材料 | 路径 |
| --- | --- |
| 商店文案与截图 | [`docs/store-listing.md`](docs/store-listing.md) |
| 隐私政策 | [`docs/privacy-policy.md`](docs/privacy-policy.md) |
| Data safety 对照 | [`docs/data-safety.md`](docs/data-safety.md) |

术语由测试锁定，不再维护手工表格：`TerminologyAuditTest` 校验 9 条高频文案与「设备 / 读数 / 同步 / 扫描 / 分组 / 绑定 / 最后在线」口径，`BilingualAuditTest` 校验中英资源 key、占位符与术语（英文统一 Device / Reading / Sync / Scan / Group / Alert / Transfer Code / Bucket，禁止 pairing code）。

## 14. 游标失效与全量重同步（v0.10.0）

### 14.1 契约

`GET /sync/changes` 的游标指向已被清理的变更行时，服务端返回：

```http
HTTP/1.1 410 Gone
Content-Type: application/json

{"error":{"code":"RESYNC_REQUIRED","message":"cursor too old"}}
```

- 判定条件：`cursor > 0` 且该用户当前最小保留 `seq` 比 `cursor + 1` 还大；
- `cursor=0` 表示从未同步，**永不返回 410**，直接从头拉剩余变更。

### 14.2 客户端处理（不是重试）

| 分支 | 触发 | 客户端动作 | 是否指数退避 |
| --- | --- | --- | --- |
| `RESYNC` | 410 + `RESYNC_REQUIRED` | 清空本地游标 → 立刻用 `cursor=0` 全量重拉**一次**；`pending` 设备/读数不删除，随后重新上传；状态记录 `resyncedAt`，界面提示「云端变更记录已过期，已重新全量同步」 | 否（终态分支，只处理一次） |
| `AUTH` | 401 / 403 / `UNAUTHORIZED` | 暂停同步，等用户确认重登，文案「登录已失效」 | 否 |
| `BUSY` | 503 / `TIMEOUT`（查询超时） | 保留游标与 `pending`，文案「服务端繁忙，稍后重试」 | 是（WorkManager 指数退避） |
| `CONFLICT` | 409 / `IDEMPOTENCY_CONFLICT` | 记录冲突并展示 | 否 |

实现位置：

- [`ApiErrors.kt`](file:///Users/platojobs/Desktop/GitHub/platojobs/PKotlinApp/app/src/main/java/com/platojobs/pkotlinapp/data/remote/ApiErrors.kt)：错误码常量、读取 410/503 响应体、HTTP 异常 → 领域异常；
- [`SyncEngine.kt`](file:///Users/platojobs/Desktop/GitHub/platojobs/PKotlinApp/app/src/main/java/com/platojobs/pkotlinapp/domain/sync/SyncEngine.kt)：捕获 `CursorExpiredException` → 游标置空 → `pull("0")` 一次，并回调 `onCursorExpired`；
- [`SyncManager.kt`](file:///Users/platojobs/Desktop/GitHub/platojobs/PKotlinApp/app/src/main/java/com/platojobs/pkotlinapp/data/sync/SyncManager.kt)：冷启动重同步后立即补传 pending 读数（失败不影响首屏）；
- [`SyncPrefs.kt`](file:///Users/platojobs/Desktop/GitHub/platojobs/PKotlinApp/app/src/main/java/com/platojobs/pkotlinapp/data/sync/SyncPrefs.kt)：`recordResync()` 持久化 `resyncedAt`，「我的」展示提示，不静默。

合并保护：全量重拉应用服务端墓碑前，如果本地同 `externalId` 记录是 `PENDING` 且 `updatedAt` 更新，则保留本地版本；`pending` 读数全程不参与删除。

### 14.3 其它新增契约

- **会话到期（180 天 TTL）**：`/auth/anonymous` 与 `/auth/pairing-code/claim` 返回 `expiresAt`；登录/接管时随 token 保存，「我的」只读展示「会话到期：YYYY-MM-DD（只读）」。401 仍走既有重登流程，文案「登录已失效」。
- **列表上限**：readings 500、export 5000、changes 500。客户端读数分页固定 100、导出按 `EXPORT_MAX=5000` 分片、changes 显式传 `limit=500`，均在超限前收敛（`ApiLimits`）。
- **错误码映射补齐**：`RESYNC_REQUIRED` → `RESYNC`、`TIMEOUT` → `BUSY`、`IDEMPOTENCY_CONFLICT` → `CONFLICT`，见 `SyncErrorMappingTest`。

## 15. 真存储契约联调

`scripts/e2e-postgres.sh` 一条命令完成：起栈 → seed → 跑契约套件 → presence 三态 → 410 分支 → 归属增量 → 停栈。后端同样固定在 `v0.30.0`。

```bash
./scripts/e2e-postgres.sh
```

流程：

1. `PJGoIoT/scripts/stack-for-e2e.sh` 起 `postgres:16-alpine`、迁移到最新、以 `STORE=postgres` 启动 API；
2. `scripts/seed-for-e2e.sh` 写入真实 seed 关联设备与 24 条读数，并从 API 读回校验；
3. `:app:e2ePostgres` 与 fixture 共用用例，另加 Postgres 专属断言：`expiresAt`、push、changes、limit 边界、series/metrics、注销 401、家庭与结构同步链路；
4. presence 三态真实派生：push 后 `online` → SQL 把 `last_seen_at` 回拨 20 分钟 → `offline`（`lastSeenAt` 保留）→ 从未上报 `unknown`（`lastSeenAt` 为 null）；
5. 410 分支：把用户最老结构变更的 `server_ts` 改到 100 天前 → 跑 `cmd/cleanup` → 旧游标返回 `410 RESYNC_REQUIRED`，`cursor=0` 拉回剩余变更；
6. 无论成败都停栈；失败时 `api.log` 复制到 `E2E_LOG_DIR` 供 CI artifact。

CI 的 `e2e-postgres` job 跑同一脚本，日志与报告见 <https://github.com/platojobs/PKotlinApp/actions/workflows/android.yml>。

## 16. 界面截图

截图都在 `docs/screenshots/`，按版本分目录；全部来自 Android 模拟器 + 本机 `PJGoIoT` 真 Postgres 后端 + `scripts/seed-screenshots.py` 造的演示数据，不是设计稿或拼图。

- `docs/screenshots/*.png`：首页、设备详情、场景、产品、市场、我的、家庭、房间、扫描日志、会话、反馈，以及 200% 字号两张；
- `docs/screenshots/verify-v0.32.*`：布局与字号走查的原始截图；
- `docs/screenshots/play/`：6 张 1080×1920 商店图与 Feature Graphic，由 `scripts/make-store-screenshots.py` 基于真实截图排版。

商店图只加标题与底框，不改界面内容；标题只描述图中真实可见的元素。演示数据与构造脚本见 `scripts/seed-screenshots.py`、`scripts/seed-local-db.py`。

版本记录见 [`docs/releasenotes.md`](docs/releasenotes.md)。
