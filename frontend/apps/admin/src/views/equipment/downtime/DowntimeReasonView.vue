<script setup lang="ts">
// 停机原因（2026-11-29）：全厂统一两级（大类系统固定 + 原因）。只能停用不能删除；系统原因只能改名称和排序。
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { downtimeReasonApi, type DowntimeCategory, type DowntimeReason } from '@/api/downtime'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import { CATEGORIES, isAvailabilityLoss } from './downtimeModel'

const { t } = useI18n()
const session = useSessionStore()
const canCreate = session.can('equipment.downtimeReason.create')
const canEdit = session.can('equipment.downtimeReason.edit')

const rows = ref<DowntimeReason[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    rows.value = await downtimeReasonApi.list()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

const visible = ref(false)
const editing = ref<DowntimeReason | null>(null)
const form = reactive<{ code: string; zh: string; en: string; category: DowntimeCategory; sortOrder: number }>({
  code: '',
  zh: '',
  en: '',
  category: 'FAULT',
  sortOrder: 0,
})
const errors = ref<Record<string, string>>({})
const saving = ref(false)

function open(row?: DowntimeReason) {
  editing.value = row ?? null
  errors.value = {}
  Object.assign(form, {
    code: row?.code ?? '',
    zh: row?.names['zh-CN'] ?? '',
    en: row?.names['en-US'] ?? '',
    category: row?.category ?? 'FAULT',
    sortOrder: row?.sortOrder ?? 0,
  })
  visible.value = true
}

async function save() {
  saving.value = true
  errors.value = {}
  const names: Record<string, string> = {}
  if (form.zh.trim()) names['zh-CN'] = form.zh.trim()
  if (form.en.trim()) names['en-US'] = form.en.trim()
  const body = { code: form.code, names, category: form.category, sortOrder: form.sortOrder, version: editing.value?.version }
  try {
    if (editing.value) {
      await downtimeReasonApi.update(editing.value.id, body)
    } else {
      await downtimeReasonApi.create(body)
    }
    showSuccess(t('common.saved'))
    visible.value = false
    load()
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

async function toggle(row: DowntimeReason) {
  try {
    if (row.status === 'ACTIVE') {
      await downtimeReasonApi.deactivate(row.id)
    } else {
      await downtimeReasonApi.activate(row.id)
    }
    load()
  } catch (error) {
    showError(error)
  }
}

onMounted(load)
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('downtime.reason.hint')" class="block" />
    <div class="toolbar">
      <span class="grow" />
      <el-button v-if="canCreate" type="primary" data-test="create" @click="open()">{{ t('downtime.reason.create') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column :label="t('downtime.reason.category')" width="170">
        <template #default="{ row }">
          <el-tag size="small" :type="isAvailabilityLoss(row.category) ? 'danger' : 'info'" effect="plain" disable-transitions>
            {{ t(`downtime.category.${row.category}`) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('downtime.reason.code')" prop="code" width="150" />
      <el-table-column :label="t('downtime.reason.nameZh')" min-width="150">
        <template #default="{ row }">{{ row.names['zh-CN'] ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('downtime.reason.nameEn')" min-width="150">
        <template #default="{ row }">{{ row.names['en-US'] ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('downtime.reason.sortOrder')" prop="sortOrder" width="70" align="right" />
      <el-table-column :label="t('downtime.reason.status')" width="110">
        <template #default="{ row }">
          <el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small">
            {{ row.status === 'ACTIVE' ? t('downtime.reason.active') : t('downtime.reason.inactive') }}
          </el-tag>
          <el-tag v-if="row.system" size="small" effect="plain" class="tag-gap">{{ t('downtime.reason.system') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column v-if="canEdit" :label="t('common.actions')" width="140">
        <template #default="{ row }">
          <el-button link type="primary" @click="open(row)">{{ t('common.edit') }}</el-button>
          <el-button v-if="!row.system" link :type="row.status === 'ACTIVE' ? 'danger' : 'primary'" @click="toggle(row)">
            {{ row.status === 'ACTIVE' ? t('downtime.reason.deactivate') : t('downtime.reason.activate') }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="visible" :title="editing ? t('downtime.reason.editTitle') : t('downtime.reason.createTitle')" width="520px">
      <el-form label-width="100px">
        <el-form-item :label="t('downtime.reason.category')" required>
          <el-select v-model="form.category" :disabled="editing?.system" class="wide">
            <el-option v-for="c in CATEGORIES" :key="c" :value="c" :label="t(`downtime.category.${c}`)">
              {{ t(`downtime.category.${c}`) }}
              <span class="muted">（{{ isAvailabilityLoss(c) ? t('downtime.reason.lossNote.yes') : t('downtime.reason.lossNote.no') }}）</span>
            </el-option>
          </el-select>
        </el-form-item>
        <el-form-item :label="t('downtime.reason.code')" required :error="errors.code">
          <el-input v-model="form.code" maxlength="64" :disabled="editing?.system" data-test="code" />
        </el-form-item>
        <el-form-item :label="t('downtime.reason.nameZh')" :error="errors.names">
          <el-input v-model="form.zh" maxlength="100" data-test="name-zh" />
        </el-form-item>
        <el-form-item :label="t('downtime.reason.nameEn')">
          <el-input v-model="form.en" maxlength="100" />
        </el-form-item>
        <el-form-item :label="t('downtime.reason.sortOrder')">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" data-test="save" @click="save">{{ t('common.save') }}</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<style scoped src="../eq.css"></style>
<style scoped>
.tag-gap {
  margin-inline-start: 4px;
}
</style>
