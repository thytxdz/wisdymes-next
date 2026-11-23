<script setup lang="ts">
// 设备型号新建、编辑弹窗：基本信息 + 告警代码两个页签，可以全屏。
// - 基本信息：名称、至少一道工序是"启用前必填"；厂家选供应商（类型里有"设备"的，新选的要是启用的）；
//   一个型号可以做多道工序，已经有配方的工序不能去掉（后端检查）。
// - 告警代码：告警号是设备厂家定的，按型号维护；厂家的告警表一般几百行，可以从 Excel 粘贴、从别的型号复制。
import { ElMessage } from 'element-plus'
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  ALARM_LEVELS,
  EQUIPMENT_CATEGORIES,
  type AlarmLevel,
  type EquipmentCategory,
  type EquipmentModelView,
  type ModelOperation,
  type ModelSupplier,
  equipmentModelApi,
} from '@/api/equipmentModel'
import { uomName } from '@/api/uom'
import { useDialogFullscreen } from '@/components/dialog/useDialogFullscreen'
import { type PasteColumn, onGridPaste, optionColumn, skipColumn, textColumn } from '@/components/grid/pasteGrid'
import { codeEditable } from '@/components/status/dataStatus'
import { dictKey } from '@/stores/dict'
import { LOCALES } from '@/locales'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{
  model: EquipmentModelView | null
  operations: ModelOperation[]
  suppliers: ModelSupplier[]
  /** 别的型号（"从其他型号复制告警"用） */
  others: { id: string; code: string; name: string | null; alarmCount: number }[]
}>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

interface AlarmRow {
  key: number
  code: string
  names: Record<string, string>
  level: AlarmLevel
  handling: string
}

const { t } = useI18n()
const { fullscreen, toggle: toggleFullscreen } = useDialogFullscreen('equipmentModel')
const isEdit = computed(() => props.model !== null)
const isDraft = computed(() => codeEditable(props.model?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const tab = ref('basic')
const form = reactive({
  code: '',
  name: '',
  category: 'PRODUCTION' as EquipmentCategory,
  supplierId: null as string | null,
  operationIds: [] as string[],
  remark: '',
})
const alarms = ref<AlarmRow[]>([])
const copyFrom = ref<string | null>(null)
let nextKey = 1

/** 厂家下拉：启用的设备供应商 + 已经选了的（可能后来停用了） */
const supplierChoices = computed(() =>
  props.suppliers.filter((s) => s.status === 'ACTIVE' || s.id === props.model?.supplierId),
)
const copyChoices = computed(() => props.others.filter((m) => m.id !== props.model?.id && m.alarmCount > 0))

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  tab.value = 'basic'
  copyFrom.value = null
  const x = props.model
  Object.assign(form, {
    code: x?.code ?? '',
    name: x?.name ?? '',
    category: x?.category ?? 'PRODUCTION',
    supplierId: x?.supplierId ?? null,
    operationIds: x?.operations.map((o) => o.id) ?? [],
    remark: x?.remark ?? '',
  })
  alarms.value = (x?.alarms ?? []).map((a) => ({
    key: nextKey++,
    code: a.code,
    names: Object.fromEntries(LOCALES.map((l) => [l.value, a.names[l.value] ?? ''])),
    level: a.level,
    handling: a.handling ?? '',
  }))
})

const statusSuffix = (status: string) => (status === 'ACTIVE' ? '' : `（${t(`status.${status}`)}）`)

function addAlarm(): AlarmRow {
  alarms.value.push({ key: nextKey++, code: '', names: Object.fromEntries(LOCALES.map((l) => [l.value, ''])), level: 'WARNING', handling: '' })
  return alarms.value[alarms.value.length - 1]!
}

/** 从 Excel 粘贴告警：代码、各语言内容、级别（名称或编码）、处理建议 */
function pasteAlarms(event: ClipboardEvent) {
  const columns: PasteColumn<AlarmRow>[] = [
    textColumn('code', (r, v) => (r.code = v)),
    ...LOCALES.map((l) => textColumn<AlarmRow>(`name.${l.value}`, (r, v) => (r.names[l.value] = v))),
    optionColumn(
      'level',
      () => ALARM_LEVELS.map((v) => ({ value: v, label: t(`equipmentModel.level.${v}`) })),
      (r, v) => (r.level = v as AlarmLevel),
      undefined,
      false,
    ),
    textColumn('handling', (r, v) => (r.handling = v)),
    skipColumn(),
  ]
  onGridPaste(event, alarms.value, columns, addAlarm)
}

/** 从别的型号复制告警：只加这里还没有的代码 */
async function copyAlarms() {
  if (!copyFrom.value) return
  try {
    const source = await equipmentModelApi.get(copyFrom.value)
    const existing = new Set(alarms.value.map((a) => a.code.trim()))
    const added = source.alarms.filter((a) => !existing.has(a.code))
    for (const a of added) {
      alarms.value.push({
        key: nextKey++,
        code: a.code,
        names: Object.fromEntries(LOCALES.map((l) => [l.value, a.names[l.value] ?? ''])),
        level: a.level,
        handling: a.handling ?? '',
      })
    }
    ElMessage.success(t('equipmentModel.copied', { added: added.length, skipped: source.alarms.length - added.length }))
  } catch (error) {
    showError(error)
  }
}

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code.trim(),
    name: form.name.trim() || null,
    category: form.category,
    supplierId: form.supplierId,
    operationIds: form.operationIds,
    alarms: alarms.value
      .filter((a) => a.code.trim() || Object.values(a.names).some((n) => n.trim()))
      .map((a) => ({ code: a.code.trim(), names: a.names, level: a.level, handling: a.handling.trim() || null })),
    remark: form.remark.trim() || null,
  }
  try {
    const x = props.model
    if (x) await equipmentModelApi.update(x.id, { ...body, ext: x.ext, version: x.version })
    else await equipmentModelApi.create({ ...body, ext: {}, activate })
    showSuccess(t('common.saved'))
    visible.value = false
    emit('saved')
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" width="1000px" top="5vh" :fullscreen="fullscreen">
    <template #header>
      <div class="dialog-head">
        <span class="dialog-title">{{ isEdit ? t('equipmentModel.editTitle') : t('equipmentModel.createTitle') }}</span>
        <el-button link data-test="fullscreen" @click="toggleFullscreen">
          {{ t(fullscreen ? 'common.exitFullscreen' : 'common.fullscreen') }}
        </el-button>
      </div>
    </template>
    <el-tabs v-model="tab">
      <el-tab-pane :label="t('equipmentModel.tab.basic')" name="basic">
        <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
        <el-form label-width="100px" class="basic" @submit.prevent="save()">
          <el-form-item :label="t('equipmentModel.field.code')" required :error="errors.code">
            <el-input v-model="form.code" :disabled="!isDraft" maxlength="64" data-test="model-code" />
            <div v-if="!isDraft" class="hint">{{ t('common.codeLockedHint') }}</div>
          </el-form-item>
          <el-form-item :label="t('equipmentModel.field.name')" required :error="errors.name">
            <el-input v-model="form.name" maxlength="200" data-test="model-name" />
          </el-form-item>
          <el-form-item :label="t('equipmentModel.field.category')" required>
            <el-radio-group v-model="form.category" data-test="model-category">
              <el-radio-button v-for="c in EQUIPMENT_CATEGORIES" :key="c" :value="c">{{ t(dictKey('masterdata.equipmentCategory', c)) }}</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item :label="t('equipmentModel.field.supplier')" :error="errors.supplierId">
            <el-select v-model="form.supplierId" filterable clearable :value-on-clear="null" style="width: 100%" data-test="model-supplier">
              <el-option
                v-for="s in supplierChoices"
                :key="s.id"
                :value="s.id"
                :label="`${s.name ?? s.code}（${s.code}）${statusSuffix(s.status)}`"
              />
            </el-select>
            <div class="hint">{{ t('equipmentModel.supplierHint') }}</div>
          </el-form-item>
          <el-form-item :label="t('equipmentModel.field.operation')" :required="form.category === 'PRODUCTION'" :error="errors.operationIds">
            <el-select v-model="form.operationIds" multiple filterable style="width: 100%" data-test="model-operations">
              <el-option
                v-for="o in operations"
                :key="o.id"
                :value="o.id"
                :label="`${uomName(o.names, o.code)}（${o.code}）${statusSuffix(o.status)}`"
              />
            </el-select>
            <div class="hint">{{ t('equipmentModel.operationHint') }}</div>
          </el-form-item>
          <el-form-item :label="t('equipmentModel.field.remark')" :error="errors.remark">
            <el-input v-model="form.remark" type="textarea" maxlength="500" />
          </el-form-item>
        </el-form>
      </el-tab-pane>
      <el-tab-pane name="alarms">
        <template #label>
          {{ t('equipmentModel.tab.alarms') }}
          <span class="count">{{ alarms.length }}</span>
        </template>
        <div class="hint">{{ t('equipmentModel.alarmHint') }}</div>
        <div class="toolbar">
          <span class="hint">{{ t('paste.hint') }}</span>
          <span class="spacer" />
          <el-select v-model="copyFrom" filterable clearable :placeholder="t('equipmentModel.copyFrom')" size="small" style="width: 220px" data-test="copy-from">
            <el-option v-for="m in copyChoices" :key="m.id" :value="m.id" :label="`${m.name ?? m.code}（${m.code}）· ${m.alarmCount}`" />
          </el-select>
          <el-button size="small" :disabled="!copyFrom" data-test="copy-alarms" @click="copyAlarms">{{ t('equipmentModel.copy') }}</el-button>
        </div>
        <el-table :data="alarms" row-key="key" border size="small" max-height="60vh" data-test="alarms" @paste="pasteAlarms">
          <el-table-column :label="t('equipmentModel.alarm.code')" width="130">
            <template #default="{ row }"><el-input v-model="row.code" maxlength="64" size="small" /></template>
          </el-table-column>
          <el-table-column v-for="l in LOCALES" :key="l.value" :label="t('equipmentModel.alarm.nameIn', { lang: l.label })" min-width="180">
            <template #default="{ row }"><el-input v-model="row.names[l.value]" maxlength="200" size="small" /></template>
          </el-table-column>
          <el-table-column :label="t('equipmentModel.alarm.level')" width="130">
            <template #default="{ row }">
              <el-select v-model="row.level" size="small">
                <el-option v-for="v in ALARM_LEVELS" :key="v" :value="v" :label="t(`equipmentModel.level.${v}`)" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column :label="t('equipmentModel.alarm.handling')" min-width="200">
            <template #default="{ row }"><el-input v-model="row.handling" maxlength="500" size="small" /></template>
          </el-table-column>
          <el-table-column :label="t('common.actions')" width="70" fixed="right">
            <template #default="{ $index }">
              <el-button link type="danger" @click="alarms.splice($index, 1)">{{ t('common.delete') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-button class="add" size="small" data-test="add-alarm" @click="addAlarm">{{ t('equipmentModel.addAlarm') }}</el-button>
      </el-tab-pane>
    </el-tabs>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button v-if="isEdit" type="primary" :loading="saving" @click="save()">{{ t('common.save') }}</el-button>
      <template v-else>
        <el-button :loading="saving" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
        <el-button type="primary" :loading="saving" data-test="model-save-activate" @click="save(true)">{{ t('common.saveAndActivate') }}</el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.dialog-head {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-inline-end: 24px;
}
.dialog-title {
  flex: 1;
  font-size: 18px;
  line-height: 24px;
}
.basic {
  max-width: 640px;
}
.draft-hint {
  margin-block-end: 16px;
}
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.toolbar {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-block: 6px;
}
.toolbar .hint {
  inline-size: auto;
}
.spacer {
  flex: 1;
}
.count {
  margin-inline-start: 4px;
  color: var(--el-text-color-secondary);
}
.add {
  margin-block-start: 8px;
}
</style>
