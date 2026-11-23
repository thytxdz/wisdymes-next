<script setup lang="ts" generic="T extends object">
// 从 Excel 粘贴导入（人员、排班共用）：在 Excel 里选中几行复制，粘贴到框里，先预览，再导入。
// 有任何一行出错整批不导入，错误按行列出来；改好 Excel 再粘贴一次就行。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { ImportResult } from '@/api/workforce'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{
  title: string
  /** 说明：列的顺序、写法 */
  hint: string
  /** 预览表的列：字段名 → 表头 */
  columns: { key: keyof T & string; label: string }[]
  parse: (text: string) => T[]
  submit: (rows: T[]) => Promise<ImportResult>
}>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ done: [] }>()

const { t } = useI18n()
const text = ref('')
const errors = ref<string[]>([])
const saving = ref(false)
const rows = computed(() => (text.value.trim() ? props.parse(text.value) : []))

watch(visible, (open) => {
  if (!open) return
  text.value = ''
  errors.value = []
})

async function submit() {
  saving.value = true
  errors.value = []
  try {
    const result = await props.submit(rows.value)
    if (result.errors.length > 0) {
      errors.value = result.errors
      return
    }
    showSuccess(t('workforce.imported', { created: result.created, updated: result.updated }))
    visible.value = false
    emit('done')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="900px" top="5vh">
    <el-alert type="info" :closable="false" :title="hint" class="block" />
    <el-input
      v-model="text"
      type="textarea"
      :rows="6"
      :placeholder="t('workforce.pastePlaceholder')"
      class="block"
      data-test="paste-box"
    />
    <div v-if="rows.length > 0" class="sub">{{ t('workforce.previewCount', { n: rows.length }) }}</div>
    <el-table v-if="rows.length > 0" :data="rows.slice(0, 200)" border size="small" max-height="300" class="block">
      <el-table-column type="index" width="50" />
      <el-table-column v-for="c in columns" :key="c.key" :prop="c.key" :label="c.label" min-width="100" show-overflow-tooltip />
    </el-table>
    <el-alert v-if="errors.length > 0" type="error" :closable="false" :title="t('workforce.importFailed')" class="block">
      <div v-for="(e, i) in errors.slice(0, 50)" :key="i">{{ e }}</div>
      <div v-if="errors.length > 50">{{ t('workforce.moreErrors', { n: errors.length - 50 }) }}</div>
    </el-alert>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" :disabled="rows.length === 0" data-test="paste-import" @click="submit">
        {{ t('workforce.importButton', { n: rows.length }) }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.block {
  margin-block-end: 10px;
}
.sub {
  margin-block-end: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
