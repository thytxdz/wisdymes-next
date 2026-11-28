<script setup lang="ts">
// 工位终端（2026-11-25）：工位工控机上全屏打开的"手动上位机"。进站、出站、一步过站都按设备事件交给 execution 模块
// （在 mes-server 里，2026-11-26 起不经过 eip），规则和设备完全一样。扫码枪友好：扫码框一直有焦点，回车提交；成功、被拒绝用颜色和声音提示。
// 没有人登录时扫码框用来刷工牌；工位、设备、过站方式记在这台电脑的浏览器里。
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { ApiError } from '@/api/http'
import {
  terminalApi,
  type TerminalContext,
  type TerminalEventResult,
  type TerminalEventType,
  type TerminalPass,
  type TerminalStationOption,
  type TerminalUnit,
  type TerminalWip,
} from '@/api/terminal'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import ResultDialog from './ResultDialog.vue'
import TerminalActivateDialog from './TerminalActivateDialog.vue'
import FeedingPanel from './FeedingPanel.vue'
import { beep, loadPrefs, needsResultDialog, newEventId, savePrefs, toneOf, type Tone } from './terminalModel'

const { t, locale } = useI18n()
const route = useRoute()
const router = useRouter()
const session = useSessionStore()

const prefs = ref(loadPrefs())
const stationCode = ref<string | null>((route.params.stationCode as string | undefined) || prefs.value.station)
const context = ref<TerminalContext | null>(null)
const wip = ref<TerminalWip[]>([])
const passes = ref<TerminalPass[]>([])
const loadError = ref<string | null>(null)

const scanInput = ref<{ focus: () => void } | null>(null)
const scanText = ref('')
const busy = ref(false)
const switchingOperator = ref(false)
const ngArmed = ref<string | null>(null)
const ngChooser = ref(false)
const resultDialog = ref(false)
const resultUnit = ref('')
const resultType = ref<TerminalEventType>('OUT')
const activateDialog = ref(false)
const feedingDialog = ref(false)

interface Banner {
  tone: Tone
  title: string
  lines: string[]
}
const banner = ref<Banner | null>(null)

// ---------- 选工位 ----------

const stationKeyword = ref('')
const stationOptions = ref<TerminalStationOption[]>([])

async function searchStations() {
  try {
    stationOptions.value = await terminalApi.stations(stationKeyword.value || undefined)
  } catch (error) {
    showError(error)
  }
}

function openStation(code: string) {
  stationCode.value = code
  prefs.value = { ...prefs.value, station: code }
  savePrefs(prefs.value)
  void router.replace({ name: 'terminal', params: { stationCode: code } })
  banner.value = null
  void load()
}

function changeStation() {
  stationCode.value = null
  context.value = null
  prefs.value = { ...prefs.value, station: null }
  savePrefs(prefs.value)
  void router.replace({ name: 'terminal', params: {} })
  void searchStations()
}

// ---------- 数据 ----------

const equipmentCode = computed<string | null>({
  get() {
    const list = context.value?.equipment ?? []
    const saved = stationCode.value ? prefs.value.equipment[stationCode.value] : undefined
    return list.find((e) => e.code === saved)?.code ?? list[0]?.code ?? null
  },
  set(code) {
    if (!stationCode.value || !code) return
    prefs.value = { ...prefs.value, equipment: { ...prefs.value.equipment, [stationCode.value]: code } }
    savePrefs(prefs.value)
  },
})
const equipment = computed(() => context.value?.equipment.find((e) => e.code === equipmentCode.value) ?? null)
const mode = computed<TerminalEventType>({
  get: () => prefs.value.mode,
  set(m) {
    prefs.value = { ...prefs.value, mode: m }
    savePrefs(prefs.value)
  },
})
const badgeMode = computed(() => !!context.value && (!context.value.operator || switchingOperator.value))
// 上料面板（2026-11-26）：有上料权限才显示
const canFeed = computed(() => session.can('production.feeding.read') || session.can('production.feeding.use'))

function onFeedingMessage(tone: Tone, title: string, lines: string[]) {
  banner.value = { tone, title, lines }
}

const canActivate = computed(
  () => session.can('production.activation.activate') && session.can('production.activation.read'),
)
const operationName = computed(() => {
  const op = context.value?.operation
  if (!op) return ''
  return op.names[locale.value] ?? op.names['zh-CN'] ?? op.code
})

async function load() {
  if (!stationCode.value) return
  const code = stationCode.value
  try {
    const [ctx, w, p] = await Promise.all([terminalApi.context(code), terminalApi.wip(code), terminalApi.passes(code)])
    if (code !== stationCode.value) return
    context.value = ctx
    wip.value = w
    passes.value = p
    loadError.value = null
  } catch (error) {
    loadError.value = error instanceof ApiError ? error.message : t('common.networkError')
  }
  focusScan()
}

function focusScan() {
  void nextTick(() => {
    if (!resultDialog.value && !activateDialog.value && !ngChooser.value && !feedingDialog.value) scanInput.value?.focus()
  })
}

// ---------- 扫码 ----------

async function onScan() {
  const value = scanText.value.trim()
  scanText.value = ''
  if (!value || !stationCode.value || !context.value || busy.value) return
  if (badgeMode.value) {
    await signOn(value)
    return
  }
  if (!equipmentCode.value) return
  if (needsResultDialog(mode.value, context.value.operation.resultParams)) {
    resultUnit.value = value
    resultType.value = mode.value
    resultDialog.value = true
    return
  }
  const unit: TerminalUnit = { code: value }
  if (mode.value !== 'IN') {
    unit.result = ngArmed.value ? 'NG' : 'OK'
    if (ngArmed.value) unit.ngCode = ngArmed.value
  }
  await send(mode.value, unit)
}

/** 在制品列表里点"出站"：按出站处理这一个在制品 */
function outFromWip(code: string) {
  if (!context.value || badgeMode.value) return
  resultUnit.value = code
  resultType.value = 'OUT'
  resultDialog.value = true
}

function onResult(value: { result: 'OK' | 'NG'; ngCode?: string; params?: Record<string, string | number | boolean> }) {
  void send(resultType.value, { code: resultUnit.value, ...value })
}

async function send(type: TerminalEventType, unit: TerminalUnit) {
  if (!stationCode.value || !equipmentCode.value) return
  busy.value = true
  try {
    const result = await terminalApi.event(stationCode.value, {
      eventId: newEventId(),
      equipmentCode: equipmentCode.value,
      type,
      units: [unit],
    })
    show(result)
    if (unit.result === 'NG' && result.status === 'OK') ngArmed.value = null
    await load()
  } catch (error) {
    show(null, error instanceof ApiError ? error.message : t('common.networkError'))
  } finally {
    busy.value = false
    focusScan()
  }
}

function show(result: TerminalEventResult | null, failure?: string) {
  if (!result) {
    banner.value = { tone: 'rejected', title: t('production.terminal.failed'), lines: [failure ?? ''] }
    beep('rejected')
    return
  }
  const tone = toneOf(result)
  const lines = result.results.map((r) =>
    r.status === 'OK'
      ? t('production.terminal.unitOk', { code: r.code, state: t(`production.terminal.state.${r.state}`) })
      : (r.message ?? r.errorCode ?? ''),
  )
  if (result.message && result.results.length === 0) lines.push(result.message)
  banner.value = { tone, title: t(`production.terminal.tone.${tone}`), lines }
  beep(tone)
}

// ---------- 人员 ----------

async function signOn(badge: string) {
  if (!stationCode.value) return
  busy.value = true
  try {
    context.value = await terminalApi.signOn(stationCode.value, badge)
    switchingOperator.value = false
    banner.value = {
      tone: 'ok',
      title: t('production.terminal.signedOn', { name: context.value.operator?.name ?? badge }),
      lines: [],
    }
    beep('ok')
  } catch (error) {
    show(null, error instanceof ApiError ? error.message : t('common.networkError'))
  } finally {
    busy.value = false
    focusScan()
  }
}

async function signOff() {
  if (!stationCode.value) return
  try {
    context.value = await terminalApi.signOff(stationCode.value)
    switchingOperator.value = false
    banner.value = null
  } catch (error) {
    showError(error)
  }
  focusScan()
}

function armNg(code: string) {
  ngArmed.value = code
  ngChooser.value = false
  focusScan()
}

function time(value: string | null) {
  if (!value) return ''
  return new Date(value).toLocaleTimeString(locale.value, { hour: '2-digit', minute: '2-digit', second: '2-digit' })
}

// 每 30 秒刷新一次：别人激活了批次、换班了，这里能看到
let timer: ReturnType<typeof setInterval> | undefined
onMounted(() => {
  if (stationCode.value) void load()
  else void searchStations()
  timer = setInterval(() => void load(), 30_000)
})
onBeforeUnmount(() => clearInterval(timer))
watch([resultDialog, activateDialog, ngChooser, feedingDialog], ([a, b, c, f]) => {
  if (!a && !b && !c && !f) focusScan()
})
</script>

<template>
  <div class="terminal" @click.self="focusScan">
    <!-- 选工位：这台电脑第一次打开 -->
    <section v-if="!stationCode" class="picker">
      <h1>{{ t('production.terminal.pickStation') }}</h1>
      <p class="muted">{{ t('production.terminal.pickHint') }}</p>
      <el-input
        v-model="stationKeyword"
        size="large"
        clearable
        :placeholder="t('production.terminal.stationKeyword')"
        data-test="station-keyword"
        @input="searchStations"
      />
      <div class="station-list">
        <button
          v-for="s in stationOptions"
          :key="s.code"
          type="button"
          class="station"
          data-test="station-option"
          @click="openStation(s.code)"
        >
          <strong>{{ s.code }}</strong>
          <span>{{ s.lineName ?? s.lineCode }} · {{ s.operationNames[locale] ?? s.operationNames['zh-CN'] ?? s.operationCode }}</span>
        </button>
        <el-empty v-if="stationOptions.length === 0" :description="t('production.terminal.noStations')" />
      </div>
    </section>

    <section v-else-if="loadError && !context" class="picker">
      <el-result icon="error" :title="loadError">
        <template #extra>
          <el-button size="large" @click="load">{{ t('production.terminal.retry') }}</el-button>
          <el-button size="large" @click="changeStation">{{ t('production.terminal.changeStation') }}</el-button>
        </template>
      </el-result>
    </section>

    <template v-else-if="context">
      <header class="head">
        <div class="where">
          <div class="station-code" data-test="station-code">{{ context.stationCode }}</div>
          <div class="muted">{{ context.lineName ?? context.lineCode }} · {{ operationName }}</div>
        </div>
        <div class="when muted">
          {{ context.productionDay }} · {{ context.shiftCode ?? t('production.terminal.noShift') }}
          <el-button link @click="changeStation">{{ t('production.terminal.changeStation') }}</el-button>
        </div>
      </header>

      <div class="cards">
        <div class="card">
          <div class="label">{{ t('production.terminal.equipment') }}</div>
          <el-select v-if="context.equipment.length > 1" v-model="equipmentCode" size="large" data-test="equipment">
            <el-option v-for="e in context.equipment" :key="e.code" :value="e.code" :label="`${e.code} ${e.name ?? ''}`" />
          </el-select>
          <div v-else class="value">{{ equipment?.code }} {{ equipment?.name ?? '' }}</div>
          <div class="batch" data-test="batch">
            <template v-if="equipment?.batch">
              <span class="batch-code">{{ equipment.batch.code }}</span>
              <span class="muted">{{ equipment.batch.productCode ?? '' }} {{ equipment.batch.productName ?? '' }}</span>
            </template>
            <span v-else class="warn">{{ t('production.terminal.noBatch') }}</span>
            <el-button v-if="canActivate && equipment" size="small" data-test="activate" @click="activateDialog = true">
              {{ equipment.batch ? t('production.terminal.changeBatch') : t('production.terminal.activate') }}
            </el-button>
          </div>
        </div>

        <div class="card">
          <div class="label">{{ t('production.terminal.operator') }}</div>
          <template v-if="context.operator">
            <div class="value" data-test="operator">
              {{ context.operator.name }} <span class="muted">{{ context.operator.employeeNo ?? '' }}</span>
            </div>
            <div class="muted">
              {{ context.operator.teamName ?? context.operator.teamCode ?? t('production.terminal.noTeam') }}
            </div>
            <div class="actions">
              <el-button size="small" @click="switchingOperator = !switchingOperator; focusScan()">
                {{ switchingOperator ? t('common.cancel') : t('production.terminal.switchOperator') }}
              </el-button>
              <el-button size="small" data-test="sign-off" @click="signOff">{{ t('production.terminal.signOff') }}</el-button>
            </div>
          </template>
          <div v-else class="warn value">{{ t('production.terminal.nobody') }}</div>
        </div>

        <div class="card counters">
          <div class="label">{{ t('production.terminal.counters') }}</div>
          <div class="numbers">
            <div><b>{{ context.counters.in }}</b><span>{{ t('production.terminal.countIn') }}</span></div>
            <div class="ok"><b>{{ context.counters.ok }}</b><span>OK</span></div>
            <div class="ng"><b>{{ context.counters.ng }}</b><span>NG</span></div>
          </div>
        </div>
      </div>

      <div class="controls">
        <el-radio-group v-model="mode" size="large" :disabled="badgeMode" data-test="mode">
          <el-radio-button value="IN">{{ t('production.terminal.mode.IN') }}</el-radio-button>
          <el-radio-button value="OUT">{{ t('production.terminal.mode.OUT') }}</el-radio-button>
          <el-radio-button value="PASS">{{ t('production.terminal.mode.PASS') }}</el-radio-button>
        </el-radio-group>
        <el-button
          v-if="mode !== 'IN' && context.operation.resultParams.length === 0"
          size="large"
          :type="ngArmed ? 'danger' : 'default'"
          :plain="!ngArmed"
          :disabled="badgeMode"
          data-test="arm-ng"
          @click="ngArmed ? (ngArmed = null) : (ngChooser = true)"
        >
          {{ ngArmed ? t('production.terminal.ngArmed', { code: ngArmed }) : t('production.terminal.armNg') }}
        </el-button>
      </div>

      <el-input
        ref="scanInput"
        v-model="scanText"
        class="scan"
        :class="{ badge: badgeMode }"
        size="large"
        autofocus
        :disabled="busy"
        :placeholder="badgeMode ? t('production.terminal.scanBadge') : t(`production.terminal.scan.${mode}`)"
        data-test="scan"
        @keyup.enter="onScan"
      />

      <div v-if="banner" class="banner" :class="banner.tone" data-test="banner">
        <div class="banner-title">{{ banner.title }}</div>
        <div v-for="(line, i) in banner.lines" :key="i" class="banner-line">{{ line }}</div>
      </div>

      <FeedingPanel
        v-if="canFeed && equipmentCode"
        :equipment-code="equipmentCode"
        @dialog="feedingDialog = $event"
        @message="onFeedingMessage"
      />

      <div class="lists">
        <div class="panel">
          <div class="panel-title">{{ t('production.terminal.wip') }} ({{ wip.length }})</div>
          <el-table :data="wip" size="large" height="100%" :empty-text="t('production.terminal.noWip')">
            <el-table-column prop="code" :label="t('production.terminal.unit')" min-width="160" />
            <el-table-column prop="batchCode" :label="t('production.terminal.batch')" min-width="120" />
            <el-table-column :label="t('production.terminal.inTime')" width="110">
              <template #default="{ row }">{{ time(row.inTime) }}</template>
            </el-table-column>
            <el-table-column width="96">
              <template #default="{ row }">
                <el-button size="small" :disabled="badgeMode" @click="outFromWip(row.code)">
                  {{ t('production.terminal.out') }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>
        <div class="panel">
          <div class="panel-title">{{ t('production.terminal.recent') }}</div>
          <el-table :data="passes" size="large" height="100%" :empty-text="t('production.terminal.noPasses')">
            <el-table-column prop="unitCode" :label="t('production.terminal.unit')" min-width="160" />
            <el-table-column :label="t('production.terminal.inTime')" width="110">
              <template #default="{ row }">{{ time(row.inTime) }}</template>
            </el-table-column>
            <el-table-column :label="t('production.terminal.result')" width="120">
              <template #default="{ row }">
                <el-tag v-if="row.result" :type="row.result === 'OK' ? 'success' : 'danger'" disable-transitions>
                  {{ row.result }}{{ row.ngCode ? ` ${row.ngCode}` : '' }}
                </el-tag>
                <span v-else class="muted">{{ t('production.terminal.inProcess') }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="operatorName" :label="t('production.terminal.operator')" min-width="100" />
          </el-table>
        </div>
      </div>

      <ResultDialog v-model="resultDialog" :unit-code="resultUnit" :operation="context.operation" @submit="onResult" />
      <TerminalActivateDialog v-if="equipment" v-model="activateDialog" :equipment="equipment" @activated="load" />
      <el-dialog v-model="ngChooser" :title="t('production.terminal.chooseNg')" width="640px">
        <div class="ng-codes">
          <el-button
            v-for="n in context.operation.ngCodes"
            :key="n.code"
            size="large"
            class="ng-code"
            @click="armNg(n.code)"
          >
            {{ n.code }} {{ n.names[locale] ?? n.names['zh-CN'] ?? '' }}
          </el-button>
          <el-empty v-if="context.operation.ngCodes.length === 0" :description="t('production.terminal.noNgCodes')" />
        </div>
      </el-dialog>
    </template>
  </div>
</template>

<style scoped>
.terminal {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-height: 100vh;
  padding: 20px 24px;
  box-sizing: border-box;
  background: var(--wm-surface-tint);
}
.muted {
  color: var(--el-text-color-secondary);
}
.warn {
  color: var(--el-color-warning-dark-2, #b88230);
}
.picker {
  max-width: 720px;
  margin: 48px auto;
  width: 100%;
}
.picker h1 {
  margin: 0 0 8px;
  font-size: 28px;
}
.station-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 12px;
  margin-top: 16px;
}
.station {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 16px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 12px;
  background: var(--el-bg-color, #fff);
  text-align: start;
  cursor: pointer;
  font-size: 15px;
}
.station:hover {
  border-color: var(--el-color-primary);
}
.station strong {
  font-size: 20px;
}
.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 16px;
  flex-wrap: wrap;
}
.station-code {
  font-size: 32px;
  font-weight: 600;
}
.cards {
  display: grid;
  grid-template-columns: 1.4fr 1fr 1fr;
  gap: 16px;
}
.card {
  display: flex;
  flex-direction: column;
  min-width: 0;
  gap: 6px;
  padding: 16px;
  border-radius: 12px;
  background: var(--el-bg-color, #fff);
  border: 1px solid var(--el-border-color-lighter);
}
.label {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}
.value {
  font-size: 18px;
  font-weight: 500;
}
.batch {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.batch-code {
  font-size: 20px;
  font-weight: 600;
  color: var(--el-color-primary);
}
.actions {
  display: flex;
  gap: 8px;
}
.numbers {
  display: flex;
  gap: 24px;
}
.numbers div {
  display: flex;
  flex-direction: column;
}
.numbers b {
  font-size: 28px;
}
.numbers .ok b {
  color: var(--el-color-success);
}
.numbers .ng b {
  color: var(--el-color-danger);
}
.controls {
  display: flex;
  gap: 16px;
  align-items: center;
  flex-wrap: wrap;
}
.scan :deep(.el-input__wrapper) {
  height: 72px;
  font-size: 28px;
  border-radius: 12px;
}
.scan.badge :deep(.el-input__wrapper) {
  box-shadow: 0 0 0 2px var(--el-color-warning) inset;
}
.banner {
  padding: 16px 20px;
  border-radius: 12px;
  color: #fff;
}
.banner.ok {
  background: var(--el-color-success);
}
.banner.partial {
  background: var(--el-color-warning);
}
.banner.rejected {
  background: var(--el-color-danger);
}
.banner-title {
  font-size: 24px;
  font-weight: 600;
}
.banner-line {
  font-size: 20px;
  margin-top: 4px;
}
.lists {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
  flex: 1;
  min-height: 280px;
}
.panel {
  display: flex;
  flex-direction: column;
  padding: 12px;
  border-radius: 12px;
  background: var(--el-bg-color, #fff);
  border: 1px solid var(--el-border-color-lighter);
  min-height: 0;
  min-width: 0;
}
.panel-title {
  font-weight: 600;
  margin-bottom: 8px;
}
.ng-codes {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.ng-code {
  margin: 0;
  min-width: 160px;
  height: 56px;
  font-size: 16px;
}
@media (max-width: 900px) {
  .cards,
  .lists {
    grid-template-columns: 1fr;
  }
}
</style>
