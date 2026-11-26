<script setup lang="ts">
// 维修工单详情（2026-11-26）：按状态显示能做的动作——接单、委外、委外返回、维修完成、确认通过 / 不通过、取消；
// 下面是时间轴。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessageBox } from 'element-plus'
import { repairApi, type RepairDetail } from '@/api/equipmentOps'
import { dictApi } from '@/api/dict'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import { REPAIR_STATUS_TAG } from './eqModel'

const props = defineProps<{ modelValue: boolean; orderId: string | null }>()
const emit = defineEmits<{ 'update:modelValue': [boolean]; changed: [] }>()
const { t, d } = useI18n()
const session = useSessionStore()
const canHandle = session.can('equipment.repair.handle')
const canConfirm = session.can('equipment.repair.confirm')
const canCancel = session.can('equipment.repair.cancel')

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const detail = ref<RepairDetail | null>(null)
const loading = ref(false)
const saving = ref(false)
const causes = ref<{ value: string; label: string }[]>([])
type Panel = 'outsource' | 'finish' | null
const panel = ref<Panel>(null)
const outsourceForm = reactive<{ vendor: string; expectedReturn?: string; note?: string }>({ vendor: '' })
const finishForm = reactive<{ causeCode: string; cause?: string; solution: string }>({ causeCode: '', solution: '' })

const order = computed(() => detail.value?.order ?? null)

watch(
  () => [props.modelValue, props.orderId] as const,
  async ([open, id]) => {
    if (!open || !id) return
    panel.value = null
    loading.value = true
    try {
      detail.value = await repairApi.get(id)
      if (causes.value.length === 0) causes.value = await dictApi.options('equipment.faultCause')
    } catch (error) {
      showError(error)
    } finally {
      loading.value = false
    }
  },
)

async function run(action: () => Promise<RepairDetail>) {
  saving.value = true
  try {
    detail.value = await action()
    panel.value = null
    showSuccess(t('common.saved'))
    emit('changed')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

async function ask(title: string): Promise<string | null> {
  try {
    const r = await ElMessageBox.prompt(title, t('common.confirmTitle'), { inputPattern: /\S/, inputErrorMessage: title })
    return r.value
  } catch {
    return null
  }
}

function accept() {
  const o = order.value
  if (o) run(() => repairApi.accept(o.id, o.version))
}

function outsource() {
  const o = order.value
  if (o) run(() => repairApi.outsource(o.id, { version: o.version, ...outsourceForm }))
}

function returnBack() {
  const o = order.value
  if (o) run(() => repairApi.returnBack(o.id, o.version))
}

function finish() {
  const o = order.value
  if (o) run(() => repairApi.finish(o.id, { version: o.version, ...finishForm }))
}

function approve() {
  const o = order.value
  if (o) run(() => repairApi.confirm(o.id, o.version, true))
}

async function reject() {
  const o = order.value
  const note = o && (await ask(t('eqops.repair.note')))
  if (o && note) run(() => repairApi.confirm(o.id, o.version, false, note))
}

async function cancel() {
  const o = order.value
  const reason = o && (await ask(t('eqops.common.reason')))
  if (o && reason) run(() => repairApi.cancel(o.id, o.version, reason))
}

function openPanel(p: Panel) {
  panel.value = p
  Object.assign(outsourceForm, { vendor: order.value?.vendor ?? '', expectedReturn: undefined, note: undefined })
  Object.assign(finishForm, { causeCode: order.value?.causeCode ?? '', cause: order.value?.cause ?? undefined, solution: '' })
}

const minutes = (n: string | number | null) => (n === null ? '' : t('eqops.common.minutes', { n }))
</script>

<template>
  <el-drawer v-model="visible" :title="order ? t('eqops.repair.drawerTitle', { code: order.code }) : ''" size="60%">
    <div v-if="order" v-loading="loading">
      <el-descriptions :column="2" border size="small" class="block">
        <el-descriptions-item :label="t('eqops.repair.status')">
          <el-tag :type="REPAIR_STATUS_TAG[order.status]">{{ t(`eqops.repair.statusName.${order.status}`) }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item :label="t('eqops.repair.asset')">
          {{ t(`eqops.assetType.${order.assetType}`) }} {{ order.assetCode }} {{ order.assetName ?? '' }}
        </el-descriptions-item>
        <el-descriptions-item :label="t('eqops.repair.title')" :span="2">{{ order.title }}</el-descriptions-item>
        <el-descriptions-item v-if="order.description" :label="t('eqops.repair.description')" :span="2">{{ order.description }}</el-descriptions-item>
        <el-descriptions-item :label="t('eqops.repair.stopped')">{{ order.stopped ? t('common.yes') : t('common.no') }}</el-descriptions-item>
        <el-descriptions-item :label="t('eqops.repair.urgency')">{{ t(`eqops.repair.urgencyName.${order.urgency}`) }}</el-descriptions-item>
        <el-descriptions-item :label="t('eqops.repair.source')">{{ t(`eqops.repair.sourceName.${order.source}`) }}</el-descriptions-item>
        <el-descriptions-item :label="t('eqops.repair.reportedBy')">{{ order.reportedBy }} {{ d(new Date(order.reportedAt), 'long') }}</el-descriptions-item>
        <el-descriptions-item v-if="order.acceptedBy" :label="t('eqops.repair.acceptedBy')">{{ order.acceptedBy }}</el-descriptions-item>
        <el-descriptions-item v-if="order.responseMinutes !== null" :label="t('eqops.repair.responseMinutes')">{{ minutes(order.responseMinutes) }}</el-descriptions-item>
        <el-descriptions-item v-if="order.repairMinutes !== null" :label="t('eqops.repair.repairMinutes')">{{ minutes(order.repairMinutes) }}</el-descriptions-item>
        <el-descriptions-item v-if="order.vendor" :label="t('eqops.repair.vendor')">{{ order.vendor }} {{ order.expectedReturn ?? '' }}</el-descriptions-item>
        <el-descriptions-item v-if="order.causeLabel" :label="t('eqops.repair.cause')">{{ order.causeLabel }} {{ order.cause ?? '' }}</el-descriptions-item>
        <el-descriptions-item v-if="order.solution" :label="t('eqops.repair.solution')" :span="2">{{ order.solution }}</el-descriptions-item>
        <el-descriptions-item v-if="order.cancelReason" :label="t('eqops.common.reason')" :span="2">{{ order.cancelReason }}</el-descriptions-item>
      </el-descriptions>

      <div class="toolbar">
        <span class="grow" />
        <el-button v-if="canCancel && order.status === 'REPORTED'" :loading="saving" data-test="cancel" @click="cancel">{{ t('eqops.repair.cancel') }}</el-button>
        <el-button v-if="canHandle && order.status === 'REPORTED'" type="primary" :loading="saving" data-test="accept" @click="accept">{{ t('eqops.repair.accept') }}</el-button>
        <template v-if="canHandle && order.status === 'IN_REPAIR'">
          <el-button :loading="saving" data-test="outsource" @click="openPanel('outsource')">{{ t('eqops.repair.outsource') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="finish" @click="openPanel('finish')">{{ t('eqops.repair.finish') }}</el-button>
        </template>
        <el-button v-if="canHandle && order.status === 'OUTSOURCED'" type="primary" :loading="saving" data-test="return" @click="returnBack">{{ t('eqops.repair.returnBack') }}</el-button>
        <template v-if="canConfirm && order.status === 'PENDING_CONFIRM'">
          <el-button type="warning" :loading="saving" data-test="reject" @click="reject">{{ t('eqops.repair.reject') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="approve" @click="approve">{{ t('eqops.repair.confirm') }}</el-button>
        </template>
      </div>

      <el-form v-if="panel === 'outsource'" label-width="110px" class="block">
        <el-form-item :label="t('eqops.repair.vendor')" required>
          <el-input v-model="outsourceForm.vendor" maxlength="200" />
        </el-form-item>
        <el-form-item :label="t('eqops.repair.expectedReturn')">
          <el-date-picker v-model="outsourceForm.expectedReturn" type="date" value-format="YYYY-MM-DD" />
        </el-form-item>
        <el-form-item :label="t('eqops.repair.note')">
          <el-input v-model="outsourceForm.note" maxlength="1000" />
        </el-form-item>
        <el-form-item>
          <el-button @click="panel = null">{{ t('common.cancel') }}</el-button>
          <el-button type="primary" :loading="saving" @click="outsource">{{ t('common.confirm') }}</el-button>
        </el-form-item>
      </el-form>
      <el-form v-if="panel === 'finish'" label-width="110px" class="block">
        <el-form-item :label="t('eqops.repair.cause')" required>
          <el-select v-model="finishForm.causeCode" class="mid" data-test="cause">
            <el-option v-for="c in causes" :key="c.value" :value="c.value" :label="c.label" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('eqops.repair.causeDetail')">
          <el-input v-model="finishForm.cause" type="textarea" maxlength="1000" />
        </el-form-item>
        <el-form-item :label="t('eqops.repair.solution')" required>
          <el-input v-model="finishForm.solution" type="textarea" maxlength="1000" data-test="solution" />
        </el-form-item>
        <el-form-item>
          <el-button @click="panel = null">{{ t('common.cancel') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="finish-submit" @click="finish">{{ t('common.confirm') }}</el-button>
        </el-form-item>
      </el-form>

      <div class="section-title">{{ t('eqops.repair.timeline') }}</div>
      <el-timeline>
        <el-timeline-item v-for="l in detail?.logs ?? []" :key="l.id" :timestamp="`${d(new Date(l.occurredAt), 'long')} ${l.actor}`">
          <strong>{{ t(`eqops.repair.action.${l.action}`) }}</strong>
          <span class="muted"> → {{ t(`eqops.repair.statusName.${l.toStatus}`) }}</span>
          <div v-if="l.note">{{ l.note }}</div>
        </el-timeline-item>
      </el-timeline>
    </div>
  </el-drawer>
</template>

<style scoped src="./eq.css"></style>
