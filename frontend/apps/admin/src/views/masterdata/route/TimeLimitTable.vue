<script setup lang="ts">
// 跨工序时间限制：起始工序完成 → 结束工序进站，最短、最长（小时）。
// 流程图视图在弹窗里用，表格视图直接放在各段下面。每行的问题按 routeModel.limitError 实时显示，规则和后端一致。
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { uomName } from '@/api/uom'
import type { RouteEditor } from './routeEditor'
import { type EditBranch, type EditLimit, limitChoices, limitError, locate, newLimit, segmentNo } from './routeModel'

const props = defineProps<{ branches: EditBranch[]; editor: RouteEditor; readonly: boolean }>()
const limits = defineModel<EditLimit[]>('limits', { required: true })
const { t } = useI18n()

/** 选项：第几段 · 工序名（编码），按段的顺序 */
const choices = computed(() =>
  limitChoices(props.branches).map((id) => {
    const op = props.editor.operations.value.get(id)
    const at = locate(props.branches, id)
    const segment = at ? t('route.segmentNo', { n: segmentNo(props.branches, at.branch.key) }) : ''
    return { id, label: `${segment} · ${op ? `${uomName(op.names, op.code)}（${op.code}）` : id}` }
  }),
)
const errors = computed(() => limits.value.map((_, i) => limitError(props.branches, limits.value, i)))

function add() {
  limits.value = [...limits.value, newLimit()]
}

function remove(key: string) {
  limits.value = limits.value.filter((l) => l.key !== key)
}
</script>

<template>
  <div class="limits">
    <div class="hint">{{ t('route.limit.hint') }}</div>
    <el-table :data="limits" row-key="key" border size="small" :empty-text="t('route.limit.empty')" data-test="limit-table">
      <el-table-column :label="t('route.limit.from')" min-width="200">
        <template #default="{ row, $index }">
          <el-select v-model="row.fromOperationId" filterable size="small" :disabled="readonly" :data-test="`limit-from-${$index}`">
            <el-option v-for="c in choices" :key="c.id" :value="c.id" :label="c.label" />
          </el-select>
          <div v-if="errors[$index]" class="row-error" data-test="limit-error">{{ t(errors[$index]!) }}</div>
        </template>
      </el-table-column>
      <el-table-column :label="t('route.limit.to')" min-width="200">
        <template #default="{ row, $index }">
          <el-select v-model="row.toOperationId" filterable size="small" :disabled="readonly" :data-test="`limit-to-${$index}`">
            <el-option v-for="c in choices" :key="c.id" :value="c.id" :label="c.label" />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column :label="`${t('route.limit.min')} (h)`" width="130">
        <template #default="{ row }">
          <el-input-number
            v-model="row.minHours"
            :min="0"
            :max="8760"
            :precision="2"
            :value-on-clear="null"
            :disabled="readonly"
            size="small"
            controls-position="right"
          />
        </template>
      </el-table-column>
      <el-table-column :label="`${t('route.limit.max')} (h)`" width="130">
        <template #default="{ row, $index }">
          <el-input-number
            v-model="row.maxHours"
            :min="0"
            :max="8760"
            :precision="2"
            :value-on-clear="null"
            :disabled="readonly"
            size="small"
            controls-position="right"
            :data-test="`limit-max-${$index}`"
          />
        </template>
      </el-table-column>
      <el-table-column :label="t('route.field.remark')" min-width="120">
        <template #default="{ row }">
          <el-input v-model="row.remark" :disabled="readonly" size="small" maxlength="500" />
        </template>
      </el-table-column>
      <el-table-column v-if="!readonly" :label="t('common.actions')" width="70">
        <template #default="{ row }">
          <el-button link type="danger" @click="remove(row.key)">{{ t('common.delete') }}</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-button v-if="!readonly" size="small" class="add" data-test="add-limit" @click="add">
      {{ t('route.limit.add') }}
    </el-button>
  </div>
</template>

<style scoped>
.hint {
  margin-block-end: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.row-error {
  margin-block-start: 4px;
  color: var(--el-color-danger);
  font-size: 12px;
  line-height: 1.4;
}
.add {
  margin-block-start: 8px;
}
</style>
