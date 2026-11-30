<script setup lang="ts">
// 停机记录（2026-11-29）：设备状态自动生成 + 人工补录。批量选原因、转维修；只有人工补录的能改时间和删除。
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import {
  downtimeApi,
  downtimeReasonApi,
  type Downtime,
  type DowntimeEquipmentOption,
  type DowntimeReason,
  type DowntimeSearch,
} from '@/api/downtime'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import { CATEGORIES, STATE_TAG, formatSeconds, isAvailabilityLoss } from './downtimeModel'

const { t, d } = useI18n()
const route = useRoute()
const session = useSessionStore()
const canClassify = session.can('equipment.downtime.classify')
const canRepair = canClassify && session.can('equipment.repair.create')
const canCreate = session.can('equipment.downtime.create')
const canEdit = session.can('equipment.downtime.edit')
const canDelete = session.can('equipment.downtime.delete')

const query = reactive<DowntimeSearch>({
  page: 1,
  size: 20,
  keyword: typeof route.query.keyword === 'string' ? route.query.keyword : undefined,
})
const range = ref<[string, string] | null>(null)
const rows = ref<Downtime[]>([])
const total = ref(0)
const loading = ref(false)
const selected = ref<Downtime[]>([])
const reasons = ref<DowntimeReason[]>([])
const activeReasons = computed(() => reasons.value.filter((r) => r.status === 'ACTIVE'))

async function load() {
  loading.value = true
  try {
    const page = await downtimeApi.search({ ...query, from: range.value?.[0], to: range.value?.[1] })
    rows.value = page.items
    total.value = page.total
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function search() {
  query.page = 1
  load()
}

function reset() {
  Object.assign(query, { keyword: undefined, category: undefined, pending: undefined, open: undefined, page: 1 })
  range.value = null
  load()
}

const duration = (row: Downtime) => formatSeconds(Number(row.durationSeconds))

// ---------- 选原因 ----------
const classifyVisible = ref(false)
const classifyForm = reactive<{ reasonId: string; remark?: string }>({ reasonId: '' })
const saving = ref(false)

function openClassify(targets: Downtime[]) {
  const ended = targets.filter((r) => r.endAt)
  if (ended.length === 0) {
    showError(new Error(t('downtime.list.selectFirst')))
    return
  }
  selected.value = ended
  Object.assign(classifyForm, { reasonId: '', remark: undefined })
  classifyVisible.value = true
}

async function classify() {
  saving.value = true
  try {
    await downtimeApi.classify(selected.value.map((r) => r.id), classifyForm.reasonId, classifyForm.remark)
    showSuccess(t('common.saved'))
    classifyVisible.value = false
    load()
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

// ---------- 转维修 ----------
const repairVisible = ref(false)
const repairTarget = ref<Downtime | null>(null)
const repairForm = reactive<{ title: string; description?: string }>({ title: '' })

function openRepair(row: Downtime) {
  repairTarget.value = row
  Object.assign(repairForm, { title: row.alarmCode ? `${t('downtime.list.alarm')} ${row.alarmCode}` : '', description: undefined })
  repairVisible.value = true
}

async function toRepair() {
  if (!repairTarget.value) return
  saving.value = true
  try {
    await downtimeApi.toRepair(repairTarget.value.id, repairForm.title, repairForm.description)
    showSuccess(t('common.saved'))
    repairVisible.value = false
    load()
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

// ---------- 人工补录 ----------
const manualVisible = ref(false)
const editing = ref<Downtime | null>(null)
const manual = reactive<{ equipmentId: string; times: [Date, Date] | null; reasonId: string; remark?: string }>({
  equipmentId: '',
  times: null,
  reasonId: '',
})
const equipment = ref<DowntimeEquipmentOption[]>([])
const errors = ref<Record<string, string>>({})

async function searchEquipment(keyword: string) {
  try {
    equipment.value = await downtimeApi.equipment(keyword || undefined)
  } catch (error) {
    showError(error)
  }
}

function openManual(row?: Downtime) {
  editing.value = row ?? null
  errors.value = {}
  if (row) {
    equipment.value = [{ id: row.equipmentId, code: row.equipmentCode, name: row.equipmentName }]
    Object.assign(manual, {
      equipmentId: row.equipmentId,
      times: [new Date(row.startAt), new Date(row.endAt ?? row.startAt)],
      reasonId: row.reasonId ?? '',
      remark: row.remark ?? undefined,
    })
  } else {
    Object.assign(manual, { equipmentId: '', times: null, reasonId: '', remark: undefined })
    searchEquipment('')
  }
  manualVisible.value = true
}

async function saveManual() {
  if (!manual.times) {
    errors.value = { startAt: t('downtime.list.startAt') }
    return
  }
  saving.value = true
  errors.value = {}
  const body = {
    equipmentId: manual.equipmentId,
    startAt: manual.times[0].toISOString(),
    endAt: manual.times[1].toISOString(),
    reasonId: manual.reasonId,
    remark: manual.remark,
    version: editing.value?.version,
  }
  try {
    if (editing.value) {
      await downtimeApi.update(editing.value.id, body)
    } else {
      await downtimeApi.create(body)
    }
    showSuccess(t('common.saved'))
    manualVisible.value = false
    load()
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

async function remove(row: Downtime) {
  try {
    await ElMessageBox.confirm(t('downtime.list.deleteConfirm', { code: row.equipmentCode }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await downtimeApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

onMounted(async () => {
  load()
  try {
    reasons.value = await downtimeReasonApi.list()
  } catch (error) {
    showError(error)
  }
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('downtime.list.hint')" class="block" />
    <div class="toolbar">
      <el-input v-model="query.keyword" clearable :placeholder="t('downtime.common.keyword')" class="mid" @keyup.enter="search" />
      <el-select v-model="query.category" clearable :placeholder="t('downtime.reason.category')" class="small">
        <el-option v-for="c in CATEGORIES" :key="c" :value="c" :label="t(`downtime.category.${c}`)" />
      </el-select>
      <el-date-picker
        v-model="range"
        type="daterange"
        value-format="YYYY-MM-DD"
        :start-placeholder="t('downtime.common.from')"
        :end-placeholder="t('downtime.common.to')"
        class="range"
      />
      <el-checkbox v-model="query.pending" @change="search">{{ t('downtime.list.pending') }}</el-checkbox>
      <el-checkbox v-model="query.open" @change="search">{{ t('downtime.list.open') }}</el-checkbox>
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
      <span class="grow" />
      <el-button v-if="canClassify" type="primary" plain data-test="classify" @click="openClassify(selected)">
        {{ t('downtime.list.classify') }}
      </el-button>
      <el-button v-if="canCreate" data-test="manual" @click="openManual()">{{ t('downtime.list.create') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border row-key="id" @selection-change="(v: Downtime[]) => (selected = v)">
      <el-table-column v-if="canClassify" type="selection" width="40" :selectable="(r: Downtime) => !!r.endAt" />
      <el-table-column :label="t('downtime.common.equipment')" min-width="160">
        <template #default="{ row }">{{ row.equipmentCode }} <span class="muted">{{ row.equipmentName ?? '' }}</span></template>
      </el-table-column>
      <el-table-column :label="t('downtime.list.startAt')" width="160">
        <template #default="{ row }">{{ d(new Date(row.startAt), 'long') }}</template>
      </el-table-column>
      <el-table-column :label="t('downtime.list.endAt')" width="160">
        <template #default="{ row }">
          <span v-if="row.endAt">{{ d(new Date(row.endAt), 'long') }}</span>
          <el-tag v-else type="danger" size="small">{{ t('downtime.list.ongoing') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('downtime.common.duration')" width="90" align="right">
        <template #default="{ row }">{{ duration(row) }}</template>
      </el-table-column>
      <el-table-column :label="t('downtime.list.deviceState')" width="100">
        <template #default="{ row }">
          <el-tag v-if="row.deviceState" :type="STATE_TAG[row.deviceState as keyof typeof STATE_TAG]" size="small">
            {{ t(`downtime.state.${row.deviceState}`) }}
          </el-tag>
          <el-tag v-else size="small" effect="plain">{{ t('downtime.source.MANUAL') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('downtime.list.alarm')" prop="alarmCode" width="100" />
      <el-table-column :label="t('downtime.list.reason')" min-width="170">
        <template #default="{ row }">
          <template v-if="row.reasonId">
            <el-tag size="small" :type="isAvailabilityLoss(row.category) ? 'danger' : 'info'" effect="plain" disable-transitions>
              {{ t(`downtime.category.${row.category}`) }}
            </el-tag>
            {{ row.reasonName }}
            <span v-if="row.autoClassified" class="muted">（{{ t('downtime.list.auto') }}）</span>
          </template>
          <el-tag v-else-if="row.endAt" type="warning" size="small">{{ t('downtime.category.PENDING') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('downtime.list.remark')" prop="remark" min-width="120" show-overflow-tooltip />
      <el-table-column :label="t('downtime.list.repair')" width="130">
        <template #default="{ row }">{{ row.repairOrderCode ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('common.actions')" width="200" fixed="right">
        <template #default="{ row }">
          <el-button v-if="canClassify && row.endAt" link type="primary" @click="openClassify([row])">{{ t('downtime.list.classify') }}</el-button>
          <el-button v-if="canRepair && !row.repairOrderId" link type="danger" data-test="to-repair" @click="openRepair(row)">
            {{ t('downtime.list.toRepair') }}
          </el-button>
          <el-button v-if="canEdit && row.source === 'MANUAL'" link type="primary" @click="openManual(row)">{{ t('common.edit') }}</el-button>
          <el-button v-if="canDelete && row.source === 'MANUAL'" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="query.page"
      v-model:page-size="query.size"
      class="pagination"
      :total="total"
      :page-sizes="[20, 50, 100]"
      layout="total, sizes, prev, pager, next"
      @change="load"
    />

    <el-dialog v-model="classifyVisible" :title="t('downtime.list.classifyTitle', { n: selected.length })" width="480px">
      <el-form label-width="90px">
        <el-form-item :label="t('downtime.list.reason')" required>
          <el-select v-model="classifyForm.reasonId" filterable class="wide" data-test="reason">
            <el-option-group v-for="c in CATEGORIES" :key="c" :label="t(`downtime.category.${c}`)">
              <el-option v-for="r in activeReasons.filter((x) => x.category === c)" :key="r.id" :value="r.id" :label="r.name ?? r.code" />
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item :label="t('downtime.list.remark')">
          <el-input v-model="classifyForm.remark" type="textarea" maxlength="500" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="classifyVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" :disabled="!classifyForm.reasonId" data-test="classify-submit" @click="classify">
          {{ t('common.confirm') }}
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="repairVisible" :title="t('downtime.list.toRepairTitle')" width="520px">
      <el-form label-width="90px">
        <el-form-item :label="t('downtime.common.equipment')">{{ repairTarget?.equipmentCode }} {{ repairTarget?.equipmentName ?? '' }}</el-form-item>
        <el-form-item :label="t('downtime.list.repairTitle')" required>
          <el-input v-model="repairForm.title" maxlength="200" data-test="repair-title" />
        </el-form-item>
        <el-form-item :label="t('downtime.list.repairDescription')">
          <el-input v-model="repairForm.description" type="textarea" maxlength="1000" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="repairVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" :disabled="!repairForm.title.trim()" @click="toRepair">{{ t('common.confirm') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="manualVisible" :title="editing ? t('downtime.list.editTitle') : t('downtime.list.createTitle')" width="600px">
      <el-form label-width="90px">
        <el-form-item :label="t('downtime.common.equipment')" required :error="errors.equipmentId">
          <el-select
            v-model="manual.equipmentId"
            filterable
            remote
            :remote-method="searchEquipment"
            :disabled="!!editing"
            class="wide"
            data-test="manual-equipment"
          >
            <el-option v-for="e in equipment" :key="e.id" :value="e.id" :label="`${e.code} ${e.name ?? ''}`" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('downtime.common.duration')" required :error="errors.startAt ?? errors.endAt">
          <el-date-picker
            v-model="manual.times"
            type="datetimerange"
            :start-placeholder="t('downtime.list.startAt')"
            :end-placeholder="t('downtime.list.endAt')"
          />
        </el-form-item>
        <el-form-item :label="t('downtime.list.reason')" required :error="errors.reasonId">
          <el-select v-model="manual.reasonId" filterable class="wide">
            <el-option-group v-for="c in CATEGORIES" :key="c" :label="t(`downtime.category.${c}`)">
              <el-option
                v-for="r in reasons.filter((x) => x.category === c && (x.status === 'ACTIVE' || x.id === editing?.reasonId))"
                :key="r.id"
                :value="r.id"
                :label="r.name ?? r.code"
              />
            </el-option-group>
          </el-select>
        </el-form-item>
        <el-form-item :label="t('downtime.list.remark')">
          <el-input v-model="manual.remark" type="textarea" maxlength="500" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="manualVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" :loading="saving" data-test="manual-submit" @click="saveManual">{{ t('common.save') }}</el-button>
      </template>
    </el-dialog>
  </el-card>
</template>

<style scoped src="../eq.css"></style>
<style scoped>
.range {
  max-width: 260px;
}
</style>
