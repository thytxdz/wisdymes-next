<script setup lang="ts">
// 设备状态看板（2026-11-29）：接了采集的设备当前状态，每 30 秒刷新；点设备看今天的状态时间线。
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { runStateApi, type RunState, type RunStateView, type StateSegment } from '@/api/downtime'
import { showError } from '@/utils/feedback'
import { RUN_STATES, STATE_COLOR, STATE_TAG, formatSeconds, isoDate, secondsSince, segmentBox } from './downtimeModel'

const { t, d } = useI18n()
const router = useRouter()
const rows = ref<RunStateView[]>([])
const keyword = ref('')
const filter = ref<RunState | null>(null)
const loading = ref(false)
const now = ref(Date.now())
let timer: ReturnType<typeof setInterval> | undefined

const counts = computed(() => {
  const c: Record<RunState, number> = { RUN: 0, IDLE: 0, DOWN: 0, OFFLINE: 0 }
  rows.value.forEach((r) => (c[r.state] += 1))
  return c
})
const shown = computed(() => (filter.value ? rows.value.filter((r) => r.state === filter.value) : rows.value))

async function load() {
  loading.value = true
  try {
    rows.value = await runStateApi.list(undefined, keyword.value || undefined)
    now.value = Date.now()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

const drawer = ref(false)
const current = ref<RunStateView | null>(null)
const segments = ref<StateSegment[]>([])
const dayStart = ref(new Date())

async function open(row: RunStateView) {
  current.value = row
  drawer.value = true
  const today = new Date()
  dayStart.value = new Date(today.getFullYear(), today.getMonth(), today.getDate())
  try {
    segments.value = await runStateApi.timeline(row.equipmentId, isoDate(today))
  } catch (error) {
    showError(error)
  }
}

function toDowntimes(row: RunStateView) {
  router.push({ path: '/equipment/downtimes', query: { keyword: row.equipmentCode } })
}

onMounted(() => {
  load()
  timer = setInterval(load, 30_000)
})
onBeforeUnmount(() => clearInterval(timer))
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('downtime.board.hint')" class="block" />
    <div class="toolbar">
      <el-input v-model="keyword" clearable :placeholder="t('downtime.common.keyword')" class="mid" @keyup.enter="load" />
      <el-button type="primary" @click="load">{{ t('common.search') }}</el-button>
      <el-radio-group v-model="filter">
        <el-radio-button :value="null">{{ t('common.all') }} {{ rows.length }}</el-radio-button>
        <el-radio-button v-for="s in RUN_STATES" :key="s" :value="s">
          {{ t('downtime.board.count', { state: t(`downtime.state.${s}`), n: counts[s] }) }}
        </el-radio-button>
      </el-radio-group>
      <span class="grow" />
      <el-button :loading="loading" @click="load">{{ t('common.refresh') }}</el-button>
    </div>
    <el-empty v-if="!loading && shown.length === 0" :description="t('downtime.board.empty')" />
    <div v-loading="loading" class="board">
      <button
        v-for="r in shown"
        :key="r.equipmentId"
        type="button"
        class="tile"
        :style="{ borderInlineStartColor: STATE_COLOR[r.state] }"
        data-test="tile"
        @click="open(r)"
      >
        <div class="tile-head">
          <strong>{{ r.equipmentCode }}</strong>
          <el-tag :type="STATE_TAG[r.state]" size="small" effect="dark">{{ t(`downtime.state.${r.state}`) }}</el-tag>
        </div>
        <div class="muted ellipsis">{{ r.equipmentName ?? '' }}</div>
        <div class="muted ellipsis">{{ r.lineName ?? r.lineCode ?? '' }}</div>
        <div class="tile-foot">
          <span>{{ t('downtime.board.since') }} {{ formatSeconds(secondsSince(r.since, now)) }}</span>
          <span v-if="r.alarmCode" class="danger">{{ t('downtime.board.alarm') }} {{ r.alarmCode }}</span>
        </div>
      </button>
    </div>

    <el-drawer v-model="drawer" size="560px" :title="current ? `${current.equipmentCode} ${current.equipmentName ?? ''}` : ''">
      <template v-if="current">
        <el-descriptions :column="2" border size="small">
          <el-descriptions-item :label="t('common.status')">
            <el-tag :type="STATE_TAG[current.state]">{{ t(`downtime.state.${current.state}`) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item :label="t('downtime.board.since')">{{ formatSeconds(secondsSince(current.since, now)) }}</el-descriptions-item>
          <el-descriptions-item :label="t('downtime.common.line')">{{ current.lineName ?? current.lineCode ?? '' }}</el-descriptions-item>
          <el-descriptions-item :label="t('downtime.board.alarm')">{{ current.alarmCode ?? '' }}</el-descriptions-item>
          <el-descriptions-item :label="t('downtime.board.lastSeen')" :span="2">{{ d(new Date(current.lastSeenAt), 'long') }}</el-descriptions-item>
        </el-descriptions>
        <div class="section-title">{{ t('downtime.board.timeline') }}</div>
        <div class="timeline" data-test="timeline">
          <div
            v-for="(s, i) in segments"
            :key="i"
            class="segment"
            :style="{ left: `${segmentBox(s.startAt, s.endAt, dayStart, now).left}%`, width: `${segmentBox(s.startAt, s.endAt, dayStart, now).width}%`, background: STATE_COLOR[s.state] }"
            :title="`${t(`downtime.state.${s.state}`)} ${d(new Date(s.startAt), 'long')}`"
          />
        </div>
        <div class="axis muted"><span>0:00</span><span>6:00</span><span>12:00</span><span>18:00</span><span>24:00</span></div>
        <div class="legend">
          <span v-for="s in RUN_STATES" :key="s"><i :style="{ background: STATE_COLOR[s] }" />{{ t(`downtime.state.${s}`) }}</span>
        </div>
        <el-button class="block" @click="toDowntimes(current)">{{ t('downtime.board.openDowntime') }}</el-button>
      </template>
    </el-drawer>
  </el-card>
</template>

<style scoped src="../eq.css"></style>
<style scoped>
.board {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 10px;
  min-height: 60px;
}
.tile {
  text-align: start;
  font: inherit;
  color: inherit;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-inline-start: 4px solid;
  border-radius: 6px;
  padding: 10px 12px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.tile:hover {
  box-shadow: var(--el-box-shadow-light);
}
.tile-head,
.tile-foot {
  display: flex;
  justify-content: space-between;
  gap: 6px;
  font-size: 13px;
}
.ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.timeline {
  position: relative;
  height: 28px;
  background: var(--el-fill-color-light);
  border-radius: 4px;
  overflow: hidden;
}
.segment {
  position: absolute;
  top: 0;
  bottom: 0;
}
.axis {
  display: flex;
  justify-content: space-between;
  margin-block: 4px 12px;
}
.legend {
  display: flex;
  gap: 14px;
  font-size: 12px;
  margin-block-end: 16px;
}
.legend i {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 2px;
  margin-inline-end: 4px;
}
</style>
