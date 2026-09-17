/**
 * 重复规则，对应 Android 的 data/RepeatConfig.kt。
 * 纯逻辑，与平台无关，判断结果必须和 Android 侧逐字一致。
 */

/** 单条重复条件。 */
export interface RepeatCondition {
  /** WORKDAY, HOLIDAY, LAST_REST, BEFORE_REST, NTH_WORKDAY, DAY_OF_WEEK, SHIFT */
  type: string;
  /** YES, NO, IGNORE */
  mode: string;
  /** N 天 / 星期位掩码 / 轮班参数 */
  param: number;
}

/** 完整重复配置：条件列表 + AND/OR 组合方式。 */
export interface RepeatConfig {
  conditions: RepeatCondition[];
  andOr: string;
}

export const AND: string = 'AND';
export const OR: string = 'OR';

export const MODE_YES: string = 'YES';
export const MODE_NO: string = 'NO';
export const MODE_IGNORE: string = 'IGNORE';

export const TYPE_WORKDAY: string = 'WORKDAY';
export const TYPE_HOLIDAY: string = 'HOLIDAY';
export const TYPE_LAST_REST: string = 'LAST_REST';
export const TYPE_BEFORE_REST: string = 'BEFORE_REST';
export const TYPE_NTH_WORKDAY: string = 'NTH_WORKDAY';
export const TYPE_DAY_OF_WEEK: string = 'DAY_OF_WEEK';
export const TYPE_SHIFT: string = 'SHIFT';

/** JSON 反序列化的中间类型：字段可能缺失，访问时要兜底。 */
interface RawCondition {
  type?: string;
  mode?: string;
  param?: number;
}

interface RawConfig {
  conditions?: RawCondition[];
  andOr?: string;
}

/** 与 Android 的 JSONObject.optInt(key, default) 等价：缺失或类型不对时取默认值。 */
function optNumber(v: number | undefined, fallback: number): number {
  return typeof v === 'number' && !Number.isNaN(v) ? v : fallback;
}

function optString(v: string | undefined, fallback: string): string {
  return typeof v === 'string' ? v : fallback;
}

export function emptyConfig(): RepeatConfig {
  return { conditions: [], andOr: AND };
}

export function toJson(config: RepeatConfig): string {
  // 手写序列化而不是 JSON.stringify：字段顺序与 Android 的 org.json 输出一致，
  // 两端导出的 repeatConfig 字符串可以逐字节比对，排查差异时省事。
  const parts: string[] = [];
  for (let i = 0; i < config.conditions.length; i++) {
    const c = config.conditions[i];
    parts.push('{"type":' + JSON.stringify(c.type) +
      ',"mode":' + JSON.stringify(c.mode) +
      ',"param":' + Math.trunc(c.param) + '}');
  }
  return '{"andOr":' + JSON.stringify(config.andOr) +
    ',"conditions":[' + parts.join(',') + ']}';
}

/** 解析失败返回 null，与 Android 侧 fromJson 的行为一致。 */
export function fromJson(json: string): RepeatConfig | null {
  if (json === undefined || json === null || json.trim() === '') {
    return null;
  }
  try {
    const raw = JSON.parse(json) as RawConfig;
    if (raw === null || raw === undefined || typeof raw !== 'object') {
      return null;
    }
    const conditions: RepeatCondition[] = [];
    const rawConditions = raw.conditions;
    if (rawConditions !== undefined && rawConditions !== null) {
      for (let i = 0; i < rawConditions.length; i++) {
        const item = rawConditions[i];
        const type = optString(item.type, '');
        // Android 用 getString，缺字段会抛异常并被 catch 成 null；这里同样视为解析失败。
        if (type === '') {
          return null;
        }
        conditions.push({
          type: type,
          mode: optString(item.mode, ''),
          param: optNumber(item.param, 0)
        });
      }
    }
    return { conditions: conditions, andOr: optString(raw.andOr, AND) };
  } catch (e) {
    return null;
  }
}

/** 解析失败时退化为空配置，用于调用方不关心失败的场景。 */
export function parseConfig(json: string): RepeatConfig {
  const parsed = fromJson(json);
  return parsed !== null ? parsed : emptyConfig();
}

/** 是否存在任一未被忽略的条件。 */
export function isActive(config: RepeatConfig): boolean {
  for (let i = 0; i < config.conditions.length; i++) {
    if (config.conditions[i].mode !== MODE_IGNORE) {
      return true;
    }
  }
  return false;
}
