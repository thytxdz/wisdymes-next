<script setup lang="ts">
// 工装位置（2026-11-26）：左边选设备型号，右边行内维护这个型号的工装位置，一次保存整个型号。
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { toolingPositionApi, type ToolingModelOption, type ToolingPosition } from '@/api/equipmentOps'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

interface Row {
  id: string | null
  code: string
  name: string
  sortOrder: number
  remark: string | null
  version: number | null
  dirty: boolean
}

const { t } = useI18n()
const canEdit = useSessionStore().can('equipment.toolingPosition.edit')
const models = ref<ToolingModelOption[]>([])
const keyword = ref('')
const current = ref<ToolingModelOption | null>(null)
const rows = ref<Row[]>([])
const loading = ref(false)
const saving = ref(false)
const errors = ref<Record<string, string>>({})

const filtered = computed(() => {
  const k = keyword.value.trim().toLowerCase()
  if (!k) return models.value
  return models.value.filter((m) => m.code.toLowerCase().includes(k) || (m.name ?? '').toLowerCase().includes(k))
})

function toRow(p: ToolingPosition): Row {
  return { id: p.id, code: p.code, name: p.name, sortOrder: p.sortOrder, remark: p.remark, version: p.version, dirty: false }
}

async function choose(m: ToolingModelOption) {
  current.value = m
  loading.value = true
  errors.value = {}
  try {
    rows.value = (await toolingPositionApi.list(m.id)).map(toRow)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function addRow() {
  const next = rows.value.reduce((max, r) => Math.max(max, r.sortOrder), 0) + 1
  rows.value.push({ id: null, code: '', name: '', sortOrder: next, remark: null, version: null, dirty: true })
}

function removeRow(index: number) {
  rows.value.splice(index, 1)
}

async function save() {
  if (!current.value) return
  saving.value = true
  errors.value = {}
  try {
    const saved = await toolingPositionApi.save(
      current.value.id,
      rows.value.map((r) => ({
        id: r.id ?? undefined,
        code: r.code,
        name: r.name,
        sortOrder: r.sortOrder,
        remark: r.remark ?? undefined,
        version: r.version ?? undefined,
      })),
    )
    rows.value = saved.map(toRow)
    showSuccess(t('common.saved'))
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  try {
    models.value = await toolingPositionApi.models()
  } catch (error) {
    showError(error)
  }
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('eqops.position.hint')" class="block" />
    <el-row :gutter="16">
      <el-col :span="7">
        <el-input v-model="keyword" clearable :placeholder="t('eqops.common.keyword')" class="block" />
        <el-table
          :data="filtered"
          border
          highlight-current-row
          height="520"
          data-test="models"
          @current-change="(m: ToolingModelOption | null) => m && choose(m)"
        >
          <el-table-column :label="t('eqops.position.model')">
            <template #default="{ row }">{{ row.code }} <span class="muted">{{ row.name ?? '' }}</span></template>
          </el-table-column>
        </el-table>
      </el-col>
      <el-col :span="17">
        <el-empty v-if="!current" :description="t('eqops.position.chooseModel')" />
        <template v-else>
          <div class="toolbar">
            <strong>{{ current.code }} {{ current.name ?? '' }}</strong>
            <span class="grow" />
            <el-button v-if="canEdit" data-test="add" @click="addRow">{{ t('eqops.position.addRow') }}</el-button>
            <el-button v-if="canEdit" type="primary" :loading="saving" data-test="save" @click="save">{{ t('common.save') }}</el-button>
          </div>
          <el-table v-loading="loading" :data="rows" border>
            <el-table-column :label="t('eqops.position.code')" width="170">
              <template #default="{ row }">
                <el-input v-model="row.code" :disabled="!canEdit" maxlength="64" @input="row.dirty = true" />
              </template>
            </el-table-column>
            <el-table-column :label="t('eqops.position.name')" min-width="180">
              <template #default="{ row }">
                <el-input v-model="row.name" :disabled="!canEdit" maxlength="200" @input="row.dirty = true" />
              </template>
            </el-table-column>
            <el-table-column :label="t('eqops.position.sortOrder')" width="130">
              <template #default="{ row }">
                <el-input-number v-model="row.sortOrder" :min="0" :disabled="!canEdit" controls-position="right" class="wide" @change="row.dirty = true" />
              </template>
            </el-table-column>
            <el-table-column :label="t('eqops.common.remark')" min-width="160">
              <template #default="{ row }">
                <el-input v-model="row.remark" :disabled="!canEdit" maxlength="500" @input="row.dirty = true" />
              </template>
            </el-table-column>
            <el-table-column v-if="canEdit" width="110">
              <template #default="{ row, $index }">
                <el-tag v-if="row.dirty" type="warning" size="small">{{ t('eqops.position.unsaved') }}</el-tag>
                <el-button link type="danger" @click="removeRow($index)">{{ t('common.delete') }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </template>
      </el-col>
    </el-row>
  </el-card>
</template>

<style scoped src="./eq.css"></style>
