// 工艺流程编辑的操作（流程图和表格两个视图共用）。每个操作先按 routeModel 里的规则检查，
// 不合法就提示原因、不改数据，所以页面上做不出后端不接受的结构。
// "当前段"（active）：点工序面板里的工序，就加到当前段的末尾；工序面板按当前段的产线筛选。
// 点一段、点一个步骤、新建一段，都会把它变成当前段。
import { ElMessage } from 'element-plus'
import { computed, ref, type Ref } from 'vue'
import type { FormOptions, OperationChoice } from '@/api/route'
import { i18n } from '@/locales'
import {
  type EditBranch,
  cleanReferences,
  insertError,
  insertStep,
  locate,
  moveStep,
  newBranch,
  removeBranch as removeBranchFrom,
  removeStep,
  segmentsOf,
} from './routeModel'

export type Selection = { type: 'step'; operationId: string } | { type: 'branch'; key: string } | null

export function useRouteEditor(branches: Ref<EditBranch[]>, options: Ref<FormOptions>) {
  const t = i18n.global.t
  const selection = ref<Selection>(null)
  const operations = computed(() => new Map(options.value.operations.map((o) => [o.id, o])))

  const branchOf = (key: string) => branches.value.find((b) => b.key === key)

  /** 当前段（或 NG 分支）：选中的线、选中步骤所在的线；都没有时是第一个空段，再没有就是最后一段 */
  const active = computed<EditBranch | undefined>(() => {
    const s = selection.value
    if (s?.type === 'branch') return branchOf(s.key)
    if (s?.type === 'step') return locate(branches.value, s.operationId)?.branch
    const segments = segmentsOf(branches.value)
    return segments.find((b) => b.steps.length === 0) ?? segments.at(-1)
  })

  /** 把工序插到某段的第 index 步（不合法时提示并返回 false） */
  function insert(branchKey: string, index: number, op: OperationChoice): boolean {
    const branch = branchOf(branchKey)
    if (!branch) return false
    const error = insertError(branches.value, branch, op, operations.value)
    if (error) {
      ElMessage.warning(t(error, { code: op.code }))
      return false
    }
    insertStep(branch, index, op.id)
    branches.value = cleanReferences(branches.value)
    return true
  }

  /** 插在某一步后面 */
  function insertAfter(operationId: string, op: OperationChoice): boolean {
    const at = locate(branches.value, operationId)
    return at ? insert(at.branch.key, at.index + 1, op) : false
  }

  /** 点工序面板里的工序：选中的是步骤时插在它后面（并选中新步骤），否则加到当前段的末尾 */
  function append(op: OperationChoice): boolean {
    const s = selection.value
    if (s?.type === 'step') {
      const ok = insertAfter(s.operationId, op)
      if (ok) selection.value = { type: 'step', operationId: op.id }
      return ok
    }
    const branch = active.value
    return branch ? insert(branch.key, branch.steps.length, op) : false
  }

  function remove(operationId: string) {
    const at = locate(branches.value, operationId)
    branches.value = removeStep(branches.value, operationId)
    if (selection.value?.type === 'step' && selection.value.operationId === operationId) {
      selection.value = at && branchOf(at.branch.key) ? { type: 'branch', key: at.branch.key } : null
    }
  }

  function move(operationId: string, delta: -1 | 1) {
    const at = locate(branches.value, operationId)
    if (!at) return
    moveStep(at.branch, operationId, delta)
    branches.value = cleanReferences(branches.value)
  }

  /** 新建一段；给了 fromKey 时，那一段流向新段（"接下一段"） */
  function addSegment(fromKey: string | null = null) {
    const from = fromKey ? branchOf(fromKey) : undefined
    const segment = newBranch('SEGMENT')
    // 新段排在 from 后面（列表顺序 = 段的编号），否则排在所有段后面、NG 分支前面
    const list = [...branches.value]
    const at = from ? list.indexOf(from) + 1 : list.filter((b) => b.kind === 'SEGMENT').length
    list.splice(at, 0, segment)
    if (from) from.nextKey = segment.key
    branches.value = cleanReferences(list)
    selection.value = { type: 'branch', key: segment.key }
  }

  /** 这一段流向另一段（合并到）；null = 改成最后一段 */
  function setNext(key: string, nextKey: string | null) {
    const branch = branchOf(key)
    if (!branch) return
    branch.nextKey = nextKey
    branches.value = cleanReferences(branches.value)
  }

  /** 从这一步拉出 NG 分支（默认回到这一步复测，次数由这一步的工序复投次数限制） */
  function addNg(sourceOperationId: string) {
    const branch = newBranch('NG', {
      targetOperationId: sourceOperationId,
      endType: 'RETURN',
      returnOperationId: sourceOperationId,
    })
    branches.value = [...branches.value, branch]
    selection.value = { type: 'branch', key: branch.key }
  }

  function removeBranch(key: string) {
    branches.value = removeBranchFrom(branches.value, key)
    selection.value = null
  }

  /** 改了返回点这类结构字段以后调用 */
  function refresh() {
    branches.value = cleanReferences(branches.value)
  }

  return {
    selection,
    operations,
    active,
    branchOf,
    insert,
    insertAfter,
    append,
    remove,
    move,
    addSegment,
    setNext,
    addNg,
    removeBranch,
    refresh,
  }
}

export type RouteEditor = ReturnType<typeof useRouteEditor>
