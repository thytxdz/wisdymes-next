<script setup lang="ts">
// 工位终端的上料面板（2026-11-26）：这台设备的上料点和上面现在的料；扫物料批次上料（已经有料时就是换料，
// 要填旧批次的剩余量），下料时填剩余量。校验没通过时显示原因；设成"只提醒"的校验显示提醒。
// 每次提交带一个请求号，网络断了重试用同一个，不会重复入账。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ApiError } from '@/api/http'
import { feedingApi, newRequestId, type FeedingPoint, type LotCandidate } from '@/api/feeding'
import { useSessionStore } from '@/stores/session'
import { formatQty } from '@/views/production/material/lineSideModel'
import { allowedText, consumption, validRemaining } from '@/views/production/feeding/feedingModel'
import { beep, type Tone } from './terminalModel'

const props = defineProps<{ equipmentCode: string }>()
const emit = defineEmits<{ dialog: [open: boolean]; message: [tone: Tone, title: string, lines: string[]] }>()
const { t } = useI18n()
const session = useSessionStore()
const canUse = computed(() => session.can('production.feeding.use'))

const points = ref<FeedingPoint[]>([])
const error = ref<string | null>(null)

async function load() {
  try {
    points.value = await feedingApi.equipmentPoints(props.equipmentCode)
    error.value = null
  } catch (e) {
    error.value = e instanceof ApiError ? e.message : t('common.networkError')
  }
}
watch(() => props.equipmentCode, load, { immediate: true })
defineExpose({ load })

// ---------- 上料 ----------
const loadVisible = ref(false)
const target = ref<FeedingPoint | null>(null)
const lotNo = ref('')
const candidates = ref<LotCandidate[]>([])
const materialId = ref<string | undefined>(undefined)
const quantity = ref<number | undefined>(undefined)
const previousRemaining = ref<number | undefined>(undefined)
const busy = ref(false)
let requestId = ''

function openLoad(point: FeedingPoint) {
  target.value = point
  lotNo.value = ''
  candidates.value = []
  materialId.value = undefined
  quantity.value = undefined
  previousRemaining.value = point.current ? point.current.currentQty : undefined
  requestId = newRequestId()
  loadVisible.value = true
}

async function lookupLot() {
  if (!target.value || !lotNo.value.trim()) return
  try {
    candidates.value = await feedingApi.lots(target.value.pointCode, lotNo.value.trim())
    materialId.value = candidates.value.length === 1 ? candidates.value[0]!.materialId : undefined
    requestId = newRequestId()
  } catch (e) {
    candidates.value = []
    emit('message', 'rejected', t('production.terminal.failed'), [e instanceof ApiError ? e.message : t('common.networkError')])
  }
}

const loadReady = computed(
  () =>
    !!target.value &&
    !!lotNo.value.trim() &&
    (candidates.value.length <= 1 || !!materialId.value) &&
    (!target.value.current || previousRemaining.value !== undefined) &&
    (!target.value.current || validRemaining(target.value.current.currentQty, previousRemaining.value)),
)

async function submitLoad() {
  if (!target.value || !loadReady.value) return
  busy.value = true
  try {
    const result = await feedingApi.load(
      {
        pointCode: target.value.pointCode,
        lotNo: lotNo.value.trim(),
        materialId: materialId.value,
        quantity: quantity.value,
        previousRemaining: target.value.current ? previousRemaining.value : undefined,
      },
      requestId,
    )
    loadVisible.value = false
    const title = t('lineSide.feeding.loadedOk', { lot: result.load.lotNo, qty: formatQty(result.load.currentQty) })
    if (result.warnings.length) {
      emit('message', 'partial', title, result.warnings.map((w) => w.message))
      beep('partial')
    } else {
      emit('message', 'ok', title, [])
      beep('ok')
    }
    await load()
  } catch (e) {
    // 被拒绝：请求号作废（下次提交是新的请求）；网络错误：保留请求号，重试不会重复入账
    if (e instanceof ApiError) requestId = newRequestId()
    emit('message', 'rejected', t('production.terminal.failed'), [e instanceof ApiError ? e.message : t('common.networkError')])
    beep('rejected')
  } finally {
    busy.value = false
  }
}

// ---------- 下料 ----------
const unloadVisible = ref(false)
const remaining = ref<number | undefined>(undefined)

function openUnload(point: FeedingPoint) {
  if (!point.current) return
  target.value = point
  remaining.value = point.current.currentQty
  requestId = newRequestId()
  unloadVisible.value = true
}

async function submitUnload() {
  const current = target.value?.current
  if (!current || !validRemaining(current.currentQty, remaining.value)) return
  busy.value = true
  try {
    const done = await feedingApi.unload(current.id, remaining.value, undefined, requestId)
    unloadVisible.value = false
    emit('message', 'ok', t('lineSide.feeding.unloaded', {
      remaining: formatQty(done.remainingQty),
      consumed: formatQty(done.consumedQty),
    }), [])
    beep('ok')
    await load()
  } catch (e) {
    if (e instanceof ApiError) requestId = newRequestId()
    emit('message', 'rejected', t('production.terminal.failed'), [e instanceof ApiError ? e.message : t('common.networkError')])
    beep('rejected')
  } finally {
    busy.value = false
  }
}

watch([loadVisible, unloadVisible], ([a, b]) => emit('dialog', a || b))
</script>

<template>
  <div class="feeding" data-test="feeding-panel">
    <div class="panel-title">{{ t('lineSide.feeding.panelTitle') }}</div>
    <div v-if="error" class="muted">{{ error }}</div>
    <div v-else-if="points.length === 0" class="muted">{{ t('lineSide.feeding.panelEmpty') }}</div>
    <div class="points">
      <div v-for="p in points" :key="p.pointId" class="point" data-test="feeding-point">
        <div class="point-head">
          <strong>{{ p.pointCode }}</strong>
          <span class="muted">{{ p.pointName }}</span>
        </div>
        <div v-if="p.current" class="current">
          <span class="lot">{{ p.current.lotNo }}</span>
          <span>{{ p.current.materialCode ?? '' }} {{ p.current.materialName ?? '' }}</span>
          <b>{{ formatQty(p.current.currentQty) }} {{ p.current.unit ?? '' }}</b>
        </div>
        <div v-else class="warn">{{ t('lineSide.feeding.noLoad') }}</div>
        <div class="muted small">
          {{ t('lineSide.feeding.allowed') }}：{{ allowedText(p.allowed, t('lineSide.feeding.groupWord'), t('lineSide.feeding.allowedAny')) }}
        </div>
        <div v-if="canUse" class="actions">
          <el-button size="large" type="primary" plain data-test="feeding-load" @click="openLoad(p)">
            {{ t('lineSide.feeding.loadButton') }}
          </el-button>
          <el-button v-if="p.current" size="large" data-test="feeding-unload" @click="openUnload(p)">
            {{ t('lineSide.feeding.unload') }}
          </el-button>
        </div>
      </div>
    </div>

    <el-dialog v-model="loadVisible" :title="target ? t('lineSide.feeding.loadTitle', { point: target.pointCode }) : ''" width="560px">
      <el-form v-if="target" label-position="top" @submit.prevent>
        <el-form-item :label="t('lineSide.feeding.scanLot')" required>
          <el-input v-model="lotNo" size="large" autofocus data-test="feeding-lot" @keyup.enter="lookupLot" @blur="lookupLot" />
        </el-form-item>
        <el-form-item v-if="candidates.length > 1" :label="t('lineSide.feeding.chooseMaterial')" required>
          <el-radio-group v-model="materialId">
            <el-radio v-for="c in candidates" :key="c.materialId" :value="c.materialId">
              {{ c.materialCode ?? '' }} {{ c.materialName ?? '' }} · {{ t('lineSide.feeding.lineSideQty', { qty: formatQty(c.lineSideQty) }) }}
            </el-radio>
          </el-radio-group>
        </el-form-item>
        <div v-else-if="candidates.length === 1" class="muted">
          {{ candidates[0]!.materialCode ?? '' }} {{ candidates[0]!.materialName ?? '' }} ·
          {{ t('lineSide.feeding.lineSideQty', { qty: formatQty(candidates[0]!.lineSideQty) }) }} {{ candidates[0]!.unit ?? '' }}
        </div>
        <el-form-item :label="t('lineSide.feeding.quantity')">
          <el-input-number v-model="quantity" size="large" :min="0" :precision="3" :controls="false" data-test="feeding-qty" />
          <div class="muted small">{{ t('lineSide.feeding.quantityHint') }}</div>
        </el-form-item>
        <el-form-item
          v-if="target.current"
          :label="t('lineSide.feeding.previousRemaining', { lot: target.current.lotNo })"
          required
        >
          <el-input-number v-model="previousRemaining" size="large" :min="0" :precision="3" :controls="false" data-test="feeding-previous" />
          <div class="muted small">
            {{ t('lineSide.feeding.previousHint', { qty: formatQty(target.current.currentQty) }) }} ·
            {{ t('lineSide.feeding.consumedQty') }} {{ formatQty(consumption(target.current.currentQty, previousRemaining)) }}
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button size="large" @click="loadVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button size="large" type="primary" :loading="busy" :disabled="!loadReady" data-test="feeding-submit" @click="submitLoad">
          {{ t('lineSide.feeding.loadButton') }}
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="unloadVisible"
      :title="target?.current ? t('lineSide.feeding.unloadTitle', { point: target.pointCode, lot: target.current.lotNo }) : ''"
      width="480px"
    >
      <el-form v-if="target?.current" label-position="top" @submit.prevent>
        <el-form-item :label="t('lineSide.feeding.remainingQty')" required>
          <el-input-number v-model="remaining" size="large" :min="0" :precision="3" :controls="false" data-test="feeding-remaining" />
          <div class="muted small">
            {{ t('lineSide.feeding.unloadHint', { warehouse: target.current.warehouseCode ?? '' }) }}
            {{ t('lineSide.feeding.consumedQty') }} {{ formatQty(consumption(target.current.currentQty, remaining)) }}
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button size="large" @click="unloadVisible = false">{{ t('common.cancel') }}</el-button>
        <el-button
          size="large"
          type="primary"
          :loading="busy"
          :disabled="!target?.current || !validRemaining(target.current.currentQty, remaining)"
          data-test="feeding-unload-submit"
          @click="submitUnload"
        >
          {{ t('lineSide.feeding.unload') }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.feeding {
  padding: 12px 16px;
  border-radius: 12px;
  background: var(--el-bg-color, #fff);
}
.panel-title {
  font-weight: 600;
  margin-block-end: 8px;
}
.points {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 12px;
}
.point {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 10px;
}
.point-head {
  display: flex;
  gap: 8px;
  align-items: baseline;
}
.current {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: baseline;
}
.lot {
  font-weight: 600;
  color: var(--el-color-primary);
}
.actions {
  display: flex;
  gap: 8px;
  margin-block-start: 4px;
}
.muted {
  color: var(--el-text-color-secondary);
}
.small {
  font-size: 12px;
}
.warn {
  color: var(--el-color-warning-dark-2, #b88230);
}
</style>
