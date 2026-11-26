<script setup lang="ts">
// 一台设备的激活历史：做过哪些批次、什么时候开始和结束、为什么结束。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { activationApi, operationName, type ActivationHistoryView, type EquipmentActivationView } from '@/api/production'
import { showError } from '@/utils/feedback'

const props = defineProps<{ equipment: EquipmentActivationView | null }>()
const visible = defineModel<boolean>({ required: true })
const { t, d, locale } = useI18n()

const rows = ref<ActivationHistoryView[]>([])
const total = ref(0)
const page = ref(1)
const loading = ref(false)

async function load() {
  if (!props.equipment) return
  loading.value = true
  try {
    const result = await activationApi.history({ equipmentId: props.equipment.equipmentId, page: page.value, size: 20 })
    rows.value = result.items
    total.value = result.total
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

watch(visible, (open) => {
  if (!open) return
  page.value = 1
  load()
})
</script>

<template>
  <el-drawer
    v-model="visible"
    :title="t('production.activation.historyTitle', { code: equipment?.code ?? '' })"
    size="860px"
  >
    <el-table v-loading="loading" :data="rows" border stripe size="small">
      <el-table-column :label="t('production.activation.batch')" min-width="140">
        <template #default="{ row }">{{ row.batchCode }}</template>
      </el-table-column>
      <el-table-column :label="t('production.activation.workOrder')" min-width="140">
        <template #default="{ row }">{{ row.workOrderCode ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('production.activation.operation')" min-width="110">
        <template #default="{ row }">{{ operationName(row.operation, locale) }}</template>
      </el-table-column>
      <el-table-column :label="t('production.activation.startedAt')" min-width="160">
        <template #default="{ row }">{{ d(new Date(row.startedAt), 'long') }} {{ row.startedBy }}</template>
      </el-table-column>
      <el-table-column :label="t('production.activation.endedAt')" min-width="160">
        <template #default="{ row }">
          <template v-if="row.endedAt">{{ d(new Date(row.endedAt), 'long') }} {{ row.endedBy ?? '' }}</template>
          <el-tag v-else type="success" size="small">{{ t('production.activation.current') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('production.activation.endReason')" min-width="130">
        <template #default="{ row }">{{ row.endReason ? t(`production.activation.reason.${row.endReason}`) : '' }}</template>
      </el-table-column>
      <el-table-column :label="t('production.activation.remark')" min-width="120" show-overflow-tooltip>
        <template #default="{ row }">{{ row.remark ?? '' }}</template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="page"
      class="pagination"
      :total="total"
      :page-size="20"
      layout="total, prev, pager, next"
      @current-change="load"
    />
  </el-drawer>
</template>

<style scoped>
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
</style>
