<script setup lang="ts">
// 点检任务、保养任务、校验任务（2026-11-26）：三个菜单入口共用这个页面，kind 区分类型。
// 任务由系统按计划生成（每 10 分钟），也可以"立即生成"；待执行的排在前面。
import { onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { careTaskApi, type CareKind, type CareTask, type TaskSearch, type TaskStatus } from '@/api/equipmentOps'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import CareTaskDrawer from './CareTaskDrawer.vue'
import { TASK_STATUS_TAG } from './eqModel'

const props = defineProps<{ kind: CareKind }>()
const STATUSES: TaskStatus[] = ['OPEN', 'PENDING_CONFIRM', 'DONE', 'CANCELLED']
const { t, d } = useI18n()
const canGenerate = useSessionStore().can('equipment.careTask.generate')

const query = reactive<TaskSearch>({ page: 1, size: 20 })
const rows = ref<CareTask[]>([])
const total = ref(0)
const loading = ref(false)
const generating = ref(false)
const drawerVisible = ref(false)
const openId = ref<string | null>(null)

async function load() {
  loading.value = true
  try {
    const page = await careTaskApi.search({ ...query, kind: props.kind })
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
  Object.assign(query, { status: undefined, overdue: undefined, keyword: undefined, page: 1 })
  load()
}

async function generate() {
  generating.value = true
  try {
    const r = await careTaskApi.generate()
    showSuccess(t('eqops.task.generated', r))
    load()
  } catch (error) {
    showError(error)
  } finally {
    generating.value = false
  }
}

function open(row: CareTask) {
  openId.value = row.id
  drawerVisible.value = true
}

watch(() => props.kind, reset)
onMounted(load)
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t(`eqops.task.hint.${kind}`)" class="block" />
    <div class="toolbar">
      <el-select v-model="query.status" clearable :placeholder="t('eqops.task.status')" class="small">
        <el-option v-for="s in STATUSES" :key="s" :value="s" :label="t(`eqops.task.statusName.${s}`)" />
      </el-select>
      <el-input v-model="query.keyword" clearable :placeholder="t('eqops.common.keyword')" class="mid" @keyup.enter="search" />
      <el-checkbox v-model="query.overdue" @change="search">{{ t('eqops.task.onlyOverdue') }}</el-checkbox>
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
      <span class="grow" />
      <el-button v-if="canGenerate" :loading="generating" data-test="generate" @click="generate">{{ t('eqops.task.generate') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border @row-dblclick="open">
      <el-table-column :label="t('eqops.task.code')" width="150">
        <template #default="{ row }">
          <el-button link type="primary" data-test="open" @click="open(row)">{{ row.code }}</el-button>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.task.asset')" min-width="160">
        <template #default="{ row }">
          <el-tag size="small" effect="plain">{{ t(`eqops.assetType.${row.assetType}`) }}</el-tag>
          {{ row.assetCode }} {{ row.assetName ?? '' }}
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.task.dueDate')" width="150">
        <template #default="{ row }">
          <span :class="{ danger: row.overdue }">{{ row.dueDate }}</span>
          <span v-if="row.shiftCode" class="muted"> {{ row.shiftCode }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.task.status')" width="150">
        <template #default="{ row }">
          <el-tag :type="TASK_STATUS_TAG[row.status as TaskStatus]">{{ t(`eqops.task.statusName.${row.status}`) }}</el-tag>
          <el-tag v-if="row.overdue" type="danger" effect="dark" size="small">{{ t('eqops.task.overdue') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.task.result')" width="90">
        <template #default="{ row }">
          <el-tag v-if="row.result" :type="row.result === 'PASS' ? 'success' : 'danger'">{{ t(`eqops.task.resultName.${row.result}`) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.task.plans')" prop="planNames" min-width="200" show-overflow-tooltip />
      <el-table-column :label="t('eqops.task.executedBy')" width="160">
        <template #default="{ row }">
          <template v-if="row.executedBy">{{ row.executedBy }} <span class="muted">{{ d(new Date(row.executedAt), 'short') }}</span></template>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.task.repairOrder')" prop="repairOrderCode" width="140" />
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
    <CareTaskDrawer v-model="drawerVisible" :task-id="openId" @changed="load" />
  </el-card>
</template>

<style scoped src="./eq.css"></style>
