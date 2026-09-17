import { Alarm } from '../model/Alarm';
import { RepeatCondition, parseConfig, isActive, MODE_NO } from '../model/RepeatConfig';
import { REPEAT_WORKDAY, REPEAT_WORKDAY_NOT_BEFORE, REPEAT_NON_WORKDAY, REPEAT_BEFORE_REST,
  REPEAT_NTH_WORKDAY, REPEAT_SHIFT, packShift, shiftWorkDays, shiftRestDays } from '../data/HolidayRepository';

/**
 * 把重复规则渲染成一行中文短标签，对应 Android 的 ui/screen/RepeatLabelFormatter.kt。
 * 主页与编辑页共用，避免两处显示不一致。
 */

const DAY_NAMES: string[] = ['日', '一', '二', '三', '四', '五', '六'];

function selectedDayNames(mask: number): string[] {
  const names: string[] = [];
  for (let bit = 0; bit <= 6; bit++) {
    if (((mask >> bit) & 1) === 1) {
      names.push(DAY_NAMES[bit]);
    }
  }
  return names;
}

function conditionLabel(type: string, param: number): string {
  switch (type) {
    case 'WORKDAY':
      return '工作日';
    case 'HOLIDAY':
      return '节假日';
    case 'LAST_REST':
      return '节假日最后一天';
    case 'BEFORE_REST':
      return '节前' + Math.max(1, param) + '天';
    case 'NTH_WORKDAY':
      return '第' + Math.max(1, param) + '工作日';
    case 'DAY_OF_WEEK': {
      const sel = selectedDayNames(param);
      return sel.length === 0 ? '每周' : sel.join('/');
    }
    case 'SHIFT':
      return '轮班(上' + shiftWorkDays(param) + '休' + shiftRestDays(param) + ')';
    default:
      return type;
  }
}

export function formatRepeatLabel(repeatDays: number, repeatOffset: number = 0,
  repeatConfig: string = '', customMode: boolean = false, emptyText: string = ''): string {
  // 新的多条件格式
  if (repeatConfig.trim() !== '' && isActive(parseConfig(repeatConfig))) {
    const cfg = parseConfig(repeatConfig);
    const parts: string[] = [];
    for (let i = 0; i < cfg.conditions.length; i++) {
      const cond: RepeatCondition = cfg.conditions[i];
      const label = conditionLabel(cond.type, cond.param);
      parts.push(cond.mode === MODE_NO ? '不' + label : label);
    }
    return parts.join(cfg.andOr === 'AND' ? ' 且 ' : ' 或 ');
  }

  // 旧的自定义星期模式，只在编辑页有意义
  if (customMode) {
    const sel = selectedDayNames(repeatDays);
    return sel.length === 0 ? '自定义' : '自定义(' + sel.join(' ') + ')';
  }

  if (repeatDays === 0) {
    return emptyText;
  }

  if ((repeatDays & REPEAT_WORKDAY) !== 0) {
    return '法定工作日';
  }
  if ((repeatDays & REPEAT_WORKDAY_NOT_BEFORE) !== 0) {
    return '工作日(不含节前)';
  }
  if ((repeatDays & REPEAT_NON_WORKDAY) !== 0) {
    return '法定节假日';
  }
  if ((repeatDays & REPEAT_BEFORE_REST) !== 0) {
    return '法定节假日前' + repeatOffset + '天';
  }
  if ((repeatDays & REPEAT_NTH_WORKDAY) !== 0) {
    return '法定工作日第' + repeatOffset + '天';
  }
  if ((repeatDays & REPEAT_SHIFT) !== 0) {
    // 没打包过轮班参数的旧数据按 上5休2 显示，与 Android 的兜底一致
    const offset = repeatOffset >= 16 ? repeatOffset : packShift(5, 2);
    return '轮班(上' + shiftWorkDays(offset) + '休' + shiftRestDays(offset) + ')';
  }
  if (repeatDays === 0x7F) {
    return '每天';
  }
  if (repeatDays === 62) {
    return '周一至周五';
  }
  if (repeatDays === 65) {
    return '周末';
  }
  const sel = selectedDayNames(repeatDays);
  return sel.length === 0 ? '未设置' : sel.join(' ');
}

export function formatRepeatLabelOf(alarm: Alarm): string {
  return formatRepeatLabel(alarm.repeatDays, alarm.repeatOffset, alarm.repeatConfig);
}
