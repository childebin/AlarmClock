import { AbilityConstant, Configuration, ConfigurationConstant, UIAbility, Want } from '@kit.AbilityKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { window } from '@kit.ArkUI';
import { AlarmStore, KEY_THEME, KEY_SYSTEM_DARK } from '../viewmodel/AlarmStore';
import { HolidayRepository } from '../data/HolidayRepository';
import { getThemeMode } from '../data/ThemePreferences';
import { rescheduleAll } from '../alarm/AlarmScheduler';

const DOMAIN: number = 0x0000;
const TAG: string = 'AlarmClock';

/** 系统的深浅色设置。对应 Android 的 isSystemInDarkTheme()。 */
function isDarkConfig(config: Configuration): boolean {
  return config.colorMode === ConfigurationConstant.ColorMode.COLOR_MODE_DARK;
}

export default class EntryAbility extends UIAbility {
  onCreate(want: Want, launchParam: AbilityConstant.LaunchParam): void {
    hilog.info(DOMAIN, TAG, 'onCreate');
    AlarmStore.setContext(this.context);
    // 主题要在页面首帧之前就位，否则会先闪一下默认配色
    AppStorage.setOrCreate(KEY_SYSTEM_DARK, isDarkConfig(this.context.config));
    getThemeMode(this.context).then((mode: number) => {
      AppStorage.setOrCreate(KEY_THEME, mode);
    });
  }

  /**
   * 系统深浅色变化时同步给页面。主题选「跟随系统」的页面靠它重取调色板 ——
   * 对应 Android 侧 isSystemInDarkTheme() 触发重组。
   */
  onConfigurationUpdate(newConfig: Configuration): void {
    AppStorage.setOrCreate(KEY_SYSTEM_DARK, isDarkConfig(newConfig));
  }

  /**
   * reminderAgentManager 的 wantAgent 拉起应用时走这里。
   * 提醒被点击 / 关闭之后，这次触发就算过去了，要接着排下一次 ——
   * 对应 Android 侧 AlarmReceiver 里调 rescheduleAfterFiring 的那一段。
   */
  onNewWant(want: Want, launchParam: AbilityConstant.LaunchParam): void {
    this.handleReminderWant(want);
  }

  onWindowStageCreate(windowStage: window.WindowStage): void {
    this.handleReminderWant(this.launchWant);
    // 启动时对一遍账：节假日数据缺了要补，一次性提醒响过之后留下的空缺要接上
    this.startupCatchUp();

    windowStage.loadContent('pages/Index', (err) => {
      if (err.code) {
        hilog.error(DOMAIN, TAG, 'loadContent failed: %{public}s', JSON.stringify(err));
        return;
      }
      hilog.info(DOMAIN, TAG, 'loadContent succeeded');
    });
  }

  private handleReminderWant(want: Want): void {
    const params = want.parameters;
    if (params === undefined || params === null) {
      return;
    }
    const raw = params['alarmId'];
    if (raw === undefined || raw === null) {
      return;
    }
    const isPre = params['pre'] === 'true';
    const alarmId = parseInt('' + raw, 10);
    if (Number.isNaN(alarmId)) {
      return;
    }
    if (isPre) {
      // 预提醒只是提前告知，真正的闹钟还排着，不动它
      hilog.info(DOMAIN, TAG, 'pre-alarm acknowledged for %{public}d', alarmId);
      return;
    }
    AlarmStore.onReminderHandled(alarmId).catch((e: Error) => {
      hilog.error(DOMAIN, TAG, 'rescheduleAfterFiring failed: %{public}s', e.message);
    });
  }

  private startupCatchUp(): void {
    const repo = new HolidayRepository(this.context);
    repo.syncIfNeeded().catch((e: Error) => {
      hilog.warn(DOMAIN, TAG, 'holiday sync skipped: %{public}s', e.message);
    });
    rescheduleAll(this.context).catch((e: Error) => {
      hilog.error(DOMAIN, TAG, 'rescheduleAll failed: %{public}s', e.message);
    });
  }

  onWindowStageDestroy(): void {
    hilog.info(DOMAIN, TAG, 'onWindowStageDestroy');
  }

  onForeground(): void {
    hilog.info(DOMAIN, TAG, 'onForeground');
  }

  onBackground(): void {
    hilog.info(DOMAIN, TAG, 'onBackground');
  }
}
