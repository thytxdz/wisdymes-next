<script setup lang="ts">
// 停机统计（2026-11-29）：按设备汇总计划时间、停机（按大类）、可用率、MTBF、MTTR。
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { downtimeApi, type DowntimeStatsRow } from '@/api/downtime'
import { showError } from '@/utils/feedback'
import { CATEGORIES, isoDate } from './downtimeModel'

const { t } = useI18n()
const today = new Date()
const range = ref<[string, string]>([isoDate(new Date(today.getFullYear(), today.getMonth(), today.getDate() - 6)), isoDate(today)])
const rows = ref<DowntimeStatsRow[]>([])
const loading = ref(false)
const KEYS = [...CATEGORIES, 'PENDING'] as const

async function load() {
  loading.value = true
  try {
    rows.value = await downtimeApi.stats(range.value[0], range.value[1])
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

const pct = (v: number | null) => (v === null ? '' : `${(v * 100).toFixed(1)}%`)
const min = (v: number | string | null) => (v === null ? '' : t('downtime.common.minutes', { n: Math.round(Number(v)) }))

onMounted(load)
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('downtime.stats.hint')" class="block" />
    <div class="toolbar">
      <el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD" :clearable="false" />
      <el-button type="primary" @click="load">{{ t('common.search') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column :label="t('downtime.common.equipment')" min-width="160" fixed>
        <template #default="{ row }">{{ row.equipmentCode }} <span class="muted">{{ row.equipmentName ?? '' }}</span></template>
      </el-table-column>
      <el-table-column :label="t('downtime.stats.availability')" width="90" align="right">
        <template #default="{ row }"><strong>{{ pct(row.availability) }}</strong></template>
      </el-table-column>
      <el-table-column :label="t('downtime.stats.planned')" width="100" align="right">
        <template #default="{ row }">{{ min(row.plannedMinutes) }}</template>
      </el-table-column>
      <el-table-column :label="t('downtime.stats.loss')" width="110" align="right">
        <template #default="{ row }">{{ min(row.lossMinutes) }}</template>
      </el-table-column>
      <el-table-column :label="t('downtime.stats.stops')" prop="stopCount" width="80" align="right" />
      <el-table-column :label="t('downtime.stats.faults')" prop="faultCount" width="80" align="right" />
      <el-table-column :label="t('downtime.stats.mtbf')" width="100" align="right">
        <template #default="{ row }">{{ min(row.mtbfMinutes) }}</template>
      </el-table-column>
      <el-table-column :label="t('downtime.stats.mttr')" width="100" align="right">
        <template #default="{ row }">{{ min(row.mttrMinutes) }}</template>
      </el-table-column>
      <el-table-column :label="t('downtime.stats.byCategory')" align="center">
        <el-table-column v-for="k in KEYS" :key="k" :label="t(`downtime.category.${k}`)" width="80" align="right">
          <template #default="{ row }">{{ row.minutesByCategory[k] ?? '' }}</template>
        </el-table-column>
      </el-table-column>
    </el-table>
  </el-card>
</template>

<style scoped src="../eq.css"></style>
