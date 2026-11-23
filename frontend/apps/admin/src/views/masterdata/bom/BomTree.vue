<script setup lang="ts">
// 多层展开（只读）：半成品按它自己当前使用的 BOM 一层层展开，每行是"做 1 个顶层产品需要多少"，损耗一层层算进去。
// 按保存后的数据计算；有没保存的修改时提示先保存。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { bomApi } from '@/api/bom'
import { showError } from '@/utils/feedback'
import { type TreeRow, treeRows } from './bomModel'

const props = defineProps<{ bomId: string; dirty: boolean; topLabel: string }>()
const { t } = useI18n()
const rows = ref<TreeRow[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    rows.value = treeRows(await bomApi.tree(props.bomId))
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

watch(() => props.bomId, load, { immediate: true })
defineExpose({ load })
</script>

<template>
  <div>
    <el-alert v-if="dirty" type="warning" :closable="false" :title="t('bom.tree.dirty')" class="note" />
    <div class="hint">{{ t('bom.tree.hint', { top: topLabel }) }}</div>
    <el-table
      v-loading="loading"
      :data="rows"
      row-key="key"
      border
      size="small"
      default-expand-all
      :tree-props="{ children: 'children' }"
      :empty-text="t('bom.empty')"
      data-test="bom-tree"
    >
      <el-table-column :label="t('bom.field.material')" min-width="260">
        <template #default="{ row }">{{ row.materialName ?? '' }}（{{ row.materialCode }}）</template>
      </el-table-column>
      <el-table-column :label="t('bom.field.operation')" prop="operationCode" min-width="120" />
      <el-table-column :label="t('bom.tree.quantity')" min-width="140" align="right">
        <template #default="{ row }">{{ row.quantity ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('bom.field.unit')" prop="unit" width="90" />
      <el-table-column :label="t('bom.tree.childBom')" min-width="160">
        <template #default="{ row }">
          <el-tag v-if="row.noBom" type="danger" size="small" data-test="no-bom">{{ t('bom.tree.noBom') }}</el-tag>
          <el-tag v-else-if="row.error" type="warning" size="small">{{ t(row.error) }}</el-tag>
          <span v-else-if="row.bomRevision">{{ row.bomRevision }}</span>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<style scoped>
.note {
  margin-block-end: 8px;
}
.hint {
  margin-block-end: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
