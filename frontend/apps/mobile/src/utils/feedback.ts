// 成功、失败的声音和震动（2026-11-26）：车间里吵，PDA 上光看屏幕不够。
export type Tone = 'ok' | 'warn' | 'fail'

const PATTERN: Record<Tone, number[]> = { ok: [60], warn: [80, 60, 80], fail: [300, 100, 300] }
const FREQ: Record<Tone, number> = { ok: 880, warn: 660, fail: 220 }

export function vibrationPattern(tone: Tone): number[] {
  return PATTERN[tone]
}

export function signal(tone: Tone) {
  try {
    navigator.vibrate?.(PATTERN[tone])
  } catch {
    // 不支持震动
  }
  try {
    const Ctx =
      window.AudioContext ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
    if (!Ctx) return
    const ctx = new Ctx()
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.frequency.value = FREQ[tone]
    gain.gain.value = 0.2
    osc.connect(gain)
    gain.connect(ctx.destination)
    osc.start()
    osc.stop(ctx.currentTime + (tone === 'fail' ? 0.45 : 0.15))
    osc.onended = () => void ctx.close()
  } catch {
    // 不支持声音
  }
}
