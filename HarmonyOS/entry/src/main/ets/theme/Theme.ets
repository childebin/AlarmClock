import { MODE_DARK, MODE_LIGHT, MODE_SYSTEM } from '../data/ThemePreferences';

/**
 * 配色，对应 Android 的 ui/theme/Color.kt + Theme.kt。
 *
 * 色值取自 Compose Material3 1.3.1 的 ColorLightTokens / ColorDarkTokens
 * （即 lightColorScheme() / darkColorScheme() 的默认值），
 * 其中 primary 用 Android 侧显式覆盖的 Purple40 / Purple80 副本来保证两边一致。
 *
 * Android 在 Android 12+ 上会改用壁纸动态取色，那套颜色随设备而变、没有固定值，
 * 这里对齐的是 Color.kt 那份固定基线。
 */

export interface Palette {
  /** 页面底色 */
  background: string;
  /** 卡片底色（启用态闹钟卡、弹层容器） */
  surface: string;
  /** 卡片底色（关闭态闹钟卡、输入控件底） */
  surfaceDim: string;
  /** 更高一档的容器底色（选择器弹层） */
  surfaceHigh: string;
  /** 主文字 */
  text: string;
  /** 次要文字 */
  textDim: string;
  /** 强调色 */
  accent: string;
  /** 强调色之上的文字 */
  onAccent: string;
  /** 强调色容器（顶栏、选中项底色） */
  accentContainer: string;
  /** 强调色容器之上的文字 */
  onAccentContainer: string;
  /** 危险操作 / 错误文字 */
  danger: string;
  /** 危险色之上的文字 */
  onDanger: string;
  /** 错误容器（权限提示卡底色） */
  dangerContainer: string;
  /** 错误容器之上的文字 */
  onDangerContainer: string;
  /** 分隔线 */
  border: string;
}

const DARK: Palette = {
  background: '#141218',
  surface: '#2B2930',
  surfaceDim: '#1D1B20',
  surfaceHigh: '#36343B',
  text: '#E6E0E9',
  textDim: '#CAC4D0',
  accent: '#D0BCFF',
  onAccent: '#381E72',
  accentContainer: '#4F378B',
  onAccentContainer: '#EADDFF',
  danger: '#F2B8B5',
  onDanger: '#601410',
  dangerContainer: '#8C1D18',
  onDangerContainer: '#F9DEDC',
  border: '#49454F'
};

const LIGHT: Palette = {
  background: '#FEF7FF',
  surface: '#ECE6F0',
  surfaceDim: '#F7F2FA',
  surfaceHigh: '#E6E0E9',
  text: '#1D1B20',
  textDim: '#49454F',
  accent: '#6650A4',
  onAccent: '#FFFFFF',
  accentContainer: '#EADDFF',
  onAccentContainer: '#21005D',
  danger: '#B3261E',
  onDanger: '#FFFFFF',
  dangerContainer: '#F9DEDC',
  onDangerContainer: '#410E0B',
  border: '#CAC4D0'
};

/**
 * 给调色板里的 "#RRGGBB" 叠一个透明度，对应 Android 的 color.copy(alpha = x)。
 * ArkUI 的字体颜色不认 Color 对象带 alpha 的写法，只能拼成 rgba()。
 */
export function withAlpha(hex: string, alpha: number): string {
  const r = parseInt(hex.slice(1, 3), 16);
  const g = parseInt(hex.slice(3, 5), 16);
  const b = parseInt(hex.slice(5, 7), 16);
  return 'rgba(' + r + ', ' + g + ', ' + b + ', ' + alpha + ')';
}

/** 跟随系统时，用系统当前的深浅色决定取哪一套。 */
export function resolvePalette(mode: number, systemIsDark: boolean): Palette {
  if (mode === MODE_DARK) {
    return DARK;
  }
  if (mode === MODE_LIGHT) {
    return LIGHT;
  }
  return systemIsDark ? DARK : LIGHT;
}

export { MODE_DARK, MODE_LIGHT, MODE_SYSTEM };
