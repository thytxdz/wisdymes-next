// 工艺流程图的自动排版：位置完全由结构算出来，用户不拖节点位置，所以画出来总是整齐的。
// - 每段是一条横向的泳道（lane），泳道头上显示段号、产线；段里的步骤从左到右排；
// - 段从左往右流：最后一段在最右边，流向它的段排在它左边；只有一段流入时（接续）排在同一行，
//   几段流入时（合并）上下排开、它自己在中间；最后一段后面接"产出"节点（只有一个最后一段时）；
// - 还没汇到一起的几组段上下叠放；
// - NG 分支排在最下面，每条一行，从来源步骤那一列开始；走完回到返回点（虚线）或接一个"待处置"节点。
import type { Edge, Node } from '@vue-flow/core'
import { MarkerType } from '@vue-flow/core'
import type { OperationChoice } from '@/api/route'
import { type EditBranch, type EditStep, finals, incoming, locate, segmentsOf } from './routeModel'

/** 步骤节点宽度、一列的宽度（节点 + 间距） */
export const NODE_W = 160
export const COL = 200
/** 泳道（不含内边距）的最小宽度 */
const MIN_LANE = 250
/** 两段之间的水平间距 */
const SEG_GAP = 80
/** 泳道的内边距、泳道头高度、步骤节点高度、一行的高度 */
const PAD = 14
const HEADER = 66
const NODE_H = 66
export const ROW = HEADER + NODE_H + PAD + 46

export interface StepNodeData {
  operationId: string
  branchKey: string
  branchKind: EditBranch['kind']
  op: OperationChoice | undefined
  /** 在所属段的某条产线上没有工位 */
  gap: boolean
}

export interface LaneNodeData {
  branchKey: string
  width: number
  height: number
}

export interface PlaceholderNodeData {
  branchKey: string
}

export interface TerminalNodeData {
  variant: 'output' | 'hold'
  text: string
}

export interface LayoutTexts {
  ok: string
  ng: string
  /** 回流线上标回到的那一步的工序复投次数 */
  loops: (n: number) => string
  /** 安全流转时间，标在这一步出去的连线上 */
  transfer: (h: number) => string
  product: string
  hold: string
}

export function layout(
  branches: EditBranch[],
  operations: Map<string, OperationChoice>,
  gaps: Set<string>,
  outputName: (materialId: string | null) => string,
  texts: LayoutTexts,
): { nodes: Node[]; edges: Edge[] } {
  const lanes: Node[] = []
  const nodes: Node[] = []
  const edges: Edge[] = []
  const position = new Map<string, { x: number; y: number }>()
  const ngSources = new Set(branches.filter((b) => b.kind === 'NG').map((b) => b.targetOperationId))
  // 泳道头要放段号、标签、"下一段"按钮，所以只有一步的段也至少这么宽
  const width = (b: EditBranch) => Math.max(Math.max(b.steps.length, 1) * COL - (COL - NODE_W), MIN_LANE)

  // 一段（或 NG 分支）：泳道 + 步骤（空的放一个"加工序"占位），返回第一个和最后一个节点的 ID
  const placeBranch = (b: EditBranch, x: number, y: number): { first: string; last: string } => {
    const laneData: LaneNodeData = { branchKey: b.key, width: width(b) + PAD * 2, height: HEADER + NODE_H + PAD }
    lanes.push({
      id: `lane-${b.key}`,
      type: 'lane',
      position: { x: x - PAD, y: y - HEADER },
      data: laneData,
      zIndex: 0,
    })
    if (b.steps.length === 0) {
      const id = `ph-${b.key}`
      const data: PlaceholderNodeData = { branchKey: b.key }
      nodes.push({ id, type: 'placeholder', position: { x, y }, data, zIndex: 1 })
      return { first: id, last: id }
    }
    b.steps.forEach((s, i) => {
      const at = { x: x + i * COL, y }
      position.set(s.operationId, at)
      const data: StepNodeData = {
        operationId: s.operationId,
        branchKey: b.key,
        branchKind: b.kind,
        op: operations.get(s.operationId),
        gap: gaps.has(s.operationId),
      }
      nodes.push({ id: s.operationId, type: 'step', position: at, data, zIndex: 1 })
      if (i > 0) nextEdge(b.steps[i - 1]!.operationId, s.operationId, 'normal')
    })
    return { first: b.steps[0]!.operationId, last: b.steps.at(-1)!.operationId }
  }

  const transferLabel = (step: EditStep | undefined) =>
    step?.safeTransferHours != null ? texts.transfer(step.safeTransferHours) : ''
  const stepOf = (operationId: string) => {
    const at = locate(branches, operationId)
    return at?.branch.steps[at.index]
  }
  function edge(from: string, to: string, kind: 'normal' | 'ok' | 'ng' | 'back' | 'feed', label = '') {
    edges.push({
      id: `e-${from}-${to}-${kind}`,
      source: from,
      target: to,
      type: kind === 'back' ? 'default' : 'smoothstep',
      label: label || undefined,
      class: `route-edge route-edge-${kind}`,
      markerEnd: MarkerType.ArrowClosed,
      zIndex: 2,
      // 节点的连接点：left 进、right 出、top 进（NG）、bottom 出（NG、回流）、bottom-in 进（回流）
      sourceHandle: kind === 'ng' || kind === 'back' ? 'bottom' : 'right',
      targetHandle: kind === 'back' ? 'bottom-in' : kind === 'ng' ? 'top' : 'left',
    })
  }
  // 从某一步出去的正常连线：来源有 NG 分支时标 OK
  function nextEdge(from: string, to: string, kind: 'normal' | 'feed', extra = '') {
    const ok = ngSources.has(from)
    const label = [ok ? texts.ok : '', extra, transferLabel(stepOf(from))].filter(Boolean).join(' · ')
    edge(from, to, ok ? 'ok' : kind, label)
  }

  // ---------- 段：从最后一段往左排 ----------
  const segments = segmentsOf(branches)
  const rowsOf = (b: EditBranch): number => {
    const from = incoming(branches, b.key)
    return from.length === 0 ? 1 : from.reduce((sum, x) => sum + rowsOf(x), 0)
  }
  const ends = new Map<string, { first: string; last: string }>()
  // 把 b 放在 x 开始的位置，占 top 开始的若干行；返回它所在的行
  const placeTree = (b: EditBranch, x: number, top: number): number => {
    const from = incoming(branches, b.key)
    let row = top
    if (from.length > 0) {
      const rows: number[] = []
      let next = top
      for (const f of from) {
        rows.push(placeTree(f, x - SEG_GAP - width(f), next))
        next += rowsOf(f)
      }
      row = (rows[0]! + rows.at(-1)!) / 2
    }
    ends.set(b.key, placeBranch(b, x, row * ROW))
    return row
  }
  let top = 0
  for (const root of finals(branches)) {
    placeTree(root, 0, top)
    top += rowsOf(root)
  }
  // 段之间的连线：上一段最后一步 → 下一段第一步，标产出物料
  for (const b of segments) {
    if (!b.nextKey || !ends.has(b.key) || !ends.has(b.nextKey)) continue
    const merge = incoming(branches, b.nextKey).length > 1
    nextEdge(ends.get(b.key)!.last, ends.get(b.nextKey)!.first, merge ? 'feed' : 'normal', outputName(b.outputMaterialId))
  }
  // 只有一个最后一段时，后面接"产出"节点
  const roots = finals(branches)
  if (roots.length === 1) {
    const root = roots[0]!
    const end = ends.get(root.key)!
    const lastPos = position.get(end.last) ?? nodes.find((n) => n.id === end.last)!.position
    const data: TerminalNodeData = { variant: 'output', text: texts.product }
    nodes.push({
      id: 'terminal-output',
      type: 'terminal',
      position: { x: lastPos.x + NODE_W + SEG_GAP, y: lastPos.y + 16 },
      data,
      zIndex: 1,
    })
    if (root.steps.length > 0) nextEdge(end.last, 'terminal-output', 'normal')
    else edge(end.last, 'terminal-output', 'normal')
  }

  // ---------- NG 分支：最下面，每条一行 ----------
  let ngRow = top
  for (const b of branches.filter((x) => x.kind === 'NG')) {
    const source = b.targetOperationId ? position.get(b.targetOperationId) : undefined
    if (!source) continue
    const y = ngRow++ * ROW
    const { first, last } = placeBranch(b, source.x, y)
    edge(b.targetOperationId!, first, 'ng', texts.ng)
    if (b.endType === 'RETURN' && b.returnOperationId && position.has(b.returnOperationId)) {
      const refeeds = stepOf(b.returnOperationId)?.maxRefeeds
      edge(last, b.returnOperationId, 'back', refeeds != null ? texts.loops(refeeds) : '')
    } else {
      const holdId = `terminal-hold-${b.key}`
      const data: TerminalNodeData = { variant: 'hold', text: texts.hold }
      nodes.push({
        id: holdId,
        type: 'terminal',
        position: { x: source.x + width(b) + SEG_GAP, y: y + 16 },
        data,
        zIndex: 1,
      })
      edge(last, holdId, 'normal')
    }
  }
  // 泳道在最下层，先画
  return { nodes: [...lanes, ...nodes], edges }
}
