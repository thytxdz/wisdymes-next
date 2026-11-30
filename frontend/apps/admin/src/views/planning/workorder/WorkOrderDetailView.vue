<script setup lang="ts">
// 工单详情（2026-11-24 决策）：BOM 快照和工艺流程快照（下达时冻结）、这个工单的批次。
// 订单下的工单没有手工按钮（在订单上操作）；不属于订单的工单可以下达、撤回、完工、加批次。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { qty, workOrderApi, type WorkOrderDetail } from '@/api/planning'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import BatchFormDialog from '../batch/BatchFormDialog.vue'
import BatchTable from '../batch/BatchTable.vue'
import CompleteDialog from '../common/CompleteDialog.vue'
import ProductionStatusTag from '../common/ProductionStatusTag.vue'
import ReleaseDialog from '../common/ReleaseDialog.vue'
import WorkOrderFormDialog from './WorkOrderFormDialog.vue'
import WorkOrderSpecCard from './WorkOrderSpecCard.vue'

const { t, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const id = computed(() => String(route.params.id))

const detail = ref<WorkOrderDetail | null>(null)
const loading = ref(false)
const formVisible = ref(false)
const releaseVisible = ref(false)
const completeVisible = ref(false)
const batchVisible = ref(false)

const wo = computed(() => detail.value?.workOrder ?? null)
const standalone = computed(() => wo.value !== null && wo.value.orderId === null)
const open = computed(() => wo.value?.status === 'RELEASED' || wo.value?.status === 'IN_PROGRESS')

async function load() {
  loading.value = true
  try {
    detail.value = await workOrderApi.get(id.value)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

async function release(routes: Record<string, string>) {
  if (!wo.value) return
  detail.value = await workOrderApi.release(wo.value.id, { routes, excluded: [], version: wo.value.version })
  showSuccess(t('planning.actionDone.release'))
}

async function withdraw() {
  if (!wo.value) return
  try {
    await ElMessageBox.confirm(t('planning.workOrder.withdrawConfirm', { code: wo.value.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await workOrderApi.withdraw(wo.value.id, wo.value.version)
    showSuccess(t('planning.actionDone.withdraw'))
    load()
  } catch (error) {
    showError(error)
  }
}

async function complete(reason: string | null) {
  if (!wo.value) return
  try {
    await workOrderApi.complete(wo.value.id, reason, wo.value.version)
    showSuccess(t('planning.actionDone.complete'))
    load()
  } catch (error) {
    showError(error)
    throw error
  }
}

function names(n: Record<string, string>, code: string) {
  return n[locale.value] ?? n['zh-CN'] ?? code
}

onMounted(load)
</script>

<template>
  <div v-loading="loading" class="page">
    <el-card v-if="wo">
      <div class="head">
        <div class="title">
          <el-button
            link
            @click="wo.orderId ? router.push({ name: 'planning-order-detail', params: { id: wo.orderId } }) : router.push({ name: 'work-order' })"
          >
            ← {{ wo.orderCode ?? t('planning.order.back') }}
          </el-button>
          <h3>{{ wo.code }}</h3>
          <ProductionStatusTag :status="wo.status" />
        </div>
        <div v-if="standalone" class="buttons">
          <el-button v-if="session.can('planning.workOrder.edit') && wo.status !== 'COMPLETED'" @click="formVisible = true">
            {{ t('common.edit') }}
          </el-button>
          <el-button
            v-if="session.can('planning.workOrder.release') && wo.status === 'DRAFT'"
            type="primary"
            data-test="release"
            @click="releaseVisible = true"
          >
            {{ t('planning.action.release') }}
          </el-button>
          <el-button v-if="session.can('planning.workOrder.withdraw') && wo.status === 'RELEASED'" @click="withdraw">
            {{ t('planning.action.withdraw') }}
          </el-button>
          <el-button v-if="session.can('planning.workOrder.complete') && open" type="success" @click="completeVisible = true">
            {{ t('planning.action.complete') }}
          </el-button>
        </div>
      </div>
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item :label="t('planning.field.material')">{{ wo.material.code }} {{ wo.material.name ?? '' }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.quantity')">{{ qty(wo.quantity) }} {{ wo.unit }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.level')">{{ wo.bomLevel }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.bom')">{{ wo.bomRevision ?? '' }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.route')">{{ wo.routeRevision ?? '' }} {{ names(wo.routeNames, '') }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.order')">{{ wo.orderCode ?? t('planning.workOrder.standalone') }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.planPeriod')">
          {{ wo.planStart ?? '' }}<template v-if="wo.planEnd"> ~ {{ wo.planEnd }}</template>
        </el-descriptions-item>
        <el-descriptions-item v-if="wo.shortReason" :label="t('planning.field.shortReason')">{{ wo.shortReason }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.remark')">{{ wo.remark ?? '' }}</el-descriptions-item>
      </el-descriptions>
    </el-card>

    <el-card v-if="detail && detail.bom.length">
      <template #header>{{ t('planning.workOrder.bomTitle') }}</template>
      <el-table :data="detail.bom" border size="small" data-test="bom">
        <el-table-column :label="t('planning.workOrder.line')" prop="lineNo" width="70" />
        <el-table-column :label="t('planning.workOrder.operation')" prop="operationCode" width="140" />
        <el-table-column :label="t('planning.field.material')" min-width="200">
          <template #default="{ row }">{{ row.materialCode }} {{ row.materialName ?? '' }}</template>
        </el-table-column>
        <el-table-column :label="t('planning.workOrder.std')" width="140" align="right">
          <template #default="{ row }">{{ qty(row.standardQuantity) }} {{ row.unit ?? '' }}</template>
        </el-table-column>
        <el-table-column :label="t('planning.workOrder.fixedLoss')" width="110" align="right">
          <template #default="{ row }">{{ qty(row.fixedLoss) }}</template>
        </el-table-column>
        <el-table-column :label="t('planning.workOrder.required')" width="150" align="right">
          <template #default="{ row }">{{ qty(row.requiredQuantity) }} {{ row.unit ?? '' }}</template>
        </el-table-column>
        <el-table-column :label="t('planning.workOrder.alternates')" width="100" align="center">
          <template #default="{ row }">{{ row.alternates.length || '' }}</template>
        </el-table-column>
        <el-table-column :label="t('planning.workOrder.childWorkOrder')" width="180">
          <template #default="{ row }">
            <el-button
              v-if="row.childWorkOrderId"
              link
              type="primary"
              @click="router.push({ name: 'work-order-detail', params: { id: row.childWorkOrderId } }).then(load)"
            >
              {{ row.childWorkOrderCode }}
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card v-if="detail && detail.steps.length">
      <template #header>{{ t('planning.workOrder.stepsTitle') }}</template>
      <el-table :data="detail.steps" border size="small" data-test="steps">
        <el-table-column :label="t('planning.workOrder.segment')" width="80">
          <template #default="{ row }">{{ row.segmentKind === 'NG' ? t('planning.workOrder.ng') : row.segmentNo }}</template>
        </el-table-column>
        <el-table-column label="#" prop="seq" width="60" />
        <el-table-column :label="t('planning.workOrder.operation')" min-width="200">
          <template #default="{ row }">{{ names(row.operationNames, row.operationCode) }}（{{ row.operationCode }}）</template>
        </el-table-column>
        <el-table-column :label="t('planning.workOrder.yield')" width="100" align="right">
          <template #default="{ row }">{{ row.yieldPercent != null ? `${qty(row.yieldPercent)}%` : '' }}</template>
        </el-table-column>
        <el-table-column :label="t('planning.workOrder.wipUnit')" prop="wipUnit" width="120" />
      </el-table>
    </el-card>

    <!-- 工艺快照（2026-11-29）：下达后才有；生产中可以升版 -->
    <WorkOrderSpecCard
      v-if="detail && wo && wo.status !== 'DRAFT'"
      :key="wo.id"
      :work-order-id="wo.id"
      :editable="session.can('planning.workOrder.edit') && open"
    />

    <el-card v-if="detail && wo && wo.status !== 'DRAFT'">
      <template #header>
        <div class="card-head">
          <span>{{ t('planning.order.batchesTitle') }}</span>
          <el-button
            v-if="standalone && session.can('planning.batch.create') && open && wo.batchMode === 'MANUAL'"
            type="primary"
            size="small"
            @click="batchVisible = true"
          >
            {{ t('planning.order.addBatch') }}
          </el-button>
        </div>
      </template>
      <el-empty v-if="!detail.batches.length" :description="t('planning.order.noBatches')" :image-size="60" />
      <BatchTable v-else :batches="detail.batches" @changed="load" />
    </el-card>

    <template v-if="wo">
      <WorkOrderFormDialog v-model="formVisible" :work-order="wo" @saved="load" />
      <ReleaseDialog v-model="releaseVisible" :code="wo.code" single :load="() => workOrderApi.releasePreview(wo!.id)" :submit="release" />
      <CompleteDialog
        v-model="completeVisible"
        :title="t('planning.workOrder.completeTitle')"
        :done="0"
        :total="wo.quantity"
        :unit="wo.unit"
        :submit="complete"
      />
      <BatchFormDialog v-model="batchVisible" :batch="null" :work-order-id="wo.id" :unit="wo.unit" @saved="load" />
    </template>
  </div>
</template>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-block-end: 12px;
  flex-wrap: wrap;
  gap: 8px;
}
.title {
  display: flex;
  align-items: center;
  gap: 12px;
}
.title h3 {
  margin: 0;
}
.card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
</style>
