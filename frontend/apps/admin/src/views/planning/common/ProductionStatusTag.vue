<script setup lang="ts">
// 订单、工单、批次的状态标签：草稿（灰）、已下达（蓝）、生产中（橙）、暂停（红）、已完工（绿）
import { useI18n } from 'vue-i18n'
import type { BatchStatus } from '@/api/planning'

defineProps<{ status: BatchStatus }>()
const { t } = useI18n()

const TYPES: Record<BatchStatus, 'info' | 'primary' | 'warning' | 'danger' | 'success'> = {
  DRAFT: 'info',
  RELEASED: 'primary',
  IN_PROGRESS: 'warning',
  PAUSED: 'danger',
  COMPLETED: 'success',
}
</script>

<template>
  <el-tag :type="TYPES[status]" disable-transitions>{{ t(`planning.status.${status}`) }}</el-tag>
</template>
