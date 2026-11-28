// 移动端的纯逻辑（2026-11-26）：首页能用哪些功能、数量显示、消耗、收料还能收多少。
export interface Tile {
  key: 'feeding' | 'receive'
  route: string
  icon: string
}

const TILES: (Tile & { permission: string })[] = [
  { key: 'feeding', route: '/feeding', icon: 'logistics', permission: 'production.feeding.use' },
  { key: 'receive', route: '/receive', icon: 'records-o', permission: 'production.materialRequest.receive' },
]

/** 首页按权限显示功能 */
export function tilesFor(can: (permission: string) => boolean): Tile[] {
  return TILES.filter((t) => can(t.permission)).map(({ permission: _, ...t }) => t)
}

export function formatQty(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === '') return ''
  const n = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(n)) return String(value)
  return String(Number(n.toFixed(6)))
}

export function consumption(current: number, remaining: number | null | undefined): number {
  if (remaining === null || remaining === undefined) return 0
  return Number((current - remaining).toFixed(6))
}

/** 输入框里的数字（空 = undefined） */
export function parseQty(text: string | number | null | undefined): number | undefined {
  if (text === null || text === undefined || String(text).trim() === '') return undefined
  const n = Number(text)
  return Number.isFinite(n) ? n : undefined
}

/** 一行还能收多少：申请数 − 已收 − 本次已经扫进来的 */
export function openQty(requestQty: number, receivedQty: number, scanned: number): number {
  return Math.max(0, Number((requestQty - receivedQty - scanned).toFixed(6)))
}
