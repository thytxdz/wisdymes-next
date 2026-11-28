<script setup lang="ts">
// 领料收料 · 收一张单（2026-11-26）：扫批次条码 → 选是哪一行（只剩一行没收满时自动选）→ 数量（默认还要收的）
// → 加到"本次收料"，可以扫好几个批次；最后"确认收料"一次提交。提交带请求号，网络断了点"重试"不会重复收料。
import { computed, onMounted, reactive, ref } from 'vue'
import { showSuccessToast } from 'vant'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api/http'
import { receiveApi, type MaterialRequestDetail, type ReceiveEntry } from '@/api/receive'
import ResultBanner from '@/components/ResultBanner.vue'
import ScanInput from '@/components/ScanInput.vue'
import { signal, type Tone } from '@/utils/feedback'
import { formatQty, openQty, parseQty } from '@/utils/model'
import { Submission } from '@/utils/submission'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const id = route.params.id as string

const detail = ref<MaterialRequestDetail | null>(null)
const entries = ref<ReceiveEntry[]>([])
const scannedLot = ref('')
const lineId = ref('')
const quantity = ref('')
const busy = ref(false)
const submission = new Submission()
const retry = ref(false)
const banner = reactive<{ show: boolean; tone: Tone; title: string; lines: string[] }>({
  show: false,
  tone: 'ok',
  title: '',
  lines: [],
})

function say(tone: Tone, title: string) {
  Object.assign(banner, { show: true, tone, title, lines: [] })
  signal(tone)
}

async function load() {
  try {
    detail.value = await receiveApi.get(id)
  } catch (error) {
    say('fail', error instanceof ApiError ? error.message : t('common.networkError'))
  }
}

function scannedOf(line: string) {
  return entries.value.filter((e) => e.lineId === line).reduce((s, e) => s + e.quantity, 0)
}

const openLines = computed(() =>
  (detail.value?.lines ?? []).filter((l) => openQty(l.requestQty, l.receivedQty, scannedOf(l.id)) > 0),
)

function remainingOf(line: string) {
  const l = detail.value?.lines.find((x) => x.id === line)
  return l ? openQty(l.requestQty, l.receivedQty, scannedOf(l.id)) : 0
}

function onScan(value: string) {
  scannedLot.value = value
  lineId.value = openLines.value.length === 1 ? openLines.value[0]!.id : ''
  quantity.value = lineId.value ? formatQty(remainingOf(lineId.value)) : ''
}

function pickLine(line: string) {
  lineId.value = line
  quantity.value = formatQty(remainingOf(line))
}

function addEntry() {
  const q = parseQty(quantity.value)
  if (!scannedLot.value || !lineId.value || q === undefined || q <= 0 || q > remainingOf(lineId.value)) return
  entries.value.push({ lineId: lineId.value, lotNo: scannedLot.value, quantity: q })
  scannedLot.value = ''
  lineId.value = ''
  quantity.value = ''
  submission.reset()
  signal('ok')
}

function removeEntry(index: number) {
  entries.value.splice(index, 1)
  submission.reset()
}

function lineLabel(line: string) {
  const l = detail.value?.lines.find((x) => x.id === line)
  return l ? `${l.materialCode} ${l.materialName ?? ''}` : ''
}

async function confirm() {
  if (!detail.value || entries.value.length === 0) return
  busy.value = true
  const d = detail.value
  const outcome = await submission.run((requestId) =>
    receiveApi.receive(d.request.id, d.request.version, entries.value, requestId),
  )
  busy.value = false
  if (outcome.kind === 'ok') {
    retry.value = false
    entries.value = []
    detail.value = outcome.value
    showSuccessToast(t('receive.done'))
    signal('ok')
    if (outcome.value.request.status !== 'SUBMITTED') await router.replace({ name: 'receive' })
  } else if (outcome.kind === 'network') {
    retry.value = true
    say('fail', t('common.networkError'))
  } else {
    retry.value = false
    say('fail', outcome.message)
  }
}

onMounted(load)
</script>

<template>
  <van-nav-bar :title="detail?.request.code ?? t('receive.title')" left-arrow @click-left="router.back()" />
  <div v-if="detail" class="page">
    <ResultBanner v-if="banner.show" :tone="banner.tone" :title="banner.title" :retry="retry" @retry="confirm" />

    <van-cell-group inset>
      <van-cell
        v-for="l in detail.lines"
        :key="l.id"
        :title="`${l.materialCode} ${l.materialName ?? ''}`"
        :label="`${t('receive.received')} ${formatQty(l.receivedQty)} / ${formatQty(l.requestQty)} ${l.unit}`"
        :value="t('receive.open', { qty: formatQty(openQty(l.requestQty, l.receivedQty, scannedOf(l.id))) })"
      />
    </van-cell-group>

    <ScanInput :disabled="busy" :keep-focus="!scannedLot" :placeholder="t('receive.scanLot')" @scan="onScan" />

    <van-cell-group v-if="scannedLot" inset>
      <van-cell :title="t('receive.scanLot')" :value="scannedLot" />
      <van-radio-group v-if="!lineId || openLines.length > 1" :model-value="lineId">
        <van-cell v-for="l in openLines" :key="l.id" clickable :title="lineLabel(l.id)" @click="pickLine(l.id)">
          <template #right-icon><van-radio :name="l.id" /></template>
        </van-cell>
      </van-radio-group>
      <van-field v-model="quantity" type="number" :label="t('receive.quantity')" data-test="receive-qty" />
      <div class="pad">
        <van-button block type="primary" size="large" :disabled="!lineId" data-test="add-entry" @click="addEntry">
          {{ t('receive.addLot') }}
        </van-button>
      </div>
    </van-cell-group>

    <div class="step">{{ t('receive.entries') }}</div>
    <van-cell-group inset>
      <van-swipe-cell v-for="(e, i) in entries" :key="i">
        <van-cell :title="e.lotNo" :label="lineLabel(e.lineId)" :value="formatQty(e.quantity)" />
        <template #right>
          <van-button square type="danger" class="remove" :text="t('receive.remove')" @click="removeEntry(i)" />
        </template>
      </van-swipe-cell>
      <van-cell v-if="entries.length === 0" :title="t('receive.noEntries')" />
    </van-cell-group>

    <van-button
      block
      type="success"
      size="large"
      :disabled="entries.length === 0"
      :loading="busy"
      data-test="confirm"
      @click="confirm"
    >
      {{ t('receive.confirm') }}
    </van-button>
  </div>
</template>

<style scoped>
.step {
  font-size: 16px;
  font-weight: 600;
}
.pad {
  padding: 12px 16px;
}
.remove {
  height: 100%;
}
</style>
