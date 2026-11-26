<script setup lang="ts">
// 资产履历（2026-11-26）：设备和工装上发生过的事，只能查看。
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { assetEventApi, type AssetEvent, type AssetEventSearch, type AssetEventType } from '@/api/equipmentOps'
import { showError } from '@/utils/feedback'

const TYPES: AssetEventType[] = [
  'INSTALL',
  'REMOVE',
  'SCRAP',
  'INSPECTION_DONE',
  'MAINTENANCE_DONE',
  'CALIBRATION_DONE',
  'REPAIR_REPORTED',
  'REPAIR_CLOSED',
  'REPAIR_CANCELLED',
]
const { t, d } = useI18n()
const query = reactive<AssetEventSearch>({ page: 1, size: 50 })
const rows = ref<AssetEvent[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const page = await assetEventApi.search(query)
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
  Object.assign(query, { assetType: undefined, assetCode: undefined, eventType: undefined, page: 1 })
  load()
}

onMounted(load)
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('eqops.event.hint')" class="block" />
    <div class="toolbar">
      <el-select v-model="query.assetType" clearable :placeholder="t('eqops.common.asset')" class="small">
        <el-option value="EQUIPMENT" :label="t('eqops.assetType.EQUIPMENT')" />
        <el-option value="TOOLING" :label="t('eqops.assetType.TOOLING')" />
      </el-select>
      <el-input v-model="query.assetCode" clearable :placeholder="t('eqops.event.assetCode')" class="mid" @keyup.enter="search" />
      <el-select v-model="query.eventType" clearable :placeholder="t('eqops.event.type')" class="mid">
        <el-option v-for="x in TYPES" :key="x" :value="x" :label="t(`eqops.event.typeName.${x}`)" />
      </el-select>
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column :label="t('eqops.event.time')" width="160">
        <template #default="{ row }">{{ d(new Date(row.occurredAt), 'long') }}</template>
      </el-table-column>
      <el-table-column :label="t('eqops.event.asset')" min-width="150">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ t(`eqops.assetType.${row.assetType}`) }}</el-tag> {{ row.assetCode }}
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.event.type')" width="130">
        <template #default="{ row }">{{ t(`eqops.event.typeName.${row.eventType}`) }}</template>
      </el-table-column>
      <el-table-column :label="t('eqops.event.ref')" prop="refCode" width="150" />
      <el-table-column :label="t('eqops.event.summary')" prop="summary" min-width="240" show-overflow-tooltip />
      <el-table-column :label="t('eqops.event.actor')" prop="actor" width="110" />
    </el-table>
    <el-pagination
      v-model:current-page="query.page"
      v-model:page-size="query.size"
      class="pagination"
      :total="total"
      :page-sizes="[50, 100, 200]"
      layout="total, sizes, prev, pager, next"
      @change="load"
    />
  </el-card>
</template>

<style scoped src="./eq.css"></style>
