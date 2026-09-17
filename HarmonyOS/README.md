# AlarmClock / HarmonyOS

鸿蒙（HarmonyOS NEXT）版本，与 [`../Android`](../Android) 保持同样的功能设计。

> **当前状态：业务代码已实现，编译通过，已在模拟器上跑通。**
> 数据层、算法层、调度层、UI 均已按 `../Android` 的逻辑移植完成，共 17 个 ArkTS 文件、约 2900 行。
> 在 DevEco Studio 26.0.0.821 / HarmonyOS SDK 26.0.0 (API 26) 下 `hvigorw clean assembleHap` **构建成功**。
>
> **模拟器实测（HarmonyOS 7.0.0.106 / API 26 / phone_all_x86）**：应用正常启动无崩溃，
> 主页/编辑页/设置页渲染正确，RDB 建表与读写、节假日同步（拉取到 39 条）、
> 下次响铃时间计算（「明天 18:08」）均已验证。
>
> UI 已逐页与 `../Android` 的 Compose 实现对齐（含 Material3 基线色板、时间滚轮、侧滑删除、权限引导）。
>
> **但 `reminderAgentManager` 在本模拟器上拒绝注册提醒**，闹钟目前不会真的响 —— 见下方「未完成事项」。
> 签名已配置完成（自动签名，绑定模拟器 UDID），**签名后报错完全相同**，已排除「未签名」这条。

## 前置条件

| 依赖 | 说明 |
|---|---|
| DevEco Studio | 26.0.0 及以上（本工程按此版本校准） |
| HarmonyOS SDK | API 26（HarmonyOS 26.0.0），随 DevEco 一并安装 |
| Huawei 开发者账号 | 安装到真机时需要，用于申请调试签名 |

## 打开与构建

1. DevEco Studio → `File` → `Open` → 选择本 `HarmonyOS` 目录
2. 首次打开会提示 `Sync Now`，等待 hvigor 与依赖下载完成
3. 构建：`Build` → `Build Hap(s)/APP(s)`，或命令行 `hvigorw assembleHap`
4. 装到真机才需要签名：`File` → `Project Structure` → `Signing Configs` → 勾选
   **Automatically generate signature**。**这一步要求设备已连接**（调试证书要绑定设备 UDID），
   无设备时自动签名会失败，但上面的构建不受影响。

### 命令行构建

DevEco 的构建工具随 IDE 安装，不在 PATH 中，需要手动指定：

```bash
export NODE_HOME="/d/Program Files/Huawei/DevEco Studio/tools/node"
export PATH="$NODE_HOME:$PATH"
export DEVECO_SDK_HOME='D:\Program Files\Huawei\DevEco Studio\sdk'

"/d/Program Files/Huawei/DevEco Studio/tools/hvigor/bin/hvigorw.bat" assembleHap
```

产物：`entry/build/default/outputs/default/entry-default-unsigned.hap`

> **模拟器可以直接安装这个未签名产物**（`hdc install <path>` 即可，无需签名），
> 但未签名会导致提醒注册被拒，见「未完成事项」。真机必须签名后才能安装。

## 目录结构

```
HarmonyOS/
├── AppScope/                         # 应用级配置与资源
│   ├── app.json5                     # bundleName / 版本号 / 应用图标
│   └── resources/base/
│       ├── element/string.json       # 应用名
│       └── media/app_icon.png        # 占位图标
├── entry/                            # 主模块（相当于 Android 的 app/）
│   ├── build-profile.json5
│   ├── hvigorfile.ts
│   ├── oh-package.json5
│   ├── obfuscation-rules.txt
│   └── src/main/
│       ├── module.json5              # 模块配置、Ability、权限声明
│       ├── ets/
│       │   ├── entryability/
│       │   │   └── EntryAbility.ets  # UIAbility（≈ Activity），处理提醒回调 + 启动对账
│       │   ├── model/
│       │   │   ├── Alarm.ets         # 闹钟实体、字段拷贝、新建模板
│       │   │   └── RepeatConfig.ets  # 重复规则模型与 JSON 序列化
│       │   ├── data/
│       │   │   ├── AlarmDatabase.ets # RDB 建表与版本升级
│       │   │   ├── AlarmDao.ets      # 闹钟 CRUD
│       │   │   ├── HolidayDao.ets    # 节假日表读写
│       │   │   ├── HolidayRepository.ets  # 节假日 API 拉取 + 调休/轮班判断
│       │   │   └── ThemePreferences.ets   # 偏好设置（主题、上次同步时间）
│       │   ├── alarm/
│       │   │   ├── NextTrigger.ets   # 下次触发时间计算（纯算法）
│       │   │   ├── RepeatLabel.ets   # 重复规则文案
│       │   │   └── AlarmScheduler.ets # reminderAgentManager 注册/取消/重排
│       │   ├── viewmodel/
│       │   │   └── AlarmStore.ets    # 全局状态 + 增删改（≈ ViewModel）
│       │   ├── theme/Theme.ets       # 深色/浅色调色板
│       │   ├── util/DateUtil.ets     # 日期工具
│       │   └── pages/
│       │       ├── Index.ets         # 主页（≈ HomeScreen.kt）
│       │       ├── EditAlarm.ets     # 新增/编辑（≈ AddEditAlarmScreen.kt）
│       │       └── Settings.ets      # 设置（≈ SettingsScreen.kt）
│       └── resources/                # 多语言与图片资源
├── hvigor/hvigor-config.json5        # 构建工具版本
├── build-profile.json5               # 产品与模块配置
├── hvigorfile.ts
└── oh-package.json5
```

## 与 Android 侧的对应关系

| Android（`../Android`） | HarmonyOS | 说明 |
|---|---|---|
| `data/Alarm.kt` + Room Entity | `@ohos.data.relationalStore` + 接口定义 | RDB 就是 SQLite，建表语句可照搬 |
| `data/AlarmDao.kt` | RDB 的 `insert/update/delete/query` | Room 注解改为手写 SQL |
| `data/AlarmDatabase.kt` | `getRdbStore()` + `version` 升级回调 | 迁移逻辑一一对应 |
| `data/RepeatConfig.kt` | 同结构 ArkTS 类 | **纯逻辑，可完全照搬** |
| `alarm/AlarmScheduler.kt` 里的时间计算 | 独立算法模块 | **纯逻辑，可完全照搬**（节假日、调休、轮班、下次触发时间） |
| `alarm/AlarmScheduler.kt` 的 AlarmManager 部分 | `@ohos.reminderAgentManager` | **机制不同**，见下 |
| `alarm/AlarmService.kt` | 无对应（系统提醒托管响铃） | 见下 |
| `alarm/AlarmNotifications.kt` | `@ohos.notificationManager` + `ReminderRequest` | 提醒自带通知 |
| `alarm/AlarmSoundManager.kt` | 系统提醒自带铃声 | 渐响需自行拉起 UIAbility 播放 |
| `alarm/BootReceiver.kt` | 系统提醒开机自恢复 | 不需要 BOOT_COMPLETED |
| `data/HolidayRepository.kt` | `@ohos.net.http` | JSON 解析改用 `JSON.parse` |
| `util/ThemePreferences.kt` | `@ohos.data.preferences` | 接口几乎一致 |
| `ui/screen/*.kt`（Compose） | ArkUI 声明式组件 | 结构一一对应，语法不同 |
| `MainActivity.kt` + `AlarmClockApp.kt` | `entryability/EntryAbility.ets` + `@ohos.router` | 页面跳转用 router（已废弃但可用，见「未完成事项」） |
| `ui/viewmodel/AlarmViewModel.kt` | `viewmodel/AlarmStore.ets` | Flow → `AppStorage` 整体替换数组（ArkUI 对数组内部变更不敏感） |

## 关键设计（与 Android 的机制差异）

1. **重复规则分两条路走**（`alarm/AlarmScheduler.ets`）：
   - **纯按星期重复**的闹钟（「每天」「周一至周五」、自定义星期、`DAY_OF_WEEK` 条件）→
     直接注册系统原生的 `ReminderRequestAlarm` + `daysOfWeek`，由系统永久重复，**应用被杀也照常响**。
     判定在 `fixedWeekdays()`：所有条件都是 `DAY_OF_WEEK` 时取交集/并集，只要掺进一个节假日类条件
     就返回空数组、退回下一条路。
   - **依赖日历的规则**（工作日、节前 N 天、第 N 个工作日、轮班）→ 本地算出触发时间，
     注册**一次性**提醒。这里与 Android 有一处结构性差异，见下条。
2. **一次性提醒预排多次，而不是「响过再排下一次」**（`OCCURRENCE_SLOT_STRIDE` / `MAX_OCCURRENCES`）：
   Android 每次只挂一个 `AlarmManager` 闹钟，响的时候由 `BroadcastReceiver` 续下一个，逻辑闭环在应用内；
   鸿蒙的提醒交给系统托管，应用**只有在用户点通知时才会被拉起**（`wantAgent` → `EntryAbility.onNewWant`），
   所以「响过再排」会漏 —— 用户不去点，这条闹钟响一次就永远断了。
   因此非固定星期规则一次预排 5 次（`MAX_OCCURRENCES`，不可重复的只排 1 次），
   并在应用每次启动时由 `rescheduleAll()` 整体续期（幂等）。
   `rescheduleAfterFiring()` 仍然保留，用于点通知回来时提前补齐。
3. **提醒身份用 `notificationId` 反查**：`reminderAgentManager` 的 `reminderId` 由系统分配，
   不能自己指定。这里把 `notificationId` 当作身份标识 ——
   第 k 次响铃是 `alarm.id + k * 1000`，预提醒是 `alarm.id + 1000000`，
   取消时通过 `getAllValidReminders()` 反查出对应 `reminderId`。
   不需要给数据库加列，系统里有什么就是什么，不存在对不上的陈旧记录。
4. **响铃托管**：提醒注册到系统服务后，应用被杀也照常响铃，**不需要**前台服务常驻（这点比 Android 简单）。
   反过来 `AlarmService.kt` / `BootReceiver.kt` 在鸿蒙侧没有对应物，也不需要。
5. **权限**：`ohos.permission.PUBLISH_AGENT_REMINDER`（提醒代理）和 `ohos.permission.INTERNET`，
   均为 `system_grant`，安装即授予、不弹窗，声明位置在 `entry/src/main/module.json5`。
   通知权限另由 `notificationManager.requestEnableNotification()` 引导用户开启，主页会在未开启时显示红条；
   启动时若未授权会弹一次系统授权框，拒绝后不再重复弹，只保留红条（红条点击跳到
   `com.huawei.hmos.settings` 的应用通知设置页，对应 Android 的 `ACTION_APP_NOTIFICATION_SETTINGS`）。
6. **数据库表结构照搬 Room v7**：`alarms` / `holidays` 的 `CREATE TABLE` 语句、
   字段类型、默认值均与 `Android/app/schemas/*/7.json` 逐列一致；
   版本升级策略同样是「版本不匹配就删表重建」（对应 Android 的 `fallbackToDestructiveMigration()`）。
7. **排提醒失败不连累存盘**（`AlarmStore.trySchedule` / `tryCancel`）：数据库是这条闹钟的真相，
   注册失败只是「这次没排上」，下次启动的 `rescheduleAll()` 会补。反过来若让异常冒出去，
   用户点保存会看到页面卡在原处、刚改的内容全没了，而真正的原因（系统拒绝提醒）根本看不见。
   这与 `rescheduleAll()` 里「单条排不上不该拖垮其余的」是同一条原则。
8. **主题对齐 Material3 基线色板**（`theme/Theme.ets`）：色值取自 Compose Material3 1.3.1 的
   `ColorLightTokens` / `ColorDarkTokens`（即 `lightColorScheme()` / `darkColorScheme()` 的默认值），
   其中 primary 用 Android 侧显式覆盖的 `Purple40` / `Purple80` 副本以保证两边一致。
   Android 在 Android 12+ 上会改用壁纸动态取色，那套颜色随设备而变、没有固定值，
   这里对齐的是 `Color.kt` 那份固定基线。
   跨页生效靠 `@StorageLink(KEY_THEME) @Watch(...)` —— Android 侧主题状态提升到 `MainActivity` 后整棵树重组，
   ArkUI 用 AppStorage 达到同样效果。
9. **UI 细节上逐项对齐 Compose**，几处不得不绕开 ArkUI 自带组件的地方：
   - **时间滚轮**用两个 `TextPicker` + 中间的「:」，而不是 ArkUI 自带的 `TimePicker`
     —— 后者塞不进冒号，底色和文字档位也对不上 Android 的 `WheelPicker`
     （选中项强调色加粗、紧邻项正文色、更远项 25% 淡出，容器是圆角的 `surfaceContainerHighest`）。
   - **设置页的单选**自绘圆点，不用 `Radio`：ArkUI 的 `Radio.checked()` 在组件**首次构建**时不生效，
     初值恰好就是选中项时（比如默认的「跟随系统」）会一直显示成未选中；
     而且它画的是对勾，Material3 的 `RadioButton` 是实心圆点，两者对不上。
   - **文字透明度**用 `withAlpha()` 拼 `rgba()`，因为 ArkUI 的字体颜色不认带 alpha 的 Color 对象。
   - **字重写数值**：Android 的 `FontWeight.Light` 是 300，ArkUI 的 `FontWeight.Lighter` 不是同一个档位，
     主页那行 40sp 的时间要写 `.fontWeight(300)` 才等价；次要文案的 `FontWeight.Medium`(500) 则可以直接用。
10. **列表的 ForEach key 必须带上会变的内容**（`Index.ets` 的 `rowKey()`）：
    ArkUI 的 `ForEach` 在键值不变时**直接复用旧组件、不重跑 itemGenerator**，
    被复用的子树里那些**来自 item 参数**的绑定（比如 `row.nextText`）也就跟着冻在旧值上。
    这一点很容易漏：`AlarmStore` 已经把新数组写进 AppStorage、`@StorageLink` 也确实更新了，
    组件状态类绑定（如设置页的主题圆点）会正常刷新，唯独列表行的文案不动。
    所以 key 不能只用 `alarm.id`，要把 `enabled / hour / minute / label / nextText / repeatText` 全编进去 ——
    这也正是「每分钟刷新下次响铃」能生效的前提。

## 未完成事项

### 平台能力缺口（鸿蒙侧做不到，非实现遗漏）

1. **自定义铃声选择**：`ReminderRequest.customRingUri` 只接受 `resources/rawfile` 里的文件，
   无法像 Android 那样读取系统铃声库或用户自选音频。目前使用系统默认提醒铃声。
2. **振动开关**：`reminderAgentManager` 的提醒固定带振动，没有对应的关闭选项。
   编辑页里 Android 侧的「响铃时振动」开关因此**未移植**。
3. **渐响**：音量渐增需要应用自己控制播放，系统提醒服务不提供该能力。
   编辑页里 Android 侧的「渐响」开关因此**未移植**。
4. **自定义响铃页**：全屏提醒界面由系统渲染，Android 侧那个带快捷贪睡、倒计时、渐响的
   自定义响铃页搬不过来。目前用提醒自带的「关闭 / 贪睡」两个按钮（`actionButton`）替代，
   贪睡次数上限沿用 Android 侧的 3 次、间隔取用户设置的贪睡时长。

### 阻塞：模拟器上注册不了提醒（签名后依然如此）

**现象**：`reminderAgentManager.publishReminder()` 一律失败，报
`The number of reminders exceeds the limit`（错误码 1700002）。

**排查结论**：这个报错文案是误导，跟"条数超限"无关。用最小请求体
（只有 `reminderType` / `dateTime` / `title` / `content`）同样失败，
而 `getAllValidReminders()` 返回 0 条 —— 系统里一条提醒都没有。
系统侧日志给出了真实原因：

```
C05500/AuthClient: VerifyCloudCapability result:1003400002
C01203/Ans: VerifyCloudCapability failed. uid = 20020063, capability = reminder_capability.
C05301/LIVE_VIEW: [ans_ctrl_config_manager.cpp(ReminderControl:134)] ReminderControl Invaild json param
C01203/Ans: ReminderControl com.tanb.alarmclock, notification not allowed.
C01203/ANS_REMINDER: The number of reminders exceeds the limit[0].
```

即提醒服务对应用做 `reminder_capability` 的**云端能力校验**，校验失败后把该应用的提醒配额判为 0
（`ReminderControl` 那句 `notification not allowed` 是同一原因的下游结果，不是通知权限的问题）。
已排除的可能：通知权限（`isNotificationEnabled()` 与 `isNotificationEnabledSync()` 均为 `true`，
`requestEnableNotification()` 也返回成功）、权限声明
（`bm dump` 显示两个权限的 `reqPermissionStates` 都是 `0 = PERMISSION_GRANTED`）、请求体字段
（逐字段加量试验全部失败）。

**已排除「未签名」这条**：自动签名已配置完成
（`File` → `Project Structure` → `Signing Configs` → *Automatically generate signature*，
调试证书绑定了模拟器 UDID `454D55057494E05838360402B40360BF941DEAFE68F7BC8ABD3D500000000000`），
`entry-default-signed.hap` 构建、安装、启动均正常，但提醒注册**报错完全相同**：

```
C01203/AuthService: bundle Name: com.tanb.alarmclock, kitCapabilities:
C01203/AuthService: no metadata in bundle
C01203/AuthService: No clientId
C01203/AuthService: network access succeed
C05500/AuthClient: VerifyCloudCapability result:1003400002
C01203/Ans: VerifyCloudCapability failed. capability = reminder_capability.
```

用 `hap-sign-tool.jar verify-profile` 解开签名用的 provision profile，确认是一份真实的、
绑定设备的华为调试证书（`developer-id: 30086000550080038`，`debug-info.device-ids` 含该 UDID），
但 `acls.allowed-acls` 为空、`permissions` 为空、`app-privilege-capabilities` 为 `null`，
即 profile 里没有任何能力声明。云端确实被访问到了（`network access succeed`），
只是 `kitCapabilities` 传上去就是空的（`no metadata in bundle` / `No clientId`），
云端据此判为无 `reminder_capability`。

**剩余两种可能**（均未验证）：

1. 该能力要在 AGC（AppGallery Connect）侧为 `com.tanb.alarmclock` 这个 bundle 主动申请/开通
   并下发到设备，本地配置无法单方面打开；
2. 这是模拟器镜像的限制 —— 云端能力校验在模拟器上不通过，真机上未必如此。
   手头没有真机可验，无法断定是哪种。

### 其他

- **上机验证不完整**：闹钟能否准时响、贪睡链是否正确、节假日规则在真机上是否与 Android 一致、
  一次性提醒的预排链是否会漏，都还没实测（提醒根本注册不上，见上）。
  下面这些是**编译通过但未上机跑过**的：`rescheduleAll()` 的续期、预提醒的提前量、
  「响后删除」的清理路径、`onConfigurationUpdate` 收到系统深浅色切换时的重取调色板
  （模拟器上没有可用的 `persist.sys.color` 开关能触发它）。
- **已上机验证的**：三个页面的渲染与跳转、RDB 建表读写、节假日同步（拉到 39 条）、
  M3 深浅两套配色与跨页切换、保存/删除/开关/全部开启全部关闭的完整链路、
  侧滑删除弹确认框后行回弹、保存失败不再吞掉用户的编辑、
  主页「下次响铃」每分钟自动走字（实测 `3分钟后 → 2分钟后 → 1分钟后 → 明天 11:41` 全程未触碰屏幕）。
- **签名密钥已写入 `build-profile.json5`**：该文件受 git 跟踪，`signingConfigs` 里含加密后的
  keystore 密码、用户目录绝对路径与模拟器 UDID。推到公开仓库前建议先决定是忽略还是保留。
- **`router` API 已废弃**：页面跳转用的 `@ohos.router`（`pushUrl`/`back`/`getParams`）
  在 API 26 上标记为 deprecated，官方推荐改用 `Navigation` + `NavPathStack`。
  功能正常，仅编译告警，暂未迁移。

## 已实现清单

- [x] 数据层：实体定义、RDB 建表与 DAO、数据库升级（表结构与 Room v7 逐列一致）
- [x] 算法层：重复条件求值、节假日/调休/轮班判断、下次触发时间计算
- [x] 数据同步：节假日 API 拉取与本地落库（jsdelivr 主源 + apisbo 备源）
- [x] 调度层：`reminderAgentManager` 注册/取消/重排、预提醒、贪睡、响后重排、一次性提醒预排
- [x] UI：主页列表（含滑动删除、空状态、权限提示卡、每分钟刷新下次响铃）、编辑页、设置页
- [x] 主题：Material3 基线色板（浅色/深色/跟随系统），跨页实时生效
- [x] 权限申请与引导（`PUBLISH_AGENT_REMINDER` / `INTERNET` / 通知权限 + 跳系统设置页）
