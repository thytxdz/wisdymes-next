<script setup lang="ts">
// 班次（2026-11-22 决策）：全厂统一，班次不多，在一个表格里直接改、一起保存。
// - 上面是 24 小时时间轴，看得出班次有没有重叠、有没有空档；休息时段画成斜线；
// - 没有班次时可以一键套用"两班倒""三班倒"模板；
// - 显示现在是哪个班次、算哪个生产日（夜班过了零点还算前一天）。
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { type CurrentShift, type ShiftInput, type ShiftView, hhmm, shiftApi } from '@/api/workforce'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import { formatBreaks, parseBreaks, segments, spanMinutes } from './workforceModel'

interface Row {
  key: number
  id: string | null
  code: string
  name: string
  startTime: string
  endTime: string
  color: string | null
  enabled: boolean
  breaksText: string
  remark: string
  version: number | null
  teamCount: number
}

const COLORS = ['#F5A623', '#4C7CF3', '#7B61FF', '#2BB673', '#E5534B', '#8A96A3']

const { t } = useI18n()
const session = useSessionStore()
const canEdit = session.can('masterdata.shift.edit')
const loading = ref(false)
const saving = ref(false)
const rows = ref<Row[]>([])
const current = ref<CurrentShift | null>(null)
let saved = ''
let nextKey = 1

const dirty = computed(() => JSON.stringify(rows.value.map(strip)) !== saved)
const strip = (r: Row) => ({ ...r, key: 0 })

function toRow(s: ShiftView): Row {
  return {
    key: nextKey++,
    id: s.id,
    code: s.code,
    name: s.name,
    startTime: hhmm(s.startTime),
    endTime: hhmm(s.endTime),
    color: s.color,
    enabled: s.enabled,
    breaksText: formatBreaks(s.breaks),
    remark: s.remark ?? '',
    version: s.version,
    teamCount: s.teamCount,
  }
}

async function load() {
  loading.value = true
  try {
    const [list, now] = await Promise.all([shiftApi.list(), shiftApi.current()])
    rows.value = list.map(toRow)
    current.value = now
    saved = JSON.stringify(rows.value.map(strip))
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function add(init: Partial<Row> = {}) {
  rows.value.push({
    key: nextKey++,
    id: null,
    code: '',
    name: '',
    startTime: '08:00',
    endTime: '20:00',
    color: COLORS[rows.value.length % COLORS.length]!,
    enabled: true,
    breaksText: '',
    remark: '',
    version: null,
    teamCount: 0,
    ...init,
  })
}

/** 一键模板：两班倒、三班倒 */
function useTemplate(kind: 'two' | 'three') {
  const list =
    kind === 'two'
      ? [
          { code: 'D', name: t('shift.template.day'), startTime: '08:00', endTime: '20:00', breaksText: '12:00-12:30', color: '#F5A623' },
          { code: 'N', name: t('shift.template.night'), startTime: '20:00', endTime: '08:00', breaksText: '00:00-00:30', color: '#4C7CF3' },
        ]
      : [
          { code: 'A', name: t('shift.template.morning'), startTime: '08:00', endTime: '16:00', breaksText: '12:00-12:30', color: '#F5A623' },
          { code: 'B', name: t('shift.template.middle'), startTime: '16:00', endTime: '00:00', breaksText: '20:00-20:30', color: '#2BB673' },
          { code: 'C', name: t('shift.template.night'), startTime: '00:00', endTime: '08:00', breaksText: '04:00-04:30', color: '#4C7CF3' },
        ]
  list.forEach((x) => add(x))
}

async function remove(index: number) {
  const r = rows.value[index]!
  if (r.id && r.teamCount > 0) {
    ElMessage.warning(t('shift.usedHint', { n: r.teamCount }))
    return
  }
  rows.value.splice(index, 1)
}

function move(index: number, delta: number) {
  const to = index + delta
  if (to < 0 || to >= rows.value.length) return
  const [x] = rows.value.splice(index, 1)
  rows.value.splice(to, 0, x!)
}

async function save() {
  const inputs: ShiftInput[] = []
  for (const r of rows.value) {
    const breaks = parseBreaks(r.breaksText)
    if (breaks === null) {
      ElMessage.warning(t('shift.breaksInvalid', { code: r.code || '?' }))
      return
    }
    inputs.push({
      id: r.id,
      code: r.code.trim(),
      name: r.name.trim(),
      startTime: r.startTime,
      endTime: r.endTime,
      color: r.color || null,
      enabled: r.enabled,
      breaks,
      remark: r.remark.trim() || null,
      version: r.version,
    })
  }
  saving.value = true
  try {
    const list = await shiftApi.save(inputs)
    rows.value = list.map(toRow)
    saved = JSON.stringify(rows.value.map(strip))
    current.value = await shiftApi.current()
    showSuccess(t('common.saved'))
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

async function reset() {
  if (dirty.value) {
    try {
      await ElMessageBox.confirm(t('shift.discardConfirm'), t('common.confirmTitle'), { type: 'warning' })
    } catch {
      return
    }
  }
  load()
}

const workMinutes = (r: Row) => {
  const breaks = parseBreaks(r.breaksText) ?? []
  return spanMinutes(r.startTime, r.endTime) - breaks.reduce((sum, b) => sum + spanMinutes(b.startTime, b.endTime), 0)
}
const hours = (minutes: number) => Math.round((minutes / 60) * 100) / 100
const HOURS = [0, 3, 6, 9, 12, 15, 18, 21, 24]

onMounted(load)
</script>

<template>
  <el-card v-loading="loading">
    <el-alert type="info" :closable="false" :title="t('shift.hint')" class="note" />

    <div class="now" data-test="current-shift">
      <span class="muted">{{ t('shift.now') }}</span>
      <strong>{{ current?.shiftName ?? t('shift.noShift') }}</strong>
      <span class="muted">{{ t('shift.productionDate') }}</span>
      <strong>{{ current?.productionDate }}</strong>
    </div>

    <!-- 24 小时时间轴 -->
    <div class="timeline" data-test="timeline">
      <div class="ruler">
        <span v-for="h in HOURS" :key="h" class="tick" :style="{ insetInlineStart: `${(h / 24) * 100}%` }">{{ h }}:00</span>
      </div>
      <div v-for="r in rows" :key="r.key" class="lane" :class="{ disabled: !r.enabled }">
        <span class="lane-name">{{ r.name || r.code }}</span>
        <div class="lane-track">
          <div
            v-for="(seg, i) in segments(r.startTime, r.endTime)"
            :key="i"
            class="bar"
            :style="{ insetInlineStart: `${seg.left}%`, width: `${seg.width}%`, background: r.color ?? '#8A96A3' }"
          />
          <template v-for="(b, bi) in parseBreaks(r.breaksText) ?? []" :key="`b${bi}`">
            <div
              v-for="(seg, i) in segments(b.startTime, b.endTime)"
              :key="`${bi}-${i}`"
              class="break"
              :style="{ insetInlineStart: `${seg.left}%`, width: `${seg.width}%` }"
            />
          </template>
        </div>
      </div>
    </div>

    <div class="toolbar">
      <template v-if="canEdit">
        <el-button data-test="add-shift" @click="add()">{{ t('shift.add') }}</el-button>
        <el-dropdown v-if="rows.length === 0" @command="useTemplate">
          <el-button data-test="template">{{ t('shift.useTemplate') }}</el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="two">{{ t('shift.template.two') }}</el-dropdown-item>
              <el-dropdown-item command="three">{{ t('shift.template.three') }}</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <span class="spacer" />
        <el-button :disabled="!dirty" @click="reset">{{ t('shift.discard') }}</el-button>
        <el-button type="primary" :loading="saving" :disabled="!dirty" data-test="save-shifts" @click="save">
          {{ t('common.save') }}
        </el-button>
      </template>
    </div>

    <el-table :data="rows" row-key="key" border size="small" :empty-text="t('shift.empty')" data-test="shift-table">
      <el-table-column :label="t('shift.field.color')" width="64" align="center">
        <template #default="{ row }"><el-color-picker v-model="row.color" size="small" :predefine="COLORS" :disabled="!canEdit" /></template>
      </el-table-column>
      <el-table-column :label="t('shift.field.code')" width="110">
        <template #default="{ row }"><el-input v-model="row.code" size="small" maxlength="32" :disabled="!canEdit" data-test="shift-code" /></template>
      </el-table-column>
      <el-table-column :label="t('shift.field.name')" width="140">
        <template #default="{ row }"><el-input v-model="row.name" size="small" maxlength="100" :disabled="!canEdit" data-test="shift-name" /></template>
      </el-table-column>
      <el-table-column :label="t('shift.field.time')" width="250">
        <template #default="{ row }">
          <div class="time-pair">
            <el-time-picker v-model="row.startTime" format="HH:mm" value-format="HH:mm" size="small" :clearable="false" :disabled="!canEdit" />
            <span>–</span>
            <el-time-picker v-model="row.endTime" format="HH:mm" value-format="HH:mm" size="small" :clearable="false" :disabled="!canEdit" />
          </div>
          <div v-if="spanMinutes(row.startTime, row.endTime) > 0 && row.endTime <= row.startTime" class="sub">{{ t('shift.nextDay') }}</div>
        </template>
      </el-table-column>
      <el-table-column :label="t('shift.field.breaks')" min-width="200">
        <template #default="{ row }">
          <el-input
            v-model="row.breaksText"
            size="small"
            :placeholder="t('shift.breaksPlaceholder')"
            :disabled="!canEdit"
            :class="{ invalid: parseBreaks(row.breaksText) === null }"
          />
        </template>
      </el-table-column>
      <el-table-column :label="t('shift.field.hours')" width="100" align="right">
        <template #default="{ row }">{{ hours(workMinutes(row)) }} h</template>
      </el-table-column>
      <el-table-column :label="t('shift.field.enabled')" width="70" align="center">
        <template #default="{ row }"><el-switch v-model="row.enabled" size="small" :disabled="!canEdit" /></template>
      </el-table-column>
      <el-table-column :label="t('shift.field.teams')" width="80" align="right" prop="teamCount" />
      <el-table-column :label="t('shift.field.remark')" min-width="140">
        <template #default="{ row }"><el-input v-model="row.remark" size="small" maxlength="500" :disabled="!canEdit" /></template>
      </el-table-column>
      <el-table-column v-if="canEdit" :label="t('common.actions')" width="110">
        <template #default="{ $index }">
          <el-button link size="small" @click="move($index, -1)">↑</el-button>
          <el-button link size="small" @click="move($index, 1)">↓</el-button>
          <el-button link type="danger" size="small" @click="remove($index)">{{ t('common.delete') }}</el-button>
        </template>
      </el-table-column>
    </el-table>
  </el-card>
</template>

<style scoped>
.note,
.toolbar {
  margin-block-end: 12px;
}
.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.toolbar :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
.spacer {
  flex: 1;
}
.now {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-block-end: 12px;
}
.muted,
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.timeline {
  margin-block-end: 16px;
  padding: 8px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
}
.ruler {
  position: relative;
  height: 18px;
  margin-inline-start: 90px;
  color: var(--el-text-color-secondary);
  font-size: 11px;
}
.tick {
  position: absolute;
  transform: translateX(-50%);
}
.lane {
  display: flex;
  align-items: center;
  height: 24px;
}
.lane.disabled {
  opacity: 0.4;
}
.lane-name {
  overflow: hidden;
  width: 90px;
  font-size: 12px;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.lane-track {
  position: relative;
  flex: 1;
  height: 14px;
  border-radius: 3px;
  background: var(--el-fill-color-light);
}
.bar,
.break {
  position: absolute;
  inset-block: 0;
  border-radius: 3px;
}
.break {
  background: repeating-linear-gradient(45deg, rgb(255 255 255 / 70%) 0 3px, transparent 3px 6px);
}
.time-pair {
  display: flex;
  align-items: center;
  gap: 4px;
}
.time-pair :deep(.el-date-editor) {
  width: 96px;
}
.invalid :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 1px var(--el-color-danger) inset;
}
</style>
