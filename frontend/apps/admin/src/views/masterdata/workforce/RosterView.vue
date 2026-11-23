<script setup lang="ts">
// 轮班排班（2026-11-22 决策）：班组不动，人在班组之间轮换。每天谁在哪个班组按"手工调整 > 轮换规则 > 固定班组"现算。
// 操作便捷：
// - 排班表一屏看一周、两周或一个月，格子颜色是班次颜色；手工调整过的格子右上角有橙色标记；
// - 按住鼠标拖动可以选一片格子（按住 Ctrl / ⌘ 再选可以追加），上面的按钮一次改成某个班组、休息，或者恢复按规则排；
// - 轮换组（例如"第 1 周白班、第 2 周夜班"）在右上角"轮换组"里维护，有常用写法一键生成和预览；
// - 可以从 Excel 粘贴整张排班表（第一行是日期，第一列是工号），也可以粘贴"工号、日期、班组"三列；
// - 最下面按班组统计每天在班人数。
import { ElMessageBox } from 'element-plus'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  type AdjustInput,
  type Roster,
  type RosterCell,
  type RotationGroupView,
  type TeamChip,
  rosterApi,
} from '@/api/workforce'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import PasteImportDialog from './PasteImportDialog.vue'
import RotationGroupDialog from './RotationGroupDialog.vue'
import { type PastedAdjust, addDays, mondayOf, parsePastedRoster, todayString } from './workforceModel'

type Span = 'week' | 'twoWeeks' | 'month'

const { t } = useI18n()
const session = useSessionStore()
const canEdit = session.can('masterdata.roster.edit')

const span = ref<Span>('twoWeeks')
const start = ref(mondayOf(todayString()))
const roster = ref<Roster>({ days: [], rows: [], teams: [] })
const groups = ref<RotationGroupView[]>([])
const loading = ref(false)
const keyword = ref('')
const groupFilter = ref<string | null>(null)
const today = todayString()

const end = computed(() => {
  if (span.value === 'week') return addDays(start.value, 6)
  if (span.value === 'twoWeeks') return addDays(start.value, 13)
  const d = new Date(`${start.value}T00:00:00Z`)
  const last = new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + 1, 0))
  return last.toISOString().slice(0, 10)
})

async function load() {
  loading.value = true
  try {
    const [r, g] = await Promise.all([rosterApi.get(start.value, end.value), rosterApi.groups()])
    roster.value = r
    groups.value = g
    selection.value = new Set()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function setSpan(value: Span) {
  span.value = value
  if (value === 'month') start.value = `${start.value.slice(0, 7)}-01`
  else start.value = mondayOf(start.value)
  load()
}

function shift(direction: -1 | 1) {
  if (span.value === 'month') {
    const d = new Date(`${start.value}T00:00:00Z`)
    start.value = new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth() + direction, 1)).toISOString().slice(0, 10)
  } else {
    start.value = addDays(start.value, direction * (span.value === 'week' ? 7 : 14))
  }
  load()
}

function goToday() {
  start.value = span.value === 'month' ? `${today.slice(0, 7)}-01` : mondayOf(today)
  load()
}

const teamById = computed(() => new Map(roster.value.teams.map((x) => [x.id, x])))
const teamName = (id: string | null) => {
  const x = id ? teamById.value.get(id) : undefined
  return x ? (x.name ?? x.code) : ''
}
const teamColor = (id: string | null) => (id ? (teamById.value.get(id)?.shiftColor ?? '#8A96A3') : null)

/** 显示的行：按轮换组排在一起（没有轮换组的在最后），可以按工号、姓名、轮换组过滤 */
const rows = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  return roster.value.rows
    .filter(
      (r) =>
        (!k || r.employeeNo.toLowerCase().includes(k) || r.name.toLowerCase().includes(k)) &&
        (!groupFilter.value || (groupFilter.value === '-' ? !r.rotationGroupId : r.rotationGroupId === groupFilter.value)),
    )
    .sort((a, b) => (a.rotationGroupName ?? '￿').localeCompare(b.rotationGroupName ?? '￿') || a.employeeNo.localeCompare(b.employeeNo))
})

/** 每天每个班组的在班人数 */
const summary = computed(() => {
  const result: { team: TeamChip; counts: number[] }[] = []
  for (const team of roster.value.teams) {
    const counts = roster.value.days.map((_, i) => rows.value.filter((r) => r.cells[i]?.teamId === team.id).length)
    if (counts.some((c) => c > 0)) result.push({ team, counts })
  }
  return result
})

const weekday = (day: string) => new Date(`${day}T00:00:00Z`).getUTCDay()
const isWeekend = (day: string) => [0, 6].includes(weekday(day))

function cellText(c: RosterCell): string {
  if (c.teamId) return teamName(c.teamId)
  return c.source ? t('roster.restShort') : ''
}

// ---------- 选格子 ----------

const selection = ref<Set<string>>(new Set())
const key = (row: number, col: number) => `${row}:${col}`
let anchor: { row: number; col: number } | null = null
let base = new Set<string>()
let dragging = false

function onDown(event: MouseEvent, row: number, col: number) {
  if (!canEdit || event.button !== 0) return
  event.preventDefault()
  dragging = true
  anchor = { row, col }
  base = event.ctrlKey || event.metaKey ? new Set(selection.value) : new Set()
  if (event.shiftKey && lastAnchor) anchor = lastAnchor
  extend(row, col)
}

let lastAnchor: { row: number; col: number } | null = null

function onEnter(row: number, col: number) {
  if (dragging) extend(row, col)
}

function extend(row: number, col: number) {
  if (!anchor) return
  const next = new Set(base)
  for (let r = Math.min(anchor.row, row); r <= Math.max(anchor.row, row); r++) {
    for (let c = Math.min(anchor.col, col); c <= Math.max(anchor.col, col); c++) next.add(key(r, c))
  }
  selection.value = next
}

/** 拖动时按指针下面的格子扩展（只靠 mouseenter 时，指针移动得快会漏掉格子） */
function cellAt(event: MouseEvent): { row: number; col: number } | null {
  const td = (event.target as HTMLElement | null)?.closest<HTMLElement>('td.cell')
  if (!td?.dataset.r || !td.dataset.c) return null
  return { row: Number(td.dataset.r), col: Number(td.dataset.c) }
}

function onMove(event: MouseEvent) {
  if (!dragging) return
  const at = cellAt(event)
  if (at) extend(at.row, at.col)
}

function onUp(event: MouseEvent) {
  if (dragging) {
    const at = cellAt(event)
    if (at) extend(at.row, at.col)
    lastAnchor = anchor
  }
  dragging = false
}

/** 点日期表头选一整列，点姓名选一整行 */
function selectColumn(col: number, event: MouseEvent) {
  if (!canEdit) return
  const next = event.ctrlKey || event.metaKey ? new Set(selection.value) : new Set<string>()
  rows.value.forEach((_, r) => next.add(key(r, col)))
  selection.value = next
}

function selectRow(row: number, event: MouseEvent) {
  if (!canEdit) return
  const next = event.ctrlKey || event.metaKey ? new Set(selection.value) : new Set<string>()
  roster.value.days.forEach((_, c) => next.add(key(row, c)))
  selection.value = next
}

const remark = ref('')
const applying = ref(false)

/** 把选中的格子改成某个班组（null = 休息），或者恢复按规则排 */
async function apply(teamId: string | null, restore = false) {
  const items: AdjustInput[] = []
  for (const k of selection.value) {
    const [r, c] = k.split(':').map(Number)
    const row = rows.value[r!]
    const day = roster.value.days[c!]
    if (!row || !day) continue
    if (restore && row.cells[c!]?.source !== 'ADJUST') continue
    items.push({ employeeId: row.employeeId, date: day, teamId, restore, remark: remark.value.trim() || null })
  }
  if (items.length === 0) {
    selection.value = new Set()
    return
  }
  applying.value = true
  try {
    await rosterApi.saveAdjustments(items)
    showSuccess(t('roster.applied', { n: items.length }))
    remark.value = ''
    await load()
  } catch (error) {
    showError(error)
  } finally {
    applying.value = false
  }
}

// ---------- 轮换组 ----------

const groupsVisible = ref(false)
const groupDialog = ref(false)
const editingGroup = ref<RotationGroupView | null>(null)

function openGroup(g: RotationGroupView | null) {
  editingGroup.value = g
  groupDialog.value = true
}

async function removeGroup(g: RotationGroupView) {
  try {
    await ElMessageBox.confirm(t('roster.deleteGroupConfirm', { name: g.name, n: g.members.length }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await rosterApi.removeGroup(g.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

// ---------- 粘贴导入 ----------

const importVisible = ref(false)
const importColumns = computed(() => [
  { key: 'employeeNo' as keyof PastedAdjust & string, label: t('roster.import.employeeNo') },
  { key: 'date' as keyof PastedAdjust & string, label: t('roster.import.date') },
  { key: 'team' as keyof PastedAdjust & string, label: t('roster.import.team') },
])

onMounted(() => {
  load()
  window.addEventListener('mouseup', onUp)
})
onBeforeUnmount(() => window.removeEventListener('mouseup', onUp))
</script>

<template>
  <el-card v-loading="loading">
    <el-alert type="info" :closable="false" :title="t('roster.hint')" class="note" />
    <div class="toolbar">
      <el-button-group>
        <el-button size="small" @click="shift(-1)">‹</el-button>
        <el-button size="small" @click="goToday">{{ t('roster.today') }}</el-button>
        <el-button size="small" @click="shift(1)">›</el-button>
      </el-button-group>
      <strong class="range">{{ start }} ~ {{ end }}</strong>
      <el-radio-group :model-value="span" size="small" @update:model-value="(v: unknown) => setSpan(v as Span)">
        <el-radio-button value="week">{{ t('roster.span.week') }}</el-radio-button>
        <el-radio-button value="twoWeeks">{{ t('roster.span.twoWeeks') }}</el-radio-button>
        <el-radio-button value="month">{{ t('roster.span.month') }}</el-radio-button>
      </el-radio-group>
      <el-input v-model="keyword" size="small" clearable :placeholder="t('roster.search')" style="width: 160px" />
      <el-select v-model="groupFilter" size="small" clearable :value-on-clear="null" :placeholder="t('roster.filterGroup')" style="width: 160px">
        <el-option value="-" :label="t('roster.noGroup')" />
        <el-option v-for="g in groups" :key="g.id" :value="g.id" :label="g.name" />
      </el-select>
      <span class="spacer" />
      <el-button v-if="canEdit" size="small" data-test="paste-roster" @click="importVisible = true">{{ t('roster.pasteImport') }}</el-button>
      <el-button size="small" type="primary" plain data-test="groups" @click="groupsVisible = true">{{ t('roster.groups', { n: groups.length }) }}</el-button>
    </div>

    <!-- 选中格子后的操作：一直占着位置，免得选格子时表格往下跳 -->
    <div v-if="canEdit" class="actions" :class="{ idle: selection.size === 0 }" data-test="selection-bar">
      <span v-if="selection.size === 0" class="sub">{{ t('roster.selectHint') }}</span>
      <template v-else>
      <span>{{ t('roster.selected', { n: selection.size }) }}</span>
      <el-button
        v-for="tm in roster.teams"
        :key="tm.id"
        size="small"
        :loading="applying"
        :style="{ borderColor: tm.shiftColor ?? undefined }"
        @click="apply(tm.id)"
      >
        <i class="dot" :style="{ background: tm.shiftColor ?? '#8A96A3' }" />{{ tm.name ?? tm.code }}
      </el-button>
      <el-button size="small" :loading="applying" data-test="set-rest" @click="apply(null)">{{ t('roster.rest') }}</el-button>
      <el-button size="small" type="warning" plain :loading="applying" data-test="restore" @click="apply(null, true)">{{ t('roster.restore') }}</el-button>
      <el-input v-model="remark" size="small" maxlength="200" :placeholder="t('roster.remarkPlaceholder')" style="width: 160px" />
      <el-button size="small" link @click="selection = new Set()">{{ t('roster.clearSelection') }}</el-button>
      </template>
    </div>

    <div class="legend">
      <span v-for="tm in roster.teams" :key="tm.id" class="legend-item"><i class="dot" :style="{ background: tm.shiftColor ?? '#8A96A3' }" />{{ tm.name ?? tm.code }}</span>
      <span class="legend-item"><i class="mark-sample" />{{ t('roster.adjustedLegend') }}</span>
    </div>

    <div class="grid-wrap">
      <table class="grid" data-test="roster-grid" @mousemove="onMove">
        <thead>
          <tr>
            <th class="sticky c1">{{ t('roster.col.employee') }}</th>
            <th class="sticky c2">{{ t('roster.col.group') }}</th>
            <th
              v-for="(day, c) in roster.days"
              :key="day"
              class="day"
              :class="{ weekend: isWeekend(day), today: day === today }"
              @click="selectColumn(c, $event)"
            >
              <div>{{ day.slice(5) }}</div>
              <div class="wd">{{ t(`roster.weekday.${weekday(day)}`) }}</div>
            </th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="(row, r) in rows" :key="row.employeeId">
            <td class="sticky c1 name" @click="selectRow(r, $event)">
              <div>{{ row.name }}</div>
              <div class="sub">{{ row.employeeNo }}</div>
            </td>
            <td class="sticky c2 sub">{{ row.rotationGroupName ?? (row.fixedTeamId ? t('roster.fixed', { name: teamName(row.fixedTeamId) }) : '') }}</td>
            <td
              v-for="(cell, c) in row.cells"
              :key="c"
              class="cell"
              :class="{
                selected: selection.has(key(r, c)),
                adjusted: cell.source === 'ADJUST',
                rest: !cell.teamId && cell.source,
                weekend: isWeekend(roster.days[c]!),
                today: roster.days[c] === today,
              }"
              :title="cell.remark ?? ''"
              :data-r="r"
              :data-c="c"
              @mousedown="onDown($event, r, c)"
              @mouseenter="onEnter(r, c)"
            >
              <span v-if="cell.teamId" class="chip" :style="{ background: teamColor(cell.teamId) ?? undefined }">{{ cellText(cell) }}</span>
              <span v-else class="sub">{{ cellText(cell) }}</span>
            </td>
          </tr>
          <tr v-if="rows.length === 0">
            <td :colspan="roster.days.length + 2" class="empty">{{ t('roster.empty') }}</td>
          </tr>
        </tbody>
        <tfoot v-if="summary.length > 0">
          <tr v-for="s in summary" :key="s.team.id">
            <td class="sticky c1" colspan="1"><i class="dot" :style="{ background: s.team.shiftColor ?? '#8A96A3' }" />{{ s.team.name ?? s.team.code }}</td>
            <td class="sticky c2 sub">{{ t('roster.headcount') }}</td>
            <td v-for="(n, c) in s.counts" :key="c" class="count" :class="{ zero: n === 0 }">{{ n }}</td>
          </tr>
        </tfoot>
      </table>
    </div>

    <!-- 轮换组列表 -->
    <el-drawer v-model="groupsVisible" :title="t('roster.groupsTitle')" size="520px">
      <el-button v-if="canEdit" type="primary" size="small" data-test="create-group" @click="openGroup(null)">{{ t('roster.createGroup') }}</el-button>
      <div v-if="groups.length === 0" class="sub empty-groups">{{ t('roster.noGroups') }}</div>
      <div v-for="g in groups" :key="g.id" class="group-card">
        <div class="group-head">
          <strong>{{ g.name }}</strong>
          <span class="sub">{{ g.code }} · {{ t(`roster.unit.${g.cycleUnit}`) }} · {{ t('roster.startsOn', { date: g.startDate }) }}</span>
          <span class="spacer" />
          <template v-if="canEdit">
            <el-button link type="primary" size="small" @click="openGroup(g)">{{ t('common.edit') }}</el-button>
            <el-button link type="danger" size="small" @click="removeGroup(g)">{{ t('common.delete') }}</el-button>
          </template>
        </div>
        <div class="steps">
          <span v-for="(s, i) in g.steps" :key="i" class="step-chip" :style="{ background: s.teamId ? (s.shiftColor ?? '#8A96A3') : 'var(--el-fill-color)', color: s.teamId ? '#fff' : undefined }">
            {{ s.teamId ? (s.teamName ?? s.teamCode) : t('roster.rest') }}
          </span>
        </div>
        <div class="sub">{{ t('roster.memberCount', { n: g.members.length }) }}：{{ g.members.map((m) => m.name).join('、') }}</div>
      </div>
    </el-drawer>

    <RotationGroupDialog v-model="groupDialog" :group="editingGroup" :teams="roster.teams" :people="roster.rows" @saved="load" />
    <PasteImportDialog
      v-model="importVisible"
      :title="t('roster.importTitle')"
      :hint="t('roster.importHint')"
      :columns="importColumns"
      :parse="parsePastedRoster"
      :submit="rosterApi.importAdjustments"
      @done="load"
    />
  </el-card>
</template>

<style scoped>
.note,
.toolbar,
.actions,
.legend {
  margin-block-end: 10px;
}
.toolbar,
.actions,
.legend {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.toolbar :deep(.el-button + .el-button),
.actions :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
.actions.idle {
  border-color: var(--el-border-color-lighter);
  background: var(--el-fill-color-lighter);
}
.actions {
  min-height: 40px;
  box-sizing: border-box;
  position: sticky;
  z-index: 5;
  inset-block-start: 0;
  padding: 6px 10px;
  border: 1px solid var(--el-color-primary-light-5);
  border-radius: 6px;
  background: var(--el-color-primary-light-9);
}
.range {
  min-width: 190px;
}
.spacer {
  flex: 1;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  margin-inline-end: 4px;
  border-radius: 50%;
}
.legend-item {
  display: inline-flex;
  align-items: center;
  font-size: 12px;
}
.mark-sample {
  display: inline-block;
  width: 10px;
  height: 10px;
  margin-inline-end: 4px;
  background: linear-gradient(225deg, var(--el-color-warning) 0 40%, transparent 40%);
  border: 1px solid var(--el-border-color);
}
.grid-wrap {
  overflow: auto;
  max-height: calc(100vh - 330px);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}
.grid {
  border-collapse: separate;
  border-spacing: 0;
  font-size: 12px;
  user-select: none;
}
.grid th,
.grid td {
  padding: 3px 4px;
  border-block-end: 1px solid var(--el-border-color-lighter);
  border-inline-end: 1px solid var(--el-border-color-lighter);
  background: var(--el-bg-color);
  white-space: nowrap;
}
.grid thead th {
  position: sticky;
  z-index: 2;
  inset-block-start: 0;
  background: var(--el-fill-color-light);
}
/* 统计行整块固定在底部（每一行单独固定会叠在一起） */
.grid tfoot {
  position: sticky;
  z-index: 4;
  inset-block-end: 0;
}
.grid tfoot td {
  background: var(--el-fill-color-light);
}
.sticky {
  position: sticky;
  z-index: 3 !important;
}
.c1 {
  inset-inline-start: 0;
  min-width: 96px;
}
.c2 {
  inset-inline-start: 96px;
  min-width: 100px;
  max-width: 120px;
  overflow: hidden;
  text-overflow: ellipsis;
}
.day {
  min-width: 64px;
  cursor: pointer;
  text-align: center;
}
.wd {
  color: var(--el-text-color-secondary);
  font-weight: normal;
}
.weekend {
  background: var(--el-fill-color-lighter) !important;
}
.today {
  box-shadow: inset 0 2px 0 var(--el-color-primary);
}
.name {
  cursor: pointer;
}
.cell {
  position: relative;
  min-width: 64px;
  cursor: cell;
  text-align: center;
}
.cell.selected {
  background: var(--el-color-primary-light-8) !important;
  outline: 1px solid var(--el-color-primary);
  outline-offset: -1px;
}
.cell.adjusted::after {
  position: absolute;
  inset-block-start: 0;
  inset-inline-end: 0;
  width: 0;
  height: 0;
  border-block-start: 7px solid var(--el-color-warning);
  border-inline-start: 7px solid transparent;
  content: '';
}
.chip {
  display: inline-block;
  overflow: hidden;
  max-width: 72px;
  padding: 1px 6px;
  border-radius: 3px;
  color: #fff;
  text-overflow: ellipsis;
  vertical-align: middle;
}
.count {
  text-align: center;
}
.count.zero {
  color: var(--el-text-color-placeholder);
}
.empty {
  padding: 24px;
  color: var(--el-text-color-secondary);
  text-align: center;
}
.group-card {
  margin-block-start: 12px;
  padding: 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}
.group-head {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 8px;
}
.steps {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-block: 6px;
}
.step-chip {
  padding: 1px 6px;
  border-radius: 3px;
  font-size: 12px;
}
.empty-groups {
  margin-block-start: 12px;
}
</style>
