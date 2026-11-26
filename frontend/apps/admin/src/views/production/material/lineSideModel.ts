// 物料与线边页面的纯逻辑（2026-11-26）：单据类型和页面入口的对应、状态标签颜色、数量显示、
// 收料还能收多少、期初导入的粘贴解析。
import { parseClipboard } from '@/components/grid/pasteGrid'
import type { MaterialRequestLine, RequestStatus, RequestType, StockImportRow } from '@/api/lineSide'

/** 菜单入口（领料申请、补料申请、退料）和单据类型的对应 */
export type RequestScope = 'pick' | 'supplement' | 'return'
export const SCOPE_TYPE: Record<RequestScope, RequestType> = {
  pick: 'PICK',
  supplement: 'SUPPLEMENT',
  return: 'RETURN',
}

export const STATUS_TAG: Record<RequestStatus, 'info' | 'primary' | 'success' | 'warning'> = {
  DRAFT: 'info',
  SUBMITTED: 'primary',
  CLOSED: 'success',
  CANCELLED: 'warning',
}

/** 数量显示：最多 6 位小数，去掉末尾的 0 */
export function formatQty(value: number | string | null | undefined): string {
  if (value === null || value === undefined || value === '') return ''
  const n = typeof value === 'number' ? value : Number(value)
  if (!Number.isFinite(n)) return String(value)
  return String(Number(n.toFixed(6)))
}

/** 一行还能收多少（申请数 − 已收数，最少 0） */
export function openQty(line: Pick<MaterialRequestLine, 'requestQty' | 'receivedQty'>): number {
  return Math.max(0, Number((line.requestQty - line.receivedQty).toFixed(6)))
}

/** 补料、退料必须选原因 */
export function needsReason(type: RequestType): boolean {
  return type !== 'PICK'
}

/**
 * 期初导入：从 Excel 粘贴，列的顺序是 线边库编码、物料编码、批次号、数量、供应商批次、有效期至。
 * 第一行如果是表头（数量那一格不是数字）就跳过；全空的行跳过。
 */
export function parseStockImport(text: string): StockImportRow[] {
  const rows = parseClipboard(text)
    .map((cells) => cells.map((c) => c.trim()))
    .filter((cells) => cells.some((c) => c !== ''))
  if (rows.length > 0 && rows[0]![3] !== undefined && rows[0]![3] !== '' && Number.isNaN(Number(rows[0]![3].replace(/,/g, '')))) {
    rows.shift()
  }
  return rows.map((c) => ({
    warehouseCode: c[0] ?? '',
    materialCode: c[1] ?? '',
    lotNo: c[2] ?? '',
    quantity: c[3] ?? '',
    supplierLot: c[4] ?? '',
    expiryDate: c[5] ?? '',
  }))
}
