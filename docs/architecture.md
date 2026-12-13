# 架构说明

本文描述项目的技术栈、模块划分、数据流与安全边界，面向希望参与开发或审阅实现的读者。

公开文档只做架构级说明，不包含接口地址、请求头、签名算法或官方客户端反编译内容。

## 技术栈

| 领域 | 选型 |
| --- | --- |
| 语言 | Kotlin 2.5.0 |
| 构建 | AGP 9.5.1、Gradle Wrapper、JDK 21、compileSdk 37.2、targetSdk 37 |
| UI | Jetpack Compose（BOM 2026.11.01）、Miuix 0.9.5-rc04 |
| 网络 | OkHttp 4.12.0、Retrofit 2.11.0、kotlinx.serialization 1.9.0 |
| 异步 | Kotlin Coroutines 1.10.2 |
| 本地存储 | DataStore Preferences 1.3.0、SQLite |
| 扫码 | CameraX 1.6.2、ZXing 3.5.4 |
| 图片 | Coil 3.6.3（头像加载） |
| 支付 | 支付宝 SDK 15.8.35（仅通用小票充值，闭源 AAR） |
| 平台能力 | NFC、LocationManager、前台服务、Android Keystore |

## 模块划分

项目只有一个 `:app` 模块，按职责分包：

| 包 | 职责 |
| --- | --- |
| `AppGraph` | 手动依赖注入，创建网络、存储、仓库与控制器 |
| `AppController` | 应用级状态：免责声明、登录态、多账号切换、消息 |
| `account` | 多账号加密存储、登录/切换/删除、资料与资产仓库、资产快照 |
| `auth` | 登录/添加账号/重新登录界面，可复用的免责声明内容 |
| `scan` | 相机预览、二维码解码、相册识别、扫描状态机、待机与相机启动开关、套餐预取、扫码页问候与更新提示 |
| `device` | 二维码/标签解析、设备探测、套餐缓存、支付通道选择 |
| `confirm` | 确认页状态、套餐缓存优先加载、定位状态、解锁流程 |
| `water` | 接水会话、阶段状态、结算决策与持久化、用量水量换算与用时/平均流速纯策略 |
| `service` | 前台同步服务与通知渠道（含碰一下提示通知与结算后自动清理） |
| `history` | SQLite 历史、账单匹配与缓存、搜索/筛选/统计纯策略（含可换算总水量与合计平均流速）、按账号隔离、详情、删除，以及 CSV 导出与导入 |
| `points` | 积分页、签到/任务仓库、任务分类器（标准/刷积分）、自动运行状态机、按账号运行记录与解锁前积分抵扣资格检查 |
| `ticket` | 通用小票充值：SKU/订单/渠道仓库、待支付订单、支付宝网关、充值状态机与页面；小票退款申请与支付宝账号/实名提交 |
| `storage` | DataStore 配置、设置、免责声明、账号数据与套餐缓存 |
| `net` | Retrofit 接口、请求签名、会话失效识别、错误映射、调试日志 |
| `nfc` | NDEF 解析、标签绑定、本地映射、管理页与系统 NFC 状态检测、碰一下中继与待确认暂存 |
| `hook` | 内置 LSPosed（libxposed API 102）入口：在系统 NFC 进程内按作用域改写「碰一下」标签的 AAR 目标，异常一律回退原生分发 |
| `location` | 定位权限、内存缓存、并发读取与扫码页预热 |
| `settings` | 设置页、账号资产卡片、账号切换、水量换算弹窗、小票明细与退款申请页面 |
| `about` | 关于页、OS3 流体背景（API 33+ AGSL，低版本纯色）、开发者卡片、许可/隐私弹窗与更新状态入口 |
| `ui` | 根导航、主题、通用组件与格式化 |
| `update` | GitHub Releases 更新检查、版本比较与 Release 正文纯文本转换 |
| `diagnostics` | 持久化诊断事件、接水 7 段 trace、崩溃记录、筛选/统计/导出与诊断设置 |
| `debug` | 隐藏诊断页与 Debug 专属工具 |

## 数据流

```mermaid
flowchart LR
    A[扫码 / 相册 / NFC / 手动输入] --> B[解析设备标识]
    B --> C[探测设备与套餐]
    C --> D[确认页: 套餐/支付通道优先，定位并行]
    D --> E[解锁并创建会话]
    E --> F[使用中页面]
    F --> G[前台同步服务]
    G --> H[设备结算与支付状态]
    H --> I[本地历史（带账号归属）]
    I --> J[账单匹配：只读订单详情 + 小票流水]
    J --> K[账单与优惠缓存到 SQLite]

    L[登录 / 添加账号] --> M[账号保险库]
    M --> N[切换账号]
    N --> A
    M --> O[设置页账号卡片]
    O --> P[账号资料 + 余额 + 小票]
    O --> Q[通用小票充值]
    Q --> R[创建官方虚拟订单]
    R --> S[支付宝 SDK 支付]
    S --> T[服务端订单状态核验]
    T --> P
```

关键点：

1. 扫描结果先解析为设备标识，再向官方服务探测设备详情。
2. 设备解析成功后后台预取套餐与支付通道；确认页优先展示本机缓存并在后台刷新，套餐与定位并行获取，套餐就绪即可浏览，定位就绪后才能解锁。确认页就绪后会后台预绑定当前支付通道，点击“开始使用”时只在通道变化或预绑定失败时补绑；解锁成功后先发布状态，再把确认设备记录异步落盘。设备就绪轮询由“解锁加速”设置控制：默认“保守”在前 2 秒按 250ms、之后回落到 1s；“不启用”恢复 1.13.1 之前的点击时绑定 + 同步保存 + 固定 1s；“激进”前 3 秒按 100ms、之后 250ms，点击时若预绑定仍在途则不等待；“丧心病狂”在此基础上并行探测 `machine/device_is_start`，前 3 秒按 50ms、之后 100ms。15 秒总超时不变，激进/丧心病狂的预绑定失败会在后台补绑一次。解锁请求成功后会先把待对账记录落盘；若等到超时，改用只读的 `msgSync` 与 `machine/device_is_start` 核对这笔订单是否已让设备启动，接管成功则复用原订单进入接水，未确认时拦住同设备的重复解锁。
3. 套餐与支付方式按“设备 + 当前账号 `localId`”缓存 7 天，最多 50 条；命中先展示旧数据并后台刷新，刷新结果不改变当前确认页，避免价格与选中项跳变；解锁报错时清空该设备缓存。
4. 解锁成功后写入本地会话，并启动 `WaterSyncService`；会话记录创建时的账号 `localId`。
5. 前台服务轮询设备状态，触发结束、结算和支付查询。
6. 会话阶段与最终结果（含结算结束时间）写入 SQLite，按账号隔离；历史页据此展示用时、平均流速与统计。
7. 历史页在读取本地记录后，对最近 90 天的记录按结算订单号读取只读账单；账单匹配到的优惠、实付和通用小票信息随记录缓存。更早的记录在打开详情或下拉刷新时按需请求。
8. 账单实付采用官方“实付款”口径；小票抵扣作为优惠明细展示，不重复从实付扣减。小票流水按订单号补充店铺、点数与本金/赠送；流水缺失时以账单抵扣为准并标注。
9. 账单同步有并发与批量上限；失败保留旧账单，未匹配不会用本地用量冒充金额。应用重启时，如果存在进行中的会话，会恢复前台服务。
10. 设置页的账号卡片独立加载资料与资产；失败时保留上次快照。
11. 通用小票充值从小票店铺或流水页进入：加载面额与店铺可用支付渠道，创建官方虚拟订单后调用支付宝 SDK；客户端不自行签名支付串，也不把 `9000` 当作最终成功，必须通过服务端订单状态或订单详情确认。
12. 小票退款只在店铺返回 `isAllowRefund != 0` 且没有处理中退款时展示；用户填写支付宝账号（手机号）与实名姓名后提交官方退款接口，金额、审核与到账由服务端计算。需上传材料的店铺会提示改用官方 App。
13. 碰一下冷启动链路见下节：系统 NFC 分发器把 AAR 目标改写为本 App 后，由无界面中继 Activity 按三态分流；App 未运行时也能在超级岛里先给出「待确认」，已确认设备可在岛上确认或直接开锁，未确认设备点按后回到设备页。

## 碰一下接管（需 LSPosed）

「碰一下」标签是支付宝的只读 NFC 标签（URI + AAR 两条 NDEF 记录）。系统 NFC 分发器会按 AAR 把标签固定分发给支付宝，普通应用无法改写，因此接管能力以内置 LSPosed 模块实现：

- 模块元数据位于 `META-INF/xposed`（`java_init.list`、`module.prop`、`scope.list`），scope 仅 `com.android.nfc`；主 Hook 在系统 NFC 进程内改写 AAR 目标包名，失败或本 App 不可解析时原样返回，保持支付宝原生行为。
- 接管是否生效由三态设置决定（仅通知 / 直达设备页 / 关闭），设置值经 Remote Preferences 共享给 Hook 进程；键缺失默认接管，读取异常按关闭处理。
- `NfcRelayActivity` 是无界面中继：解析 NDEF 中的首条 URI 与标签 ID，直达模式转交主界面；仅通知模式在登录态且无活跃会话、无未过期待确认时先发「识别中」通知（4101）再经 `HeadlessUnlockController.prepare` 解析设备并查 `confirmed_devices`，解析失败或标签未绑定时取消该通知并回退设备页；已确认且开启「碰一下直接开锁」时启动 `HeadlessUnlockService` 直接解锁，已确认未开启时取消识别通知并改发带「确认开锁」按钮的超级岛（4102），未确认时发仅提示的超级岛；接水会话活跃或待确认未过期时重复碰一下全部忽略。暂存解析结果 10 分钟 TTL，随后立即结束。
- `HeadlessUnlockController` 复用 `ConfirmController` 状态机做无头解锁：套餐与通道按确认记录自动选择，等定位就绪后触发解锁，成功即交接 `WaterSessionManager`；定位失败、缺权限、待核对回退打开 App，设备故障等失败在岛上展示终态。`HeadlessUnlockService` 是 dataSync 前台服务，承接岛上按钮（通知 action 启动前台服务有后台豁免），解锁全程保活：启动时取消 4102 并以 4101 起前台通知，同时补发一次 `notify` 让超级岛即时出现；解析出设备后更新设备名，解锁成功后以 `STOP_FOREGROUND_DETACH` 交接同 ID 通知给 `WaterSyncService`，失败时在 4101 上发 15 秒终态。识别、解锁、取水、结算、终态全程复用 4101 与 `water_session` 渠道，取水进度按阶段变化或 3 秒间隔节流刷新。
- 提示通知与取水进度通知都请求 promoted ongoing（AOSP 实时更新）；HyperOS 4 可直接显示在超级岛，短文本只包含阶段、时长与用量，不含 SN、余额或设备信息。焦点通知协议可用时，`XiaomiFocus` 按阶段附加官方 `param_v2` 模板：待确认 OS3 模板16/OS2 模板12（按钮组件），进行中 OS3 模板22/OS2 模板6（进度组件），摘要态大岛模板5 与小岛图标组合承载阶段进度；进度按解锁→出水→结算三节点跳跃，水量只做文本。ongoing+promoted 会被 HyperOS 路由到 AOSP 实时活动并压过官方卡片，因此官方模板可用且未开启「回退 AOSP 实时活动」时通知不设 ongoing/promoted；`islandFirstFloat` 让通知首次出现即展开，`enableFloat` 恒为 `false`，后续更新不再反复弹出展开态。构造失败或未授权不影响普通通知；官方模板需小米接入资格，未获资格时可用 HyperCeiler 等模块解除白名单，否则系统按摘要态/普通通知展示。通知不可用时退回直接打开设备页。
- 待确认暂存在消费、模式切换、登出（登录态失效）与过期时清除；点按通知走与前台碰一碰相同的冲突规则（会话中/确认页/账号页忽略）。

约束：需要 root + LSPosed 并在管理器里勾选本模块、scope 勾选系统 NFC；更新 APK 后需重启 NFC 进程或手机才会加载新 Hook。未启用模块时三态设置不生效，原生支付宝分发不受影响。

## 状态管理

- 页面状态以 `StateFlow` 和 Compose `State` 为主，控制器不直接持有 Activity。
- `AppGraph` 在 `Application` 中创建，作为轻量手动 DI 容器。
- `AppController` 维护应用级登录态与登录目标（首次登录、添加账号、失效重登）。
- `AssetController` 监听当前账号 `localId`，加载资料/余额/小票并维护资产快照；按 `localId` 去重，避免资料刷新触发循环请求。
- `HistoryController` 管理当前账号的历史读取、90 天账单批量同步、单条按需同步、缓存与重试状态，以及不持久化的筛选条件；它不创建、取消或支付订单。设置页导入成功后调用 `refresh`，复用同一套账单匹配流程。
- `TicketRechargeController` 是应用级充值状态机：加载面额/渠道、创建订单、准备支付、等待支付宝、核验结果；使用账号代次与 `localId` 丢弃旧请求，未知结果只允许重新查询，不自动重付。支付串只存在于控制器内存，不进入 UI 状态或本地存储。
- `HistoryFilter` 是不依赖 Android 的纯筛选策略：时间窗口、设备/状态/小票/金额条件和搜索都在这一层组合。`HistorySummary` 在筛选后的可见列表上计算原价合计、纯数字用量、可换算总水量、平均单价、用时覆盖与合计平均流速，并给出各项覆盖率；平均单价分别按用量口径和水量口径统计，平均流速按各自有结算结束时间的记录合计用时计算。`HistoryUiState.records` 始终保存完整记录，`HistoryScreen` 派生可见列表和统计卡；账单同步、重试、删除与 CSV 仍使用完整列表。
- `WaterConversion` 是不依赖 Android 的全局换算策略：解析纯数字用量与带 L/mL 的水量，在展示时换算为 mL 和杯数。历史、接水页和通知共用同一套格式化逻辑；设置修改后不写回历史记录，而是由 UI 即时重算。未配置换算时不改变任何原有展示。`UsagePace` 同样是不依赖 Android 的纯策略：用 `startedAt`/`endedAt` 与用量换算本次用时、每秒平均用量和每秒平均 mL，并统一 0.1 秒计时与最多 1 位小数的均速格式；缺少可信结束时间的记录不参与平均。
- `WaterSessionManager` 维护当前会话，并负责启动/结束前台服务。
- `Diagnostics` 是应用级诊断 facade：所有构建默认记录关键事件；`ScanController`、`ConfirmController`、`WaterSyncService` 与网络拦截器通过 `DiagSink` 写入同一 trace。`DiagWriter` 单协程异步落盘并维护内存列表，`DiagStore` 按天 NDJSON 存储、按天数与总字节清理，`DiagnosticsController` 提供筛选、统计、导出与设置给诊断页。
- 会话阶段、支付结果和错误信息集中保存在 `WaterSession`，避免多个页面各自推断。
- 接水状态、结束请求、建结算单及支付查询共享自接水开始计的 3 分钟上限；同一设备启动周期使用单调经过时间，跨启动恢复仅使用非负墙钟年龄，缺少启动基准或墙钟倒退时保守进入支付未知。2 分钟时仍未完成设备结束则先按原订单只读核账，必要时对支持的设备自动发送一次结束请求。重启沿用已保存的起点和已发请求标记，不重复提交结束或结算。
- 结算响应提供订单 ID 时优先通过只读详情按 ID 核账，并校验响应 ID；订单号详情必须返回相同订单号。到达 3 分钟仍未知时，停止本地等待并保留待核对历史，释放扫码入口，不视为服务端关单。没有确认设备结束时间的超时记录不参与平均流速统计。

## 多账号与资产

### 账号保险库

- `AccountStore` 在现有 DataStore 中保存一个 JSON 账号列表和当前 `active_account_id`。
- 每个账号包含本地 `localId`、服务端 `serverId`、昵称/别名、头像 URL、脱敏手机号、加密手机号、加密 token、失效标记与最近使用时间。
- token 与完整手机号使用 AndroidKeyStore 的 AES-GCM 密钥分别加密；`localId` 是历史与资产快照的主键。
- 旧版本的单 token 会在首次启动时原子迁移为一条待同步账号；同步资料后补全昵称、头像与手机号。
- 添加账号时按手机号/服务端用户 ID 合并，避免同一账号重复保存；合并时迁移历史记录。
- 会话失效只标记账号并清空内存 token，不自动删除 token 密文；用户可重新登录或删除账号。
- 删除账号会同时删除该账号的资产快照、接水历史与待确认充值订单。

### 资产加载

- 资料与余额并行加载；余额点数大于 0 时再分页拉取按店铺的小票列表。
- 通用小票按 `localId` 保存最近一次成功快照；刷新失败时继续显示旧快照。
- 小票明细页按店铺展示总额/本金/赠送；点击店铺进入流水页并分页加载，`type==100` 显示为正，其他显示为负。
- 头像使用 Coil 3 加载，使用独立的普通 OkHttp 客户端，不携带登录 token 或签名头。

### 账号切换限制

- 接水会话处于进行中（使用中/结束中/结算中）时，拒绝切换、删除或退出账号。
- 切换账号会重置扫码状态；正在进行的网络刷新按代次/账号校验，旧结果不会写入新账号。
- 会话失效回调会比对“请求实际使用的 token”与当前 token，避免旧请求误伤刚切换的账号。

## 本地存储

| 数据 | 位置 | 说明 |
| --- | --- | --- |
| 账号 token（可多个） | DataStore + Android Keystore | 每个账号单独 AES-GCM 加密，密钥不出 Keystore |
| 账号资料 | DataStore | `localId`、服务端 ID、昵称/别名、头像 URL、脱敏手机号、加密完整手机号、失效标记 |
| 当前账号 | DataStore | `active_account_id`，决定请求使用的 token 与历史归属 |
| 资产快照 | DataStore | 每个账号一份资料/余额/小票汇总，刷新失败时兜底 |
| 待确认充值订单 | DataStore | 按账号 `localId` 保存店铺、订单号、金额、点数与创建时间，2 小时后过期；不含支付宝支付串、token 或支付结果原文 |
| 主题、UI 风格、动态取色、悬浮底栏、液态玻璃、演练模式、一键解锁、跳过设备信息、解锁加速、资产隐藏、水量换算 | DataStore Preferences | 本机设置；水量换算全局生效，清除后恢复原始用量 |
| 当前接水会话 | DataStore Preferences | JSON 序列化，带创建时的账号 `localId`，供前台服务恢复 |
| 待对账解锁记录 | DataStore Preferences | 单条 JSON：订单号、`msgId`、商品/套餐 ID、设备名、支付方式、创建时间与探测次数；超过 10 分钟即删除，启动应用与进入确认页时各检查一次；不含 imei/SN、坐标或 token；设备级，不随删除账号清除 |
| 套餐与支付方式缓存 | DataStore Preferences（独立 `plan_cache` 文件） | 按设备与账号 `localId` 缓存；最长 7 天、最多 50 条，超出淘汰最旧；命中先展示、后台刷新 |
| NFC 标签映射 | DataStore Preferences | 标签 ID → SN、设备名、商品 ID |
| 碰一下待确认暂存 | DataStore Preferences | 单条 JSON：NDEF 原始 URL 与解析字段、标签 ID、保存时间；10 分钟过期，消费/切换模式/退出登录时删除 |
| 接水历史与账单缓存 | SQLite `pangguai_history.db` | 订单号、金额、阶段、错误、开始时间与结算结束时间、`account_id`，以及账单原价/优惠/实付、店铺/设备、小票抵扣与同步时间；账单 JSON 与记录同生命周期 |
| 调试请求日志 | 内存 | 仅 Debug，最多 100 条，退出进程即丢失；响应中的 token/手机号/姓名/证件号/头像地址会脱敏 |
| 解锁耗时 | 内存 | Debug 最多 20 条；诊断日志中的解锁阶段随 trace 持久化 |
| 诊断事件与接水 trace | `filesDir/diagnostics/{events,traces,crashes}/YYYY-MM-DD.ndjson` | 默认保留 7 天、上限 10 MB；按天写入，读取时按 traceId 取最新；日志开关关闭后停止写入，清空或删除账号时删除 |
| 诊断导出缓存 | `cacheDir/diagnostics/exports/` | 单 ZIP（TXT+JSON+README），最多 5 个 |

`allowBackup=false`，系统备份不会带走 token、历史或映射。卸载应用会删除本地数据。账号合并时历史记录会迁移到合并后的 `localId`；删除账号会删除该账号的历史与资产快照。主动退出并选择保留记录时，账号条目会清除 token 并标记为已退出，历史继续保留；重新登录同一手机号会沿用原 `localId`。CSV 导入在同一事务内按订单号去重写入当前账号，导入不完整或无效的行会跳过并计数。

## 网络与安全边界

- 网络层统一通过 OkHttp 拦截器附加登录态与设备信息，并对需要风控的请求计算签名。
- 构建所需的 API 凭据由 `secrets.properties` 或 CI Secret 注入 `BuildConfig`，不进入源码仓库。
- token 与完整手机号使用 Android Keystore 中的 AES-GCM 密钥加密；账号列表只保存密文与脱敏手机号。
- 设备标识使用本机 Android ID 的哈希，不读取 OAID。
- 会话失效由统一响应拦截器识别：仅当请求实际使用的 token 等于当前 token 时，才把对应账号标记为失效并回到登录流程；登录/验证码请求被排除。
- 头像加载使用独立的普通 OkHttp 客户端，不附加登录态或签名头；图片请求只会访问资料中返回的头像地址。
- 更新检查使用另一个独立的普通 OkHttp 客户端访问 GitHub Releases API，不附加登录态、设备信息或官方请求签名；只在进入主界面后检查一次，失败保持静默。
- 应用不集成广告、统计或推送 SDK；业务请求只用于官方服务，头像请求用于资料中的图片地址。
- 历史页的账单匹配只读取订单与通用小票流水，不创建、取消或支付订单；账单缓存随历史记录按账号隔离，删除记录、清空历史或删除账号时一并删除。
- 通用小票充值会创建官方虚拟订单、读取支付渠道并调起支付宝 SDK；客户端只透传服务端生成的支付串，不保存或打印完整 `orderInfo`，也不使用客户端密钥签名支付。支付成功以服务端订单状态为准。
- 支付宝 SDK 为闭源 AAR，仅在用户主动充值时拉起；支付过程由支付宝 App 或 SDK H5 页面处理，本应用不采集银行卡、支付密码或支付宝账号。
- 所有构建都会把网络请求的 method/path/status/耗时与脱敏响应预览写入诊断日志，不保存请求体、请求头与查询参数；完整 cURL 视图只在 Debug/诊断构建的内存中保留。
- 诊断日志只保存在本机，不自动上传；响应中的 token/手机号/证件号/定位/SN/IMEI 等字段会脱敏，非 JSON 响应不保存原文。诊断包导出前会提示可能包含设备名称、订单号与响应片段。
- 定位在扫码页已授权时静默预热，确认与下单流程读取风控参数；坐标仅在本机内存缓存 5 分钟，不写入磁盘、不保存位置历史。

## 构建类型

- `debug`：可调试、debug 签名，记录 Debug 级诊断事件与完整 cURL 视图，演练模式默认开启。
- `release`：R8 + 资源压缩，正式签名；默认记录 Info+ 关键事件与 4 KB 响应预览。
- `diagnostic`：由 release 派生，R8 + 资源压缩 + 正式签名 + 同包名/同 versionCode；`versionName` 加 `-diagnostic`，应用名显示“（诊断）”；记录 Debug 级事件与 16 KB 响应预览，但不开放 token 导入、演练模式默认关闭。`initWith(release)` 不会复制 `isShrinkResources`，构建脚本显式设置。
- 三个构建都包含 `META-INF/xposed` 模块元数据；R8 会按混淆结果改写入口类清单，入口类保留无参构造。模块与 App 同包名，安装后在 LSPosed 管理器中可见。

## 非目标

以下内容不在当前范围内：

- BLE 设备解锁。
- 绕过定位、实名或风控校验。
- 自动补缴、自动重试支付或代扣。
- 修改账号资料、上传头像、绑定或换绑手机号。
- 小票退款需上传材料的店铺（应用内只提交无需材料的退款申请）。
- 社交、会员、广告与推送运营。
- 公开官方接口、签名算法或反编译材料。

## 关于页流体背景

- 仅 Android 13（API 33）及以上使用 AGSL RuntimeShader 绘制 OS3 流体头部；Android 12 使用纯色 surface，不创建 shader。
- 效果限制在头部区域，约 30fps；应用退到后台、滚出头部或系统关闭动画时暂停，避免持续 GPU 开销。
- 着色器与浅/深配色改编自 compose-miuix-ui（Apache-2.0）；构造失败时回退为纯色。

## UI 风格与液态玻璃

- `UiStyle`（`ui/theme/UiStyle.kt`）分默认 / HyperOS 3 / HyperOS 4；「默认」在每次进程启动时实时判定：品牌属 Xiaomi/Redmi/POCO 且 `ro.mi.os.version.name` 以 OS4 开头指向 HyperOS 4，其余一律 HyperOS 3，判定结果不持久化。
- HyperOS 3 使用 Miuix 普通组件；HyperOS 4 把顶栏（`GlassTopAppBar`）、悬浮底栏（`GlassNavigationBar`）与全部 Overlay 弹层换成 Glass 表面。贴底 `NavigationBar`、页面内容卡片与关于页 OS3 流体背景不随风格变化；`WindowBottomSheet`（更新提示）无 Glass 表面槽，保持普通窗口。
- OS4 顶栏启用 `progressiveBlur`（32dp 渐进模糊 + scrim 渐变带，强度跟随滚动折叠进度）；无滚动源的页面静止时不画渐变带，滚动/过冲时才浮现，避免遮罩压住首行内容；Android 13 以下自动回退固定渐变带。
- OS4 悬浮底栏放在 `bottomBar` 槽：胶囊以 `padding(horizontal = 24.dp)` + `widthIn(max = ContentPaddingHorizontal×2 + 80.dp×tab 数)` 约束宽度并居中（组件内部 `fillMaxWidth`，不约束会铺满全宽）；胶囊外裹全宽 17 档 smootherstep 渐变过渡带（`BottomBarBandDefaults`，透明 → surface 0.9），带高 = 胶囊实测高 + `max(20dp, 导航 inset+4dp)` 底距 + 16dp 上溢，底缘盖到屏幕最底缘含手势区；带容器自管水平 cutout insets，胶囊 `defaultWindowInsetsPadding = false`。扫码页不画过渡带（胶囊保留），贴底底栏模式无带；OS3 悬浮胶囊仍在 `floatingToolbar` 槽。
- 接水记录筛选头（搜索框 + 筛选按钮）为列表首项，随内容滚动、不再固定顶端；水平间距由列表 `contentPadding` 提供。
- 「液态玻璃」开关只依赖悬浮底栏、与风格独立：OS3 下给普通悬浮胶囊加 `textureBlur` 背景采样，OS4 下控制 `GlassNavigationBar` 是否传 `backdrop`（不传则回退 `surfaceContainer` 纯色）。模糊需要 Android 13+（RuntimeShader），低版本自动回退不透明填充；清单以 `tools:overrideLibrary` 放行 miuix-blur 的 minSdk 33。
- 背景录制层在 `PangguaiRoot`：`rememberLayerBackdrop(backgroundColor = surface)` + 内容 Box 上的 `Modifier.layerBackdrop`，仅在有采样方（OS4 风格或悬浮底栏开玻璃）时挂载；Glass 表面、渐变过渡带、弹层宿主与遮罩都在录制层之外，避免自采样。经 `LocalUiStyle`/`LocalBackdrop` 下发到各页面。
- 弹层家族用 `rememberGlassPopup(show)` 在打开时锁定，风格切换待下次打开生效，避免出场动画中途换族；下拉偏好经 `AppDropdownPreference` 按风格选用普通/Glass 组件。
- 已知边界：扫码页相机预览是 SurfaceView，不进录制层，玻璃表面在扫码页采样到的是页面底色而非实时画面；弹层采样不含顶栏/底栏（它们在录制层外的 Scaffold 槽位）。

## 系统栏与弹层 insets

- 主窗口经 `enableEdgeToEdge()` 全面屏绘制，主题状态栏/导航栏透明；手势小白条始终可见，应用背景延伸到其后方，内容不得被小白条遮挡。
- Miuix 的 `Scaffold`、`TopAppBar`、`GlassTopAppBar`、`NavigationBar`、`FloatingNavigationBar`、`GlassNavigationBar`、`OverlayDialog` 自带系统栏 insets 处理，不要重复叠加。例外：OS4 悬浮胶囊设 `defaultWindowInsetsPadding = false`，底部与水平 insets 改由渐变过渡带容器承担。
- Miuix 0.9.5-rc04 的 `OverlayBottomSheet`/`WindowBottomSheet` 的 `defaultWindowInsetsPadding` 只应用 `imePadding()` 并消费 ime insets，不含导航栏；弹层内容不要再叠 `imePadding()`，叠了也恒为 0。
- 弹层内容底部留白统一用 `Modifier.sheetBottomGap()`，取导航栏 insets 与 16dp 保底间距的较大值：键盘关闭时避开手势小白条，键盘打开后导航栏 insets 不再提供底部留白，由保底间距维持按钮与键盘的距离。只写 `navigationBarsPadding()` 会在开键盘时贴底，完全移除则会在关键盘时压到小白条下。
- MainActivity 显式声明 `android:windowSoftInputMode="adjustResize"`：edge-to-edge 下不缩窗、只走 insets 分发。默认 adjustUnspecified 会让系统对 Compose 窗口选择 pan，窗口位移与 ime insets 叠加，造成弹层悬空在键盘上方、背后页面错位。
- 自定义 `BottomActionBar` 同样自行 `navigationBarsPadding()`，且背景绘制在 padding 之前，使背景延伸到小白条后方。
- 扫码、登录、免责、关于页自管 insets，跳过 Scaffold 下发的 `innerPadding`，避免重复消费。
- 接水记录、积分、设置页在悬浮底栏模式下，以及 ROOT 增强、管理 NFC 标签、通用小票等无实体底栏的列表页，根内容区不应用底部 inset；该间距改为列表 `contentPadding`，让页面全高绘制到手势导航区后方，同时保证末项不被悬浮栏或小白条遮挡。OS4 悬浮模式取 `innerPadding.bottom`（含过渡带高），OS3 悬浮模式取胶囊实测高 + 4dp 槽距；扫码页 clearance 取胶囊组高度（OS4 含底距、OS3 含槽距）。普通实体底栏模式仍由根内容区统一避让。
- 顶部 inset 同样改入列表 `contentPadding`（接水记录、积分、设置、管理 NFC 标签、ROOT 增强、通用小票六个列表页）：根内容区不再应用顶部布局 padding，内容全高穿过顶栏，OS4 渐变带与渐进模糊才有可采样内容；`PullToRefresh` 指示器由其 `contentPadding` 顶距偏移。带固定子头的页面（诊断的 TabRow 与筛选芯片头）与非列表页保留顶部布局避让，无顶部过渡。

## 相关文档

- [构建指南](build.md)
- [调试指南](debug.md)
- [测试与验收](testing.md)
- [隐私说明](privacy.md)
