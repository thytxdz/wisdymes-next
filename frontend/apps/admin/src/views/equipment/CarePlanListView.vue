<script setup lang="ts">
// 点检计划、保养计划、校验计划（2026-11-26）：三个菜单入口共用这个页面，kind 区分类型。
import { onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessageBox } from 'element-plus'
import {
  carePlanApi,
  type CareKind,
  type CarePlan,
  type CarePlanDetail,
  type DataStatus,
  type PlanSearch,
} from '@/api/equipmentOps'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import CarePlanFormDialog from './CarePlanFormDialog.vue'

const props = defineProps<{ kind: CareKind }>()
const STATUSES: DataStatus[] = ['DRAFT', 'ACTIVE', 'INACTIVE']
const { t } = useI18n()
const session = useSessionStore()
const canCreate = session.can('equipment.carePlan.create')
const canEdit = session.can('equipment.carePlan.edit')
const canDelete = session.can('equipment.carePlan.delete')

const query = reactive<PlanSearch>({ page: 1, size: 20 })
const rows = ref<CarePlan[]>([])
const total = ref(0)
const loading = ref(false)
const formVisible = ref(false)
const editing = ref<CarePlanDetail | null>(null)

async function load() {
  loading.value = true
  try {
    const page = await carePlanApi.search({ ...query, kind: props.kind })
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
  Object.assign(query, { status: undefined, targetType: undefined, keyword: undefined, page: 1 })
  load()
}

function openCreate() {
  editing.value = null
  formVisible.value = true
}

async function openEdit(row: CarePlan) {
  try {
    editing.value = await carePlanApi.get(row.id)
    formVisible.value = true
  } catch (error) {
    showError(error)
  }
}

async function setStatus(row: CarePlan, activate: boolean) {
  try {
    if (activate) await carePlanApi.activate([row.id])
    else await carePlanApi.deactivate([row.id])
    showSuccess(t(activate ? 'common.activated' : 'common.deactivated'))
    load()
  } catch (error) {
    showError(error)
  }
}

async function remove(row: CarePlan) {
  try {
    await ElMessageBox.confirm(t('eqops.plan.deleteConfirm', { code: row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await carePlanApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

watch(() => props.kind, reset)
onMounted(load)
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t(`eqops.plan.hint.${kind}`)" class="block" />
    <div class="toolbar">
      <el-select v-model="query.status" clearable :placeholder="t('common.status')" class="small">
        <el-option v-for="s in STATUSES" :key="s" :value="s" :label="t(`status.${s}`)" />
      </el-select>
      <el-select v-model="query.targetType" clearable :placeholder="t('eqops.plan.targetType')" class="small">
        <el-option value="EQUIPMENT" :label="t('eqops.assetType.EQUIPMENT')" />
        <el-option value="TOOLING" :label="t('eqops.assetType.TOOLING')" />
      </el-select>
      <el-input v-model="query.keyword" clearable :placeholder="t('eqops.common.keyword')" class="mid" @keyup.enter="search" />
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
      <span class="grow" />
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openCreate">{{ t(`eqops.plan.create.${kind}`) }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border @row-dblclick="openEdit">
      <el-table-column :label="t('eqops.plan.code')" width="150">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">{{ row.code }}</el-button>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.plan.name')" prop="name" min-width="160" />
      <el-table-column :label="t('eqops.plan.targetClass')" min-width="180">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ t(`eqops.assetType.${row.targetType}`) }}</el-tag>
          {{ row.targetClassCode ?? '' }} {{ row.targetClassName ?? '' }}
        </template>
      </el-table-column>
      <el-table-column v-if="kind === 'MAINTENANCE'" :label="t('eqops.plan.level')" prop="levelLabel" width="150" />
      <el-table-column :label="t('eqops.plan.trigger')" width="120">
        <template #default="{ row }">
          {{ row.triggerType === 'SHIFT' ? t('eqops.plan.triggerName.SHIFT') : row.cycleDays ? t('eqops.plan.cycleText', { n: row.cycleDays }) : '' }}
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.plan.itemCount')" prop="itemCount" width="80" />
      <el-table-column :label="t('eqops.plan.requireConfirm')" width="110">
        <template #default="{ row }">{{ row.requireConfirm ? t('common.yes') : t('common.no') }}</template>
      </el-table-column>
      <el-table-column :label="t('common.status')" width="150">
        <template #default="{ row }"><DataStatusTag :status="row.status" :missing="row.missingFields" /></template>
      </el-table-column>
      <el-table-column :label="t('eqops.common.actions')" width="180" fixed="right">
        <template #default="{ row }">
          <el-button v-if="canEdit" link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
          <el-button v-if="canEdit && row.status !== 'ACTIVE'" link type="success" @click="setStatus(row, true)">{{ t('common.activate') }}</el-button>
          <el-button v-if="canEdit && row.status === 'ACTIVE'" link type="warning" @click="setStatus(row, false)">{{ t('common.deactivate') }}</el-button>
          <el-button v-if="canDelete && row.status === 'DRAFT'" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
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
    <CarePlanFormDialog v-model="formVisible" :kind="kind" :editing="editing" @saved="load" />
  </el-card>
</template>

<style scoped src="./eq.css"></style>
