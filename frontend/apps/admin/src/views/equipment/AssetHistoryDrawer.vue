<script setup lang="ts">
// 一件工装（或一台设备）的履历（2026-11-26）：装机记录 + 资产履历。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  assetEventApi,
  toolingApi,
  type AssetEvent,
  type AssetType,
  type ToolingInstallation,
} from '@/api/equipmentOps'
import { showError } from '@/utils/feedback'

const props = defineProps<{ modelValue: boolean; assetType: AssetType; assetId: string | null; title: string }>()
const emit = defineEmits<{ 'update:modelValue': [boolean] }>()
const { t, d } = useI18n()

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const installations = ref<ToolingInstallation[]>([])
const events = ref<AssetEvent[]>([])
const loading = ref(false)

watch(
  () => props.modelValue,
  async (open) => {
    if (!open || !props.assetId) return
    loading.value = true
    try {
      const query = props.assetType === 'TOOLING' ? { toolingId: props.assetId } : { equipmentId: props.assetId }
      const [inst, ev] = await Promise.all([
        toolingApi.installations(query),
        assetEventApi.search({ assetType: props.assetType, assetId: props.assetId, size: 200 }),
      ])
      installations.value = inst
      events.value = ev.items
    } catch (error) {
      showError(error)
    } finally {
      loading.value = false
    }
  },
)
</script>

<template>
  <el-drawer v-model="visible" :title="title" size="60%">
    <div v-loading="loading">
      <div class="section-title">{{ t('eqops.tooling.installations') }}</div>
      <el-table :data="installations" border size="small">
        <el-table-column v-if="assetType === 'EQUIPMENT'" :label="t('nav.tooling')" min-width="140">
          <template #default="{ row }">{{ row.toolingCode }} {{ row.toolingName }}</template>
        </el-table-column>
        <el-table-column v-else :label="t('eqops.common.equipment')" prop="equipmentCode" min-width="120" />
        <el-table-column :label="t('eqops.tooling.position')" min-width="140">
          <template #default="{ row }">{{ row.positionCode }} {{ row.positionName }}</template>
        </el-table-column>
        <el-table-column :label="t('eqops.tooling.installedAt')" width="160">
          <template #default="{ row }">{{ d(new Date(row.installedAt), 'long') }} {{ row.installedBy }}</template>
        </el-table-column>
        <el-table-column :label="t('eqops.tooling.removedAt')" width="160">
          <template #default="{ row }">{{ row.removedAt ? d(new Date(row.removedAt), 'long') : '' }} {{ row.removedBy ?? '' }}</template>
        </el-table-column>
        <el-table-column :label="t('eqops.tooling.to')" width="150">
          <template #default="{ row }">{{ row.removedTo ? t(`eqops.tooling.removedTo.${row.removedTo}`) : '' }}</template>
        </el-table-column>
        <el-table-column :label="t('eqops.common.reason')" prop="removeReason" min-width="120" show-overflow-tooltip />
      </el-table>
      <div class="section-title">{{ t('eqops.tooling.events') }}</div>
      <el-timeline>
        <el-timeline-item v-for="e in events" :key="e.id" :timestamp="`${d(new Date(e.occurredAt), 'long')} ${e.actor}`">
          <strong>{{ t(`eqops.event.typeName.${e.eventType}`) }}</strong>
          <span v-if="e.refCode" class="muted"> {{ e.refCode }}</span>
          <div v-if="e.summary">{{ e.summary }}</div>
        </el-timeline-item>
      </el-timeline>
    </div>
  </el-drawer>
</template>

<style scoped src="./eq.css"></style>
