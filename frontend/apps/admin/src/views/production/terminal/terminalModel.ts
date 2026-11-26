// 工位终端的纯逻辑（2026-11-25）：本机记住的设置、结果参数的转换、处理结果的颜色、提示音。
// 页面只管显示，规则都在这里，方便测试。
import type { TerminalEventResult, TerminalEventType, TerminalParam } from '@/api/terminal'

/** 本机记住的设置：这台工控机是哪个工位、每个工位用哪台设备、过站方式。只存在这个浏览器里 */
export interface TerminalPrefs {
  station: string | null
  mode: TerminalEventType
  equipment: Record<string, string>
}

const KEY = 'wisdymes.terminal'
const DEFAULT_PREFS: TerminalPrefs = { station: null, mode: 'PASS', equipment: {} }
const MODES: TerminalEventType[] = ['IN', 'OUT', 'PASS']

/** 读本机设置；浏览器禁用了本地存储、内容损坏时用默认值（默认一步过站） */
export function loadPrefs(storage: Pick<Storage, 'getItem'> | null = safeStorage()): TerminalPrefs {
  try {
    const raw = storage?.getItem(KEY)
    if (!raw) return { ...DEFAULT_PREFS, equipment: {} }
    const parsed = JSON.parse(raw) as Partial<TerminalPrefs>
    return {
      station: typeof parsed.station === 'string' && parsed.station ? parsed.station : null,
      mode: MODES.includes(parsed.mode as TerminalEventType) ? (parsed.mode as TerminalEventType) : 'PASS',
      equipment: parsed.equipment && typeof parsed.equipment === 'object' ? { ...parsed.equipment } : {},
    }
  } catch {
    return { ...DEFAULT_PREFS, equipment: {} }
  }
}

export function savePrefs(prefs: TerminalPrefs, storage: Pick<Storage, 'setItem'> | null = safeStorage()) {
  try {
    storage?.setItem(KEY, JSON.stringify(prefs))
  } catch {
    // 存不了就算了：下次打开再选一次工位
  }
}

function safeStorage(): Storage | null {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

/** 每次扫码生成一个事件编号；网络重试时用同一个，后端保证只处理一次 */
export function newEventId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') return crypto.randomUUID()
  // 老浏览器：按 UUID v4 格式拼一个
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16)
  })
}

export type ParamValue = string | boolean | null | undefined

/**
 * 把人工录入的结果参数转成要发给后端的值：数值转成数字，是否转成布尔，文本去掉首尾空格；没填的不发。
 * 必填参数没填、数值格式不对时放进 missing / invalid，页面提示后不提交。
 */
export function collectParams(defs: TerminalParam[], values: Record<string, ParamValue>) {
  const params: Record<string, string | number | boolean> = {}
  const missing: string[] = []
  const invalid: string[] = []
  for (const def of defs) {
    const value = values[def.code]
    if (def.dataType === 'BOOLEAN') {
      if (typeof value === 'boolean') params[def.code] = value
      else if (def.required) missing.push(def.code)
      continue
    }
    const text = typeof value === 'string' ? value.trim() : ''
    if (!text) {
      if (def.required) missing.push(def.code)
      continue
    }
    if (def.dataType === 'NUMBER') {
      const n = Number(text)
      if (!Number.isFinite(n)) invalid.push(def.code)
      else params[def.code] = n
    } else {
      params[def.code] = text
    }
  }
  return { params, missing, invalid }
}

export type Tone = 'ok' | 'partial' | 'rejected'

/** 处理结果的颜色：全部成功绿色，一托里部分被拒绝黄色，全部被拒绝红色 */
export function toneOf(result: Pick<TerminalEventResult, 'status'>): Tone {
  if (result.status === 'OK') return 'ok'
  if (result.status === 'PARTIAL') return 'partial'
  return 'rejected'
}

/** 出站、一步过站要不要先弹出结果窗口：工序有要人工录入的结果参数时要 */
export function needsResultDialog(mode: TerminalEventType, params: TerminalParam[]): boolean {
  return mode !== 'IN' && params.length > 0
}

/** 提示音：成功短促的高音，被拒绝长一点的低音。浏览器不支持或还没有用户操作时静默 */
export function beep(tone: Tone) {
  try {
    const AudioCtx =
      window.AudioContext ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
    if (!AudioCtx) return
    const ctx = new AudioCtx()
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.type = 'square'
    osc.frequency.value = tone === 'ok' ? 1320 : tone === 'partial' ? 660 : 220
    gain.gain.value = 0.08
    osc.connect(gain)
    gain.connect(ctx.destination)
    const seconds = tone === 'ok' ? 0.08 : 0.45
    osc.start()
    osc.stop(ctx.currentTime + seconds)
    osc.onended = () => void ctx.close()
  } catch {
    // 没有声音也不影响使用
  }
}
