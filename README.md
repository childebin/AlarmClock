# AlarmClock

一个功能完善的 Android 闹钟应用，支持中国节假日智能提醒。

*[English](README_EN.md)*

## 技术栈

- Kotlin + Jetpack Compose + Material 3
- Room 数据库 + KSP
- MVVM 架构

## 功能

- 闹钟创建/编辑/删除
- 多条件自由组合重复模式（工作日、节假日、节前N天、星期几、轮班等，支持响铃/不响 + 且/或逻辑）
- 中国节假日感知（在线同步 + 周末兜底）
- 铃声渐响（可关闭）
- 贪睡（可配置时长）
- 振动开关
- 主题切换（跟随系统/浅色/深色）
- 批量启用/禁用闹钟
- 开机自动恢复闹钟调度

## 权限说明

| 权限 | 用途 |
|---|---|
| 精确闹钟 | 准时触发闹钟 |
| 通知 | 响铃时显示通知和控制按钮 |
| 开机启动 | 重启后恢复闹钟调度 |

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

节假日数据来源于第三方公开 API，数据准确性取决于各数据源的更新时效。

### 免责声明

本应用展示的节假日信息及基于节假日的闹钟调度功能仅供参考。节假日安排以国务院办公厅正式通知为准。因节假日数据不准确、API 不可用、网络故障等原因导致的闹钟未按时触发或误触发，开发者不承担任何责任。请勿将本应用作为唯一的时间提醒工具，重要日程建议设置多个闹钟或使用其他方式确认。

## 构建

```bash
./gradlew assembleDebug
```

APK 输出路径：`app/build/outputs/apk/debug/`

## 开源协议

本项目基于 [MIT License](LICENSE) 开源。
