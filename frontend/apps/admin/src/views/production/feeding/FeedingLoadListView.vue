<script setup lang="ts">
// 上料点库存 / 投料记录（2026-11-26）：同一个页面两个入口。
// 上料点库存（scope=current）：上料点上现在的料，可以调整（平账 / 正常调整）和下料；
// 投料记录（scope=history）：每次上料一条（时间窗），带上料量、剩余量、消耗。
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi } from '@/api/dict'
import { feedingApi, newRequestId, type AdjustMode, type Adjustment, type FeedingLoad, type LoadSearch } from '@/api/feeding'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import { formatQty } from '@/views/production/material/lineSideModel'
import { adjustDelta, consumption, dayRange, validRemaining } from './feedingModel'

const props = defineProps<{ scope: 'current' | 'history' }>()
const { t, d } = useI18n()
const session = useSessionStore()
const canAdjust = computed(() => props.scope === 'current' && session.can('production.feeding.adjust'))
const canUse = computed(() => props.scope === 'current' && session.can('production.feeding.use'))

const query = reactive<LoadSearch>({ page: 1, size: 20 })
const range = ref<[string, string] | null>(null)
const rows = ref<FeedingLoad[]>([])
const total = ref(0)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const page = await feedingApi.loads({
      ...query,
      status: props.scope === 'current' ? 'LOADED' : undefined,
      ...dayRange(range.value),
    })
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
  Object.assign(query, { keyword: undefined, page: 1 })
  range.value = null
  load()
}

watch(() => props.scope, reset)

// ---------- 调整 ----------
const adjustVisible = ref(false)
const adjusting = ref<FeedingLoad | null>(null)
const adjustForm = reactive<{ quantity: number | undefined; mode: AdjustMode; reasonCode: string; remark: string }>({
  quantity: undefined,
  mode: 'WRITE_OFF',
  reasonCode: '',
  remark: '',
})
const reasons = ref<{ value: string; label: string }[]>([])
const saving = ref(false)
const adjustments = ref<Adjustment[]>([])

async function openAdjust(row: FeedingLoad) {
  adjusting.value = row
  Object.assign(adjustForm, { quantity: row.currentQty, mode: 'WRITE_OFF', reasonCode: '', remark: '' })
  adjustments.value = []
  adjustVisible.value = true
  try {
    const [r, a] = await Promise.all([
      reasons.value.length ? Promise.resolve(reasons.value) : dictApi.options('production.pointAdjustReason'),
      feedingApi.adjustments(row.id),
    ])
    reasons.value = r
    adjustments.value = a
  } catch (error) {
    showError(error)
  }
}

async function submitAdjust() {
  const row = adjusting.value
  if (!row || adjustForm.quantity === undefined) return
  saving.value = true
  try {
    await feedingApi.adjust(row.id, {
      version: row.version,
      quantity: adjustForm.quantity,
      mode: adjustForm.mode,
      reasonCode: adjustForm.reasonCode,
      remark: adjustForm.remark || undefined,
    })
    showSuccess(t('common.saved'))
    adjustVisible.value = false
    load()
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

// ---------- 下料 ----------
const unloadVisible = ref(false)
const unloading = ref<FeedingLoad | null>(null)
const remaining = ref<number | undefined>(undefined)
const unloadRemark = ref('')
let unloadRequestId = ''

function openUnload(row: FeedingLoad) {
  unloading.value = row
  remaining.value = row.currentQty
  unloadRemark.value = ''
  unloadRequestId = newRequestId()
  unloadVisible.value = true
}

async function submitUnload() {
  const row = unloading.value
  if (!row || !validRemaining(row.currentQty, remaining.value)) return
  saving.value = true
  try {
    const done = await feedingApi.unload(row.id, remaining.value, unloadRemark.value || undefined, unloadRequestId)
    showSuccess(
      t('lineSide.feeding.unloaded', { remaining: formatQty(done.remainingQty), consumed: formatQty(done.consumedQty) }),
    )
    unloadVisible.value = false
    load()
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card>
    <el-alert
      type="info"
      :closable="false"
      :title="scope === 'current' ? t('lineSide.feeding.currentHint') : t('lineSide.feeding.historyHint')"
      class="block"
    />
    <div class="toolbar">
      <el-input v-model="query.keyword" clearable :placeholder="t('lineSide.feeding.keyword')" class="wide" @keyup.enter="search" />
      <el-date-picker
        v-if="scope === 'history'"
        v-model="range"
        type="daterange"
        value-format="YYYY-MM-DD"
        :start-placeholder="t('lineSide.feeding.timeRange')"
        :end-placeholder="t('lineSide.feeding.timeRange')"
        class="range"
      />
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column :label="t('lineSide.feeding.point')" prop="pointCode" min-width="130" />
      <el-table-column :label="t('lineSide.feeding.equipment')" prop="equipmentCodes" min-width="110" />
      <el-table-column :label="t('lineSide.feeding.lineOperation')" min-width="140">
        <template #default="{ row }">{{ row.lineName ?? '' }} · {{ row.operationCode ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.feeding.lot')" prop="lotNo" min-width="140" />
      <el-table-column :label="t('lineSide.feeding.material')" min-width="180">
        <template #default="{ row }">{{ row.materialCode ?? '' }} {{ row.materialName ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.feeding.loadedQty')" width="100" align="right">
        <template #default="{ row }">{{ formatQty(row.loadedQty) }}</template>
      </el-table-column>
      <el-table-column v-if="scope === 'current'" :label="t('lineSide.feeding.currentQty')" width="100" align="right">
        <template #default="{ row }">{{ formatQty(row.currentQty) }}</template>
      </el-table-column>
      <template v-else>
        <el-table-column :label="t('lineSide.feeding.remainingQty')" width="100" align="right">
          <template #default="{ row }">{{ formatQty(row.remainingQty) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.feeding.consumedQty')" width="100" align="right">
          <template #default="{ row }">{{ formatQty(row.consumedQty) }}</template>
        </el-table-column>
      </template>
      <el-table-column :label="t('lineSide.request.unit')" prop="unit" width="70" />
      <el-table-column :label="t('lineSide.feeding.batch')" prop="batchCode" width="130" />
      <el-table-column :label="t('lineSide.feeding.warehouse')" prop="warehouseCode" width="120" />
      <el-table-column :label="t('lineSide.feeding.loadedAt')" width="160">
        <template #default="{ row }">{{ d(new Date(row.loadedAt), 'long') }} {{ row.loadedBy }}</template>
      </el-table-column>
      <el-table-column v-if="scope === 'history'" :label="t('lineSide.feeding.unloadedAt')" width="160">
        <template #default="{ row }">
          <template v-if="row.unloadedAt">{{ d(new Date(row.unloadedAt), 'long') }} {{ row.unloadedBy ?? '' }}</template>
          <el-tag v-else size="small">{{ t('lineSide.feeding.statusName.LOADED') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column v-if="canAdjust || canUse" :label="t('common.actions')" width="130" fixed="right">
        <template #default="{ row }">
          <el-button v-if="canAdjust" link type="primary" data-test="adjust" @click="openAdjust(row)">
            {{ t('lineSide.feeding.adjust') }}
          </el-button>
          <el-button v-if="canUse" link type="warning" data-test="unload" @click="openUnload(row)">
            {{ t('lineSide.feeding.unload') }}
          </el-button>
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

    <el-dialog
      v-model="adjustVisible"
      :title="adjusting ? t('lineSide.feeding.adjustTitle', { point: adjusting.pointCode, lot: adjusting.lotNo }) : ''"
      width="640px"
    >
      <el-form v-if="adjusting" label-width="110px">
        <el-form-item :label="t('lineSide.feeding.currentQty')">
          {{ formatQty(adjusting.currentQty) }} {{ adjusting.unit ?? '' }}
        </el-form-item>
        <el-form-item :label="t('lineSide.feeding.adjustQty')" required>
          <el-input-number v-model="adjustForm.quantity" :min="0" :precision="3" :controls="false" data-test="adjust-qty" />
          <span class="sub delta">{{ adjustDelta(adjusting, adjustForm.quantity) > 0 ? '+' : '' }}{{ formatQty(adjustDelta(adjusting, adjustForm.quantity)) }}</span>
        </el-form-item>
        <el-form-item :label="t('lineSide.feeding.adjustMode')" required>
          <el-radio-group v-model="adjustForm.mode">
            <el-radio value="WRITE_OFF">{{ t('lineSide.feeding.mode.WRITE_OFF') }}</el-radio>
            <el-radio value="TRANSFER">{{ t('lineSide.feeding.mode.TRANSFER') }}</el-radio>
          </el-radio-group>
          <div class="sub">{{ t(`lineSide.feeding.modeHint.${adjustForm.mode}`) }}</div>
        </el-form-item>
        <el-form-item :label="t('lineSide.feeding.reason')" required>
          <el-select v-model="adjustForm.reasonCode" data-test="adjust-reason">
            <el-option v-for="r in reasons" :key="r.value" :value="r.value" :label="r.label" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('lineSide.feeding.remark')">
          <el-input v-model="adjustForm.remark" maxlength="500" />
        </el-form-item>
      </el-form>
      <template v-if="adjustments.length">
        <div class="sub-title">{{ t('lineSide.feeding.adjustments') }}</div>
        <el-table :data="adjustments" size="small" border>
          <el-table-column :label="t('lineSide.feeding.time')" width="150">
            <template #default="{ row }">{{ d(new Date(row.createdAt), 'long') }}</template>
          </el-table-column>
          <el-table-column :label="t('lineSide.feeding.adjustMode')" width="90">
            <template #default="{ row }">{{ t(`lineSide.feeding.mode.${row.mode}`) }}</template>
          </el-table-column>
          <el-table-column :label="t('lineSide.feeding.qtyBefore')" width="80" align="right">
            <template #default="{ row }">{{ formatQty(row.qtyBefore) }}</template>
          </el-table-column>
          <el-table-column :label="t('lineSide.feeding.qtyAfter')" width="80" align="right">
            <template #default="{ row }">{{ formatQty(row.qtyAfter) }}</template>
          </el-table-column>
          <el-table-column :label="t('lineSide.feeding.reason')" prop="reasonLabel" min-width="90" />
          <el-table-column :label="t('lineSide.feeding.by')" prop="createdBy" width="90" />
        </el-table>
      </template>
      <template #footer>
        <el-button @click="adjustVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button
          type="primary"
          :loading="saving"
          :disabled="!adjustForm.reasonCode || adjustForm.quantity === undefined"
          data-test="adjust-save"
          @click="submitAdjust"
        >
          {{ t('common.confirm') }}
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="unloadVisible"
      :title="unloading ? t('lineSide.feeding.unloadTitle', { point: unloading.pointCode, lot: unloading.lotNo }) : ''"
      width="520px"
    >
      <el-form v-if="unloading" label-width="110px">
        <el-form-item :label="t('lineSide.feeding.currentQty')">
          {{ formatQty(unloading.currentQty) }} {{ unloading.unit ?? '' }}
        </el-form-item>
        <el-form-item :label="t('lineSide.feeding.remainingQty')" required>
          <el-input-number v-model="remaining" :min="0" :precision="3" :controls="false" data-test="remaining" />
          <span class="sub delta">
            {{ t('lineSide.feeding.consumedQty') }} {{ formatQty(consumption(unloading.currentQty, remaining)) }}
          </span>
        </el-form-item>
        <el-form-item :label="t('lineSide.feeding.remark')">
          <el-input v-model="unloadRemark" maxlength="500" />
        </el-form-item>
        <div class="sub">{{ t('lineSide.feeding.unloadHint', { warehouse: unloading.warehouseCode ?? '' }) }}</div>
      </el-form>
      <template #footer>
        <el-button @click="unloadVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button
          type="primary"
          :loading="saving"
          :disabled="!unloading || !validRemaining(unloading.currentQty, remaining)"
          data-test="unload-save"
          @click="submitUnload"
        >
          {{ t('lineSide.feeding.unload') }}
        </el-button>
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
  align-items: center;
  margin-block-end: 12px;
  flex-wrap: wrap;
}
.wide {
  width: 280px;
}
.range {
  max-width: 300px;
}
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}
.delta {
  margin-inline-start: 12px;
}
.sub-title {
  margin: 8px 0;
  font-weight: 600;
}
</style>
