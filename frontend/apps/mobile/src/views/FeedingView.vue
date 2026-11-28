<script setup lang="ts">
// 上料 / 下料（2026-11-26）：一页只做一件事，按顺序扫码。
// ① 扫上料点 → 看到设备、批次、现在的料、允许的物料；② 扫物料批次 → 填数量（换料时填旧批次剩余量）→ 上料；
// 或者直接下料（填剩余量）。每次提交带请求号，网络断了点"重试"不会重复入账。
import { computed, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api/http'
import { feedingApi, type FeedingPoint, type LotCandidate } from '@/api/feeding'
import ResultBanner from '@/components/ResultBanner.vue'
import ScanInput from '@/components/ScanInput.vue'
import { signal, type Tone } from '@/utils/feedback'
import { consumption, formatQty, parseQty } from '@/utils/model'
import { Submission } from '@/utils/submission'

const { t, locale } = useI18n()
const router = useRouter()

const point = ref<FeedingPoint | null>(null)
const lotNo = ref('')
const candidates = ref<LotCandidate[]>([])
const materialId = ref<string>('')
const quantity = ref('')
const previousRemaining = ref('')
const unloading = ref(false)
const remaining = ref('')
const busy = ref(false)
const submission = new Submission()
const retry = ref<null | (() => Promise<void>)>(null)

const banner = reactive<{ show: boolean; tone: Tone; title: string; lines: string[] }>({
  show: false,
  tone: 'ok',
  title: '',
  lines: [],
})

function say(tone: Tone, title: string, lines: string[] = []) {
  Object.assign(banner, { show: true, tone, title, lines })
  signal(tone)
}

function failMessage(error: unknown): string {
  return error instanceof ApiError ? error.message : t('common.networkError')
}

const operationName = computed(() => {
  const p = point.value
  if (!p) return ''
  const names = p.operationNames as Record<string, string>
  return names[locale.value] ?? names['zh-CN'] ?? p.operationCode ?? ''
})

const allowedText = computed(() => {
  const list = point.value?.allowed ?? []
  if (list.length === 0) return t('feeding.allowedAny')
  return list
    .map((a) => (a.materialId ? `${a.materialCode ?? ''} ${a.materialName ?? ''}`.trim() : `${t('feeding.groupWord')} ${a.groupCode ?? ''}`))
    .join('、')
})

// ---------- ① 上料点 ----------

async function scanPoint(code: string) {
  busy.value = true
  try {
    point.value = await feedingApi.point(code)
    clearLot()
    banner.show = false
    signal('ok')
  } catch (error) {
    say('fail', failMessage(error))
  } finally {
    busy.value = false
  }
}

async function reloadPoint() {
  if (!point.value) return
  try {
    point.value = await feedingApi.point(point.value.pointCode)
  } catch {
    // 刷新失败不影响刚才的结果
  }
}

function clearLot() {
  lotNo.value = ''
  candidates.value = []
  materialId.value = ''
  quantity.value = ''
  previousRemaining.value = point.value?.current ? formatQty(point.value.current.currentQty) : ''
  unloading.value = false
  remaining.value = ''
  retry.value = null
  submission.reset()
}

// ---------- ② 批次 ----------

async function scanLot(value: string) {
  if (!point.value) return
  clearLot()
  lotNo.value = value
  try {
    candidates.value = await feedingApi.lots(point.value.pointCode, value)
    if (candidates.value.length === 1) materialId.value = candidates.value[0]!.materialId
    if (candidates.value.length === 0) say('fail', t('feeding.scanLot') + '：' + value)
  } catch (error) {
    say('fail', failMessage(error))
  }
}

const loadReady = computed(
  () =>
    !!point.value &&
    !!lotNo.value &&
    (candidates.value.length <= 1 || !!materialId.value) &&
    (!point.value.current || parseQty(previousRemaining.value) !== undefined),
)

async function submitLoad() {
  const p = point.value
  if (!p || !loadReady.value) return
  const send = async () => {
    busy.value = true
    const outcome = await submission.run((requestId) =>
      feedingApi.load(
        {
          pointCode: p.pointCode,
          lotNo: lotNo.value,
          materialId: materialId.value || undefined,
          quantity: parseQty(quantity.value),
          previousRemaining: p.current ? parseQty(previousRemaining.value) : undefined,
        },
        requestId,
      ),
    )
    busy.value = false
    if (outcome.kind === 'ok') {
      retry.value = null
      const r = outcome.value
      const title = t('feeding.loaded', { lot: r.load.lotNo, qty: formatQty(r.load.currentQty) })
      if (r.warnings.length) say('warn', title, r.warnings.map((w) => w.message))
      else say('ok', title)
      await reloadPoint()
      clearLot()
    } else if (outcome.kind === 'network') {
      retry.value = send
      say('fail', t('common.networkError'))
    } else {
      retry.value = null
      say('fail', outcome.message)
    }
  }
  await send()
}

// ---------- 下料 ----------

function startUnload() {
  if (!point.value?.current) return
  clearLot()
  unloading.value = true
  remaining.value = formatQty(point.value.current.currentQty)
}

async function submitUnload() {
  const current = point.value?.current
  if (!current) return
  const send = async () => {
    busy.value = true
    const outcome = await submission.run((requestId) =>
      feedingApi.unload(current.id, parseQty(remaining.value), requestId),
    )
    busy.value = false
    if (outcome.kind === 'ok') {
      retry.value = null
      say('ok', t('feeding.unloaded', {
        remaining: formatQty(outcome.value.remainingQty),
        consumed: formatQty(outcome.value.consumedQty),
      }))
      await reloadPoint()
      clearLot()
    } else if (outcome.kind === 'network') {
      retry.value = send
      say('fail', t('common.networkError'))
    } else {
      retry.value = null
      say('fail', outcome.message)
    }
  }
  await send()
}

function otherPoint() {
  point.value = null
  clearLot()
  banner.show = false
}
</script>

<template>
  <van-nav-bar :title="t('feeding.title')" left-arrow @click-left="router.back()" />
  <div class="page">
    <ResultBanner
      v-if="banner.show"
      :tone="banner.tone"
      :title="banner.title"
      :lines="banner.lines"
      :retry="!!retry"
      @retry="retry?.()"
    />

    <template v-if="!point">
      <div class="step">{{ t('feeding.scanPoint') }}</div>
      <ScanInput :disabled="busy" data-test="scan-point" @scan="scanPoint" />
    </template>

    <template v-else>
      <van-cell-group inset data-test="point">
        <van-cell :title="t('feeding.point')" :value="`${point.pointCode} ${point.pointName}`" />
        <van-cell :title="t('feeding.equipment')" :value="point.equipment.map((e) => e.code).join('、')" />
        <van-cell :title="t('feeding.lineOperation')" :value="`${point.lineName ?? point.lineCode ?? ''} · ${operationName}`" />
        <van-cell :title="t('feeding.batch')">
          <template #value>
            <span v-if="point.batch">{{ point.batch.batchCode }}</span>
            <span v-else class="warn">{{ t('feeding.noBatch') }}</span>
          </template>
        </van-cell>
        <van-cell :title="t('feeding.current')">
          <template #value>
            <template v-if="point.current">
              <strong>{{ point.current.lotNo }}</strong>
              {{ formatQty(point.current.currentQty) }} {{ point.current.unit ?? '' }}
            </template>
            <span v-else class="muted">{{ t('feeding.noLoad') }}</span>
          </template>
        </van-cell>
        <van-cell :title="t('feeding.allowed')" :label="allowedText" />
      </van-cell-group>

      <template v-if="!unloading">
        <div class="step">{{ t('feeding.scanLot') }}</div>
        <ScanInput :disabled="busy" :keep-focus="!lotNo" data-test="scan-lot" @scan="scanLot" />

        <van-cell-group v-if="lotNo" inset>
          <van-cell :title="t('feeding.scanLot')" :value="lotNo" />
          <van-radio-group v-if="candidates.length > 1" v-model="materialId">
            <van-cell :title="t('feeding.chooseMaterial')" />
            <van-cell
              v-for="c in candidates"
              :key="c.materialId"
              clickable
              :title="`${c.materialCode ?? ''} ${c.materialName ?? ''}`"
              :label="t('feeding.lineSideQty', { qty: formatQty(c.lineSideQty) })"
              @click="materialId = c.materialId"
            >
              <template #right-icon><van-radio :name="c.materialId" /></template>
            </van-cell>
          </van-radio-group>
          <van-cell
            v-else-if="candidates.length === 1"
            :title="`${candidates[0]!.materialCode ?? ''} ${candidates[0]!.materialName ?? ''}`"
            :value="t('feeding.lineSideQty', { qty: `${formatQty(candidates[0]!.lineSideQty)} ${candidates[0]!.unit ?? ''}` })"
          />
          <van-field
            v-model="quantity"
            type="number"
            :label="t('feeding.quantity')"
            :placeholder="t('feeding.quantityHint')"
            data-test="quantity"
          />
          <van-field
            v-if="point.current"
            v-model="previousRemaining"
            type="number"
            required
            :label="t('feeding.previousRemaining', { lot: point.current.lotNo })"
            :label-width="'9em'"
            :placeholder="t('feeding.remainingHint')"
            data-test="previous"
          >
            <template #extra>
              <span class="muted small">
                {{ t('feeding.consumed', { qty: formatQty(consumption(point.current.currentQty, parseQty(previousRemaining))) }) }}
              </span>
            </template>
          </van-field>
        </van-cell-group>

        <van-button
          block
          type="primary"
          size="large"
          :disabled="!loadReady"
          :loading="busy"
          data-test="load"
          @click="submitLoad"
        >
          {{ point.current ? t('feeding.change') : t('feeding.load') }}
        </van-button>
        <van-button v-if="point.current" block plain size="large" data-test="start-unload" @click="startUnload">
          {{ t('feeding.unload') }}
        </van-button>
      </template>

      <template v-else-if="point.current">
        <van-cell-group inset>
          <van-field v-model="remaining" type="number" required :label="t('feeding.remaining')" data-test="remaining" />
          <van-cell :title="t('feeding.remainingHint')">
            <template #value>
              {{ t('feeding.consumed', { qty: formatQty(consumption(point.current.currentQty, parseQty(remaining))) }) }}
            </template>
          </van-cell>
        </van-cell-group>
        <van-button block type="warning" size="large" :loading="busy" data-test="unload" @click="submitUnload">
          {{ t('feeding.unload') }}
        </van-button>
        <van-button block plain size="large" @click="unloading = false">{{ t('common.cancel') }}</van-button>
      </template>

      <van-button block plain size="large" @click="otherPoint">{{ t('feeding.otherPoint') }}</van-button>
    </template>
  </div>
</template>

<style scoped>
.step {
  font-size: 18px;
  font-weight: 600;
}
.warn {
  color: #d9480f;
}
.small {
  font-size: 12px;
}
</style>
