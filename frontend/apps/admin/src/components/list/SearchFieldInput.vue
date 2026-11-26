<script setup lang="ts">
// 一个查询条件的输入框。查询栏和"设置"弹窗（设置初始值）共用。
import { useI18n } from 'vue-i18n'
import type { SearchField } from './types'

defineProps<{ field: SearchField }>()
const value = defineModel<unknown>()
const { t } = useI18n()
</script>

<template>
  <el-input
    v-if="field.type === 'text'"
    :model-value="value as string | undefined"
    :placeholder="t(field.label)"
    :style="{ width: (field.width ?? 180) + 'px' }"
    clearable
    @update:model-value="(v: string) => (value = v)"
  />
  <el-select
    v-else
    :model-value="value as string | number | boolean | undefined"
    :placeholder="t('common.all')"
    :style="{ width: (field.width ?? 140) + 'px' }"
    clearable
    @update:model-value="(v: unknown) => (value = v === '' ? undefined : v)"
  >
    <el-option v-for="o in field.options" :key="String(o.value)" :value="o.value" :label="field.rawOptionLabels ? o.label : t(o.label)" />
  </el-select>
</template>
