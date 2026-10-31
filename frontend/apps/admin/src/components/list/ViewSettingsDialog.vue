<script setup lang="ts">
// "设置"弹窗：调整查询条件（显示哪些、顺序、初始值）和表格列（显示哪些、顺序、列宽）。
// 只保存到当前用户自己名下，不影响其他人。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { showError, showSuccess } from '@/utils/feedback'
import SearchFieldInput from './SearchFieldInput.vue'
import type { ResolvedColumn, ResolvedField } from './types'

const props = defineProps<{
  fields: ResolvedField[]
  defaults: Record<string, unknown>
  columns: ResolvedColumn[]
  save: (fields: ResolvedField[], defaults: Record<string, unknown>, columns: ResolvedColumn[]) => Promise<void>
  reset: () => Promise<void>
}>()
const visible = defineModel<boolean>({ required: true })
const { t } = useI18n()

const tab = ref<'search' | 'columns'>('search')
const fields = ref<ResolvedField[]>([])
const defaults = ref<Record<string, unknown>>({})
const columns = ref<ResolvedColumn[]>([])
const saving = ref(false)

watch(visible, (open) => {
  if (!open) return
  fields.value = props.fields.map((f) => ({ ...f }))
  defaults.value = { ...props.defaults }
  columns.value = props.columns.map((c) => ({ ...c }))
})

function move<T>(list: T[], index: number, offset: number) {
  const target = index + offset
  if (target < 0 || target >= list.length) return
  const [item] = list.splice(index, 1)
  list.splice(target, 0, item as T)
}

async function run(action: () => Promise<void>) {
  saving.value = true
  try {
    await action()
    showSuccess(t('common.saved'))
    visible.value = false
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('viewSettings.title')" width="640px">
    <p class="hint">{{ t('viewSettings.hint') }}</p>
    <el-tabs v-model="tab">
      <el-tab-pane :label="t('viewSettings.searchTab')" name="search">
        <el-table :data="fields" size="small" row-key="key">
          <el-table-column :label="t('viewSettings.show')" width="60">
            <template #default="{ row }"><el-checkbox v-model="row.visible" /></template>
          </el-table-column>
          <el-table-column :label="t('viewSettings.name')" min-width="120">
            <template #default="{ row }">{{ t(row.label) }}</template>
          </el-table-column>
          <el-table-column :label="t('viewSettings.defaultValue')" min-width="200">
            <template #default="{ row }">
              <SearchFieldInput v-model="defaults[row.key]" :field="{ ...row, width: 180 }" />
            </template>
          </el-table-column>
          <el-table-column :label="t('viewSettings.order')" width="110">
            <template #default="{ $index }">
              <el-button link :disabled="$index === 0" @click="move(fields, $index, -1)">{{ t('viewSettings.up') }}</el-button>
              <el-button link :disabled="$index === fields.length - 1" @click="move(fields, $index, 1)">
                {{ t('viewSettings.down') }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
      <el-tab-pane :label="t('viewSettings.columnsTab')" name="columns">
        <el-table :data="columns" size="small" row-key="key">
          <el-table-column :label="t('viewSettings.show')" width="60">
            <template #default="{ row }"><el-checkbox v-model="row.visible" /></template>
          </el-table-column>
          <el-table-column :label="t('viewSettings.name')" min-width="140">
            <template #default="{ row }">{{ t(row.label) }}</template>
          </el-table-column>
          <el-table-column :label="t('viewSettings.width')" width="160">
            <template #default="{ row }">
              <el-input-number v-model="row.width" :min="60" :max="800" :step="10" size="small" controls-position="right" />
            </template>
          </el-table-column>
          <el-table-column :label="t('viewSettings.order')" width="110">
            <template #default="{ $index }">
              <el-button link :disabled="$index === 0" @click="move(columns, $index, -1)">{{ t('viewSettings.up') }}</el-button>
              <el-button link :disabled="$index === columns.length - 1" @click="move(columns, $index, 1)">
                {{ t('viewSettings.down') }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>
    </el-tabs>
    <template #footer>
      <el-button class="reset" :disabled="saving" @click="run(reset)">{{ t('viewSettings.restore') }}</el-button>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" @click="run(() => save(fields, defaults, columns))">
        {{ t('common.save') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint {
  margin-block-start: 0;
  color: var(--el-text-color-secondary);
}
.reset {
  float: inline-start;
}
</style>
