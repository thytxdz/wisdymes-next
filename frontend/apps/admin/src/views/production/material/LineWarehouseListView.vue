<script setup lang="ts">
// 线边库（2026-11-26）：线边库服务哪些产线、哪些工序。领料时只算这些工序的 BOM 需求。
// 数据在库存核心（一套账），这里只维护线边库。启用前必须填名称、至少一条产线和一道工序。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { lineWarehouseApi, type LineWarehouse, type LineWarehouseOptions } from '@/api/lineSide'
import { operationName } from '@/api/production'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import { canActivate, canDeactivate, canDelete, codeEditable, useDataStatusActions } from '@/components/status/dataStatus'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const { t, locale } = useI18n()
const session = useSessionStore()
const canCreate = session.can('production.lineWarehouse.create')
const canEdit = session.can('production.lineWarehouse.edit')
const canRemove = session.can('production.lineWarehouse.delete')

const rows = ref<LineWarehouse[]>([])
const loading = ref(false)
const keyword = ref('')
const options = ref<LineWarehouseOptions>({ lines: [], operations: [] })
const selected = ref<LineWarehouse[]>([])

const lineNames = computed(() => new Map(options.value.lines.map((l) => [l.id, `${l.code} ${l.name}`])))
const opNames = computed(
  () => new Map(options.value.operations.map((o) => [o.id, `${operationName(o, locale.value)}（${o.code}）`])),
)
const filtered = computed(() => {
  const k = keyword.value.trim().toUpperCase()
  if (!k) return rows.value
  return rows.value.filter((r) => r.code.toUpperCase().includes(k) || (r.name ?? '').toUpperCase().includes(k))
})

async function load() {
  loading.value = true
  try {
    rows.value = await lineWarehouseApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

const status = useDataStatusActions(lineWarehouseApi, load)

// ---------- 表单 ----------
const formVisible = ref(false)
const editing = ref<LineWarehouse | null>(null)
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const form = reactive({ code: '', name: '', lineIds: [] as string[], operationIds: [] as string[], remark: '' })

function openForm(row: LineWarehouse | null) {
  editing.value = row
  errors.value = {}
  Object.assign(form, {
    code: row?.code ?? '',
    name: row?.name ?? '',
    lineIds: [...(row?.lineIds ?? [])],
    operationIds: [...(row?.operationIds ?? [])],
    remark: row?.remark ?? '',
  })
  formVisible.value = true
}

async function save(activate: boolean) {
  saving.value = true
  errors.value = {}
  try {
    const body = { ...form, activate, version: editing.value?.version }
    if (editing.value) await lineWarehouseApi.update(editing.value.id, body)
    else await lineWarehouseApi.create(body)
    showSuccess(t('common.saved'))
    formVisible.value = false
    load()
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

async function remove(row: LineWarehouse) {
  try {
    await ElMessageBox.confirm(t('lineSide.warehouse.deleteConfirm', { code: row.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await lineWarehouseApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

onMounted(async () => {
  try {
    options.value = await lineWarehouseApi.options()
  } catch (error) {
    showError(error)
  }
  load()
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('lineSide.warehouse.hint')" class="block" />
    <div class="toolbar">
      <el-input v-model="keyword" :placeholder="t('lineSide.warehouse.keyword')" clearable class="search" />
      <el-button v-if="canCreate" type="primary" data-test="create" @click="openForm(null)">{{ t('common.create') }}</el-button>
      <el-button v-if="canEdit" :disabled="selected.length === 0" @click="status.activate(selected.map((r) => r.id))">
        {{ t('common.batchActivate') }}
      </el-button>
      <el-button v-if="canEdit" :disabled="selected.length === 0" @click="status.deactivate(selected.map((r) => r.id))">
        {{ t('common.batchDeactivate') }}
      </el-button>
    </div>
    <el-table v-loading="loading" :data="filtered" border @selection-change="(list: LineWarehouse[]) => (selected = list)">
      <el-table-column v-if="canEdit" type="selection" width="44" />
      <el-table-column :label="t('lineSide.warehouse.code')" prop="code" width="160" />
      <el-table-column :label="t('lineSide.warehouse.name')" prop="name" min-width="160" />
      <el-table-column :label="t('lineSide.warehouse.lines')" min-width="180">
        <template #default="{ row }">{{ row.lineIds.map((id: string) => lineNames.get(id) ?? id).join('、') }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.warehouse.operations')" min-width="220">
        <template #default="{ row }">{{ row.operationIds.map((id: string) => opNames.get(id) ?? id).join('、') }}</template>
      </el-table-column>
      <el-table-column :label="t('common.status')" width="150">
        <template #default="{ row }"><DataStatusTag :status="row.status" :missing="row.missingFields" /></template>
      </el-table-column>
      <el-table-column :label="t('common.updatedBy')" prop="updatedBy" width="110" />
      <el-table-column :label="t('common.actions')" width="200" fixed="right">
        <template #default="{ row }">
          <el-button v-if="canEdit" link type="primary" @click="openForm(row)">{{ t('common.edit') }}</el-button>
          <el-button v-if="canEdit && canActivate(row.status)" link type="primary" @click="status.activate([row.id])">
            {{ t('common.activate') }}
          </el-button>
          <el-button v-if="canEdit && canDeactivate(row.status)" link type="warning" @click="status.deactivate([row.id])">
            {{ t('common.deactivate') }}
          </el-button>
          <el-button v-if="canRemove && canDelete(row.status)" link type="danger" @click="remove(row)">
            {{ t('common.delete') }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog
      v-model="formVisible"
      :title="editing ? t('lineSide.warehouse.editTitle') : t('lineSide.warehouse.createTitle')"
      width="620px"
    >
      <el-alert v-if="!editing || editing.status === 'DRAFT'" type="info" :closable="false" :title="t('common.draftHint')" class="block" />
      <el-form label-width="110px">
        <el-form-item :label="t('lineSide.warehouse.code')" required :error="errors.code">
          <el-input v-model="form.code" :disabled="!codeEditable(editing?.status)" maxlength="64" data-test="code" />
        </el-form-item>
        <el-form-item :label="t('lineSide.warehouse.name')" :error="errors.name">
          <el-input v-model="form.name" maxlength="200" data-test="name" />
        </el-form-item>
        <el-form-item :label="t('lineSide.warehouse.lines')">
          <el-select v-model="form.lineIds" multiple filterable class="wide" data-test="lines">
            <el-option v-for="l in options.lines" :key="l.id" :value="l.id" :label="`${l.code} ${l.name}`" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('lineSide.warehouse.operations')">
          <el-select v-model="form.operationIds" multiple filterable class="wide" data-test="operations">
            <el-option v-for="o in options.operations" :key="o.id" :value="o.id" :label="opNames.get(o.id) ?? o.code" />
          </el-select>
          <div class="sub">{{ t('lineSide.warehouse.operationsHint') }}</div>
        </el-form-item>
        <el-form-item :label="t('lineSide.warehouse.remark')">
          <el-input v-model="form.remark" type="textarea" maxlength="500" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="formVisible = false">{{ t('common.cancel') }}</el-button>
        <template v-if="!editing">
          <el-button :loading="saving" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="save-activate" @click="save(true)">
            {{ t('common.saveAndActivate') }}
          </el-button>
        </template>
        <el-button v-else type="primary" :loading="saving" @click="save(false)">{{ t('common.save') }}</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<style scoped>
.block {
  margin-block-end: 12px;
}
.toolbar {
  display: flex;
  gap: 8px;
  margin-block-end: 12px;
}
.search {
  width: 240px;
}
.wide {
  width: 100%;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
</style>
