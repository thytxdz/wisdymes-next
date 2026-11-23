<script setup lang="ts" generic="Row extends object">
// 列表页的表格：按用户设置显示哪些列、什么顺序、多宽。拖动表头边线调整列宽会自动保存。
// 单元格默认显示 row[key]；特殊显示用插槽 #cell-<key>，操作列用插槽 #actions。
// selectable 为真时第一列是勾选框，勾选变化时发出 selection 事件（批量启用、停用用）。
import { useI18n } from 'vue-i18n'
import type { ResolvedColumn } from './types'

defineProps<{
  columns: ResolvedColumn[]
  data: Row[]
  loading?: boolean
  actionsWidth?: number
  selectable?: boolean
}>()
const emit = defineEmits<{ columnWidth: [key: string, width: number]; selection: [rows: Row[]] }>()
const { t } = useI18n()

function onDragEnd(width: number, _old: number, column: { property?: string }) {
  if (column.property) emit('columnWidth', column.property, width)
}
</script>

<template>
  <el-table
    v-loading="loading"
    :data="data"
    border
    stripe
    @header-dragend="onDragEnd"
    @selection-change="(rows: Row[]) => emit('selection', rows)"
  >
    <el-table-column v-if="selectable" type="selection" width="44" fixed="left" />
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
    <!-- 操作列用 min-width：表格比各列加起来宽时，多出来的宽度给操作列，按钮不换行 -->
    <el-table-column v-if="$slots.actions" :label="t('common.actions')" :min-width="actionsWidth ?? 140" fixed="right">
      <template #default="{ row }">
        <div class="actions"><slot name="actions" :row="row" /></div>
      </template>
    </el-table-column>
  </el-table>
</template>

<style scoped>
.actions {
  display: flex;
  flex-wrap: wrap;
  column-gap: 12px;
  row-gap: 2px;
}
.actions :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
</style>
