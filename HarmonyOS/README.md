# AlarmClock / HarmonyOS

鸿蒙（HarmonyOS NEXT）版本，与 [`../Android`](../Android) 保持同样的功能设计。

> **当前状态：仅工程骨架，无业务代码。** `Index.ets` 是占位页面，所有闹钟逻辑尚未实现。
> 骨架的配置版本号（hvigor / API 版本）是按 DevEco Studio 5.x 模板写的，**未经过编译验证**，首次用 DevEco 打开时可能需要按提示调整。

## 前置条件

构建鸿蒙应用需要以下环境，缺一不可：

| 依赖 | 说明 |
|---|---|
| DevEco Studio | 5.0 及以上，[下载](https://developer.huawei.com/consumer/cn/deveco-studio/) |
| Huawei 开发者账号 | 用于下载 SDK、申请调试签名（免费注册） |
| HarmonyOS SDK | 在 DevEco 的 SDK Manager 中下载，API 12 及以上 |

命令行构建（`hvigorw assembleHap`）同样依赖上述 SDK 路径，无法脱离 DevEco 独立搭建。

## 打开与构建

1. DevEco Studio → `File` → `Open` → 选择本 `HarmonyOS` 目录
2. 首次打开会提示 `Sync Now`，等待 hvigor 与依赖下载完成
3. `File` → `Project Structure` → `Signing Configs` → 勾选 **Automatically generate signature**（需登录华为账号）
4. 构建：`Build` → `Build Hap(s)/APP(s)`，或命令行 `hvigorw assembleHap`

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
│       │   ├── entryability/         # UIAbility（≈ Activity）
│       │   └── pages/                # ArkUI 页面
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
| `MainActivity.kt` + `AlarmClockApp.kt` | `EntryAbility` + `Navigation` | |

## 关键差异（实现前必读）

1. **重复规则**：`reminderAgentManager` 只支持固定周期（按天/周/月），**不支持**工作日、调休、节前 N 天、轮班。
   做法与 Android 侧一致：本地算出下一次触发时间 → 注册一次性提醒 → 触发后重新计算并注册下一次。
   Android 侧已有的 `rescheduleAll()`（应用启动时全量重排）逻辑同样需要，用于用户改了日历后修正。
2. **响铃托管**：提醒注册到系统服务后，应用被杀也照常响铃，**不需要**前台服务常驻（这点比 Android 简单）。
3. **全屏提醒 UI 由系统渲染**：Android 侧那个自定义响铃页（快捷贪睡按钮、渐响、倒计时）搬不过来。
   要保留同等体验，需要用 `wantAgent` 拉起自己的 UIAbility 并申请长时任务自行播放铃声。
4. **权限**：需要 `ohos.permission.PUBLISH_AGENT_REMINDER`（提醒代理）等，声明位置在 `entry/src/main/module.json5`。

## 待实现清单

按依赖顺序，对应 Android 侧的 26 个源文件：

- [ ] 数据层：实体定义、RDB 建表与 DAO、数据库升级
- [ ] 算法层：重复条件求值、节假日/调休/轮班判断、下次触发时间计算（无平台依赖，出错率最低）
- [ ] 数据同步：节假日 API 拉取与本地落库
- [ ] 调度层：`reminderAgentManager` 注册/取消/重排
- [ ] UI：主页列表、编辑页、设置页、响铃页
- [ ] 权限申请与引导
