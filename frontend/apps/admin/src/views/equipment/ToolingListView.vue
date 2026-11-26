<script setup lang="ts">
// 工装台账（2026-11-26）：一件工装一条；状态 闲置 → 在用（装上）→ 闲置 / 维修中（拆下待修自动报修）/ 已报废。
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessageBox } from 'element-plus'
import { toolingApi, type Tooling, type ToolingSearch, type ToolingState } from '@/api/equipmentOps'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import ToolingFormDialog from './ToolingFormDialog.vue'
import ToolingSlotsDialog from './ToolingSlotsDialog.vue'
import AssetHistoryDrawer from './AssetHistoryDrawer.vue'
import { TOOLING_STATE_TAG } from './eqModel'

const STATES: ToolingState[] = ['IDLE', 'IN_USE', 'REPAIR', 'SCRAPPED']
const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('equipment.tooling.create')
const canEdit = session.can('equipment.tooling.edit')
const canDelete = session.can('equipment.tooling.delete')
const canInstall = session.can('equipment.tooling.install')
const canScrap = session.can('equipment.tooling.scrap')

const query = reactive<ToolingSearch>({ page: 1, size: 20 })
const rows = ref<Tooling[]>([])
const total = ref(0)
const loading = ref(false)
const formVisible = ref(false)
const editing = ref<Tooling | null>(null)
const slotsVisible = ref(false)
const slotsEquipment = ref<string | null>(null)
const historyVisible = ref(false)
const historyOf = ref<Tooling | null>(null)

async function load() {
  loading.value = true
  try {
    const page = await toolingApi.search(query)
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
  Object.assign(query, { keyword: undefined, state: undefined, page: 1 })
  load()
}

function openCreate() {
  editing.value = null
  formVisible.value = true
}

function openEdit(row: Tooling) {
  editing.value = row
  formVisible.value = true
}

function openSlots(row?: Tooling) {
  slotsEquipment.value = row?.mounted?.equipmentId ?? null
  slotsVisible.value = true
}

function openHistory(row: Tooling) {
  historyOf.value = row
  historyVisible.value = true
}

async function remove(row: Tooling) {
  try {
    await ElMessageBox.confirm(t('eqops.tooling.deleteConfirm', { code: row.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await toolingApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

async function scrap(row: Tooling) {
  let reason: string
  try {
    const r = await ElMessageBox.prompt(t('eqops.common.reason'), t('eqops.tooling.scrapTitle', { code: row.code }), {
      inputPattern: /\S/,
      inputErrorMessage: t('eqops.common.reason'),
    })
    reason = r.value
  } catch {
    return
  }
  try {
    await toolingApi.scrap(row.id, row.version, reason)
    showSuccess(t('common.saved'))
    load()
  } catch (error) {
    showError(error)
  }
}

onMounted(load)
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('eqops.tooling.hint')" class="block" />
    <div class="toolbar">
      <el-select v-model="query.state" clearable :placeholder="t('eqops.tooling.state')" class="small">
        <el-option v-for="s in STATES" :key="s" :value="s" :label="t(`eqops.tooling.stateName.${s}`)" />
      </el-select>
      <el-input v-model="query.keyword" clearable :placeholder="t('eqops.common.keyword')" class="mid" @keyup.enter="search" />
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
      <span class="grow" />
      <el-button v-if="canInstall" data-test="slots" @click="openSlots()">{{ t('eqops.tooling.slots') }}</el-button>
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openCreate">{{ t('eqops.tooling.create') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column :label="t('eqops.tooling.code')" prop="code" width="150" />
      <el-table-column :label="t('eqops.tooling.name')" prop="name" min-width="140" />
      <el-table-column :label="t('eqops.tooling.type')" min-width="160">
        <template #default="{ row }">{{ row.materialCode }} {{ row.materialName ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('eqops.tooling.serialNo')" prop="serialNo" width="130" />
      <el-table-column :label="t('eqops.tooling.state')" width="100">
        <template #default="{ row }">
          <el-tag :type="TOOLING_STATE_TAG[row.state as ToolingState]">{{ t(`eqops.tooling.stateName.${row.state}`) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.tooling.mounted')" min-width="180">
        <template #default="{ row }">
          <template v-if="row.mounted">
            {{ row.mounted.equipmentCode }} / {{ row.mounted.positionCode }} {{ row.mounted.positionName }}
          </template>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.tooling.responsible')" prop="responsible" width="100" />
      <el-table-column :label="t('common.updatedAt')" width="160">
        <template #default="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      </el-table-column>
      <el-table-column :label="t('eqops.common.actions')" width="260" fixed="right">
        <template #default="{ row }">
          <el-button v-if="canEdit && row.state !== 'SCRAPPED'" link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
          <el-button v-if="canInstall && (row.state === 'IDLE' || row.state === 'IN_USE')" link type="primary" @click="openSlots(row)">
            {{ row.state === 'IDLE' ? t('eqops.tooling.install') : t('eqops.tooling.slots') }}
          </el-button>
          <el-button v-if="canScrap && (row.state === 'IDLE' || row.state === 'REPAIR')" link type="warning" @click="scrap(row)">
            {{ t('eqops.tooling.scrap') }}
          </el-button>
          <el-button link @click="openHistory(row)">{{ t('eqops.tooling.history') }}</el-button>
          <el-button v-if="canDelete && row.state === 'IDLE'" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
        </template>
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
    <ToolingFormDialog v-model="formVisible" :editing="editing" @saved="load" />
    <ToolingSlotsDialog v-model="slotsVisible" :equipment-id="slotsEquipment" @changed="load" />
    <AssetHistoryDrawer
      v-model="historyVisible"
      asset-type="TOOLING"
      :asset-id="historyOf?.id ?? null"
      :title="`${t('eqops.tooling.history')} ${historyOf?.code ?? ''}`"
    />
  </el-card>
</template>

<style scoped src="./eq.css"></style>
