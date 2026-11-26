<script setup lang="ts">
// 新建、修改线边物料单（草稿）。
// 领料、补料：选线边库和工单，带出这个线边库服务的工序在工单 BOM 里的物料（需求、已领、还能领），填本次数量。
//   领料不能超过还能领的（"自动计算"= 填还能领的）；补料不限数量，必须选原因。
// 退料：选线边库，列出有结存的批次，填退料数量（不能超过结存），必须选原因。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi } from '@/api/dict'
import {
  materialRequestApi,
  type MaterialRequestDetail,
  type PlanLine,
  type RequestType,
  type StockRow,
  type WarehouseOption,
  type WorkOrderOption,
} from '@/api/lineSide'
import { showError, showSuccess } from '@/utils/feedback'
import { formatQty, needsReason } from './lineSideModel'

const props = defineProps<{ type: RequestType; editing: MaterialRequestDetail | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [detail: MaterialRequestDetail] }>()

const { t } = useI18n()
const warehouses = ref<WarehouseOption[]>([])
const workOrders = ref<WorkOrderOption[]>([])
const reasons = ref<{ value: string; label: string }[]>([])
const warehouseId = ref<string | null>(null)
const workOrderId = ref<string | null>(null)
const reasonCode = ref<string | null>(null)
const remark = ref('')
const plan = ref<PlanLine[]>([])
const candidates = ref<StockRow[]>([])
/** 物料 ID 或批次 ID → 本次数量 */
const quantities = ref<Record<string, number | undefined>>({})
const loadingLines = ref(false)
const saving = ref(false)

const isReturn = computed(() => props.type === 'RETURN')
const reasonDict = computed(() => (isReturn.value ? 'production.returnReason' : 'production.supplementReason'))
const title = computed(() => t(`lineSide.request.formTitle.${props.type}`))

watch(visible, async (open) => {
  if (!open) return
  const e = props.editing
  warehouseId.value = e?.request.warehouseId ?? null
  workOrderId.value = e?.request.workOrderId ?? null
  reasonCode.value = e?.request.reasonCode ?? null
  remark.value = e?.request.remark ?? ''
  quantities.value = {}
  e?.lines.forEach((l) => (quantities.value[(isReturn.value ? l.lotId : l.materialId) ?? ''] = l.requestQty))
  plan.value = []
  candidates.value = []
  try {
    const [w, r] = await Promise.all([
      materialRequestApi.warehouses(),
      needsReason(props.type) ? dictApi.options(reasonDict.value) : Promise.resolve([]),
    ])
    warehouses.value = w
    reasons.value = r
    if (!isReturn.value) await searchWorkOrders(e?.request.workOrderCode ?? '')
    await loadLines()
  } catch (error) {
    showError(error)
  }
})

async function searchWorkOrders(keyword: string) {
  try {
    // 只列工艺步骤经过这个线边库产线的工单
    workOrders.value = await materialRequestApi.workOrders(keyword, warehouseId.value ?? undefined)
  } catch (error) {
    showError(error)
  }
}

async function loadLines() {
  if (!warehouseId.value) return
  loadingLines.value = true
  try {
    if (isReturn.value) {
      candidates.value = (await materialRequestApi.returnCandidates(warehouseId.value)).items
    } else if (workOrderId.value) {
      plan.value = await materialRequestApi.plan(workOrderId.value, warehouseId.value, props.editing?.request.id)
    }
  } catch (error) {
    plan.value = []
    showError(error)
  } finally {
    loadingLines.value = false
  }
}

watch([warehouseId, workOrderId], () => {
  if (visible.value) loadLines()
})

watch(warehouseId, async () => {
  if (!visible.value || isReturn.value) return
  await searchWorkOrders('')
  if (workOrderId.value && !workOrders.value.some((w) => w.id === workOrderId.value)) {
    workOrderId.value = null
    plan.value = []
  }
})

function autoFill() {
  plan.value.forEach((p) => (quantities.value[p.materialId] = p.remaining > 0 ? p.remaining : undefined))
}

// 只取当前列表里有的物料、批次（换了线边库或工单后，之前填的数量不带过去）
const lines = computed(() => {
  const positive = (id: string) => (quantities.value[id] ?? 0) > 0
  return isReturn.value
    ? candidates.value.filter((c) => positive(c.lotId)).map((c) => ({ lotId: c.lotId, quantity: quantities.value[c.lotId]! }))
    : plan.value
        .filter((p) => positive(p.materialId))
        .map((p) => ({ materialId: p.materialId, quantity: quantities.value[p.materialId]! }))
})

async function save(submit: boolean) {
  if (!warehouseId.value || (!isReturn.value && !workOrderId.value)) {
    showError(new Error(t('lineSide.request.selectFirst')))
    return
  }
  if (lines.value.length === 0) {
    showError(new Error(t('lineSide.request.noLines')))
    return
  }
  saving.value = true
  try {
    const body = {
      type: props.type,
      warehouseId: warehouseId.value,
      workOrderId: isReturn.value ? undefined : workOrderId.value!,
      reasonCode: reasonCode.value ?? undefined,
      remark: remark.value || undefined,
      lines: lines.value,
      version: props.editing?.request.version,
    }
    let detail = props.editing
      ? await materialRequestApi.update(props.editing.request.id, body)
      : await materialRequestApi.create(body)
    if (submit) detail = await materialRequestApi.submit(detail.request.id, detail.request.version)
    showSuccess(submit ? t('lineSide.request.submitted') : t('common.saved'))
    visible.value = false
    emit('saved', detail)
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="960px" top="5vh">
    <el-form label-width="90px" inline>
      <el-form-item :label="t('lineSide.request.warehouse')" required>
        <el-select v-model="warehouseId" filterable class="field" data-test="warehouse">
          <el-option v-for="w in warehouses" :key="w.id" :value="w.id" :label="`${w.code} ${w.name ?? ''}`" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="!isReturn" :label="t('lineSide.request.workOrder')" required>
        <el-select
          v-model="workOrderId"
          filterable
          remote
          :remote-method="searchWorkOrders"
          class="field"
          data-test="work-order"
        >
          <el-option
            v-for="w in workOrders"
            :key="w.id"
            :value="w.id"
            :label="`${w.code} ${w.materialName ?? ''}`"
          />
        </el-select>
      </el-form-item>
      <el-form-item v-if="needsReason(type)" :label="t('lineSide.request.reason')" required>
        <el-select v-model="reasonCode" clearable class="field" data-test="reason">
          <el-option v-for="r in reasons" :key="r.value" :value="r.value" :label="r.label" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('lineSide.request.remark')">
        <el-input v-model="remark" maxlength="500" class="field" />
      </el-form-item>
    </el-form>

    <template v-if="!isReturn">
      <div class="bar">
        <span class="sub">{{ t(type === 'PICK' ? 'lineSide.request.pickHint' : 'lineSide.request.supplementHint') }}</span>
        <el-button v-if="type === 'PICK'" size="small" :disabled="plan.length === 0" data-test="auto-fill" @click="autoFill">
          {{ t('lineSide.request.autoFill') }}
        </el-button>
      </div>
      <el-table v-loading="loadingLines" :data="plan" border size="small" max-height="400" :empty-text="t('lineSide.request.noPlan')">
        <el-table-column :label="t('lineSide.request.material')" min-width="200">
          <template #default="{ row }">{{ row.materialCode }} {{ row.materialName ?? '' }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.request.required')" width="110" align="right">
          <template #default="{ row }">{{ formatQty(row.required) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.request.issued')" width="110" align="right">
          <template #default="{ row }">{{ formatQty(row.issued) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.request.remaining')" width="110" align="right">
          <template #default="{ row }">{{ formatQty(row.remaining) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.request.quantity')" width="170">
          <template #default="{ row }">
            <el-input-number
              v-model="quantities[row.materialId]"
              :min="0"
              :precision="3"
              :controls="false"
              size="small"
              class="qty"
            />
          </template>
        </el-table-column>
        <el-table-column :label="t('lineSide.request.unit')" prop="unit" width="70" />
      </el-table>
    </template>
    <template v-else>
      <div class="bar"><span class="sub">{{ t('lineSide.request.returnHint') }}</span></div>
      <el-table v-loading="loadingLines" :data="candidates" border size="small" max-height="400" :empty-text="t('lineSide.request.noStock')">
        <el-table-column :label="t('lineSide.request.material')" min-width="180">
          <template #default="{ row }">{{ row.materialCode ?? '' }} {{ row.materialName ?? '' }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.stock.lotNo')" prop="lotNo" min-width="140" />
        <el-table-column :label="t('lineSide.stock.qty')" width="110" align="right">
          <template #default="{ row }">{{ formatQty(row.qty) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.request.returnQty')" width="170">
          <template #default="{ row }">
            <el-input-number
              v-model="quantities[row.lotId]"
              :min="0"
              :precision="3"
              :controls="false"
              size="small"
              class="qty"
            />
          </template>
        </el-table-column>
        <el-table-column :label="t('lineSide.request.unit')" prop="unit" width="70" />
      </el-table>
    </template>

    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button :loading="saving" data-test="save-draft" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="save-submit" @click="save(true)">
        {{ t('lineSide.request.saveAndSubmit') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.field {
  width: 260px;
}
.bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-block: 4px 8px;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.qty {
  width: 140px;
}
</style>
