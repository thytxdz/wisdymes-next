<script setup lang="ts">
// 工厂结构（2026-11-17 决策，对齐 ISA-95）：厂区、工段、产线、工位、车间在一个页面里维护。
// 照组织架构（树形列表页的样板）写，多了"按产线 / 按车间"两种看法：
// - 按产线：厂区 → 工段 → 产线 → 工位；
// - 按车间：厂区 → 车间 → 工位。
// 工位同时属于一条产线、位于一个车间，两种看法里是同一条数据；"说明"列显示由工位推出来的关系
// （产线经过哪些车间、车间里有哪些产线）。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { plantApi, type PlantKind, type PlantUnitView } from '@/api/plant'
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
} from '@/components/status/dataStatus'
import { dictKey } from '@/stores/dict'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import PlantUnitFormDialog from './PlantUnitFormDialog.vue'
import { buildPlantTree, derivedRelations, type PlantFilter, type PlantViewMode } from './plantTree'

const SEARCH_FIELDS: SearchField[] = [
  { key: 'keyword', label: 'plant.field.keyword', type: 'text' },
  statusSearchField(),
]

const COLUMNS: ListColumn[] = [
  { key: 'name', label: 'plant.field.name', width: 280 },
  { key: 'code', label: 'plant.field.code', width: 150 },
  { key: 'kind', label: 'plant.field.kind', width: 90 },
  { key: 'info', label: 'plant.field.info', width: 280 },
  { key: 'sortOrder', label: 'plant.field.sortOrder', width: 80 },
  { key: 'status', label: 'common.status', width: 90 },
  { key: 'remark', label: 'plant.field.remark', width: 200, visible: false },
  { key: 'updatedBy', label: 'common.updatedBy', width: 110, visible: false },
  { key: 'updatedAt', label: 'common.updatedAt', width: 170, visible: false },
]

/** 每种看法里，某种节点下面新建什么 */
const CHILD_KIND: Record<PlantViewMode, Partial<Record<PlantKind, PlantKind>>> = {
  line: { SITE: 'AREA', AREA: 'LINE', LINE: 'STATION' },
  workshop: { SITE: 'WORKSHOP', WORKSHOP: 'STATION' },
}
const KIND_TAG: Record<PlantKind, 'primary' | 'success' | 'warning' | 'info' | 'danger'> = {
  SITE: 'danger',
  AREA: 'warning',
  LINE: 'primary',
  STATION: 'success',
  WORKSHOP: 'info',
}

const { t, d } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.plant.create')
const canEdit = session.can('masterdata.plant.edit')
const canDeleteAny = session.can('masterdata.plant.delete')

const view = useViewSettings('masterdata.plant.list', SEARCH_FIELDS, COLUMNS)
const mode = ref<PlantViewMode>('line')
const query = reactive<PlantFilter & Record<string, unknown>>({})
const applied = ref<PlantFilter>({})
const all = ref<PlantUnitView[]>([])
const loading = ref(false)
const tree = computed(() => buildPlantTree(all.value, mode.value, applied.value))
const byId = computed(() => new Map(all.value.map((u) => [u.id, u])))
const relations = computed(() => derivedRelations(all.value))

const settingsVisible = ref(false)
const formVisible = ref(false)
const editing = ref<PlantUnitView | null>(null)
const newKind = ref<PlantKind>('SITE')
const newParentId = ref<string | null>(null)
const newWorkshopId = ref<string | null>(null)
const selected = ref<PlantUnitView[]>([])
const status = useDataStatusActions(plantApi, () => load())

/** "说明"列：只对某种节点有意义的信息，和由工位推出来的关系 */
function info(row: PlantUnitView): string {
  const names = (relations.value.get(row.id) ?? []).join('、')
  switch (row.kind) {
    case 'SITE':
      return row.address ?? ''
    case 'LINE': {
      const type = row.lineType ? t(dictKey('masterdata.lineType', row.lineType)) : ''
      return names ? `${type} · ${t('plant.passesWorkshops', { names })}` : type
    }
    case 'WORKSHOP':
      return names ? t('plant.hostsLines', { names }) : ''
    case 'STATION':
      return mode.value === 'line'
        ? t('plant.inWorkshop', { name: byId.value.get(row.workshopId ?? '')?.name ?? '' })
        : t('plant.onLine', { name: byId.value.get(row.parentId ?? '')?.name ?? '' })
    default:
      return ''
  }
}

function applyDefaults() {
  for (const field of SEARCH_FIELDS) query[field.key] = undefined
  Object.assign(query, view.defaults.value)
  applied.value = { ...query }
}

async function load() {
  loading.value = true
  try {
    all.value = await plantApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function openCreate(kind: PlantKind, parent: PlantUnitView | null) {
  editing.value = null
  newKind.value = kind
  // 按车间看时，在车间下新建工位：预先选好车间，产线由用户选
  newParentId.value = parent && parent.kind !== 'WORKSHOP' ? parent.id : null
  newWorkshopId.value = parent?.kind === 'WORKSHOP' ? parent.id : null
  formVisible.value = true
}

function openEdit(row: PlantUnitView) {
  editing.value = all.value.find((u) => u.id === row.id) ?? row
  formVisible.value = true
}

async function remove(row: PlantUnitView) {
  try {
    await ElMessageBox.confirm(t('plant.deleteConfirm', { name: row.name }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await plantApi.remove(row.id)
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
    <el-alert type="info" :closable="false" :title="t('plant.hint')" class="note" />
    <SearchBar
      v-model="query"
      :fields="view.searchFields.value"
      @search="applied = { ...query }"
      @reset="applyDefaults"
      @settings="settingsVisible = true"
    />

    <div class="toolbar">
      <el-radio-group v-model="mode" data-test="mode">
        <el-radio-button value="line">{{ t('plant.byLine') }}</el-radio-button>
        <el-radio-button value="workshop">{{ t('plant.byWorkshop') }}</el-radio-button>
      </el-radio-group>
      <el-button v-if="canCreate" type="primary" data-test="create-site" @click="openCreate('SITE', null)">
        {{ t('plant.createKind', { kind: t('plant.kind.SITE') }) }}
      </el-button>
      <template v-if="canEdit">
        <el-button :disabled="selected.length === 0" @click="status.activate(selected.map((u) => u.id))">
          {{ t('common.batchActivate') }}
        </el-button>
        <el-button :disabled="selected.length === 0" @click="status.deactivate(selected.map((u) => u.id))">
          {{ t('common.batchDeactivate') }}
        </el-button>
      </template>
    </div>

    <ListTable
      :key="mode"
      :columns="view.tableColumns.value"
      :data="tree"
      :loading="loading"
      :actions-width="300"
      :selectable="canEdit"
      row-key="id"
      default-expand-all
      @column-width="view.changeColumnWidth"
      @selection="(rows) => (selected = rows)"
    >
      <template #cell-kind="{ row }">
        <el-tag :type="KIND_TAG[row.kind as PlantKind]" effect="plain" size="small">{{ t(`plant.kind.${row.kind}`) }}</el-tag>
      </template>
      <template #cell-info="{ row }">{{ info(row) }}</template>
      <template #cell-status="{ row }"><DataStatusTag :status="row.status" :missing="row.missing" /></template>
      <template #cell-updatedAt="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      <template v-if="canCreate || canEdit || canDeleteAny" #actions="{ row }">
        <el-button
          v-if="canCreate && CHILD_KIND[mode][row.kind as PlantKind]"
          link
          type="primary"
          :data-test="`create-child-${row.code}`"
          @click="openCreate(CHILD_KIND[mode][row.kind as PlantKind]!, row)"
        >
          {{ t('plant.createKind', { kind: t(`plant.kind.${CHILD_KIND[mode][row.kind as PlantKind]}`) }) }}
        </el-button>
        <el-button v-if="canEdit" link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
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
    <PlantUnitFormDialog
      v-model="formVisible"
      :unit="editing"
      :kind="newKind"
      :parent-id="newParentId"
      :workshop-id="newWorkshopId"
      :all="all"
      @saved="load"
    />
  </el-card>
</template>

<style scoped>
.note,
.toolbar {
  margin-block-end: 12px;
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
}
.toolbar .el-radio-group {
  margin-inline-end: 8px;
}
</style>
