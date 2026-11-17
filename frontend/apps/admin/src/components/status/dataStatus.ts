// 数据状态（草稿 → 启用 → 停用）的前端公共逻辑。规则见后端 platform/data/DataStatus.java：
// - 草稿：其他数据选不到它，可以删除，编码可以改；
// - 启用：可以被引用，不能删除，只能停用；
// - 停用：新数据选不到它，历史数据照常显示，可以重新启用。
import { ElMessageBox } from 'element-plus'
import type { FieldOption, SearchField } from '@/components/list/types'
import { i18n } from '@/locales'
import { showError, showSuccess } from '@/utils/feedback'

export type DataStatus = 'DRAFT' | 'ACTIVE' | 'INACTIVE'
export const DATA_STATUSES: DataStatus[] = ['DRAFT', 'ACTIVE', 'INACTIVE']

export const STATUS_OPTIONS: FieldOption[] = DATA_STATUSES.map((s) => ({ value: s, label: `status.${s}` }))

/** 列表页的"状态"查询条件。 */
export function statusSearchField(key = 'status'): SearchField {
  return { key, label: 'common.status', type: 'select', width: 110, options: STATUS_OPTIONS }
}

export const canDelete = (status: DataStatus) => status === 'DRAFT'
export const canActivate = (status: DataStatus) => status !== 'ACTIVE'
export const canDeactivate = (status: DataStatus) => status === 'ACTIVE'
/** 只有草稿能改编码。 */
export const codeEditable = (status: DataStatus | undefined) => status === undefined || status === 'DRAFT'

interface StatusApi {
  activate: (ids: number[]) => Promise<void>
  deactivate: (ids: number[]) => Promise<void>
}

/** 启用、停用（单条和批量）。停用前先确认；成功后调用 reload 刷新列表。 */
export function useDataStatusActions(api: StatusApi, reload: () => void) {
  const t = i18n.global.t

  async function activate(ids: number[]) {
    if (ids.length === 0) return
    try {
      await api.activate(ids)
      showSuccess(t('common.activated'))
      reload()
    } catch (error) {
      showError(error)
    }
  }

  async function deactivate(ids: number[]) {
    if (ids.length === 0) return
    try {
      await ElMessageBox.confirm(t('common.deactivateConfirm', { count: ids.length }), t('common.confirmTitle'), {
        type: 'warning',
      })
    } catch {
      return
    }
    try {
      await api.deactivate(ids)
      showSuccess(t('common.deactivated'))
      reload()
    } catch (error) {
      showError(error)
    }
  }

  return { activate, deactivate }
}
