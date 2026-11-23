<script setup lang="ts">
// 上料点（2026-11-22 决策）。两个页签：
// - 上料点：全部上料点。设备上料点按型号模板自动带出（只读），公共上料点在这里新建、修改；
// - 型号模板：左边选设备型号，右边直接编辑这个型号的上料点（编码后缀、名称、工序、允许的物料），
//   保存后这个型号的每台设备马上带出上料点，编码 = 设备编码-模板编码。可以从别的型号复制模板。
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  type Allowed,
  type FeedingPointView,
  type FpFormOptions,
  type FpModel,
  type FpTemplate,
  feedingPointApi,
} from '@/api/feedingPoint'
import { uomName } from '@/api/uom'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import AllowedSelect from './AllowedSelect.vue'
import PublicPointDialog from './PublicPointDialog.vue'

const { t } = useI18n()
const session = useSessionStore()
const canCreate = session.can('masterdata.feedingPoint.create')
const canEdit = session.can('masterdata.feedingPoint.edit')
const canDeleteAny = session.can('masterdata.feedingPoint.delete')

const tab = ref<'points' | 'templates'>('points')
const loading = ref(false)
const points = ref<FeedingPointView[]>([])
const options = ref<FpFormOptions>({ models: [], equipment: [], operations: [], lines: [], materials: [], materialGroups: [] })
const keyword = ref('')
const kindFilter = ref<'' | 'EQUIPMENT' | 'PUBLIC'>('')
const showInactive = ref(false)
const dialogVisible = ref(false)
const editing = ref<FeedingPointView | null>(null)

async function load() {
  loading.value = true
  try {
    const [list, opts] = await Promise.all([feedingPointApi.list(), feedingPointApi.formOptions()])
    points.value = list
    options.value = opts
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

const rows = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  return points.value.filter(
    (p) =>
      (showInactive.value || p.status !== 'INACTIVE') &&
      (!kindFilter.value || p.kind === kindFilter.value) &&
      (!k ||
        [p.code, p.name, p.operationCode, ...p.equipment.map((e) => e.code), ...p.equipment.map((e) => e.name ?? '')].some((s) =>
          s?.toLowerCase().includes(k),
        )),
  )
})

const opName = (p: FeedingPointView) => (p.operationId ? uomName(p.operationNames, p.operationCode ?? '') : '')
const allowedText = (list: Allowed[]) =>
  list.length === 0 ? t('feedingPoint.anyMaterial') : list.map((a) => `${a.materialGroupId ? '📁 ' : ''}${a.name ?? a.code}`).join('、')

function openPublic(p: FeedingPointView | null) {
  editing.value = p
  dialogVisible.value = true
}

async function removePublic(p: FeedingPointView) {
  try {
    await ElMessageBox.confirm(t('feedingPoint.deleteConfirm', { name: p.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await feedingPointApi.remove(p.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

async function toggle(p: FeedingPointView) {
  try {
    if (p.status === 'ACTIVE') await feedingPointApi.deactivate([p.id])
    else await feedingPointApi.activate([p.id])
    load()
  } catch (error) {
    showError(error)
  }
}

// ---------- 型号模板 ----------

interface Row extends FpTemplate {
  key: number
}

const modelKeyword = ref('')
const currentModel = ref<FpModel | null>(null)
const templates = ref<Row[]>([])
const savingTemplates = ref(false)
const copyFrom = ref<string | null>(null)
let savedTemplates = '[]'
let nextKey = 1

const models = computed(() => {
  const k = modelKeyword.value.trim().toLowerCase()
  return options.value.models.filter((m) => !k || m.code.toLowerCase().includes(k) || (m.name ?? '').toLowerCase().includes(k))
})
const modelOperations = computed(() =>
  options.value.operations.filter((o) => currentModel.value?.operationIds.includes(o.id)),
)
const templatesDirty = computed(() => JSON.stringify(templates.value.map(strip)) !== savedTemplates)
const strip = (r: Row) => ({ ...r, key: 0, equipmentCount: 0 })
/** 预览：这个型号第一台设备会带出的编码 */
const sampleEquipment = computed(() => options.value.equipment.find((e) => e.modelId === currentModel.value?.id))

async function selectModel(m: FpModel) {
  if (currentModel.value && templatesDirty.value) {
    try {
      await ElMessageBox.confirm(t('feedingPoint.discardConfirm'), t('common.confirmTitle'), { type: 'warning' })
    } catch {
      return
    }
  }
  currentModel.value = m
  copyFrom.value = null
  try {
    templates.value = (await feedingPointApi.templates(m.id)).map((x) => ({ ...x, key: nextKey++ }))
    savedTemplates = JSON.stringify(templates.value.map(strip))
  } catch (error) {
    showError(error)
  }
}

function addTemplate() {
  const n = templates.value.length + 1
  templates.value.push({ key: nextKey++, id: null, code: `P${n}`, name: '', operationId: modelOperations.value.length === 1 ? modelOperations.value[0]!.id : null, allowed: [] })
}

/** 从别的型号复制模板：只加这里还没有的编码 */
async function copyTemplates() {
  if (!copyFrom.value) return
  try {
    const source = await feedingPointApi.templates(copyFrom.value)
    const existing = new Set(templates.value.map((x) => x.code.trim().toUpperCase()))
    const added = source.filter((s) => !existing.has(s.code.toUpperCase()))
    for (const s of added) {
      templates.value.push({
        key: nextKey++,
        id: null,
        code: s.code,
        name: s.name,
        operationId: s.operationId && modelOperations.value.some((o) => o.id === s.operationId) ? s.operationId : null,
        allowed: s.allowed.map((a) => ({ materialId: a.materialId, materialGroupId: a.materialGroupId })),
      })
    }
    ElMessage.success(t('feedingPoint.copied', { n: added.length }))
  } catch (error) {
    showError(error)
  }
}

function moveTemplate(index: number, delta: number) {
  const to = index + delta
  if (to < 0 || to >= templates.value.length) return
  const [x] = templates.value.splice(index, 1)
  templates.value.splice(to, 0, x!)
}

async function saveTemplates() {
  const m = currentModel.value
  if (!m) return
  savingTemplates.value = true
  try {
    templates.value = (await feedingPointApi.saveTemplates(m.id, templates.value)).map((x) => ({ ...x, key: nextKey++ }))
    savedTemplates = JSON.stringify(templates.value.map(strip))
    showSuccess(t('feedingPoint.templatesSaved', { n: m.equipmentCount }))
    await load()
    currentModel.value = options.value.models.find((x) => x.id === m.id) ?? m
  } catch (error) {
    showError(error)
  } finally {
    savingTemplates.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card v-loading="loading">
    <el-alert type="info" :closable="false" :title="t('feedingPoint.hint')" class="note" />
    <el-tabs v-model="tab">
      <el-tab-pane :label="t('feedingPoint.tab.points', { n: points.filter((p) => p.status !== 'INACTIVE').length })" name="points">
        <div class="toolbar">
          <el-button v-if="canCreate" type="primary" data-test="create-public" @click="openPublic(null)">{{ t('feedingPoint.createPublic') }}</el-button>
          <el-input v-model="keyword" clearable :placeholder="t('feedingPoint.search')" style="width: 240px" />
          <el-radio-group v-model="kindFilter" size="small">
            <el-radio-button value="">{{ t('feedingPoint.kindAll') }}</el-radio-button>
            <el-radio-button value="EQUIPMENT">{{ t('feedingPoint.kind.EQUIPMENT') }}</el-radio-button>
            <el-radio-button value="PUBLIC">{{ t('feedingPoint.kind.PUBLIC') }}</el-radio-button>
          </el-radio-group>
          <el-checkbox v-model="showInactive">{{ t('feedingPoint.showInactive') }}</el-checkbox>
        </div>
        <el-table :data="rows" border stripe size="small" :empty-text="t('feedingPoint.empty')" data-test="fp-table">
          <el-table-column :label="t('feedingPoint.field.code')" prop="code" width="190" />
          <el-table-column :label="t('feedingPoint.field.name')" prop="name" width="140" />
          <el-table-column :label="t('feedingPoint.field.kind')" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="row.kind === 'PUBLIC' ? 'warning' : 'info'">{{ t(`feedingPoint.kind.${row.kind}`) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="t('feedingPoint.field.equipment')" min-width="200">
            <template #default="{ row }">{{ row.equipment.map((e: { name: string | null; code: string }) => e.name ?? e.code).join('、') }}</template>
          </el-table-column>
          <el-table-column :label="t('feedingPoint.field.operation')" width="130">
            <template #default="{ row }">{{ opName(row) }}</template>
          </el-table-column>
          <el-table-column :label="t('feedingPoint.field.line')" width="120" prop="lineName" />
          <el-table-column :label="t('feedingPoint.field.allowed')" min-width="220">
            <template #default="{ row }"><span :class="{ sub: row.allowed.length === 0 }">{{ allowedText(row.allowed) }}</span></template>
          </el-table-column>
          <el-table-column :label="t('common.status')" width="80">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'info'">{{ t(`status.${row.status}`) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="t('common.actions')" width="170">
            <template #default="{ row }">
              <template v-if="row.kind === 'PUBLIC'">
                <el-button v-if="canEdit" link type="primary" size="small" @click="openPublic(row)">{{ t('common.edit') }}</el-button>
                <el-button v-if="canEdit" link :type="row.status === 'ACTIVE' ? 'warning' : 'success'" size="small" @click="toggle(row)">
                  {{ t(row.status === 'ACTIVE' ? 'common.deactivate' : 'common.activate') }}
                </el-button>
                <el-button v-if="canDeleteAny" link type="danger" size="small" @click="removePublic(row)">{{ t('common.delete') }}</el-button>
              </template>
              <span v-else class="sub">{{ t('feedingPoint.fromTemplate') }}</span>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane :label="t('feedingPoint.tab.templates')" name="templates">
        <div class="split">
          <aside class="models">
            <el-input v-model="modelKeyword" size="small" clearable :placeholder="t('feedingPoint.searchModel')" />
            <div
              v-for="m in models"
              :key="m.id"
              class="model"
              :class="{ active: currentModel?.id === m.id }"
              data-test="fp-model"
              @click="selectModel(m)"
            >
              <div class="model-name">{{ m.name ?? m.code }}</div>
              <div class="sub">{{ m.code }} · {{ t('feedingPoint.modelStats', { e: m.equipmentCount, t: m.templateCount }) }}</div>
            </div>
            <div v-if="models.length === 0" class="sub">{{ t('feedingPoint.noModels') }}</div>
          </aside>
          <section class="templates">
            <div v-if="!currentModel" class="sub empty">{{ t('feedingPoint.pickModel') }}</div>
            <template v-else>
              <div class="toolbar">
                <strong>{{ currentModel.name ?? currentModel.code }}</strong>
                <span class="sub">{{ t('feedingPoint.appliesTo', { n: currentModel.equipmentCount }) }}</span>
                <span class="spacer" />
                <template v-if="canEdit">
                  <el-select v-model="copyFrom" size="small" clearable :placeholder="t('feedingPoint.copyFrom')" style="width: 180px">
                    <el-option v-for="m in options.models.filter((x) => x.id !== currentModel?.id && x.templateCount > 0)" :key="m.id" :value="m.id" :label="m.name ?? m.code" />
                  </el-select>
                  <el-button size="small" :disabled="!copyFrom" @click="copyTemplates">{{ t('feedingPoint.copy') }}</el-button>
                  <el-button size="small" data-test="add-template" @click="addTemplate">{{ t('feedingPoint.addTemplate') }}</el-button>
                  <el-button size="small" type="primary" :loading="savingTemplates" :disabled="!templatesDirty" data-test="save-templates" @click="saveTemplates">
                    {{ t('common.save') }}
                  </el-button>
                </template>
              </div>
              <el-table :data="templates" row-key="key" border size="small" :empty-text="t('feedingPoint.noTemplates')" data-test="template-table">
                <el-table-column :label="t('feedingPoint.field.suffix')" width="110">
                  <template #default="{ row }"><el-input v-model="row.code" size="small" maxlength="32" :disabled="!canEdit" /></template>
                </el-table-column>
                <el-table-column :label="t('feedingPoint.field.name')" width="150">
                  <template #default="{ row }"><el-input v-model="row.name" size="small" maxlength="100" :disabled="!canEdit" :placeholder="t('feedingPoint.templateNamePlaceholder')" /></template>
                </el-table-column>
                <el-table-column :label="t('feedingPoint.field.operation')" width="150">
                  <template #default="{ row }">
                    <el-select v-model="row.operationId" size="small" clearable :value-on-clear="null" :disabled="!canEdit" :placeholder="modelOperations.length === 1 ? uomName(modelOperations[0]!.names, modelOperations[0]!.code) : ''">
                      <el-option v-for="o in modelOperations" :key="o.id" :value="o.id" :label="uomName(o.names, o.code)" />
                    </el-select>
                  </template>
                </el-table-column>
                <el-table-column :label="t('feedingPoint.field.allowed')" min-width="260">
                  <template #default="{ row }">
                    <AllowedSelect v-model="row.allowed" :materials="options.materials" :groups="options.materialGroups" :disabled="!canEdit" size="small" />
                  </template>
                </el-table-column>
                <el-table-column :label="t('feedingPoint.field.sampleCode')" width="160">
                  <template #default="{ row }"><span class="sub">{{ sampleEquipment ? `${sampleEquipment.code}-${row.code}` : '—' }}</span></template>
                </el-table-column>
                <el-table-column v-if="canEdit" :label="t('common.actions')" width="110">
                  <template #default="{ $index }">
                    <el-button link size="small" @click="moveTemplate($index, -1)">↑</el-button>
                    <el-button link size="small" @click="moveTemplate($index, 1)">↓</el-button>
                    <el-button link type="danger" size="small" @click="templates.splice($index, 1)">{{ t('common.delete') }}</el-button>
                  </template>
                </el-table-column>
              </el-table>
              <div class="sub tip">{{ t('feedingPoint.templateHint') }}</div>
            </template>
          </section>
        </div>
      </el-tab-pane>
    </el-tabs>
    <PublicPointDialog v-model="dialogVisible" :point="editing" :options="options" @saved="load" />
  </el-card>
</template>

<style scoped>
.note,
.toolbar {
  margin-block-end: 10px;
}
.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
.toolbar :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
.spacer {
  flex: 1;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.split {
  display: grid;
  grid-template-columns: 240px 1fr;
  gap: 12px;
}
.models {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: calc(100vh - 300px);
  overflow: auto;
}
.model {
  padding: 6px 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  cursor: pointer;
}
.model.active {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}
.model-name {
  font-weight: 600;
}
.templates {
  min-width: 0;
}
.templates .empty {
  padding: 40px;
  text-align: center;
}
.tip {
  margin-block-start: 8px;
}
</style>
