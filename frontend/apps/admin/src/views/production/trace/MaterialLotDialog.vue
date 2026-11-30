<script setup lang="ts">
// 原材料批次履历（2026-11-29）：在追溯的投料信息里点原材料批次打开。
// 批次信息、IQC 记录（质量模块来料检验做好后接上）、出入库流水、投料（上料）记录。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { traceApi, type LotHistory } from '@/api/trace'
import { showError } from '@/utils/feedback'
import { qty } from './traceModel'

const props = defineProps<{ lotId: string | null }>()
const visible = defineModel<boolean>({ required: true })
const { t, d } = useI18n()

const loading = ref(false)
const lot = ref<LotHistory | null>(null)

watch(
  () => [visible.value, props.lotId] as const,
  async ([open, id]) => {
    if (!open || !id) return
    lot.value = null
    loading.value = true
    try {
      lot.value = await traceApi.lotHistory(id)
    } catch (error) {
      showError(error)
    } finally {
      loading.value = false
    }
  },
  { immediate: true },
)

function fmt(v: string | null | undefined) {
  return v ? d(new Date(v), 'long') : '-'
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('trace.lot.title', { lot: lot?.lotNo ?? '' })" width="1000px" append-to-body>
    <div v-loading="loading" class="lot" data-test="lot-dialog">
      <template v-if="lot">
        <h4>{{ t('trace.lot.info') }}</h4>
        <el-descriptions :column="3" border size="small">
          <el-descriptions-item :label="t('trace.lot.material')">{{ lot.materialCode }} {{ lot.materialName }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.lot.supplierLot')">{{ lot.supplierLot ?? '-' }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.lot.quality')">{{ t(`trace.lot.qualityName.${lot.quality}`) }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.lot.mfgDate')">{{ lot.mfgDate ?? '-' }}</el-descriptions-item>
          <el-descriptions-item :label="t('trace.lot.expiryDate')">{{ lot.expiryDate ?? '-' }}</el-descriptions-item>
        </el-descriptions>

        <h4>{{ t('trace.lot.iqc') }}</h4>
        <el-alert v-if="!lot.iqc.length" type="info" :closable="false" :title="t('trace.lot.iqcEmpty')" />

        <h4>{{ t('trace.lot.movements') }}</h4>
        <p class="sub">{{ t('trace.lot.movementsHint') }}</p>
        <el-table :data="lot.movements" border size="small" max-height="260">
          <el-table-column :label="t('trace.lot.at')" width="170">
            <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lot.type')" width="110">
            <template #default="{ row }">{{ t(`trace.lot.movementType.${row.type}`) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lot.warehouse')" prop="warehouseCode" min-width="130" />
          <el-table-column :label="t('trace.lot.delta')" width="110" align="right">
            <template #default="{ row }">
              <span :class="Number(row.qtyDelta) < 0 ? 'out' : 'in'">{{ Number(row.qtyDelta) > 0 ? '+' : '' }}{{ qty(row.qtyDelta) }}</span>
              {{ lot.unit ?? '' }}
            </template>
          </el-table-column>
          <el-table-column :label="t('trace.lot.after')" width="100" align="right">
            <template #default="{ row }">{{ qty(row.qtyAfter) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lot.doc')" min-width="140">
            <template #default="{ row }">{{ row.refDocCode ?? '-' }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lot.by')" prop="createdBy" width="100" />
        </el-table>

        <h4>{{ t('trace.lot.loads') }}</h4>
        <el-table :data="lot.loads" border size="small" max-height="260">
          <el-table-column :label="t('trace.lot.point')" prop="pointCode" min-width="130" />
          <el-table-column :label="t('trace.lot.equipment')" prop="equipmentCodes" min-width="110" />
          <el-table-column :label="t('trace.lot.loaded')" width="100" align="right">
            <template #default="{ row }">{{ qty(row.loadedQty) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lot.consumed')" width="100" align="right">
            <template #default="{ row }">{{ qty(row.consumedQty) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lot.remaining')" width="100" align="right">
            <template #default="{ row }">{{ qty(row.remainingQty) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lot.batch')" prop="batchCode" width="110" />
          <el-table-column :label="t('trace.lot.loadedAt')" width="170">
            <template #default="{ row }">{{ fmt(row.loadedAt) }}</template>
          </el-table-column>
          <el-table-column :label="t('trace.lot.unloadedAt')" width="170">
            <template #default="{ row }">{{ fmt(row.unloadedAt) }}</template>
          </el-table-column>
        </el-table>
      </template>
    </div>
  </el-dialog>
</template>

<style scoped>
.lot {
  min-height: 200px;
}
h4 {
  margin: 16px 0 8px;
  font-weight: 500;
}
h4:first-child {
  margin-top: 0;
}
.sub {
  margin: -4px 0 8px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.in {
  color: var(--el-color-success);
}
.out {
  color: var(--el-color-danger);
}
</style>
