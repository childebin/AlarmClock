import { router } from '@kit.ArkUI';
import { common, Want } from '@kit.AbilityKit';
import { notificationManager } from '@kit.NotificationKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { AlarmStore, AlarmRow, KEY_ROWS, KEY_THEME, KEY_SYSTEM_DARK } from '../viewmodel/AlarmStore';
import { Alarm } from '../model/Alarm';
import { Palette, resolvePalette } from '../theme/Theme';
import { pad2 } from '../util/DateUtil';
import { rescheduleAll } from '../alarm/AlarmScheduler';

const DOMAIN: number = 0x0000;
const TAG: string = 'AlarmClock';

/** 与 Android 的 60 秒轮询对齐，用来让「x小时后」这类文案不过期。 */
const REFRESH_INTERVAL_MS: number = 60 * 1000;

/**
 * ForEach 的键：把这一行所有会变的展示内容都编进去。
 *
 * 不能只用 id。ArkUI 的 ForEach 在键值不变时直接复用旧组件，**不会重跑 itemGenerator**，
 * 于是「4分钟后」这类随时间变化的文案会一直停在旧值上 —— 即便 AlarmStore 已经把新数组
 * 写进了 AppStorage、@StorageLink 也确实更新了。把内容编进键里，内容一变键就变，
 * 这一行才会被重建。
 */
function rowKey(row: AlarmRow): string {
  return row.alarm.id + '|' + row.alarm.enabled + '|' + row.alarm.hour + '|' + row.alarm.minute +
    '|' + row.alarm.label + '|' + row.nextText + '|' + row.repeatText;
}

/** 主页：闹钟列表 + 权限提醒 + 新增入口，对应 Android 的 ui/screen/HomeScreen.kt。 */
@Entry
@Component
struct Index {
  @StorageLink(KEY_ROWS) rows: AlarmRow[] = [];
  @StorageLink(KEY_THEME) @Watch('syncPalette') themeMode: number = 0;
  @StorageLink(KEY_SYSTEM_DARK) @Watch('syncPalette') systemDark: boolean = false;
  @State palette: Palette = resolvePalette(0, false);
  @State notificationEnabled: boolean = true;
  @State loaded: boolean = false;
  private refreshTimer: number = -1;
  /** 侧滑删除弹完确认框后要把行收回去，与 Android 的 confirmValueChange 返回 false 等效。 */
  private listScroller: ListScroller = new ListScroller();

  aboutToAppear(): void {
    const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
    AlarmStore.setContext(ctx);
    this.syncPalette();
    this.bootstrap(ctx);
    // 主页一直开着时「今天 07:30 (8小时后)」也得跟着走，对应 Android AlarmViewModel 的 60 秒轮询
    this.refreshTimer = setInterval(() => {
      AlarmStore.refresh();
    }, REFRESH_INTERVAL_MS);
  }

  aboutToDisappear(): void {
    if (this.refreshTimer !== -1) {
      clearInterval(this.refreshTimer);
      this.refreshTimer = -1;
    }
  }

  /**
   * 主题或系统深浅色一变就重取调色板。
   * Android 侧主题状态提升到了 MainActivity，切一下整棵树都重组；这里靠 @StorageLink 达到同样效果。
   */
  syncPalette(): void {
    this.palette = resolvePalette(this.themeMode, this.systemDark);
  }

  private async bootstrap(ctx: common.Context): Promise<void> {
    try {
      this.notificationEnabled = await notificationManager.isNotificationEnabled();
    } catch (e) {
      // 查询失败按「已开启」处理，免得误报一个用户点不掉的红条
      this.notificationEnabled = true;
    }
    if (!this.notificationEnabled) {
      // 与 Android 一致：启动时弹一次系统授权框。用户拒绝之后不再重复弹，
      // 后面只能从主页那条红条进系统设置手动打开。
      this.requestNotification();
    }
    await rescheduleAll(ctx);
    await AlarmStore.refresh();
    this.loaded = true;
  }

  private requestNotification(): void {
    const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
    notificationManager.requestEnableNotification(ctx).then(() => {
      this.notificationEnabled = true;
    }).catch((err: BusinessError) => {
      // 用户拒绝就保持红条，不做二次骚扰
      this.notificationEnabled = false;
    });
  }

  /** 跳到应用的系统通知设置页，对应 Android 的 ACTION_APP_NOTIFICATION_SETTINGS。 */
  private openNotificationSettings(): void {
    const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
    const want: Want = {
      bundleName: 'com.huawei.hmos.settings',
      abilityName: 'com.huawei.hmos.settings.MainAbility',
      uri: 'application_info_entry',
      parameters: { pushParams: ctx.applicationInfo.name }
    };
    ctx.startAbility(want).catch((e: BusinessError) => {
      hilog.error(DOMAIN, TAG, 'open notification settings failed: %{public}s', e.message);
    });
  }

  private timeText(alarm: Alarm): string {
    return pad2(alarm.hour) + ':' + pad2(alarm.minute);
  }

  private subtitleOf(row: AlarmRow): string {
    const label = row.alarm.label;
    if (label !== '' && row.repeatText !== '') {
      return label + ' · ' + row.repeatText;
    }
    return label !== '' ? label : row.repeatText;
  }

  @Builder
  warningCard(text: string, action: () => void) {
    Row({ space: 8 }) {
      Text('⚠').fontSize(16).fontColor(this.palette.danger)
      Text(text)
        .fontSize(12)
        .fontColor(this.palette.onDangerContainer)
        .layoutWeight(1)
      Text('去设置 →').fontSize(12).fontColor(this.palette.danger)
    }
    .width('100%')
    .padding(12)
    .backgroundColor(this.palette.dangerContainer)
    .borderRadius(12)
    .margin({ left: 16, right: 16, top: 4, bottom: 4 })
    .onClick(action)
  }

  @Builder
  alarmItem(row: AlarmRow) {
    Row() {
      Column({ space: 2 }) {
        Text(this.timeText(row.alarm))
          .fontSize(40)
          // Android 用的是 FontWeight.Light，即 300；ArkUI 的 FontWeight.Lighter 不是同一个档位，
          // 要写数值才等价。
          .fontWeight(300)
          .fontColor(this.palette.text)
          // 关闭时压暗，对应 Android 的 onSurface.copy(alpha = 0.4f)
          .opacity(row.alarm.enabled ? 1 : 0.4)
        if (this.subtitleOf(row) !== '') {
          Text(this.subtitleOf(row))
            .fontSize(12)
            .fontColor(this.palette.textDim)
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
        }
        if (row.alarm.enabled) {
          Text(row.nextText)
            .fontSize(12)
            .fontColor(this.palette.accent)
            // Android 的 bodySmall + FontWeight.Medium
            .fontWeight(FontWeight.Medium)
        }
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)

      Toggle({ type: ToggleType.Switch, isOn: row.alarm.enabled })
        .selectedColor(this.palette.accent)
        .onChange(() => {
          AlarmStore.toggle(row.alarm);
        })
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 12, bottom: 12 })
    .backgroundColor(row.alarm.enabled ? this.palette.surface : this.palette.surfaceDim)
    .borderRadius(16)
    .margin({ left: 16, right: 16, top: 4, bottom: 4 })
    .onClick(() => {
      router.pushUrl({ url: 'pages/EditAlarm', params: { alarmId: row.alarm.id } });
    })
  }

  @Builder
  emptyState() {
    Column() {
      Text('⏰').fontSize(64)
      Text('还没有闹钟')
        .fontSize(16)
        .fontColor(this.palette.textDim)
        .margin({ top: 16 })
      Text('点击右下角 + 添加')
        .fontSize(14)
        .fontColor(this.palette.textDim)
        .opacity(0.6)
        .margin({ top: 8 })
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
  }

  build() {
    Stack({ alignContent: Alignment.BottomEnd }) {
      Column() {
        // 标题栏，对应 Android 的 TopAppBar(containerColor = primaryContainer)
        Row() {
          Text('闹钟').fontSize(22).fontColor(this.palette.onAccentContainer)
          Blank()
          Text('设置')
            .fontSize(14)
            .fontColor(this.palette.textDim)
            .onClick(() => {
              router.pushUrl({ url: 'pages/Settings' });
            })
        }
        .width('100%')
        .padding({ left: 16, right: 16, top: 12, bottom: 12 })
        .backgroundColor(this.palette.accentContainer)

        if (!this.notificationEnabled) {
          this.warningCard('缺少「通知」权限，闹钟响铃可能无法提醒', () => {
            this.openNotificationSettings();
          })
        }

        if (this.loaded && this.rows.length === 0) {
          this.emptyState()
        } else {
          List({ space: 0, scroller: this.listScroller }) {
            ForEach(this.rows, (row: AlarmRow) => {
              ListItem() {
                this.alarmItem(row)
              }
              // 与 Android 的 SwipeToDismissBox 一致：滑到底松手就直接弹确认框，
              // 而不是停在原地留一个「删除」按钮等第二次点击。
              .swipeAction({
                end: {
                  builder: () => {
                    this.swipeDeleteHint();
                  },
                  onAction: () => {
                    this.confirmDelete(row.alarm);
                    this.listScroller.closeAllSwipeActions();
                  }
                }
              })
            }, (row: AlarmRow) => rowKey(row))
          }
          .layoutWeight(1)
          .width('100%')
          .scrollBar(BarState.Off)
        }
      }
      .width('100%')
      .height('100%')
      .backgroundColor(this.palette.background)

      // 新增按钮，对应 Android 的 FloatingActionButton（默认 primaryContainer 底）
      Button('+')
        .fontSize(28)
        .fontColor(this.palette.onAccentContainer)
        .width(56)
        .height(56)
        .backgroundColor(this.palette.accentContainer)
        .borderRadius(28)
        .margin({ right: 20, bottom: 28 })
        .onClick(() => {
          router.pushUrl({ url: 'pages/EditAlarm', params: { alarmId: -1 } });
        })
    }
    .width('100%')
    .height('100%')
  }

  /** 侧滑露出的底衬，只是「松手就删」的视觉提示，不吃点击。 */
  @Builder
  swipeDeleteHint() {
    Row() {
      Text('删除').fontSize(14).fontColor(this.palette.onDanger)
    }
    .height('100%')
    .width(80)
    .justifyContent(FlexAlign.Center)
    .backgroundColor(this.palette.danger)
    .borderRadius(16)
    .margin({ top: 4, bottom: 4 })
  }

  private confirmDelete(alarm: Alarm): void {
    const label = alarm.label !== '' ? ('（' + alarm.label + '）') : '';
    this.getUIContext().showAlertDialog({
      title: '删除闹钟',
      message: '确认删除 ' + this.timeText(alarm) + ' 的闹钟吗？' + label,
      primaryButton: {
        value: '取消',
        action: () => {
        }
      },
      secondaryButton: {
        value: '删除',
        fontColor: this.palette.danger,
        action: () => {
          AlarmStore.remove(alarm);
        }
      }
    });
  }
}
