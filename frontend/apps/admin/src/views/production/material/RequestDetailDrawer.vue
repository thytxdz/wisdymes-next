<script setup lang="ts">
// 线边物料单详情：单据信息、明细、收料记录；草稿可以提交、修改、删除；
// 已提交的领料、补料单在这里"收料确认"（每行可以分几个批次收），也可以手动关闭（没收过的算作废）。
import { ElMessageBox } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { materialRequestApi, type MaterialRequestDetail } from '@/api/lineSide'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import { formatQty, openQty, STATUS_TAG } from './lineSideModel'

const props = defineProps<{ requestId: string | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ changed: []; edit: [detail: MaterialRequestDetail] }>()

const { t, d } = useI18n()
const session = useSessionStore()
const detail = ref<MaterialRequestDetail | null>(null)
const busy = ref(false)

interface Entry {
  lineId: string
  lotNo: string
  quantity: number | undefined
  supplierLot: string
  expiryDate: string | null
}
const entries = ref<Entry[]>([])

const r = computed(() => detail.value?.request ?? null)
const receivable = computed(
  () => r.value?.status === 'SUBMITTED' && r.value.type !== 'RETURN' && session.can('production.materialRequest.receive'),
)
const lineLabel = computed(
  () => new Map((detail.value?.lines ?? []).map((l) => [l.id, `${l.materialCode} ${l.materialName ?? ''}`])),
)

watch([visible, () => props.requestId], ([open]) => {
  if (open && props.requestId) load()
})

async function load() {
  if (!props.requestId) return
  try {
    detail.value = await materialRequestApi.get(props.requestId)
    resetEntries()
  } catch (error) {
    showError(error)
  }
}

/** 每个还没收满的行一条，数量默认填还能收的 */
function resetEntries() {
  entries.value = (detail.value?.lines ?? [])
    .filter((l) => openQty(l) > 0)
    .map((l) => ({ lineId: l.id, lotNo: '', quantity: openQty(l), supplierLot: '', expiryDate: null }))
}

function splitEntry(index: number) {
  const e = entries.value[index]!
  entries.value.splice(index + 1, 0, { ...e, lotNo: '', quantity: undefined })
}

async function run(action: () => Promise<MaterialRequestDetail | void>, message: string) {
  busy.value = true
  try {
    const result = await action()
    if (result) {
      detail.value = result
      resetEntries()
    }
    showSuccess(message)
    emit('changed')
  } catch (error) {
    showError(error)
  } finally {
    busy.value = false
  }
}

function submit() {
  const x = r.value!
  run(() => materialRequestApi.submit(x.id, x.version), t('lineSide.request.submitted'))
}

async function close() {
  const x = r.value!
  try {
    await ElMessageBox.confirm(t('lineSide.request.closeConfirm', { code: x.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  run(() => materialRequestApi.close(x.id, x.version), t('lineSide.request.closed'))
}

async function remove() {
  const x = r.value!
  try {
    await ElMessageBox.confirm(t('lineSide.request.deleteConfirm', { code: x.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  await run(() => materialRequestApi.remove(x.id), t('common.deleted'))
  visible.value = false
}

function receive() {
  const x = r.value!
  const list = entries.value.filter((e) => e.lotNo.trim() !== '' && (e.quantity ?? 0) > 0)
  if (list.length === 0) {
    showError(new Error(t('lineSide.request.receiveEmpty')))
    return
  }
  run(
    () =>
      materialRequestApi.receive(
        x.id,
        x.version,
        list.map((e) => ({
          lineId: e.lineId,
          lotNo: e.lotNo.trim(),
          quantity: e.quantity!,
          supplierLot: e.supplierLot.trim() || undefined,
          expiryDate: e.expiryDate ?? undefined,
        })),
      ),
    t('lineSide.request.received'),
  )
}
</script>

<template>
  <el-drawer v-model="visible" :title="r ? `${t(`lineSide.request.type.${r.type}`)} ${r.code}` : ''" size="70%">
    <template v-if="detail && r">
      <el-descriptions :column="3" border size="small">
        <el-descriptions-item :label="t('lineSide.request.status')">
          <el-tag :type="STATUS_TAG[r.status]">{{ t(`lineSide.request.statusName.${r.status}`) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item :label="t('lineSide.request.warehouse')">
          {{ r.warehouseCode }} {{ r.warehouseName ?? '' }}
        </el-descriptions-item>
        <el-descriptions-item v-if="r.type !== 'RETURN'" :label="t('lineSide.request.workOrder')">
          {{ r.workOrderCode }}
        </el-descriptions-item>
        <el-descriptions-item v-if="r.type !== 'PICK'" :label="t('lineSide.request.reason')">{{ r.reasonLabel ?? '' }}</el-descriptions-item>
        <el-descriptions-item :label="t('lineSide.request.createdBy')">
          {{ r.createdBy }} {{ d(new Date(r.createdAt), 'long') }}
        </el-descriptions-item>
        <el-descriptions-item v-if="r.submittedAt" :label="t('lineSide.request.submittedBy')">
          {{ r.submittedBy }} {{ d(new Date(r.submittedAt), 'long') }}
        </el-descriptions-item>
        <el-descriptions-item v-if="r.closedAt" :label="t('lineSide.request.closedBy')">
          {{ r.closedBy }} {{ d(new Date(r.closedAt), 'long') }}
        </el-descriptions-item>
        <el-descriptions-item :label="t('lineSide.request.remark')">{{ r.remark ?? '' }}</el-descriptions-item>
      </el-descriptions>

      <div class="actions">
        <template v-if="r.status === 'DRAFT'">
          <el-button v-if="session.can('production.materialRequest.submit')" type="primary" :loading="busy" data-test="submit" @click="submit">
            {{ t('lineSide.request.submit') }}
          </el-button>
          <el-button v-if="session.can('production.materialRequest.edit')" @click="emit('edit', detail)">{{ t('common.edit') }}</el-button>
          <el-button v-if="session.can('production.materialRequest.delete')" type="danger" plain :loading="busy" @click="remove">
            {{ t('common.delete') }}
          </el-button>
        </template>
        <el-button
          v-if="r.status === 'SUBMITTED' && session.can('production.materialRequest.close')"
          :loading="busy"
          data-test="close"
          @click="close"
        >
          {{ t('lineSide.request.close') }}
        </el-button>
      </div>

      <h4>{{ t('lineSide.request.lines') }}</h4>
      <el-table :data="detail.lines" border size="small">
        <el-table-column type="index" width="50" />
        <el-table-column :label="t('lineSide.request.material')" min-width="200">
          <template #default="{ row }">{{ row.materialCode }} {{ row.materialName ?? '' }}</template>
        </el-table-column>
        <el-table-column v-if="r.type === 'RETURN'" :label="t('lineSide.stock.lotNo')" prop="lotNo" min-width="140" />
        <el-table-column v-else :label="t('lineSide.request.required')" width="110" align="right">
          <template #default="{ row }">{{ formatQty(row.planQty) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.request.quantity')" width="110" align="right">
          <template #default="{ row }">{{ formatQty(row.requestQty) }}</template>
        </el-table-column>
        <el-table-column v-if="r.type !== 'RETURN'" :label="t('lineSide.request.receivedQty')" width="110" align="right">
          <template #default="{ row }">{{ formatQty(row.receivedQty) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.request.unit')" prop="unit" width="70" />
      </el-table>

      <template v-if="receivable && entries.length > 0">
        <h4>{{ t('lineSide.request.receiveTitle') }}</h4>
        <div class="sub">{{ t('lineSide.request.receiveHint') }}</div>
        <el-table :data="entries" border size="small" data-test="receive-table">
          <el-table-column :label="t('lineSide.request.material')" min-width="180">
            <template #default="{ row }">{{ lineLabel.get(row.lineId) }}</template>
          </el-table-column>
          <el-table-column :label="t('lineSide.stock.lotNo')" min-width="160">
            <template #default="{ row }"><el-input v-model="row.lotNo" size="small" maxlength="100" data-test="lot-no" /></template>
          </el-table-column>
          <el-table-column :label="t('lineSide.request.quantity')" width="150">
            <template #default="{ row }">
              <el-input-number v-model="row.quantity" :min="0" :precision="3" :controls="false" size="small" class="qty" />
            </template>
          </el-table-column>
          <el-table-column :label="t('lineSide.stock.supplierLot')" min-width="130">
            <template #default="{ row }"><el-input v-model="row.supplierLot" size="small" maxlength="100" /></template>
          </el-table-column>
          <el-table-column :label="t('lineSide.stock.expiryDate')" width="160">
            <template #default="{ row }">
              <el-date-picker v-model="row.expiryDate" type="date" value-format="YYYY-MM-DD" size="small" class="date" />
            </template>
          </el-table-column>
          <el-table-column width="90">
            <template #default="{ $index }">
              <el-button link type="primary" @click="splitEntry($index)">{{ t('lineSide.request.addLot') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div class="actions">
          <el-button type="primary" :loading="busy" data-test="receive" @click="receive">{{ t('lineSide.request.receive') }}</el-button>
        </div>
      </template>

      <template v-if="detail.receipts.length > 0">
        <h4>{{ t('lineSide.request.receipts') }}</h4>
        <el-table :data="detail.receipts" border size="small">
          <el-table-column :label="t('lineSide.request.material')" prop="materialCode" min-width="140" />
          <el-table-column :label="t('lineSide.stock.lotNo')" prop="lotNo" min-width="140" />
          <el-table-column :label="t('lineSide.request.quantity')" width="110" align="right">
            <template #default="{ row }">{{ formatQty(row.qty) }}</template>
          </el-table-column>
          <el-table-column :label="t('lineSide.request.receivedBy')" prop="createdBy" width="110" />
          <el-table-column :label="t('lineSide.request.receivedAt')" width="170">
            <template #default="{ row }">{{ d(new Date(row.createdAt), 'long') }}</template>
          </el-table-column>
        </el-table>
      </template>
    </template>
  </el-drawer>
</template>

<style scoped>
.actions {
  display: flex;
  gap: 8px;
  margin-block: 12px;
}
h4 {
  margin-block: 16px 8px;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-block-end: 6px;
}
.qty {
  width: 120px;
}
.date {
  width: 140px;
}
</style>
