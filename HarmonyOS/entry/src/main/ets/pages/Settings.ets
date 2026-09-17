import { router } from '@kit.ArkUI';
import { common } from '@kit.AbilityKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { AlarmStore, KEY_THEME, KEY_SYSTEM_DARK } from '../viewmodel/AlarmStore';
import { HolidayRepository, SyncResult } from '../data/HolidayRepository';
import { HolidayDao } from '../data/HolidayDao';
import { Palette, resolvePalette, MODE_SYSTEM, MODE_LIGHT, MODE_DARK } from '../theme/Theme';
import { getThemeMode, setThemeMode, getLastSyncTime, setLastSyncTime,
  getLastSyncStatus, setLastSyncStatus } from '../data/ThemePreferences';
import { dateTimeKey } from '../util/DateUtil';

const DOMAIN: number = 0x0000;
const TAG: string = 'AlarmClock';

interface ThemeOption {
  mode: number;
  title: string;
  icon: string;
}

const THEME_OPTIONS: ThemeOption[] = [
  { mode: MODE_SYSTEM, title: '跟随系统', icon: '⚙' },
  { mode: MODE_LIGHT, title: '浅色模式', icon: '☀' },
  { mode: MODE_DARK, title: '深色模式', icon: '☾' }
];

/** 设置页，对应 Android 的 ui/screen/SettingsScreen.kt。 */
@Entry
@Component
struct Settings {
  @StorageLink(KEY_THEME) @Watch('syncPalette') themeMode: number = MODE_SYSTEM;
  @StorageLink(KEY_SYSTEM_DARK) @Watch('syncPalette') systemDark: boolean = false;
  @State palette: Palette = resolvePalette(0, false);
  /** 0=空闲 1=同步中 2=完成 */
  @State syncStatus: number = 0;
  @State holidayCount: number = -1;
  @State lastSyncTime: string = '';
  @State syncDetail: string = '';

  aboutToAppear(): void {
    const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
    AlarmStore.setContext(ctx);
    this.init(ctx);
  }

  /** 主题或系统深浅色一变就重取调色板，对应 Android 侧主题状态提升到 MainActivity 的效果。 */
  syncPalette(): void {
    this.palette = resolvePalette(this.themeMode, this.systemDark);
  }

  private async init(ctx: common.Context): Promise<void> {
    this.themeMode = await getThemeMode(ctx);
    this.syncPalette();
    await this.loadStats(ctx);
  }

  private async loadStats(ctx: common.Context): Promise<void> {
    const year = new Date().getFullYear();
    const list = await new HolidayDao(ctx).getByDateRange(year + '-01-01', year + '-12-31');
    this.holidayCount = list.length;
    this.lastSyncTime = await getLastSyncTime(ctx);
    this.syncDetail = await getLastSyncStatus(ctx);
  }

  private async pickTheme(ctx: common.Context, mode: number): Promise<void> {
    this.themeMode = mode;
    await setThemeMode(ctx, mode);
  }

  private async runSync(ctx: common.Context): Promise<void> {
    this.syncStatus = 1;
    const repo = new HolidayRepository(ctx);
    try {
      const result: SyncResult = await repo.sync();
      await setLastSyncTime(ctx, dateTimeKey(new Date()));
      await setLastSyncStatus(ctx, result.logs.join('\n'));
      // 节假日表变了，主页的「下次响铃」得跟着重算 —— 对应 Android 的 refreshTriggerTimesNow()
      await AlarmStore.refresh();
    } catch (e) {
      // 与 Android 一致：失败只写日志，不落状态，界面上原来那条状态保持不动
      hilog.error(DOMAIN, TAG, 'holiday sync failed: %{public}s', (e as Error).message);
    } finally {
      // Android 先停 600ms 再显示「同步完成 ✓」，否则一闪而过根本看不见
      setTimeout(() => {
        this.syncStatus = 2;
        this.loadStats(ctx);
        setTimeout(() => {
          this.syncStatus = 0;
        }, 1500);
      }, 600);
    }
  }

  @Builder
  sectionTitle(text: string) {
    Text(text)
      .fontSize(14)
      .fontColor(this.palette.accent)
      .width('100%')
      .padding({ left: 24, right: 24, top: 10, bottom: 10 })
  }

  @Builder
  divider() {
    Divider().color(this.palette.border).margin({ left: 24, right: 24 })
  }

  @Builder
  row(icon: string, title: string, action: () => void) {
    Row({ space: 16 }) {
      Text(icon).fontSize(18).fontColor(this.palette.textDim).width(22)
      Text(title).fontSize(16).fontColor(this.palette.text).layoutWeight(1)
    }
    .width('100%')
    .padding({ left: 24, right: 24, top: 10, bottom: 10 })
    .onClick(action)
  }

  @Builder
  themeRow(opt: ThemeOption, ctx: common.Context) {
    Row({ space: 16 }) {
      Text(opt.icon).fontSize(18).fontColor(this.palette.textDim).width(22)
      Text(opt.title)
        .fontSize(16)
        .fontColor(this.palette.text)
        .fontWeight(this.themeMode === opt.mode ? FontWeight.Bold : FontWeight.Normal)
        .layoutWeight(1)
      // 自绘圆点，不用 Radio：ArkUI 的 Radio.checked() 在组件首次构建时不生效，
      // 初值恰好就是选中项时（比如默认的「跟随系统」）会一直显示成未选中；
      // 而且它画的是对勾，Material3 的 RadioButton 是实心圆点，两者对不上。
      Stack() {
        Circle()
          .width(20)
          .height(20)
          .fill(Color.Transparent)
          .stroke(this.themeMode === opt.mode ? this.palette.accent : this.palette.textDim)
          .strokeWidth(2)
        if (this.themeMode === opt.mode) {
          Circle().width(10).height(10).fill(this.palette.accent)
        }
      }
      .width(20)
      .height(20)
    }
    .width('100%')
    .padding({ left: 24, right: 24, top: 10, bottom: 10 })
    .onClick(() => {
      this.pickTheme(ctx, opt.mode);
    })
  }

  build() {
    Column() {
      Row() {
        Text('‹ 返回').fontSize(15).fontColor(this.palette.textDim)
          .onClick(() => {
            router.back();
          })
        Blank()
        Text('设置').fontSize(17).fontColor(this.palette.text)
        Blank()
        Text('    ').fontSize(15)
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 14, bottom: 14 })

      Scroll() {
        Column() {
          this.sectionTitle('主题设置')
          ForEach(THEME_OPTIONS, (opt: ThemeOption) => {
            this.themeRow(opt, this.getUIContext().getHostContext() as common.UIAbilityContext)
            if (opt.mode !== MODE_DARK) {
              this.divider()
            }
          }, (opt: ThemeOption) => 'theme' + opt.mode)

          Blank().height(16)

          this.sectionTitle('闹钟管理')
          this.row('⏰', '全部开启', () => {
            AlarmStore.toggleAll(true);
          })
          this.divider()
          this.row('⏰', '全部关闭', () => {
            AlarmStore.toggleAll(false);
          })
          this.divider()

          if (this.syncStatus === 1) {
            this.row('↻', '正在同步...', () => {
            })
            LoadingProgress().width(24).height(24).color(this.palette.accent)
              .margin({ left: 24, bottom: 8 })
          } else if (this.syncStatus === 2) {
            this.row('↻', '同步完成 ✓', () => {
            })
          } else {
            this.row('↻', '更新节假日数据', () => {
              const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
              this.runSync(ctx);
            })
          }

          if (this.holidayCount >= 0) {
            Text('已同步 ' + this.holidayCount + ' 条 · ' +
              (this.lastSyncTime !== '' ? ('上次: ' + this.lastSyncTime) : '未同步'))
              .fontSize(12)
              .fontColor(this.palette.textDim)
              .width('100%')
              .padding({ left: 24, right: 24, top: 4, bottom: 4 })
            if (this.syncDetail !== '') {
              Text(this.syncDetail)
                .fontSize(12)
                .fontColor(this.syncDetail.startsWith('失败') ? this.palette.danger : this.palette.textDim)
                .width('100%')
                .padding({ left: 24, right: 24 })
            }
          }

          Blank().height(16)

          this.sectionTitle('关于')
          Row({ space: 16 }) {
            Text('ℹ').fontSize(18).fontColor(this.palette.textDim).width(22)
            Column({ space: 2 }) {
              Text('AlarmClock').fontSize(16).fontColor(this.palette.text)
              Text('版本 1.0 · 闹钟 App').fontSize(12).fontColor(this.palette.textDim)
            }
            .alignItems(HorizontalAlign.Start)
            .layoutWeight(1)
          }
          .width('100%')
          .padding({ left: 24, right: 24, top: 12, bottom: 32 })
        }
        .width('100%')
      }
      .layoutWeight(1)
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.palette.background)
  }
}
