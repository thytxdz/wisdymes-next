<script setup lang="ts">
// 订单详情（2026-11-24 决策）：订单头、按 BOM 层级拆出的工单、批次（批次跨工段，"批次 × 工单"是执行单位）。
// 动作：编辑、下达（选工艺流程、排除按库存备货的半成品）、撤回（删干净）、完工（不够数要填短交原因）、删除草稿；
// 批次：手动分批时新建批次，每个批次可以下达、撤回、暂停 / 继续、完工、裂变。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { orderApi, qty, type OrderDetail } from '@/api/planning'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import BatchFormDialog from '../batch/BatchFormDialog.vue'
import BatchTable from '../batch/BatchTable.vue'
import CompleteDialog from '../common/CompleteDialog.vue'
import ProductionStatusTag from '../common/ProductionStatusTag.vue'
import ReleaseDialog from '../common/ReleaseDialog.vue'
import OrderFormDialog from './OrderFormDialog.vue'

const { t, d, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const id = computed(() => String(route.params.id))

const detail = ref<OrderDetail | null>(null)
const loading = ref(false)
const formVisible = ref(false)
const releaseVisible = ref(false)
const completeVisible = ref(false)
const batchVisible = ref(false)

const order = computed(() => detail.value?.order ?? null)
const open = computed(() => order.value?.status === 'RELEASED' || order.value?.status === 'IN_PROGRESS')

async function load() {
  loading.value = true
  try {
    detail.value = await orderApi.get(id.value)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

async function release(routes: Record<string, string>, excluded: string[]) {
  if (!order.value) return
  detail.value = await orderApi.release(order.value.id, { routes, excluded, version: order.value.version })
  showSuccess(t('planning.order.released'))
}

async function withdraw() {
  if (!order.value) return
  try {
    await ElMessageBox.confirm(t('planning.order.withdrawConfirm', { code: order.value.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await orderApi.withdraw(order.value.id, order.value.version)
    showSuccess(t('planning.order.withdrawn'))
    load()
  } catch (error) {
    showError(error)
  }
}

async function complete(reason: string | null) {
  if (!order.value) return
  try {
    await orderApi.complete(order.value.id, reason, order.value.version)
    showSuccess(t('planning.order.completed'))
    load()
  } catch (error) {
    showError(error)
    throw error
  }
}

async function remove() {
  if (!order.value) return
  try {
    await ElMessageBox.confirm(t('planning.order.deleteConfirm', { code: order.value.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await orderApi.remove(order.value.id)
    showSuccess(t('common.deleted'))
    router.push({ name: 'planning-order' })
  } catch (error) {
    showError(error)
  }
}

function routeName(names: Record<string, string>) {
  return names[locale.value] ?? names['zh-CN'] ?? ''
}

onMounted(load)
</script>

<template>
  <div v-loading="loading" class="page">
    <el-card v-if="order">
      <div class="head">
        <div class="title">
          <el-button link @click="router.push({ name: 'planning-order' })">← {{ t('planning.order.back') }}</el-button>
          <h3>{{ order.code }}</h3>
          <ProductionStatusTag :status="order.status" />
        </div>
        <div class="buttons">
          <el-button v-if="session.can('planning.order.edit') && order.status !== 'COMPLETED'" @click="formVisible = true">
            {{ t('common.edit') }}
          </el-button>
          <el-button
            v-if="session.can('planning.order.release') && order.status === 'DRAFT'"
            type="primary"
            data-test="release"
            @click="releaseVisible = true"
          >
            {{ t('planning.action.release') }}
          </el-button>
          <el-button v-if="session.can('planning.order.withdraw') && order.status === 'RELEASED'" data-test="withdraw" @click="withdraw">
            {{ t('planning.action.withdraw') }}
          </el-button>
          <el-button v-if="session.can('planning.order.complete') && open" type="success" data-test="complete" @click="completeVisible = true">
            {{ t('planning.action.complete') }}
          </el-button>
          <el-button v-if="session.can('planning.order.delete') && order.status === 'DRAFT'" type="danger" plain @click="remove">
            {{ t('common.delete') }}
          </el-button>
        </div>
      </div>
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item :label="t('planning.field.product')">
          {{ order.product.code }} {{ order.product.name ?? '' }}
        </el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.quantity')">{{ qty(order.quantity) }} {{ order.product.unit ?? '' }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.completedQuantity')">{{ qty(order.completedQuantity) }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.batchMode')">{{ t(`planning.batchMode.${order.batchMode}`) }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.batchQuantity')">{{ qty(order.batchQuantity) }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.planPeriod')">
          {{ order.planStart ?? '' }}<template v-if="order.planEnd"> ~ {{ order.planEnd }}</template>
        </el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.plan')">{{ order.planCode ?? '' }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.source')">{{ t(`planning.source.${order.source}`) }}</el-descriptions-item>
        <el-descriptions-item v-if="order.releasedAt" :label="t('planning.field.releasedAt')">
          {{ order.releasedBy }} · {{ d(new Date(order.releasedAt), 'long') }}
        </el-descriptions-item>
        <el-descriptions-item v-if="order.completedAt" :label="t('planning.field.completedAt')">
          {{ order.completedBy }} · {{ d(new Date(order.completedAt), 'long') }}
        </el-descriptions-item>
        <el-descriptions-item v-if="order.shortReason" :label="t('planning.field.shortReason')">{{ order.shortReason }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.remark')" :span="3">{{ order.remark ?? '' }}</el-descriptions-item>
      </el-descriptions>
    </el-card>

    <el-card v-if="detail && detail.workOrders.length">
      <template #header>{{ t('planning.order.workOrdersTitle') }}</template>
      <el-table :data="detail.workOrders" border size="small" data-test="work-orders">
        <el-table-column :label="t('planning.field.workOrder')" width="190">
          <template #default="{ row }">
            <el-button link type="primary" @click="router.push({ name: 'work-order-detail', params: { id: row.id } })">
              {{ row.code }}
            </el-button>
          </template>
        </el-table-column>
        <el-table-column :label="t('planning.field.material')" min-width="220">
          <template #default="{ row }">
            <span :style="{ paddingInlineStart: `${(row.bomLevel - 1) * 18}px` }">{{ row.material.code }} {{ row.material.name ?? '' }}</span>
          </template>
        </el-table-column>
        <el-table-column :label="t('planning.field.quantity')" width="150" align="right">
          <template #default="{ row }">{{ qty(row.quantity) }} {{ row.unit }}</template>
        </el-table-column>
        <el-table-column :label="t('planning.field.bom')" prop="bomRevision" width="100" />
        <el-table-column :label="t('planning.field.route')" width="200">
          <template #default="{ row }">{{ row.routeRevision ?? '' }} {{ routeName(row.routeNames) }}</template>
        </el-table-column>
        <el-table-column :label="t('planning.field.status')" width="100">
          <template #default="{ row }"><ProductionStatusTag :status="row.status" /></template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card v-if="detail && order && order.status !== 'DRAFT'">
      <template #header>
        <div class="card-head">
          <span>{{ t('planning.order.batchesTitle') }}</span>
          <el-button
            v-if="session.can('planning.batch.create') && open && order.batchMode === 'MANUAL'"
            type="primary"
            size="small"
            data-test="add-batch"
            @click="batchVisible = true"
          >
            {{ t('planning.order.addBatch') }}
          </el-button>
        </div>
      </template>
      <el-empty v-if="!detail.batches.length" :description="t('planning.order.noBatches')" :image-size="60" />
      <BatchTable v-else :batches="detail.batches" @changed="load" />
    </el-card>

    <template v-if="order">
      <OrderFormDialog v-model="formVisible" :order="order" @saved="load" />
      <ReleaseDialog
        v-model="releaseVisible"
        :code="order.code"
        :load="() => orderApi.releasePreview(order!.id)"
        :submit="release"
      />
      <CompleteDialog
        v-model="completeVisible"
        :title="t('planning.order.completeTitle')"
        :done="order.completedQuantity"
        :total="order.quantity"
        :unit="order.product.unit"
        :submit="complete"
      />
      <BatchFormDialog v-model="batchVisible" :batch="null" :order-id="order.id" :unit="order.product.unit" @saved="load" />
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
