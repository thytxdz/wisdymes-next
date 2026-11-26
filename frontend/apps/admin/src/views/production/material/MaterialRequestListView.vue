<script setup lang="ts">
// 领料申请、补料申请、退料（2026-11-26）：三个菜单入口共用这个页面，scope 区分单据类型。
// 不需要审批：领料、补料提交后由线边"收料确认"（仓储模块做好后由仓储发料自动生成）；退料提交时马上扣线边库存。
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  materialRequestApi,
  type MaterialRequest,
  type MaterialRequestDetail,
  type RequestSearch,
  type RequestStatus,
  type WarehouseOption,
} from '@/api/lineSide'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import RequestDetailDrawer from './RequestDetailDrawer.vue'
import RequestFormDialog from './RequestFormDialog.vue'
import { SCOPE_TYPE, STATUS_TAG, type RequestScope } from './lineSideModel'

const props = defineProps<{ scope: RequestScope }>()
const type = computed(() => SCOPE_TYPE[props.scope])
const STATUSES: RequestStatus[] = ['DRAFT', 'SUBMITTED', 'CLOSED', 'CANCELLED']

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('production.materialRequest.create')

const query = reactive<RequestSearch>({ page: 1, size: 20 })
const rows = ref<MaterialRequest[]>([])
const total = ref(0)
const loading = ref(false)
const warehouses = ref<WarehouseOption[]>([])
const formVisible = ref(false)
const editing = ref<MaterialRequestDetail | null>(null)
const drawerVisible = ref(false)
const openId = ref<string | null>(null)

async function load() {
  loading.value = true
  try {
    const page = await materialRequestApi.search({ ...query, type: type.value })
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
  Object.assign(query, { status: undefined, warehouseId: undefined, keyword: undefined, page: 1 })
  load()
}

function openCreate() {
  editing.value = null
  formVisible.value = true
}

function openDetail(row: MaterialRequest) {
  openId.value = row.id
  drawerVisible.value = true
}

function onSaved(detail: MaterialRequestDetail) {
  load()
  openId.value = detail.request.id
  drawerVisible.value = true
}

function onEdit(detail: MaterialRequestDetail) {
  editing.value = detail
  drawerVisible.value = false
  formVisible.value = true
}

onMounted(async () => {
  try {
    warehouses.value = await materialRequestApi.warehouses()
  } catch (error) {
    showError(error)
  }
  load()
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t(`lineSide.request.hint.${type}`)" class="block" />
    <div class="toolbar">
      <el-select v-model="query.status" clearable :placeholder="t('lineSide.request.status')" class="small">
        <el-option v-for="s in STATUSES" :key="s" :value="s" :label="t(`lineSide.request.statusName.${s}`)" />
      </el-select>
      <el-select v-model="query.warehouseId" clearable filterable :placeholder="t('lineSide.request.warehouse')" class="mid">
        <el-option v-for="w in warehouses" :key="w.id" :value="w.id" :label="`${w.code} ${w.name ?? ''}`" />
      </el-select>
      <el-input v-model="query.keyword" clearable :placeholder="t('lineSide.request.keyword')" class="mid" @keyup.enter="search" />
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
      <span class="grow" />
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openCreate">
        {{ t(`lineSide.request.create.${type}`) }}
      </el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border @row-dblclick="openDetail">
      <el-table-column :label="t('lineSide.request.code')" width="160">
        <template #default="{ row }">
          <el-button link type="primary" data-test="open" @click="openDetail(row)">{{ row.code }}</el-button>
        </template>
      </el-table-column>
      <el-table-column :label="t('lineSide.request.status')" width="100">
        <template #default="{ row }">
          <el-tag :type="STATUS_TAG[row.status as RequestStatus]">{{ t(`lineSide.request.statusName.${row.status}`) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('lineSide.request.warehouse')" min-width="160">
        <template #default="{ row }">{{ row.warehouseCode }} {{ row.warehouseName ?? '' }}</template>
      </el-table-column>
      <el-table-column v-if="type !== 'RETURN'" :label="t('lineSide.request.workOrder')" prop="workOrderCode" width="170" />
      <el-table-column v-if="type !== 'PICK'" :label="t('lineSide.request.reason')" prop="reasonLabel" width="120" />
      <el-table-column :label="t('lineSide.request.remark')" prop="remark" min-width="140" show-overflow-tooltip />
      <el-table-column :label="t('lineSide.request.createdBy')" prop="createdBy" width="100" />
      <el-table-column :label="t('lineSide.request.createdAt')" width="160">
        <template #default="{ row }">{{ d(new Date(row.createdAt), 'long') }}</template>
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
    <RequestFormDialog v-model="formVisible" :type="type" :editing="editing" @saved="onSaved" />
    <RequestDetailDrawer v-model="drawerVisible" :request-id="openId" @changed="load" @edit="onEdit" />
  </el-card>
</template>

<style scoped>
.block {
  margin-block-end: 12px;
}
.toolbar {
  display: flex;
  gap: 8px;
  margin-block-end: 12px;
  flex-wrap: wrap;
}
.grow {
  flex: 1;
}
.small {
  width: 120px;
}
.mid {
  width: 200px;
}
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
</style>
