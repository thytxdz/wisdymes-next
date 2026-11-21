<script setup lang="ts">
// 业务字典的值：新增、编辑（弹窗）、启用、停用、删除草稿。只有启用的值能在业务页面里被选到。
// 查询栏按编码或名称、按状态筛选（值不多，全部取回后在浏览器里筛）。
import { ElMessageBox } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi, type BusinessValueView, type DictView } from '@/api/dict'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ResolvedField } from '@/components/list/types'
import {
  canActivate,
  canDeactivate,
  canDelete,
  codeEditable,
  statusSearchField,
  useDataStatusActions,
  type DataStatus,
} from '@/components/status/dataStatus'
import { LOCALES, type AppLocale } from '@/locales'
import { useDictStore } from '@/stores/dict'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const SEARCH_FIELDS: ResolvedField[] = [
  { key: 'keyword', label: 'dictConfig.keyword', type: 'text', visible: true },
  { ...statusSearchField(), visible: true },
]

const props = defineProps<{ dict: DictView }>()
const emit = defineEmits<{ changed: [] }>()
const { t, locale } = useI18n()
const dictStore = useDictStore()

const rows = ref<BusinessValueView[]>([])
const query = reactive<{ keyword?: string; status?: DataStatus }>({})
const applied = ref<{ keyword?: string; status?: DataStatus }>({})
const shown = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  const status = applied.value.status
  return rows.value.filter(
    (r) =>
      (!keyword || [r.code, ...Object.values(r.names)].some((s) => s.toLowerCase().includes(keyword))) &&
      (!status || r.status === status),
  )
})
function resetSearch() {
  query.keyword = undefined
  query.status = undefined
  applied.value = {}
}
const selected = ref<BusinessValueView[]>([])
const dialog = ref(false)
const editing = ref<BusinessValueView | null>(null)
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const form = reactive({ code: '', names: {} as Record<string, string>, sortOrder: 0, remark: '' })

async function load() {
  try {
    rows.value = await dictApi.values(props.dict.code)
  } catch (error) {
    showError(error)
  }
}

async function refresh() {
  await load()
  await dictStore.load(true)
  emit('changed')
}

const status = useDataStatusActions(
  {
    activate: (ids) => dictApi.activate(props.dict.code, ids),
    deactivate: (ids) => dictApi.deactivate(props.dict.code, ids),
  },
  refresh,
)

function open(row: BusinessValueView | null) {
  editing.value = row
  errors.value = {}
  Object.assign(form, {
    code: row?.code ?? '',
    names: Object.fromEntries(LOCALES.map((l) => [l.value, row?.names[l.value] ?? ''])),
    sortOrder: row?.sortOrder ?? 0,
    remark: row?.remark ?? '',
  })
  dialog.value = true
}

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  try {
    const row = editing.value
    if (row) await dictApi.update(props.dict.code, row.id, { ...form, version: row.version })
    else await dictApi.create(props.dict.code, { ...form, activate })
    showSuccess(t('common.saved'))
    dialog.value = false
    refresh()
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

async function remove(row: BusinessValueView) {
  try {
    await ElMessageBox.confirm(t('dictConfig.deleteConfirm', { code: row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await dictApi.remove(props.dict.code, row.id)
    showSuccess(t('common.deleted'))
    refresh()
  } catch (error) {
    showError(error)
  }
}

const nameOf = (row: BusinessValueView) =>
  row.names[locale.value as AppLocale] || Object.values(row.names).find((n) => n) || row.code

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
    <SearchBar
      v-model="query"
      :fields="SEARCH_FIELDS"
      :settings="false"
      @search="applied = { ...query }"
      @reset="resetSearch"
    />
    <div v-if="dict.canEdit" class="toolbar">
      <el-button type="primary" data-test="create" @click="open(null)">{{ t('common.create') }}</el-button>
      <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((r) => r.id))">
        {{ t('common.batchActivate') }}
      </el-button>
      <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((r) => r.id))">
        {{ t('common.batchDeactivate') }}
      </el-button>
    </div>
    <el-table :data="shown" border @selection-change="(list: BusinessValueView[]) => (selected = list)">
      <el-table-column v-if="dict.canEdit" type="selection" width="44" />
      <el-table-column prop="code" :label="t('dictConfig.code')" width="140" />
      <el-table-column :label="t('dictConfig.name')" min-width="160">
        <template #default="{ row }">{{ nameOf(row) }}</template>
      </el-table-column>
      <el-table-column prop="sortOrder" :label="t('dictConfig.sortOrder')" width="90" />
      <el-table-column :label="t('common.status')" width="90">
        <template #default="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      </el-table-column>
      <el-table-column prop="remark" :label="t('dictConfig.remark')" show-overflow-tooltip />
      <el-table-column v-if="dict.canEdit" :label="t('common.actions')" width="200">
        <template #default="{ row }">
          <el-button link type="primary" @click="open(row)">{{ t('common.edit') }}</el-button>
          <el-button v-if="canActivate(row.status)" link type="success" @click="status.activate([row.id])">
            {{ t('common.activate') }}
          </el-button>
          <el-button v-if="canDeactivate(row.status)" link type="warning" @click="status.deactivate([row.id])">
            {{ t('common.deactivate') }}
          </el-button>
          <el-button v-if="canDelete(row.status)" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialog" :title="editing ? t('dictConfig.editTitle') : t('dictConfig.createTitle')" width="520px">
      <el-alert v-if="!editing" type="info" :closable="false" :title="t('common.draftHint')" class="note" />
      <el-form label-width="110px" @submit.prevent="save()">
        <el-form-item :label="t('dictConfig.code')" required :error="errors.code">
          <el-input v-model="form.code" :disabled="!codeEditable(editing?.status)" maxlength="64" />
        </el-form-item>
        <el-form-item
          v-for="l in LOCALES"
          :key="l.value"
          :label="t('dictConfig.nameIn', { language: l.label })"
          :error="errors.names"
        >
          <el-input v-model="form.names[l.value]" maxlength="100" />
        </el-form-item>
        <el-form-item :label="t('dictConfig.sortOrder')">
          <el-input-number v-model="form.sortOrder" :min="0" :max="99999" />
        </el-form-item>
        <el-form-item :label="t('dictConfig.remark')">
          <el-input v-model="form.remark" type="textarea" maxlength="500" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialog = false">{{ t('common.cancel') }}</el-button>
        <el-button v-if="editing" type="primary" :loading="saving" @click="save()">{{ t('common.save') }}</el-button>
        <template v-else>
          <el-button :loading="saving" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
          <el-button type="primary" :loading="saving" @click="save(true)">{{ t('common.saveAndActivate') }}</el-button>
        </template>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.toolbar,
.note {
  margin-block-end: 12px;
}
</style>
