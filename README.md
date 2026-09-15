# AlarmClock

一个功能完善的 Android 闹钟应用，支持中国节假日智能提醒。

*[English](README_EN.md)*

## 仓库结构

```
AlarmClock/
├── Android/      Android 版本（Kotlin + Compose，当前可用）
└── HarmonyOS/    鸿蒙 NEXT 版本（仅工程骨架，业务代码待实现）
```

## 技术栈

- Kotlin + Jetpack Compose + Material 3
- Room 数据库 + KSP
- MVVM 架构

## 功能

- 闹钟创建/编辑/删除，可为单个闹钟开启"响铃后自动删除"
- 多条件自由组合重复模式（工作日、节假日、节前N天、星期几、轮班等，支持响铃/不响 + 且/或逻辑）
- 中国节假日感知（在线同步 + 周末兜底）
- 提前 30 分钟预提醒通知，通知内可直接关闭本次闹钟
- 响铃界面：快捷贪睡（1/5/10/20 分钟及该闹钟设定时长）、音量键贪睡、倒计时结束自动贪睡，贪睡满 3 次后自动关闭
- 铃声渐响（可关闭）
- 贪睡（每个闹钟可单独配置时长）
- 振动开关
- 主题切换（跟随系统/浅色/深色）
- 批量启用/禁用闹钟
- 开机、应用更新、每次启动时自动恢复闹钟调度

## 权限说明

| 权限 | 用途 |
|---|---|
| 精确闹钟 `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` | 准时触发闹钟，不受系统省电策略延迟 |
| 通知 `POST_NOTIFICATIONS` | 响铃、预提醒、贪睡提示；需允许横幅才能在锁屏弹出 |
| 全屏通知 `USE_FULL_SCREEN_INTENT` | 响铃时直接唤出响铃界面 |
| 前台服务 `FOREGROUND_SERVICE(_SPECIAL_USE)` | 响铃期间持续播放铃声，不被后台限制中断 |
| 振动 `VIBRATE` | 响铃时振动 |
| 开机启动 `RECEIVE_BOOT_COMPLETED` | 重启或应用更新后恢复闹钟调度 |
| 唤醒锁 `WAKE_LOCK` | 响铃时保持屏幕唤醒 |
| 忽略电池优化 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 引导加入白名单，避免系统清理后台导致闹钟失效 |
| 网络 `INTERNET` | 同步节假日数据 |

## 节假日数据源

节假日数据通过 API 在线同步。App 启动时自动检查数据是否完整，用户也可在设置页手动触发同步。

### 同步策略

```
启动/手动触发
    │
    ├── 1. holiday-cn (jsDelivr CDN)
    │      https://cdn.jsdelivr.net/gh/NateScarlet/holiday-cn@master/{year}.json
    │      格式：{ days: [{ date, isOffDay, name }] }
    │
    └── 2. apisbo.com（fallback）
           https://api.apisbo.com/holidays/year/{year}
           格式：{ code, msg, data: [{ date, name, type }] }
```

### 请求年份

每次同步拉取当年 + 明年两个年份的数据。

### 兜底机制

所有 API 均不可用时，回退到周末判断：
- 周一至周五 → 工作日
- 周六、周日 → 休息日

> **注意**：兜底模式无法识别法定节假日调休（如国庆串休的周六上班、节假日放假的工作日休息）。

### 数据来源说明

- [holiday-cn](https://github.com/NateScarlet/holiday-cn)：开源中国节假日数据仓库，数据引用自国务院办公厅通知
- [apisbo.com](https://apisbo.com/docs/holidays/year/)：免费 API 服务平台

节假日数据来源于第三方公开 API，数据准确性取决于各数据源的更新时效。本应用不存储、不缓存、不修改任何第三方数据，仅作为数据使用方通过公开接口获取。

**如有侵权，请联系我删除。**

### 免责声明

本应用展示的节假日信息及基于节假日的闹钟调度功能仅供参考。节假日安排以国务院办公厅正式通知为准。因节假日数据不准确、API 不可用、网络故障等原因导致的闹钟未按时触发或误触发，开发者不承担任何责任。请勿将本应用作为唯一的时间提醒工具，重要日程建议设置多个闹钟或使用其他方式确认。

## 构建

| 环境 | 要求 |
|---|---|
| JDK | 17 |
| Android SDK | compileSdk 35 |
| 最低运行版本 | Android 8.0 (API 26) |

```bash
cd Android
./gradlew assembleDebug
```

APK 输出路径：`Android/app/build/outputs/apk/debug/`，同时会在同目录复制一份带时间戳的 `AlarmClock_debug_<yyyyMMdd_HHmmss>.apk`，便于区分历史版本。

鸿蒙版本需要 DevEco Studio，构建方式见 [`HarmonyOS/README.md`](HarmonyOS/README.md)。

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
