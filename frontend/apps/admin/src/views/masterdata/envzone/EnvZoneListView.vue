<script setup lang="ts">
// 区域（环境区）：干燥房、洁净区、注液间这类有环境要求的空间。和车间一样是物理位置，挂在厂区下。
// 区域一般只有几个到几十个，一次全部取回，查询在浏览器里完成。
// "工位"按钮打开区域覆盖的工位（带有效期），追溯时按生产时间查当时所在的区域。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { envZoneApi, type ChoiceView, type EnvZoneView } from '@/api/envZone'
import ListTable from '@/components/list/ListTable.vue'
import SearchBar from '@/components/list/SearchBar.vue'
import type { ListColumn, SearchField } from '@/components/list/types'
import { useViewSettings } from '@/components/list/useViewSettings'
import ViewSettingsDialog from '@/components/list/ViewSettingsDialog.vue'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import {
  canActivate,
  canDeactivate,
  canDelete,
  statusSearchField,
  useDataStatusActions,
  type DataStatus,
} from '@/components/status/dataStatus'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import EnvZoneFormDialog from './EnvZoneFormDialog.vue'
import EnvZoneStationsDialog from './EnvZoneStationsDialog.vue'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'envZone.field.keyword', type: 'text' },
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'code', label: 'envZone.field.code', width: 140 },
  { key: 'name', label: 'envZone.field.name', width: 180 },
  { key: 'siteName', label: 'envZone.field.site', width: 140 },
  { key: 'limits', label: 'envZone.field.limits', width: 300 },
  { key: 'stationCount', label: 'envZone.field.stationCount', width: 100 },
  { key: 'status', label: 'common.status', width: 90 },
  { key: 'remark', label: 'envZone.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170, visible: false },
]

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.envZone.create')
const canEdit = session.can('masterdata.envZone.edit')
const canDeleteAny = session.can('masterdata.envZone.delete')

const view = useViewSettings('masterdata.envZone.list', SEARCH_FIELDS, COLUMNS)
const query = reactive<Record<string, unknown>>({})
const applied = ref<{ keyword?: string; status?: DataStatus }>({})
const all = ref<EnvZoneView[]>([])
const sites = ref<ChoiceView[]>([])
const loading = ref(false)

const rows = computed(() => {
  const keyword = applied.value.keyword?.trim().toLowerCase()
  return all.value.filter(
    (z) =>
      (!keyword || z.code.toLowerCase().includes(keyword) || (z.name ?? '').toLowerCase().includes(keyword)) &&
      (!applied.value.status || z.status === applied.value.status),
  )
})

const settingsVisible = ref(false)
const formVisible = ref(false)
const stationsVisible = ref(false)
const editing = ref<EnvZoneView | null>(null)
const selected = ref<EnvZoneView[]>([])
const status = useDataStatusActions(envZoneApi, () => load())

/** 环境标准写成一行，例如"露点 ≤ -40℃；温度 20~26℃" */
function limitsText(z: EnvZoneView): string {
  const one = (key: 'dewPoint' | 'temperature' | 'humidity', unit: string) => {
    const min = z.limits[`${key}Min`]
    const max = z.limits[`${key}Max`]
    if (min == null && max == null) return ''
    const range = min != null && max != null ? `${min}~${max}` : min != null ? `≥ ${min}` : `≤ ${max}`
    return `${t(`envZone.limit.${key}`)} ${range}${unit}`
  }
  const particle =
    z.limits.particleMax != null ? `${t('envZone.limit.particle')} ≤ ${z.limits.particleMax} ${t('envZone.particleUnit')}` : ''
  return [one('dewPoint', '℃'), one('temperature', '℃'), one('humidity', '%'), particle].filter(Boolean).join('；')
}

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    ;[all.value, sites.value] = await Promise.all([envZoneApi.list(), envZoneApi.sites()])
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function openForm(zone: EnvZoneView | null) {
  editing.value = zone
  formVisible.value = true
}

function openStations(zone: EnvZoneView) {
  editing.value = zone
  stationsVisible.value = true
}

async function remove(row: EnvZoneView) {
  try {
    await ElMessageBox.confirm(t('envZone.deleteConfirm', { name: row.name }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await envZoneApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

onMounted(async () => {
  await view.load()
  applyDefaults()
  load()
})
</script>

<template>
  <el-card>
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="applied = { ...query }"
      @reset="applyDefaults"
      @settings="settingsVisible = true"
    />

    <div class="toolbar">
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openForm(null)">
        {{ t('common.create') }}
      </el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((z) => z.id))">
          {{ t('common.batchActivate') }}
        </el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((z) => z.id))">
          {{ t('common.batchDeactivate') }}
        </el-button>
      </template>
    </div>

    <ListTable
      :columns="view.tableColumns.value"
      :data="rows"
      :loading="loading"
      :actions-width="260"
      :selectable="canEdit"
      row-key="id"
      @column-width="view.changeColumnWidth"
      @selection="(list) => (selected = list)"
    >
      <template #cell-limits="{ row }">{{ limitsText(row) }}</template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template #actions="{ row }">
        <el-button link type="primary" data-test="stations" @click="openStations(row)">
          {{ t('envZone.stations') }}
        </el-button>
        <el-button v-if="canEdit" link type="primary" @click="openForm(row)">{{ t('common.edit') }}</el-button>
        <el-button v-if="canEdit && canActivate(row.status)" link type="success" @click="status.activate([row.id])">
          {{ t('common.activate') }}
        </el-button>
        <el-button v-if="canEdit && canDeactivate(row.status)" link type="warning" @click="status.deactivate([row.id])">
          {{ t('common.deactivate') }}
        </el-button>
        <el-button v-if="canDeleteAny && canDelete(row.status)" link type="danger" @click="remove(row)">
          {{ t('common.delete') }}
        </el-button>
      </template>
    </ListTable>

    <ViewSettingsDialog
      v-model="settingsVisible"
      :fields="view.searchFields.value"
      :defaults="view.defaults.value"
      :columns="view.tableColumns.value"
      :save="view.save"
      :reset="view.reset"
    />
    <EnvZoneFormDialog v-model="formVisible" :zone="editing" :sites="sites" @saved="load" />
    <EnvZoneStationsDialog v-model="stationsVisible" :zone="editing" :can-edit="canEdit" @changed="load" />
  </el-card>
</template>

<style scoped>
.toolbar {
  margin-block-end: 12px;
}
</style>
