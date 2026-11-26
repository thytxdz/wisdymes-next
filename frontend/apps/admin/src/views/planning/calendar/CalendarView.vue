<script setup lang="ts">
// 生产日历（2026-11-24 决策）：
// - 月历一屏看一个月，每天显示各班次开不开（颜色是班次颜色，不开的划掉）、计划生产小时；
// - 某天某班次开不开：产线例外 > 全厂例外 > 周模板。右上角选产线就看、改这条线的例外，不选是全厂；
// - 点日期选中（按住 Ctrl / ⌘ 多选），右边一次把选中的日期设成生产、不生产或恢复默认；
// - 停线时段（保养、盘点……）在月历下面，只用来算计划时间、归类计划停机，不拦截生产。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { calendarApi, type CalendarView, type DowntimeView, type LineOption } from '@/api/calendar'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import DowntimeDialog from './DowntimeDialog.vue'
import WeekTemplateDialog from './WeekTemplateDialog.vue'
import { hours, monthGrid, shiftMonth } from './calendarModel'

type Choice = 'keep' | 'on' | 'off' | 'restore'

const { t } = useI18n()
const session = useSessionStore()
const canEdit = session.can('masterdata.calendar.edit')

const today = new Date().toISOString().slice(0, 10)
const month = ref(today.slice(0, 7))
const lineId = ref<string | null>(null)
const lines = ref<LineOption[]>([])
const calendar = ref<CalendarView | null>(null)
const downtimes = ref<DowntimeView[]>([])
const loading = ref(false)
const selected = ref<Set<string>>(new Set())
const choices = reactive<Record<string, Choice>>({})
const remark = ref('')
const saving = ref(false)
const templateVisible = ref(false)
const downtimeVisible = ref(false)
const editingDowntime = ref<DowntimeView | null>(null)

const grid = computed(() => monthGrid(month.value))
const byDate = computed(() => new Map((calendar.value?.days ?? []).map((day) => [day.date, day])))
const shiftById = computed(() => new Map((calendar.value?.shifts ?? []).map((s) => [s.id, s])))
const monthTotal = computed(() =>
  (calendar.value?.days ?? [])
    .filter((day) => day.date.startsWith(month.value))
    .reduce((sum, day) => sum + day.plannedMinutes, 0),
)

async function load() {
  loading.value = true
  try {
    const { from, to } = grid.value
    const [view, list] = await Promise.all([
      calendarApi.view(from, to, lineId.value),
      calendarApi.downtimes(`${month.value}-01`, grid.value.to),
    ])
    calendar.value = view
    downtimes.value = list.filter(
      (dt) => dt.allLines || !lineId.value || dt.lines.some((l) => l.id === lineId.value),
    )
    for (const s of view.shifts) choices[s.id] ??= 'keep'
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function go(delta: number) {
  month.value = shiftMonth(month.value, delta)
  selected.value = new Set()
  load()
}

function goToday() {
  month.value = today.slice(0, 7)
  load()
}

function pick(date: string, event: MouseEvent) {
  if (!canEdit) return
  const next = new Set(event.ctrlKey || event.metaKey ? selected.value : [])
  if (selected.value.has(date) && (event.ctrlKey || event.metaKey)) next.delete(date)
  else next.add(date)
  selected.value = next
}

async function apply() {
  const shifts = Object.entries(choices)
    .filter(([, c]) => c !== 'keep')
    .map(([shiftId, c]) => ({ shiftId, working: c === 'restore' ? null : c === 'on' }))
  if (!shifts.length || !selected.value.size) return
  saving.value = true
  try {
    await calendarApi.saveDays({
      lineId: lineId.value,
      dates: [...selected.value].sort(),
      shifts,
      remark: remark.value || null,
    })
    showSuccess(t('common.saved'))
    for (const k of Object.keys(choices)) choices[k] = 'keep'
    remark.value = ''
    selected.value = new Set()
    load()
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

function openDowntime(dt: DowntimeView | null) {
  editingDowntime.value = dt
  downtimeVisible.value = true
}

async function removeDowntime(dt: DowntimeView) {
  try {
    await ElMessageBox.confirm(t('calendar.downtimeDeleteConfirm'), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await calendarApi.removeDowntime(dt.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

/** 停线时间是工厂时区的当地时间，直接显示，不按浏览器时区换算 */
function localTime(value: string) {
  return value.slice(0, 16).replace('T', ' ')
}

function reasonLabel(reason: string) {
  const key = `dict.masterdata.downtimeReason.${reason}`
  const text = t(key)
  return text === key ? reason : text
}

onMounted(async () => {
  try {
    lines.value = await calendarApi.lines()
  } catch {
    lines.value = []
  }
  load()
})
</script>

<template>
  <div class="page">
    <el-card v-loading="loading" class="main">
      <div class="toolbar">
        <el-button-group>
          <el-button @click="go(-1)">‹</el-button>
          <el-button class="month" @click="goToday">{{ month }}</el-button>
          <el-button @click="go(1)">›</el-button>
        </el-button-group>
        <el-button text @click="goToday">{{ t('calendar.today') }}</el-button>
        <span class="total">{{ t('calendar.planned', { h: hours(monthTotal) }) }}</span>
        <span class="spacer" />
        <el-select
          v-model="lineId"
          clearable
          filterable
          :placeholder="t('calendar.site')"
          style="width: 220px"
          :title="t('calendar.lineHint')"
          data-test="line"
          @change="load"
        >
          <el-option v-for="l in lines" :key="l.id" :value="l.id" :label="`${l.code} ${l.name}`" />
        </el-select>
        <el-button data-test="week-template" @click="templateVisible = true">{{ t('calendar.weekTemplate') }}</el-button>
      </div>

      <div class="grid" data-test="calendar-grid">
        <div v-for="w in 7" :key="`h${w}`" class="head">{{ t(`calendar.weekday.w${w}`) }}</div>
        <div
          v-for="date in grid.days"
          :key="date"
          class="cell"
          :class="{
            other: !date.startsWith(month),
            today: date === today,
            selected: selected.has(date),
            editable: canEdit,
          }"
          :data-date="date"
          @click="pick(date, $event)"
        >
          <div class="date">
            <span>{{ Number(date.slice(8)) }}</span>
            <span v-if="byDate.get(date)" class="hours">
              {{ byDate.get(date)!.plannedMinutes ? `${hours(byDate.get(date)!.plannedMinutes)}h` : t('calendar.off') }}
            </span>
          </div>
          <div class="chips">
            <span
              v-for="s in byDate.get(date)?.shifts ?? []"
              :key="s.shiftId"
              class="chip"
              :class="{ off: !s.working, exception: s.source !== 'TEMPLATE', down: s.downtimeMinutes > 0 }"
              :style="s.working ? { background: shiftById.get(s.shiftId)?.color ?? 'var(--el-color-primary)' } : {}"
              :title="
                [
                  shiftById.get(s.shiftId)?.name,
                  s.source === 'SITE' ? t('calendar.sourceSite') : s.source === 'LINE' ? t('calendar.sourceLine') : '',
                  s.remark,
                  s.downtimeMinutes ? t('calendar.minutes', { n: s.downtimeMinutes }) : '',
                ]
                  .filter(Boolean)
                  .join(' · ')
              "
            >
              {{ shiftById.get(s.shiftId)?.code }}
            </span>
          </div>
        </div>
      </div>
      <p v-if="canEdit" class="hint">{{ t('calendar.selectHint') }}</p>
    </el-card>

    <el-card v-if="canEdit" class="side">
      <template #header>{{ t('calendar.selected', { n: selected.size }) }}</template>
      <div v-for="s in calendar?.shifts ?? []" :key="s.id" class="choice">
        <span class="name"><span class="dot" :style="{ background: s.color ?? 'var(--el-color-primary)' }" />{{ s.name }}</span>
        <el-radio-group v-model="choices[s.id]" size="small">
          <el-radio-button value="on">{{ t('calendar.setWorking') }}</el-radio-button>
          <el-radio-button value="off">{{ t('calendar.setOff') }}</el-radio-button>
          <el-radio-button value="restore">{{ t('calendar.restore') }}</el-radio-button>
        </el-radio-group>
      </div>
      <el-input v-model="remark" class="remark" maxlength="200" :placeholder="t('calendar.remarkPlaceholder')" />
      <el-button
        type="primary"
        :loading="saving"
        :disabled="!selected.size || Object.values(choices).every((c) => c === 'keep')"
        data-test="apply"
        @click="apply"
      >
        {{ t('calendar.apply') }}
      </el-button>
    </el-card>

    <el-card class="downtime">
      <template #header>
        <div class="card-head">
          <span>{{ t('calendar.downtime') }}</span>
          <el-button v-if="canEdit" size="small" type="primary" data-test="add-downtime" @click="openDowntime(null)">
            {{ t('calendar.downtimeCreate') }}
          </el-button>
        </div>
      </template>
      <el-empty v-if="!downtimes.length" :description="t('calendar.noDowntime')" :image-size="50" />
      <el-table v-else :data="downtimes" size="small" border>
        <el-table-column :label="t('calendar.downtimeStart')" width="170">
          <template #default="{ row }">{{ localTime(row.startAt) }}</template>
        </el-table-column>
        <el-table-column :label="t('calendar.downtimeEnd')" width="170">
          <template #default="{ row }">{{ localTime(row.endAt) }}</template>
        </el-table-column>
        <el-table-column :label="t('calendar.downtimeScope')" min-width="160">
          <template #default="{ row }">
            {{ row.allLines ? t('calendar.allLines') : row.lines.map((l: LineOption) => l.code).join('、') }}
          </template>
        </el-table-column>
        <el-table-column :label="t('calendar.reason')" width="120">
          <template #default="{ row }">{{ reasonLabel(row.reason) }}</template>
        </el-table-column>
        <el-table-column :label="t('calendar.remark')" prop="remark" min-width="140" />
        <el-table-column v-if="canEdit" :label="t('common.actions')" width="130">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDowntime(row)">{{ t('common.edit') }}</el-button>
            <el-button link type="danger" @click="removeDowntime(row)">{{ t('common.delete') }}</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <WeekTemplateDialog v-model="templateVisible" :can-edit="canEdit" @saved="load" />
    <DowntimeDialog
      v-model="downtimeVisible"
      :downtime="editingDowntime"
      :lines="lines"
      :day="[...selected][0] ?? null"
      @saved="load"
    />
  </div>
</template>

<style scoped>
.page {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 300px;
  gap: 16px;
  align-items: start;
}
.main {
  grid-column: 1;
}
.side {
  grid-column: 2;
  position: sticky;
  inset-block-start: 0;
}
.downtime {
  grid-column: 1 / -1;
}
@media (width <= 1100px) {
  .page {
    grid-template-columns: minmax(0, 1fr);
  }
  .side {
    grid-column: 1;
    position: static;
  }
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-block-end: 12px;
  flex-wrap: wrap;
}
.month {
  min-inline-size: 96px;
  font-variant-numeric: tabular-nums;
}
.total {
  color: var(--el-text-color-secondary);
  font-size: 13px;
}
.spacer {
  flex: 1;
}
.grid {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  border-inline-start: 1px solid var(--el-border-color-lighter);
  border-block-start: 1px solid var(--el-border-color-lighter);
}
.head {
  padding: 6px;
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-secondary);
  border-inline-end: 1px solid var(--el-border-color-lighter);
  border-block-end: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-light);
}
.cell {
  min-block-size: 84px;
  padding: 6px;
  border-inline-end: 1px solid var(--el-border-color-lighter);
  border-block-end: 1px solid var(--el-border-color-lighter);
  user-select: none;
}
.cell.editable {
  cursor: pointer;
}
.cell.other {
  background: var(--el-fill-color-lighter);
  color: var(--el-text-color-placeholder);
}
.cell.today .date span:first-child {
  color: var(--el-color-primary);
  font-weight: 600;
}
.cell.selected {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
  background: var(--el-color-primary-light-9);
}
.date {
  display: flex;
  justify-content: space-between;
  font-size: 13px;
}
.hours {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-block-start: 6px;
}
.chip {
  position: relative;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 12px;
  color: #fff;
}
.chip.off {
  background: transparent;
  color: var(--el-text-color-placeholder);
  text-decoration: line-through;
  border: 1px dashed var(--el-border-color);
}
.chip.exception::after {
  content: '';
  position: absolute;
  inset-block-start: -3px;
  inset-inline-end: -3px;
  inline-size: 7px;
  block-size: 7px;
  border-radius: 50%;
  background: var(--el-color-warning);
}
.chip.down {
  background-image: repeating-linear-gradient(135deg, rgb(255 255 255 / 35%) 0 4px, transparent 4px 8px);
}
.hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.choice {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-block-end: 12px;
}
.name {
  display: inline-flex;
  align-items: center;
}
.dot {
  display: inline-block;
  inline-size: 8px;
  block-size: 8px;
  border-radius: 50%;
  margin-inline-end: 6px;
}
.remark {
  margin-block-end: 12px;
}
.card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
</style>
