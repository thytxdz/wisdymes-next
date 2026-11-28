<script setup lang="ts">
// 新建冻结单（2026-11-26）：条码、设备 + 时间段、生产批次、物料批次可以一起用，保存即生效。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  holdApi,
  type CreateHold,
  type QualityBatchOption,
  type QualityEquipmentOption,
  type QualityLotOption,
  type QualityOperationOption,
} from '@/api/quality'
import { dictApi } from '@/api/dict'
import { operationName } from '@/api/production'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import { parseCodes } from './qualityModel'

const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ 'update:modelValue': [boolean]; created: [string] }>()
const { t, locale } = useI18n()

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const reasons = ref<{ value: string; label: string }[]>([])
const operations = ref<QualityOperationOption[]>([])
const equipment = ref<QualityEquipmentOption[]>([])
const batches = ref<QualityBatchOption[]>([])
const lotResults = ref<QualityLotOption[]>([])
const chosenLots = ref<QualityLotOption[]>([])
const lotNo = ref('')
const useWindow = ref(false)
const errors = ref<Record<string, string>>({})
const saving = ref(false)

const form = reactive<{
  reasonCode: string
  description?: string
  blockOperationId?: string
  codesText: string
  equipmentId?: string
  range: [Date, Date] | null
  batchIds: string[]
}>({ reasonCode: '', codesText: '', range: null, batchIds: [] })

const codes = computed(() => parseCodes(form.codesText))

watch(visible, async (open) => {
  if (!open) return
  Object.assign(form, { reasonCode: '', description: undefined, blockOperationId: undefined, codesText: '', equipmentId: undefined, range: null, batchIds: [] })
  chosenLots.value = []
  lotResults.value = []
  lotNo.value = ''
  useWindow.value = false
  errors.value = {}
  try {
    const [r, ops] = await Promise.all([dictApi.options('quality.holdReason'), holdApi.operations()])
    reasons.value = r
    operations.value = ops
    searchBatches('')
    searchEquipment('')
  } catch (error) {
    showError(error)
  }
})

async function searchBatches(keyword: string) {
  try {
    batches.value = await holdApi.batches(keyword || undefined)
  } catch (error) {
    showError(error)
  }
}

async function searchEquipment(keyword: string) {
  try {
    equipment.value = await holdApi.equipment(keyword || undefined)
  } catch (error) {
    showError(error)
  }
}

async function searchLots() {
  if (!lotNo.value.trim()) return
  try {
    lotResults.value = await holdApi.lots(lotNo.value.trim())
  } catch (error) {
    showError(error)
  }
}

function addLot(lot: QualityLotOption) {
  if (!chosenLots.value.some((l) => l.id === lot.id)) chosenLots.value.push(lot)
}

function removeLot(id: string) {
  chosenLots.value = chosenLots.value.filter((l) => l.id !== id)
}

async function save() {
  saving.value = true
  errors.value = {}
  const body: CreateHold = {
    reasonCode: form.reasonCode,
    description: form.description,
    blockOperationId: form.blockOperationId,
    unitCodes: codes.value,
    batchIds: form.batchIds,
    lotIds: chosenLots.value.map((l) => l.id),
  }
  if (useWindow.value && form.equipmentId && form.range) {
    body.window = { equipmentId: form.equipmentId, from: form.range[0].toISOString(), to: form.range[1].toISOString() }
  }
  try {
    const created = await holdApi.create(body)
    showSuccess(t('quality.hold.created', { n: created.items.length }))
    visible.value = false
    emit('created', created.hold.id)
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('quality.hold.createTitle')" width="720px" top="5vh">
    <el-form label-width="130px">
      <el-form-item :label="t('quality.hold.reason')" required :error="errors.reasonCode">
        <el-select v-model="form.reasonCode" class="wide" data-test="reason">
          <el-option v-for="r in reasons" :key="r.value" :value="r.value" :label="r.label" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('quality.hold.description')">
        <el-input v-model="form.description" type="textarea" :rows="2" maxlength="1000" />
      </el-form-item>
      <el-form-item :label="t('quality.hold.blockOperation')">
        <el-select v-model="form.blockOperationId" clearable filterable class="wide" :placeholder="t('quality.hold.blockImmediately')">
          <el-option v-for="o in operations" :key="o.id" :value="o.id" :label="`${o.code} ${operationName(o, locale)}`" />
        </el-select>
        <div class="muted">{{ t('quality.hold.blockOperationHint') }}</div>
      </el-form-item>
      <el-divider />
      <el-form-item :label="t('quality.hold.unitCodes')">
        <el-input v-model="form.codesText" type="textarea" :rows="4" :placeholder="t('quality.hold.unitCodesHint')" data-test="codes" />
        <div class="muted">{{ t('quality.hold.parsed', { n: codes.length }) }}</div>
      </el-form-item>
      <el-form-item :label="t('quality.hold.window')">
        <el-switch v-model="useWindow" />
        <span class="muted gap">{{ t('quality.hold.windowHint') }}</span>
      </el-form-item>
      <template v-if="useWindow">
        <el-form-item :label="t('quality.hold.equipment')">
          <el-select v-model="form.equipmentId" filterable remote :remote-method="searchEquipment" class="wide">
            <el-option v-for="e in equipment" :key="e.id" :value="e.id" :label="`${e.code} ${e.name ?? ''}`" />
          </el-select>
        </el-form-item>
        <el-form-item :label="`${t('quality.hold.from')} ~ ${t('quality.hold.to')}`">
          <el-date-picker v-model="form.range" type="datetimerange" class="wide" />
        </el-form-item>
      </template>
      <el-form-item :label="t('quality.hold.batches')">
        <el-select v-model="form.batchIds" multiple filterable remote :remote-method="searchBatches" class="wide">
          <el-option v-for="b in batches" :key="b.id" :value="b.id" :label="`${b.code} ${b.productCode ?? ''} ${b.productName ?? ''}`" />
        </el-select>
        <div class="muted">{{ t('quality.hold.batchesHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('quality.hold.lots')">
        <div class="wide">
          <el-input v-model="lotNo" :placeholder="t('quality.hold.lotNo')" clearable @keyup.enter="searchLots">
            <template #append><el-button @click="searchLots">{{ t('common.search') }}</el-button></template>
          </el-input>
          <div v-for="l in lotResults" :key="l.id" class="lot-row">
            <span>{{ l.lotNo }} · {{ l.materialCode }} {{ l.materialName ?? '' }}</span>
            <span class="muted">{{ t('quality.hold.lotQty', { qty: l.qty, unit: l.unit ?? '' }) }} · {{ t(`quality.unitState.${l.quality}`) }}</span>
            <el-button link type="primary" @click="addLot(l)">+</el-button>
          </div>
          <div class="tags">
            <el-tag v-for="l in chosenLots" :key="l.id" closable type="danger" @close="removeLot(l.id)">{{ l.lotNo }} {{ l.materialCode }}</el-tag>
          </div>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="danger" :loading="saving" data-test="save" @click="save">{{ t('quality.hold.create') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped src="./quality.css"></style>
<style scoped>
.gap {
  margin-inline-start: 8px;
}
.lot-row {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-block-start: 4px;
}
.tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-block-start: 6px;
}
</style>
