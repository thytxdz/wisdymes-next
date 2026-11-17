<script setup lang="ts">
// 数据状态标签：草稿（灰）、启用（绿）、停用（橙）。
import { useI18n } from 'vue-i18n'
import type { DataStatus } from './dataStatus'

defineProps<{ status: DataStatus }>()
const { t } = useI18n()
const TYPES = { DRAFT: 'info', ACTIVE: 'success', INACTIVE: 'warning' } as const
</script>

<template>
  <el-tag :type="TYPES[status]">{{ t(`status.${status}`) }}</el-tag>
</template>
