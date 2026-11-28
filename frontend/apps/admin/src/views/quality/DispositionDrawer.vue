<script setup lang="ts">
// 处置单详情（2026-11-26）：处置方式、原因、每个对象处置前后的状态。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dispositionApi, type DispositionDetail } from '@/api/quality'
import { showError } from '@/utils/feedback'
import { stateTag } from './qualityModel'

const props = defineProps<{ modelValue: boolean; dispositionId: string | null }>()
const emit = defineEmits<{ 'update:modelValue': [boolean] }>()
const { t, d } = useI18n()

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const detail = ref<DispositionDetail | null>(null)
const loading = ref(false)
const disposition = computed(() => detail.value?.disposition ?? null)

watch(
  () => [props.modelValue, props.dispositionId] as const,
  async ([open, id]) => {
    if (!open || !id) return
    loading.value = true
    try {
      detail.value = await dispositionApi.get(id)
    } catch (error) {
      showError(error)
    } finally {
      loading.value = false
    }
  },
)

const actionLabel = computed(() => {
  const x = disposition.value
  if (!x) return ''
  return x.targetType === 'UNIT' ? t(`quality.disposition.actionName.${x.action}`) : t(`quality.disposition.lotActionName.${x.action}`)
})
const stateLabel = (state: string | null) => (state ? t(`quality.unitState.${state}`) : '')
</script>

<template>
  <el-drawer v-model="visible" size="60%" :title="disposition ? t('quality.disposition.detailTitle', { code: disposition.code }) : ''">
    <div v-loading="loading">
      <template v-if="disposition">
        <el-descriptions :column="3" border size="small" class="block">
          <el-descriptions-item :label="t('quality.disposition.targetType')">{{ t(`quality.targetType.${disposition.targetType}`) }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.disposition.action')">{{ actionLabel }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.disposition.reason')">{{ disposition.reasonLabel ?? '' }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.common.remark')" :span="3">{{ disposition.remark ?? '' }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.disposition.holdCode')">{{ disposition.holdCode ?? '' }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.common.createdBy')">{{ disposition.createdBy }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.common.createdAt')">{{ d(new Date(disposition.createdAt), 'long') }}</el-descriptions-item>
        </el-descriptions>
        <div class="section-title">{{ t('quality.disposition.items') }}</div>
        <el-table :data="detail?.items ?? []" border size="small">
          <el-table-column :label="t('quality.disposition.unitCode')" prop="targetCode" min-width="160" />
          <el-table-column :label="t('quality.common.material')" min-width="150">
            <template #default="{ row }">{{ row.materialCode ?? '' }} {{ row.materialName ?? '' }}</template>
          </el-table-column>
          <el-table-column :label="t('quality.common.batch')" prop="batchCode" width="140" />
          <el-table-column :label="t('quality.common.operation')" prop="operationCode" width="110" />
          <el-table-column :label="t('quality.disposition.ngCode')" prop="ngCode" width="100" />
          <el-table-column :label="t('quality.disposition.stateBefore')" width="110">
            <template #default="{ row }"><el-tag v-if="row.stateBefore" size="small" :type="stateTag(row.stateBefore)">{{ stateLabel(row.stateBefore) }}</el-tag></template>
          </el-table-column>
          <el-table-column :label="t('quality.disposition.stateAfter')" width="110">
            <template #default="{ row }"><el-tag v-if="row.stateAfter" size="small" :type="stateTag(row.stateAfter)">{{ stateLabel(row.stateAfter) }}</el-tag></template>
          </el-table-column>
          <el-table-column :label="t('quality.disposition.targetOperation')" prop="targetOperationCode" width="110" />
          <el-table-column :label="t('quality.disposition.scrapQty')" prop="scrapQty" width="110" />
        </el-table>
      </template>
    </div>
  </el-drawer>
</template>

<style scoped src="./quality.css"></style>
