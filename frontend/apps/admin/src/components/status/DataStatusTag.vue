<script setup lang="ts">
// 数据状态标签：草稿（灰）、启用（绿）、停用（橙）。
// 草稿还有"启用前必填"的字段没填时（missing 不为空），旁边加一个"待补充"标签（2026-11-17 决策）。
import { useI18n } from 'vue-i18n'
import type { DataStatus } from './dataStatus'

defineProps<{ status: DataStatus; missing?: string[] }>()
const { t } = useI18n()
const TYPES = { DRAFT: 'info', ACTIVE: 'success', INACTIVE: 'warning' } as const
</script>

<template>
  <span class="tags">
    <el-tag :type="TYPES[status]">{{ t(`status.${status}`) }}</el-tag>
    <el-tooltip v-if="missing && missing.length > 0" :content="t('status.incompleteHint')">
      <el-tag type="danger" effect="plain" data-test="incomplete">{{ t('status.incomplete') }}</el-tag>
    </el-tooltip>
  </span>
</template>

<style scoped>
.tags {
  display: inline-flex;
  gap: 4px;
}
</style>
