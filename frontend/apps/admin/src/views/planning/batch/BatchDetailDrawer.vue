<script setup lang="ts">
// 批次详情：批次 × 工单的计划数量、工序计划（目标合格产出）、裂变出来的子批次、偏差记录。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { batchApi, qty, type BatchDetail } from '@/api/planning'
import { showError } from '@/utils/feedback'
import ProductionStatusTag from '../common/ProductionStatusTag.vue'

const props = defineProps<{ batchId: string | null }>()
const visible = defineModel<boolean>({ required: true })
const { t, locale } = useI18n()
const detail = ref<BatchDetail | null>(null)

watch([visible, () => props.batchId], async ([open, id]) => {
  if (!open || !id) return
  detail.value = null
  try {
    detail.value = await batchApi.get(id)
  } catch (error) {
    showError(error)
  }
})

function names(n: Record<string, string>, code: string) {
  return n[locale.value] ?? n['zh-CN'] ?? code
}
</script>

<template>
  <el-drawer v-model="visible" :title="t('planning.batch.detail')" size="760px">
    <template v-if="detail">
      <el-descriptions :column="2" border size="small">
        <el-descriptions-item :label="t('planning.field.code')">{{ detail.batch.code }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.status')">
          <ProductionStatusTag :status="detail.batch.status" />
        </el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.order')">{{ detail.batch.orderCode ?? t('planning.workOrder.standalone') }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.product')">
          {{ detail.batch.product?.code }} {{ detail.batch.product?.name ?? '' }}
        </el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.quantity')">{{ qty(detail.batch.quantity) }} {{ detail.batch.unit ?? '' }}</el-descriptions-item>
        <el-descriptions-item :label="t('planning.field.planPeriod')">
          {{ detail.batch.planStart ?? '' }} ~ {{ detail.batch.planEnd ?? '' }}
        </el-descriptions-item>
        <template v-if="detail.batch.parentId">
          <el-descriptions-item :label="t('planning.field.parent')">{{ detail.batch.parentCode }}</el-descriptions-item>
          <el-descriptions-item :label="t('planning.field.startOperation')">
            {{ names(detail.batch.startOperationNames, detail.batch.startOperationCode ?? '') }}
          </el-descriptions-item>
          <el-descriptions-item :label="t('planning.field.splitReason')">
            {{ detail.batch.splitReason ? t(`planning.splitReason.${detail.batch.splitReason}`) : '' }}
          </el-descriptions-item>
          <el-descriptions-item :label="t('planning.batch.materialChanges')">
            <div v-for="(c, i) in detail.batch.materialChanges" :key="i">
              {{ t('planning.batch.changesSummary', { from: c.fromMaterialCode ?? '—', to: c.toMaterialCode }) }}
            </div>
          </el-descriptions-item>
          <el-descriptions-item :label="t('planning.field.deviation')" :span="2">{{ detail.batch.deviation ?? '' }}</el-descriptions-item>
        </template>
        <el-descriptions-item :label="t('planning.field.remark')" :span="2">{{ detail.batch.remark ?? '' }}</el-descriptions-item>
      </el-descriptions>

      <h4>{{ t('planning.batch.matrix') }}</h4>
      <el-table :data="detail.batch.workOrders" border size="small">
        <el-table-column :label="t('planning.field.workOrder')" prop="workOrderCode" width="180" />
        <el-table-column :label="t('planning.field.level')" prop="bomLevel" width="90" />
        <el-table-column :label="t('planning.field.material')">
          <template #default="{ row }">{{ row.material.code }} {{ row.material.name ?? '' }}</template>
        </el-table-column>
        <el-table-column :label="t('planning.field.quantity')" width="160" align="right">
          <template #default="{ row }">{{ qty(row.quantity) }} {{ row.unit }}</template>
        </el-table-column>
      </el-table>

      <h4>{{ t('planning.batch.stepPlans') }}</h4>
      <el-table :data="detail.stepPlans" border size="small">
        <el-table-column :label="t('planning.field.workOrder')" prop="workOrderCode" width="180" />
        <el-table-column :label="t('planning.workOrder.operation')">
          <template #default="{ row }">{{ names(row.operationNames, row.operationCode) }}（{{ row.operationCode }}）</template>
        </el-table-column>
        <el-table-column :label="t('planning.batch.target')" width="180" align="right">
          <template #default="{ row }">{{ qty(row.targetQuantity) }} {{ row.unit }}</template>
        </el-table-column>
      </el-table>

      <template v-if="detail.children.length">
        <h4>{{ t('planning.batch.children') }}</h4>
        <el-table :data="detail.children" border size="small">
          <el-table-column :label="t('planning.field.code')" prop="code" width="180" />
          <el-table-column :label="t('planning.field.startOperation')">
            <template #default="{ row }">{{ names(row.startOperationNames, row.startOperationCode ?? '') }}</template>
          </el-table-column>
          <el-table-column :label="t('planning.field.quantity')" width="140" align="right">
            <template #default="{ row }">{{ qty(row.quantity) }}</template>
          </el-table-column>
          <el-table-column :label="t('planning.field.status')" width="110">
            <template #default="{ row }"><ProductionStatusTag :status="row.status" /></template>
          </el-table-column>
        </el-table>
      </template>
    </template>
  </el-drawer>
</template>

<style scoped>
h4 {
  margin-block: 20px 8px;
}
</style>
