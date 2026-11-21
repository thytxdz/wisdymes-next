<script setup lang="ts">
// 系统字典的值：行内编辑各语言的显示名称，留空表示用默认名称。改完点"保存"一次提交改过的行。
// 查询栏按值或名称筛选（点"查询"生效），隐藏的行改过也照样保存。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi, type DictView, type SystemValueView } from '@/api/dict'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ResolvedField } from '@/components/list/types'
import { LOCALES } from '@/locales'
import { useDictStore } from '@/stores/dict'
import { showError, showSuccess } from '@/utils/feedback'

const SEARCH_FIELDS: ResolvedField[] = [{ key: 'keyword', label: 'dictConfig.keyword', type: 'text', visible: true }]

const props = defineProps<{ dict: DictView }>()
const { t } = useI18n()
const dictStore = useDictStore()

interface Row extends SystemValueView {
  edit: Record<string, string>
}
const rows = ref<Row[]>([])
const saving = ref(false)
const query = reactive<{ keyword?: string }>({})
const applied = ref<string>('')
const shown = computed(() => {
  const keyword = applied.value
  if (!keyword) return rows.value
  return rows.value.filter((r) =>
    [r.value, ...Object.values(r.defaultNames), ...Object.values(r.edit)].some((s) => s?.toLowerCase().includes(keyword)),
  )
})
const search = () => (applied.value = query.keyword?.trim().toLowerCase() ?? '')
function resetSearch() {
  query.keyword = undefined
  search()
}
const dirty = computed(() =>
  rows.value.filter((r) => LOCALES.some((l) => (r.edit[l.value] ?? '').trim() !== (r.names[l.value] ?? ''))),
)

function apply(values: SystemValueView[]) {
  rows.value = values.map((v) => ({ ...v, edit: Object.fromEntries(LOCALES.map((l) => [l.value, v.names[l.value] ?? ''])) }))
}

async function load() {
  try {
    apply(await dictApi.systemValues(props.dict.code))
  } catch (error) {
    showError(error)
  }
}

async function save() {
  saving.value = true
  try {
    apply(
      await dictApi.saveSystemLabels(
        props.dict.code,
        dirty.value.map((r) => ({ value: r.value, names: r.edit, version: r.version })),
      ),
    )
    await dictStore.load(true)
    showSuccess(t('common.saved'))
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

watch(
  () => props.dict.code,
  () => {
    resetSearch()
    load()
  },
  { immediate: true },
)
</script>

<template>
  <div>
    <SearchBar v-model="query" :fields="SEARCH_FIELDS" :settings="false" @search="search" @reset="resetSearch" />
    <div v-if="dict.canEdit" class="toolbar">
      <el-button type="primary" :disabled="dirty.length === 0" :loading="saving" data-test="save" @click="save">
        {{ t('menuCustom.save', { count: dirty.length }) }}
      </el-button>
      <el-button :disabled="dirty.length === 0" @click="load">{{ t('menuCustom.discard') }}</el-button>
    </div>
    <el-table :data="shown" border>
      <el-table-column prop="value" :label="t('dictConfig.value')" width="160" />
      <el-table-column v-for="l in LOCALES" :key="l.value" :label="t('dictConfig.nameIn', { language: l.label })">
        <template #default="{ row }">
          <el-input
            v-model="row.edit[l.value]"
            :disabled="!dict.canEdit"
            :placeholder="row.defaultNames[l.value]"
            maxlength="100"
          />
        </template>
      </el-table-column>
      <el-table-column width="90">
        <template #default="{ row }">
          <el-tag v-if="Object.keys(row.names).length" size="small">{{ t('menuCustom.customized') }}</el-tag>
        </template>
      </el-table-column>
    </el-table>
  </div>
</template>

<style scoped>
.toolbar {
  margin-block-end: 12px;
}
</style>
