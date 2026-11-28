<script setup lang="ts">
// 投料拦截记录（2026-11-26）：上料时校验没通过的记录。拦截的没上成，提醒的上了。
// 页面上方显示每个校验项现在是拦截、只提醒还是关闭；在"系统配置 → 投料校验"里修改。
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import {
  feedingApi,
  type CheckCode,
  type CheckRecord,
  type CheckRecordSearch,
  type CheckSetting,
} from '@/api/feeding'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import { dayRange } from './feedingModel'

const { t, d } = useI18n()
const router = useRouter()
const session = useSessionStore()
const canConfig = session.can('production.config.read')

const CODES: CheckCode[] = [
  'LOT_IN_LINE_STOCK',
  'STOCK_ENOUGH',
  'NOT_BLOCKED',
  'QUALITY_RELEASED',
  'NOT_EXPIRED',
  'POINT_MATERIAL',
  'ACTIVE_BATCH',
  'BOM_MATERIAL',
]

const query = reactive<CheckRecordSearch>({ page: 1, size: 20 })
const range = ref<[string, string] | null>(null)
const rows = ref<CheckRecord[]>([])
const total = ref(0)
const loading = ref(false)
const settings = ref<CheckSetting[]>([])

async function load() {
  loading.value = true
  try {
    const page = await feedingApi.checkRecords({ ...query, ...dayRange(range.value) })
    rows.value = page.items
    total.value = page.total
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function search() {
  query.page = 1
  load()
}

function reset() {
  Object.assign(query, { level: undefined, checkCode: undefined, keyword: undefined, page: 1 })
  range.value = null
  load()
}

function modeTag(mode: string): 'danger' | 'warning' | 'info' {
  return mode === 'BLOCK' ? 'danger' : mode === 'WARN' ? 'warning' : 'info'
}

onMounted(async () => {
  load()
  try {
    settings.value = await feedingApi.checkSettings()
  } catch (error) {
    showError(error)
  }
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('lineSide.feeding.checkHint')" class="block" />
    <div v-if="settings.length" class="settings" data-test="settings">
      <span class="sub">{{ t('lineSide.feeding.settings') }}：</span>
      <el-tag v-for="s in settings" :key="s.code" :type="modeTag(s.mode)" size="small" class="tag">
        {{ t(`lineSide.feeding.check.${s.code}`) }} · {{ t(`lineSide.feeding.checkMode.${s.mode}`) }}
      </el-tag>
      <el-button v-if="canConfig" link type="primary" @click="router.push({ name: 'config' })">
        {{ t('lineSide.feeding.editSettings') }}
      </el-button>
    </div>
    <div class="toolbar">
      <el-select v-model="query.level" clearable :placeholder="t('lineSide.feeding.level')" class="narrow">
        <el-option value="BLOCK" :label="t('lineSide.feeding.levelName.BLOCK')" />
        <el-option value="WARN" :label="t('lineSide.feeding.levelName.WARN')" />
      </el-select>
      <el-select v-model="query.checkCode" clearable :placeholder="t('lineSide.feeding.checkCode')" class="mid">
        <el-option v-for="c in CODES" :key="c" :value="c" :label="t(`lineSide.feeding.check.${c}`)" />
      </el-select>
      <el-input v-model="query.keyword" clearable :placeholder="t('lineSide.feeding.keyword')" class="wide" @keyup.enter="search" />
      <el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD" class="range" />
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column :label="t('lineSide.feeding.time')" width="160">
        <template #default="{ row }">{{ d(new Date(row.createdAt), 'long') }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.feeding.level')" width="80">
        <template #default="{ row }">
          <el-tag :type="row.level === 'BLOCK' ? 'danger' : 'warning'" size="small">
            {{ t(`lineSide.feeding.levelName.${row.level}`) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('lineSide.feeding.checkCode')" width="150">
        <template #default="{ row }">{{ t(`lineSide.feeding.check.${row.checkCode}`) }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.feeding.message')" prop="message" min-width="260" />
      <el-table-column :label="t('lineSide.feeding.point')" prop="pointCode" min-width="120" />
      <el-table-column :label="t('lineSide.feeding.equipment')" prop="equipmentCode" width="110" />
      <el-table-column :label="t('lineSide.feeding.lineOperation')" min-width="130">
        <template #default="{ row }">{{ row.lineName ?? '' }} · {{ row.operationCode ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.feeding.lot')" prop="lotNo" min-width="130" />
      <el-table-column :label="t('lineSide.feeding.material')" min-width="160">
        <template #default="{ row }">{{ row.materialCode ?? '' }} {{ row.materialName ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.feeding.batch')" prop="batchCode" width="120" />
      <el-table-column :label="t('lineSide.feeding.by')" prop="createdBy" width="90" />
    </el-table>
    <el-pagination
      v-model:current-page="query.page"
      v-model:page-size="query.size"
      class="pagination"
      :total="total"
      :page-sizes="[20, 50, 100]"
      layout="total, sizes, prev, pager, next"
      @change="load"
    />
  </el-card>
</template>

<style scoped>
.block {
  margin-block-end: 12px;
}
.settings {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  align-items: center;
  margin-block-end: 12px;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.toolbar {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-block-end: 12px;
  flex-wrap: wrap;
}
.narrow {
  width: 110px;
}
.mid {
  width: 180px;
}
.wide {
  width: 260px;
}
.range {
  max-width: 300px;
}
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
</style>
