import { router } from '@kit.ArkUI';
import { common } from '@kit.AbilityKit';
import { AlarmStore, KEY_THEME, KEY_SYSTEM_DARK } from '../viewmodel/AlarmStore';
import { Alarm, copyAlarm, newAlarm } from '../model/Alarm';
import { RepeatCondition, RepeatConfig, MODE_NO, MODE_YES, TYPE_WORKDAY, TYPE_HOLIDAY,
  TYPE_LAST_REST, TYPE_BEFORE_REST, TYPE_NTH_WORKDAY, TYPE_DAY_OF_WEEK, TYPE_SHIFT,
  toJson, parseConfig, emptyConfig } from '../model/RepeatConfig';
import { REPEAT_WORKDAY, REPEAT_NON_WORKDAY, REPEAT_BEFORE_REST, REPEAT_NTH_WORKDAY,
  REPEAT_SHIFT, REPEAT_WORKDAY_NOT_BEFORE, packShift, HolidayRepository } from '../data/HolidayRepository';
import { formatRepeatLabel } from '../alarm/RepeatLabel';
import { nextTriggerText } from '../alarm/NextTrigger';
import { Palette, resolvePalette, withAlpha } from '../theme/Theme';
import { pad2 } from '../util/DateUtil';

/** 路由参数。用 -1 表示新建，避免 0 与「未传入」混淆。 */
interface EditParams {
  alarmId?: number;
}

interface CondTypeOption {
  key: string;
  label: string;
}

interface ShiftPreset {
  label: string;
  workDays: number;
  restDays: number;
}

const COND_TYPES: CondTypeOption[] = [
  { key: TYPE_WORKDAY, label: '工作日' },
  { key: TYPE_HOLIDAY, label: '节假日' },
  { key: TYPE_LAST_REST, label: '节假日最后一天' },
  { key: TYPE_BEFORE_REST, label: '节前N天' },
  { key: TYPE_NTH_WORKDAY, label: '第N工作日' },
  { key: TYPE_DAY_OF_WEEK, label: '星期几' },
  { key: TYPE_SHIFT, label: '轮班' }
];

const SHIFT_PRESETS: ShiftPreset[] = [
  { label: '上1休1', workDays: 1, restDays: 1 },
  { label: '上2休2', workDays: 2, restDays: 2 },
  { label: '上3休1', workDays: 3, restDays: 1 },
  { label: '上4休2', workDays: 4, restDays: 2 },
  { label: '上5休2', workDays: 5, restDays: 2 },
  { label: '上6休1', workDays: 6, restDays: 1 }
];

const LABEL_SUGGESTIONS: string[] = ['起床', '睡觉', '吃药', '开会', '上课', '运动', '喝水', '休息', '上班', '下班'];
const WEEK_LABELS: string[] = ['日', '一', '二', '三', '四', '五', '六'];

/** 时间滚轮的候选项，对应 Android 的 (0..23)/(0..59) → "%02d"。 */
const PICKER_HOURS: string[] = buildPaddedRange(24);
const PICKER_MINUTES: string[] = buildPaddedRange(60);
/** 滚轮每项高度，与 Android 的 itemHeight = 48.dp 一致；乘 5 就是可视高度。 */
const PICKER_ITEM_HEIGHT: number = 48;
const PICKER_VISIBLE_COUNT: number = 5;

function buildPaddedRange(count: number): string[] {
  const out: string[] = [];
  for (let i = 0; i < count; i++) {
    out.push(i < 10 ? '0' + i : '' + i);
  }
  return out;
}

/**
 * 把旧的 repeatDays 位掩码翻译成条件列表，让多条件编辑器出现之前建的闹钟
 * 打开时是预填好的而不是空白。分支顺序与旧调度器一致，含义不会走样。
 */
function legacyRepeatToConditions(repeatDays: number, repeatOffset: number): RepeatCondition[] {
  if (repeatDays === 0) {
    return [];
  }
  if ((repeatDays & REPEAT_WORKDAY) !== 0) {
    return [{ type: TYPE_WORKDAY, mode: MODE_YES, param: 0 }];
  }
  if ((repeatDays & REPEAT_NON_WORKDAY) !== 0) {
    return [{ type: TYPE_HOLIDAY, mode: MODE_YES, param: 0 }];
  }
  if ((repeatDays & REPEAT_BEFORE_REST) !== 0) {
    return [{ type: TYPE_BEFORE_REST, mode: MODE_YES, param: Math.max(1, repeatOffset) }];
  }
  if ((repeatDays & REPEAT_NTH_WORKDAY) !== 0) {
    return [{ type: TYPE_NTH_WORKDAY, mode: MODE_YES, param: Math.max(1, repeatOffset) }];
  }
  if ((repeatDays & REPEAT_SHIFT) !== 0) {
    const offset = repeatOffset >= 16 ? repeatOffset : packShift(5, 2);
    return [{ type: TYPE_SHIFT, mode: MODE_YES, param: offset }];
  }
  if ((repeatDays & REPEAT_WORKDAY_NOT_BEFORE) !== 0) {
    return [
      { type: TYPE_WORKDAY, mode: MODE_YES, param: 0 },
      { type: TYPE_BEFORE_REST, mode: MODE_NO, param: 1 }
    ];
  }
  return [{ type: TYPE_DAY_OF_WEEK, mode: MODE_YES, param: repeatDays & 0x7F }];
}

/** 新选一个条件类型时的初始参数。0 对大多数类型没有意义。 */
function defaultParamFor(type: string): number {
  if (type === TYPE_BEFORE_REST || type === TYPE_NTH_WORKDAY) {
    return 1;
  }
  if (type === TYPE_SHIFT) {
    return packShift(1, 1);
  }
  // 0 和 0x7F 对引擎都表示「每天」，用 0x7F 是为了让星期按钮显示为选中
  if (type === TYPE_DAY_OF_WEEK) {
    return 0x7F;
  }
  return 0;
}

function condTypeLabel(type: string): string {
  for (let i = 0; i < COND_TYPES.length; i++) {
    if (COND_TYPES[i].key === type) {
      return COND_TYPES[i].label;
    }
  }
  return type;
}

/** 约定：新建闹钟存成 0x8000 之外的空串 + repeatDays=0；但兼容期仍需容忍 0x8000。 */
const LEGACY_MARKER: number = 0x8000;

@Entry
@Component
struct EditAlarm {
  @StorageLink(KEY_THEME) @Watch('syncPalette') themeMode: number = 0;
  @StorageLink(KEY_SYSTEM_DARK) @Watch('syncPalette') systemDark: boolean = false;
  @State palette: Palette = resolvePalette(0, false);
  @State alarmId: number = -1;
  @State hour: number = 0;
  @State minute: number = 0;
  @State label: string = '';
  // 不能叫 enabled：CustomComponent 上已有同名属性，会撞类型
  @State alarmEnabled: boolean = true;
  @State repeatDays: number = 0;
  @State repeatOffset: number = 1;
  @State isCustomMode: boolean = false;
  @State repeatCfgJson: string = '';
  @State snoozeMinutes: number = 5;
  @State deleteAfterRing: boolean = false;
  @State loaded: boolean = false;
  @State previewText: string = '';
  @State showLabelMenu: boolean = false;

  // 重复条件编辑器的草稿状态：只有点「确定」才写回 repeatCfgJson
  @State showRepeatEditor: boolean = false;
  @State draftConditions: RepeatCondition[] = [];
  @State draftAndOr: string = 'AND';
  @State showSnoozePicker: boolean = false;

  private repo: HolidayRepository | null = null;

  aboutToAppear(): void {
    const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
    AlarmStore.setContext(ctx);
    this.repo = new HolidayRepository(ctx);
    this.syncPalette();
    this.load();
  }

  /**
   * 主题或系统深浅色一变就重取调色板，对应 Android 侧主题状态提升到 MainActivity 的效果。
   * 重复条件编辑器打开着的时候切换主题也要跟着变，所以放在 @Watch 里而不是 aboutToAppear。
   */
  syncPalette(): void {
    this.palette = resolvePalette(this.themeMode, this.systemDark);
  }

  /**
   * 拦截系统返回键。弹层开着时只关弹层，不要连整个编辑页一起退掉 ——
   * 那样用户改了半天的闹钟会被静默丢弃，Android 侧 AlertDialog 就是这个行为。
   */
  onBackPress(): boolean {
    if (this.showSnoozePicker) {
      this.showSnoozePicker = false;
      return true;
    }
    if (this.showRepeatEditor) {
      this.showRepeatEditor = false;
      return true;
    }
    return false;
  }

  private async load(): Promise<void> {
    const params = router.getParams() as EditParams;
    const id = params !== undefined && params !== null && params.alarmId !== undefined
      ? params.alarmId : -1;
    this.alarmId = id;

    const now = new Date();
    this.hour = now.getHours();
    this.minute = now.getMinutes();

    if (id >= 0) {
      const alarm = await AlarmStore.getById(id);
      if (alarm !== null) {
        this.hour = alarm.hour;
        this.minute = alarm.minute;
        this.label = alarm.label;
        this.alarmEnabled = alarm.enabled;
        this.repeatDays = alarm.repeatDays;
        this.repeatOffset = alarm.repeatOffset;
        this.snoozeMinutes = alarm.snoozeMinutes;
        this.deleteAfterRing = alarm.deleteAfterRing;
        this.repeatCfgJson = alarm.repeatConfig;
        const hasDayBits = (alarm.repeatDays & 0x7F) !== 0;
        const noSpecial = (alarm.repeatDays & 0xF80) === 0;
        this.isCustomMode = hasDayBits && noSpecial && alarm.repeatDays !== 0x7F;
      }
    }
    this.loaded = true;
    await this.refreshPreview();
  }

  private async refreshPreview(): Promise<void> {
    if (this.repo === null) {
      return;
    }
    const draft = newAlarm(this.hour, this.minute);
    const probe: Alarm = copyAlarm(draft, {
      repeatDays: this.repeatDays,
      repeatOffset: this.repeatOffset,
      repeatConfig: this.repeatCfgJson,
      enabled: true
    });
    this.previewText = await nextTriggerText(probe, this.repo, new Date());
  }

  private snoozeOptions(): number[] {
    // 把当前值也放进候选，否则在别处设过的贪睡时长会被悄悄改写成列表第一项
    const base: number[] = [1, 5, 10, 15, 30];
    if (base.indexOf(this.snoozeMinutes) < 0) {
      base.push(this.snoozeMinutes);
    }
    base.sort((a: number, b: number) => a - b);
    return base;
  }

  private snoozeLabels(): string[] {
    const opts = this.snoozeOptions();
    const labels: string[] = [];
    for (let i = 0; i < opts.length; i++) {
      labels.push(opts[i] + '分钟');
    }
    return labels;
  }

  private snoozeIndex(): number {
    return Math.max(0, this.snoozeOptions().indexOf(this.snoozeMinutes));
  }

  private repeatDisplayText(): string {
    return formatRepeatLabel(this.repeatDays, this.repeatOffset, this.repeatCfgJson,
      this.isCustomMode, '仅一次');
  }

  private async save(): Promise<void> {
    const base: Alarm = this.alarmId >= 0
      ? (await AlarmStore.getById(this.alarmId)) ?? newAlarm(this.hour, this.minute)
      : newAlarm(this.hour, this.minute);
    const result = copyAlarm(base, {
      id: this.alarmId >= 0 ? this.alarmId : 0,
      hour: this.hour,
      minute: this.minute,
      enabled: this.alarmEnabled,
      label: this.label,
      repeatDays: this.repeatDays,
      repeatOffset: this.repeatOffset,
      repeatConfig: this.repeatCfgJson,
      snoozeMinutes: this.snoozeMinutes,
      deleteAfterRing: this.deleteAfterRing
    });
    await AlarmStore.save(result);
    router.back();
  }

  private async removeAlarm(): Promise<void> {
    const alarm = await AlarmStore.getById(this.alarmId);
    if (alarm !== null) {
      await AlarmStore.remove(alarm);
    }
    router.back();
  }

  // ───────────────── 重复条件编辑器 ─────────────────

  private openRepeatEditor(): void {
    const parsed = parseConfig(this.repeatCfgJson);
    const conditions = parsed.conditions.length > 0
      ? parsed.conditions
      : legacyRepeatToConditions(this.repeatDays, this.repeatOffset);
    // 深拷贝进草稿，编辑过程中不动原值
    const draft: RepeatCondition[] = [];
    for (let i = 0; i < conditions.length; i++) {
      draft.push({
        type: conditions[i].type,
        mode: conditions[i].mode,
        param: conditions[i].param
      });
    }
    this.draftConditions = draft;
    this.draftAndOr = parsed.conditions.length > 0 ? parsed.andOr : 'AND';
    this.showRepeatEditor = true;
  }

  private confirmRepeatEditor(): void {
    const active: RepeatCondition[] = this.draftConditions.filter(
      (c: RepeatCondition) => c.type !== '');
    if (active.length === 0) {
      // 没有条件就是一次性。这里必须存空串：空条件数组序列化出来仍是非空字符串，
      // 调度器会把它当成重复规则，于是每天都重排一次 —— 这个坑 Android 侧踩过。
      this.repeatCfgJson = '';
      this.repeatDays = 0;
    } else {
      const cfg: RepeatConfig = { conditions: active, andOr: this.draftAndOr };
      this.repeatCfgJson = toJson(cfg);
      // 兼容旧字段，与 Android 保持同样的约定
      this.repeatDays = LEGACY_MARKER;
    }
    this.showRepeatEditor = false;
    this.refreshPreview();
  }

  private updateCondition(index: number, type: string, mode: string, param: number): void {
    const next: RepeatCondition[] = [];
    for (let i = 0; i < this.draftConditions.length; i++) {
      const c = this.draftConditions[i];
      next.push(i === index ? { type: type, mode: mode, param: param } : c);
    }
    this.draftConditions = next;
  }

  @Builder
  chip(text: string, selected: boolean, action: () => void) {
    Text(text)
      .fontSize(13)
      .fontColor(selected ? this.palette.onAccent : this.palette.text)
      .padding({ left: 12, right: 12, top: 6, bottom: 6 })
      .backgroundColor(selected ? this.palette.accent : this.palette.surfaceDim)
      .borderRadius(14)
      .onClick(action)
  }

  @Builder
  conditionCard(cond: RepeatCondition, index: number) {
    Column({ space: 8 }) {
      Row() {
        Text(condTypeLabel(cond.type))
          .fontSize(15)
          .fontColor(this.palette.text)
        Blank()
        Text(cond.mode === MODE_NO ? '不响' : '响铃')
          .fontSize(13)
          .fontColor(cond.mode === MODE_NO ? this.palette.danger : this.palette.accent)
          .padding({ left: 8, right: 8 })
          .onClick(() => {
            this.updateCondition(index, cond.type,
              cond.mode === MODE_NO ? MODE_YES : MODE_NO, cond.param);
          })
        Text('✕')
          .fontSize(14)
          .fontColor(this.palette.textDim)
          .padding({ left: 8, right: 4 })
          .onClick(() => {
            const next: RepeatCondition[] = [];
            for (let i = 0; i < this.draftConditions.length; i++) {
              if (i !== index) {
                next.push(this.draftConditions[i]);
              }
            }
            this.draftConditions = next;
          })
      }
      .width('100%')

      // 类型选择
      Flex({ wrap: FlexWrap.Wrap }) {
        ForEach(COND_TYPES, (opt: CondTypeOption) => {
          this.chip(opt.label, cond.type === opt.key, () => {
            this.updateCondition(index, opt.key, cond.mode, defaultParamFor(opt.key));
          })
        }, (opt: CondTypeOption) => opt.key)
      }
      .width('100%')

      // 参数：节前 N 天 / 第 N 工作日
      if (cond.type === TYPE_BEFORE_REST || cond.type === TYPE_NTH_WORKDAY) {
        Row({ space: 6 }) {
          ForEach([1, 2, 3], (n: number) => {
            this.chip(n + '天', cond.param === n, () => {
              this.updateCondition(index, cond.type, cond.mode, n);
            })
          }, (n: number) => 'n' + n)
        }
      }

      // 参数：星期几
      if (cond.type === TYPE_DAY_OF_WEEK) {
        Row({ space: 4 }) {
          ForEach([0, 1, 2, 3, 4, 5, 6], (bit: number) => {
            // 引擎把空掩码读成「每天」，这里也照这个含义显示，否则卡片看起来是空的实际却天天响
            this.chip(WEEK_LABELS[bit],
              (((cond.param === 0 ? 0x7F : cond.param) >> bit) & 1) === 1,
              () => {
                const mask = cond.param === 0 ? 0x7F : cond.param;
                this.updateCondition(index, cond.type, cond.mode, mask ^ (1 << bit));
              })
          }, (bit: number) => 'd' + bit)
        }
      }

      // 参数：轮班
      if (cond.type === TYPE_SHIFT) {
        Flex({ wrap: FlexWrap.Wrap }) {
          ForEach(SHIFT_PRESETS, (p: ShiftPreset) => {
            this.chip(p.label, cond.param === packShift(p.workDays, p.restDays), () => {
              this.updateCondition(index, cond.type, cond.mode, packShift(p.workDays, p.restDays));
            })
          }, (p: ShiftPreset) => p.label)
        }
      }
    }
    .width('100%')
    .padding(12)
    .backgroundColor(this.palette.surfaceDim)
    .borderRadius(8)
  }

  @Builder
  repeatEditorOverlay() {
    Column() {
      Row() {
        Text('取消').fontSize(15).fontColor(this.palette.textDim)
          .onClick(() => {
            this.showRepeatEditor = false;
          })
        Blank()
        Text('重复条件').fontSize(16).fontColor(this.palette.text)
        Blank()
        Text('确定').fontSize(15).fontColor(this.palette.accent)
          .onClick(() => {
            this.confirmRepeatEditor();
          })
      }
      .width('100%')
      .padding({ left: 16, right: 16, top: 14, bottom: 14 })

      Scroll() {
        Column({ space: 10 }) {
          ForEach(this.draftConditions, (cond: RepeatCondition, index: number) => {
            this.conditionCard(cond, index)
          }, (cond: RepeatCondition, index: number) => '' + index + cond.type + cond.mode + cond.param)

          Button('+ 添加条件')
            .fontSize(14)
            .fontColor(this.palette.text)
            .backgroundColor(this.palette.surfaceDim)
            .width('100%')
            .onClick(() => {
              const next = this.draftConditions.slice();
              next.push({ type: TYPE_WORKDAY, mode: MODE_YES, param: 0 });
              this.draftConditions = next;
            })

          if (this.draftConditions.length >= 2) {
            Row({ space: 10 }) {
              Text('条件关系：').fontSize(13).fontColor(this.palette.textDim)
              this.chip('且', this.draftAndOr === 'AND', () => {
                this.draftAndOr = 'AND';
              })
              this.chip('或', this.draftAndOr === 'OR', () => {
                this.draftAndOr = 'OR';
              })
            }
            .width('100%')
            .justifyContent(FlexAlign.Center)
          }
        }
        .width('100%')
        .padding({ left: 16, right: 16, bottom: 24 })
      }
      .layoutWeight(1)
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.palette.background)
  }

  @Builder
  settingRow(label: string, value: string, action: () => void) {
    Row() {
      Text(label).fontSize(16).fontColor(this.palette.text)
      Blank()
      Text(value).fontSize(14).fontColor(this.palette.accent)
      Text(' ›').fontSize(16).fontColor(this.palette.textDim).opacity(0.5)
    }
    .width('100%')
    .padding({ left: 24, right: 24, top: 14, bottom: 14 })
    .onClick(action)
  }

  @Builder
  switchRow(label: string, value: boolean, action: (v: boolean) => void) {
    Row() {
      Text(label).fontSize(16).fontColor(this.palette.text).layoutWeight(1)
      Toggle({ type: ToggleType.Switch, isOn: value })
        .selectedColor(this.palette.accent)
        .onChange(action)
    }
    .width('100%')
    .padding({ left: 20, right: 20, top: 6, bottom: 6 })
  }

  @Builder
  divider() {
    Divider().color(this.palette.border).margin({ left: 24, right: 24 })
  }

  /** 贪睡时长选择器，对应 Android 的 PickerDialog + WheelPicker。 */
  @Builder
  snoozePicker() {
    Column() {
      Column() {
        Text('贪睡时长').fontSize(18).fontColor(this.palette.text)
          .padding({ top: 20, bottom: 8 })
        TextPicker({ range: this.snoozeLabels(), selected: this.snoozeIndex() })
          .canLoop(false)
          .width('100%')
          .onChange((value: string | string[], index: number | number[]) => {
            // 滚轮到哪一档就立即生效，与 Android 的 onSelected 一致
            const opts = this.snoozeOptions();
            const i = index as number;
            if (i >= 0 && i < opts.length) {
              this.snoozeMinutes = opts[i];
            }
          })
        Text('确定').fontSize(15).fontColor(this.palette.accent)
          .padding({ top: 12, bottom: 20 })
          .onClick(() => {
            this.showSnoozePicker = false;
          })
      }
      .width('80%')
      .backgroundColor(this.palette.surface)
      .borderRadius(28)
      .padding({ left: 16, right: 16 })
    }
    .width('100%')
    .height('100%')
    .justifyContent(FlexAlign.Center)
    .backgroundColor('rgba(0, 0, 0, 0.4)')
    .onClick(() => {
      this.showSnoozePicker = false;
    })
  }

  build() {
    Stack() {
      Column() {
        // 标题栏
        Row() {
          Text('‹ 返回').fontSize(15).fontColor(this.palette.textDim)
            .onClick(() => {
              router.back();
            })
          Blank()
          Text(this.alarmId >= 0 ? '编辑闹钟' : '添加闹钟')
            .fontSize(17).fontColor(this.palette.text)
          Blank()
          if (this.alarmId >= 0) {
            Text('删除').fontSize(15).fontColor(this.palette.danger)
              .onClick(() => {
                this.removeAlarm();
              })
          } else {
            Text('    ').fontSize(15)
          }
        }
        .width('100%')
        .padding({ left: 16, right: 16, top: 14, bottom: 14 })

        if (!this.loaded) {
          Column() {
            LoadingProgress().width(40).height(40).color(this.palette.accent)
          }
          .layoutWeight(1)
          .width('100%')
          .justifyContent(FlexAlign.Center)
        } else {
          Scroll() {
            Column() {
              // 与 Android 的 TimePickerSection 对齐：两个独立的滚轮 + 中间的冒号，
              // 而不是 ArkUI 自带的 TimePicker —— 后者不能插冒号，底色和文字档位也对不上。
              Row() {
                this.wheel(PICKER_HOURS, this.hour, (i: number) => {
                  this.hour = i;
                  this.refreshPreview();
                })
                Text(':')
                  .fontSize(36)
                  .fontColor(this.palette.text)
                  .padding({ left: 8, right: 8 })
                this.wheel(PICKER_MINUTES, this.minute, (i: number) => {
                  this.minute = i;
                  this.refreshPreview();
                })
              }
              .width('100%')
              .padding({ left: 24, right: 24 })
              .alignItems(VerticalAlign.Center)

              if (this.previewText !== '') {
                Text('下次响铃：' + this.previewText)
                  .fontSize(13)
                  .fontColor(this.palette.accent)
                  .margin({ bottom: 8 })
              }

              this.divider()

              // 标签
              Row() {
                TextInput({ text: this.label, placeholder: '标签：起床、开会…' })
                  .fontSize(16)
                  .fontColor(this.palette.text)
                  .placeholderColor(this.palette.textDim)
                  .backgroundColor(Color.Transparent)
                  .layoutWeight(1)
                  .onChange((v: string) => {
                    this.label = v;
                  })
                Text('常用')
                  .fontSize(13)
                  .fontColor(this.palette.accent)
                  .onClick(() => {
                    this.showLabelMenu = !this.showLabelMenu;
                  })
              }
              .width('100%')
              .padding({ left: 12, right: 20, top: 4, bottom: 4 })

              if (this.showLabelMenu) {
                Flex({ wrap: FlexWrap.Wrap }) {
                  ForEach(LABEL_SUGGESTIONS, (s: string) => {
                    this.chip(s, this.label === s, () => {
                      this.label = s;
                      this.showLabelMenu = false;
                    })
                  }, (s: string) => s)
                }
                .width('100%')
                .padding({ left: 20, right: 20, bottom: 10 })
              }

              this.divider()

              this.settingRow('重复类型', this.repeatDisplayText(), () => {
                this.openRepeatEditor();
              })

              this.divider()

              this.settingRow('贪睡时长', this.snoozeMinutes + '分钟', () => {
                this.showSnoozePicker = true;
              })

              this.divider()

              this.switchRow('响铃后删除', this.deleteAfterRing, (v: boolean) => {
                this.deleteAfterRing = v;
              })

              this.divider()

              Button('保存')
                .fontSize(16)
                .fontColor(this.palette.onAccent)
                .backgroundColor(this.palette.accent)
                .width('90%')
                .height(46)
                .margin({ top: 24, bottom: 32 })
                .onClick(() => {
                  this.save();
                })
            }
            .width('100%')
          }
          .layoutWeight(1)
          .scrollBar(BarState.Off)
        }
      }
      .width('100%')
      .height('100%')
      .backgroundColor(this.palette.background)

      if (this.showRepeatEditor) {
        this.repeatEditorOverlay()
      }

      if (this.showSnoozePicker) {
        this.snoozePicker()
      }
    }
    .width('100%')
    .height('100%')
  }

  /**
   * 一列时间滚轮，对应 Android 的 WheelPicker：
   * 选中项用强调色加粗，紧邻的一项用正文色，更远的淡出；
   * 容器是圆角的 surfaceContainerHighest（这里映射到 surfaceHigh）。
   */
  @Builder
  wheel(items: string[], selected: number, onPick: (index: number) => void) {
    TextPicker({ range: items, selected: selected })
      .canLoop(true)
      .defaultPickerItemHeight(PICKER_ITEM_HEIGHT)
      .selectedTextStyle({ color: this.palette.accent, font: { size: 36, weight: FontWeight.Bold } })
      .textStyle({ color: this.palette.text, font: { size: 36 } })
      .disappearTextStyle({ color: withAlpha(this.palette.text, 0.25), font: { size: 36 } })
      .layoutWeight(1)
      .height(PICKER_ITEM_HEIGHT * PICKER_VISIBLE_COUNT)
      .backgroundColor(this.palette.surfaceHigh)
      .borderRadius(12)
      .onChange((value: string | string[], index: number | number[]) => {
        // 单列滚轮给的是标量；联合类型只是 TextPicker 多列的遗留签名，这里收窄回来。
        onPick(typeof index === 'number' ? index : index[0]);
      })
  }
}
