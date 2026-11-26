<script setup lang="ts">
// 维修工单（2026-11-26）：设备和工装共用。报修只要"对象 + 现象 + 是否停机"，原因和处理由维修人员补。
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  repairApi,
  type AssetType,
  type RepairAssetOption,
  type RepairOrder,
  type RepairSearch,
  type RepairStatus,
  type Urgency,
} from '@/api/equipmentOps'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import RepairDrawer from './RepairDrawer.vue'
import { REPAIR_STATUS_TAG } from './eqModel'

const STATUSES: RepairStatus[] = ['REPORTED', 'IN_REPAIR', 'OUTSOURCED', 'PENDING_CONFIRM', 'CLOSED', 'CANCELLED']
const URGENCIES: Urgency[] = ['LOW', 'NORMAL', 'HIGH']
const { t, d } = useI18n()
const canCreate = useSessionStore().can('equipment.repair.create')

const query = reactive<RepairSearch>({ page: 1, size: 20, open: true })
const rows = ref<RepairOrder[]>([])
const total = ref(0)
const loading = ref(false)
const drawerVisible = ref(false)
const openId = ref<string | null>(null)

const reportVisible = ref(false)
const reportForm = reactive<{ assetType: AssetType; assetId: string; title: string; description?: string; stopped: boolean; urgency: Urgency }>({
  assetType: 'EQUIPMENT',
  assetId: '',
  title: '',
  stopped: false,
  urgency: 'NORMAL',
})
const assets = ref<RepairAssetOption[]>([])
const errors = ref<Record<string, string>>({})
const saving = ref(false)

async function load() {
  loading.value = true
  try {
    const page = await repairApi.search(query)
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
  Object.assign(query, { status: undefined, assetType: undefined, keyword: undefined, open: true, page: 1 })
  load()
}

function open(row: RepairOrder) {
  openId.value = row.id
  drawerVisible.value = true
}

async function searchAssets(keyword: string) {
  try {
    assets.value = await repairApi.assets(reportForm.assetType, keyword || undefined)
  } catch (error) {
    showError(error)
  }
}

function openReport() {
  Object.assign(reportForm, { assetType: 'EQUIPMENT', assetId: '', title: '', description: undefined, stopped: false, urgency: 'NORMAL' })
  errors.value = {}
  reportVisible.value = true
  searchAssets('')
}

function onAssetTypeChange() {
  reportForm.assetId = ''
  searchAssets('')
}

async function report() {
  saving.value = true
  errors.value = {}
  try {
    const created = await repairApi.report({ ...reportForm, assetId: reportForm.assetId || '' })
    showSuccess(t('common.saved'))
    reportVisible.value = false
    load()
    openId.value = created.order.id
    drawerVisible.value = true
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

const minutes = (n: string | number | null) => (n === null ? '' : t('eqops.common.minutes', { n }))

onMounted(load)
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('eqops.repair.hint')" class="block" />
    <div class="toolbar">
      <el-select v-model="query.status" clearable :placeholder="t('eqops.repair.status')" class="small">
        <el-option v-for="s in STATUSES" :key="s" :value="s" :label="t(`eqops.repair.statusName.${s}`)" />
      </el-select>
      <el-select v-model="query.assetType" clearable :placeholder="t('eqops.common.asset')" class="small">
        <el-option value="EQUIPMENT" :label="t('eqops.assetType.EQUIPMENT')" />
        <el-option value="TOOLING" :label="t('eqops.assetType.TOOLING')" />
      </el-select>
      <el-input v-model="query.keyword" clearable :placeholder="t('eqops.common.keyword')" class="mid" @keyup.enter="search" />
      <el-checkbox v-model="query.open" @change="search">{{ t('eqops.repair.onlyOpen') }}</el-checkbox>
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
      <span class="grow" />
      <el-button v-if="canCreate" type="danger" data-test="report" @click="openReport">{{ t('eqops.repair.create') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border @row-dblclick="open">
      <el-table-column :label="t('eqops.repair.code')" width="150">
        <template #default="{ row }">
          <el-button link type="primary" data-test="open" @click="open(row)">{{ row.code }}</el-button>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.repair.status')" width="100">
        <template #default="{ row }">
          <el-tag :type="REPAIR_STATUS_TAG[row.status as RepairStatus]">{{ t(`eqops.repair.statusName.${row.status}`) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.repair.asset')" min-width="170">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ t(`eqops.assetType.${row.assetType}`) }}</el-tag>
          {{ row.assetCode }} {{ row.assetName ?? '' }}
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.repair.title')" prop="title" min-width="180" show-overflow-tooltip />
      <el-table-column :label="t('eqops.repair.stopped')" width="70">
        <template #default="{ row }"><el-tag v-if="row.stopped" type="danger" size="small">{{ t('common.yes') }}</el-tag></template>
      </el-table-column>
      <el-table-column :label="t('eqops.repair.urgency')" width="80">
        <template #default="{ row }">{{ t(`eqops.repair.urgencyName.${row.urgency}`) }}</template>
      </el-table-column>
      <el-table-column :label="t('eqops.repair.source')" width="120">
        <template #default="{ row }">{{ t(`eqops.repair.sourceName.${row.source}`) }}</template>
      </el-table-column>
      <el-table-column :label="t('eqops.repair.reportedAt')" width="160">
        <template #default="{ row }">{{ d(new Date(row.reportedAt), 'long') }}</template>
      </el-table-column>
      <el-table-column :label="t('eqops.repair.responseMinutes')" width="100">
        <template #default="{ row }">{{ minutes(row.responseMinutes) }}</template>
      </el-table-column>
      <el-table-column :label="t('eqops.repair.repairMinutes')" width="100">
        <template #default="{ row }">{{ minutes(row.repairMinutes) }}</template>
      </el-table-column>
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

    <el-dialog v-model="reportVisible" :title="t('eqops.repair.createTitle')" width="560px">
      <el-form label-width="110px">
        <el-form-item :label="t('eqops.common.asset')" required>
          <el-radio-group v-model="reportForm.assetType" @change="onAssetTypeChange">
            <el-radio value="EQUIPMENT">{{ t('eqops.assetType.EQUIPMENT') }}</el-radio>
            <el-radio value="TOOLING">{{ t('eqops.assetType.TOOLING') }}</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="t('eqops.repair.asset')" required :error="errors.assetId">
          <el-select v-model="reportForm.assetId" filterable remote :remote-method="searchAssets" class="wide" data-test="asset">
            <el-option v-for="a in assets" :key="a.id" :value="a.id" :label="`${a.code} ${a.name ?? ''}`" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('eqops.repair.title')" required :error="errors.title">
          <el-input v-model="reportForm.title" maxlength="200" data-test="title" />
        </el-form-item>
        <el-form-item :label="t('eqops.repair.description')">
          <el-input v-model="reportForm.description" type="textarea" maxlength="1000" />
        </el-form-item>
        <el-form-item :label="t('eqops.repair.stopped')">
          <el-switch v-model="reportForm.stopped" />
        </el-form-item>
        <el-form-item :label="t('eqops.repair.urgency')">
          <el-radio-group v-model="reportForm.urgency">
            <el-radio v-for="u in URGENCIES" :key="u" :value="u">{{ t(`eqops.repair.urgencyName.${u}`) }}</el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reportVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" data-test="report-submit" @click="report">{{ t('common.confirm') }}</el-button>
      </template>
    </el-dialog>
    <RepairDrawer v-model="drawerVisible" :order-id="openId" @changed="load" />
  </el-card>
</template>

<style scoped src="./eq.css"></style>
