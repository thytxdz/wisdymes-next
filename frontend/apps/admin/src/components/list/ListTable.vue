<script setup lang="ts" generic="Row extends object">
// 列表页的表格：按用户设置显示哪些列、什么顺序、多宽。拖动表头边线调整列宽会自动保存。
// 单元格默认显示 row[key]；特殊显示用插槽 #cell-<key>，操作列用插槽 #actions。
import { useI18n } from 'vue-i18n'
import type { ResolvedColumn } from './types'

defineProps<{ columns: ResolvedColumn[]; data: Row[]; loading?: boolean; actionsWidth?: number }>()
const emit = defineEmits<{ columnWidth: [key: string, width: number] }>()
const { t } = useI18n()

function onDragEnd(width: number, _old: number, column: { property?: string }) {
  if (column.property) emit('columnWidth', column.property, width)
}
</script>

<template>
  <el-table v-loading="loading" :data="data" border stripe @header-dragend="onDragEnd">
    <template v-for="column in columns" :key="column.key">
      <el-table-column
        v-if="column.visible"
        :prop="column.key"
        :label="t(column.label)"
        :width="column.width"
        :min-width="column.width ? undefined : 120"
        show-overflow-tooltip
      >
        <template #default="{ row }">
          <slot :name="`cell-${column.key}`" :row="row">{{ (row as Record<string, unknown>)[column.key] }}</slot>
        </template>
      </el-table-column>
    </template>
    <el-table-column v-if="$slots.actions" :label="t('common.actions')" :width="actionsWidth ?? 140" fixed="right">
      <template #default="{ row }">
        <slot name="actions" :row="row" />
      </template>
    </el-table-column>
  </el-table>
</template>
