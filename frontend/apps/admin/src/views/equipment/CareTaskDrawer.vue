<script setup lang="ts">
// 检查任务详情（2026-11-26）：待执行的逐项填写结果（数值项按上下限实时判定）；待确认的确认或退回；
// 待执行的可以取消（跳过本次）；不合格且没报修的可以转报修。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessageBox } from 'element-plus'
import { careTaskApi, type CareTaskDetail, type CareTaskLine, type Judgement } from '@/api/equipmentOps'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import { TASK_STATUS_TAG, judge, limitText, type LineInput } from './eqModel'

const props = defineProps<{ modelValue: boolean; taskId: string | null }>()
const emit = defineEmits<{ 'update:modelValue': [boolean]; changed: [] }>()
const { t, d } = useI18n()
const session = useSessionStore()
const canExecute = session.can('equipment.careTask.execute')
const canConfirm = session.can('equipment.careTask.confirm')
const canCancel = session.can('equipment.careTask.cancel')

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const detail = ref<CareTaskDetail | null>(null)
const inputs = reactive<Record<string, LineInput & { remark?: string }>>({})
const remark = ref<string>()
const reportRepair = ref(true)
const loading = ref(false)
const saving = ref(false)

const task = computed(() => detail.value?.task ?? null)
const editable = computed(() => canExecute && task.value?.status === 'OPEN')
const failedCount = computed(
  () => detail.value?.lines.filter((l) => live(l) === 'FAIL').length ?? 0,
)

watch(
  () => [props.modelValue, props.taskId] as const,
  ([open, id]) => {
    if (open && id) load(id)
  },
)

async function load(id: string) {
  loading.value = true
  try {
    apply(await careTaskApi.get(id))
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function apply(value: CareTaskDetail) {
  detail.value = value
  for (const key of Object.keys(inputs)) delete inputs[key]
  for (const l of value.lines) {
    inputs[l.id] = { valueNumber: l.valueNumber, valueCheck: l.valueCheck, remark: l.remark ?? undefined }
  }
  remark.value = value.task.remark ?? undefined
}

/** 一行的输入（没有就先建一个） */
function inp(id: string): LineInput & { remark?: string } {
  return (inputs[id] ??= {})
}

/** 待执行时按填写的值实时判定，其他状态显示保存的判定 */
function live(line: CareTaskLine): Judgement | null {
  if (!editable.value) return line.judgement
  return judge(line, inputs[line.id] ?? {})
}

async function run(action: () => Promise<CareTaskDetail>) {
  saving.value = true
  try {
    apply(await action())
    showSuccess(t('common.saved'))
    emit('changed')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

function execute() {
  const x = task.value
  if (!x || !detail.value) return
  const lines = detail.value.lines.map((l) => ({
    lineId: l.id,
    valueNumber: l.valueType === 'NUMBER' ? (inputs[l.id]?.valueNumber ?? undefined) : undefined,
    valueCheck: l.valueType === 'CHECK' ? (inputs[l.id]?.valueCheck ?? undefined) : undefined,
    remark: inputs[l.id]?.remark,
  }))
  run(() => careTaskApi.execute(x.id, { version: x.version, lines, remark: remark.value, reportRepair: reportRepair.value }))
}

function approve() {
  const x = task.value
  if (x) run(() => careTaskApi.confirm(x.id, x.version, true))
}

async function ask(title: string): Promise<string | null> {
  try {
    const r = await ElMessageBox.prompt(title, t('common.confirmTitle'), { inputPattern: /\S/, inputErrorMessage: title })
    return r.value
  } catch {
    return null
  }
}

async function reject() {
  const x = task.value
  const note = x && (await ask(t('eqops.task.rejectReason')))
  if (x && note) run(() => careTaskApi.confirm(x.id, x.version, false, note))
}

async function cancel() {
  const x = task.value
  const reason = x && (await ask(t('eqops.task.cancelReason')))
  if (x && reason) run(() => careTaskApi.cancel(x.id, x.version, reason))
}

function toRepair() {
  const x = task.value
  if (x) run(() => careTaskApi.repair(x.id, x.version))
}
</script>

<template>
  <el-drawer v-model="visible" :title="task ? t('eqops.task.drawerTitle', { code: task.code }) : ''" size="70%">
    <div v-if="task" v-loading="loading">
      <el-descriptions :column="3" border size="small" class="block">
        <el-descriptions-item :label="t('eqops.task.asset')">{{ task.assetCode }} {{ task.assetName ?? '' }}</el-descriptions-item>
        <el-descriptions-item :label="t('eqops.task.dueDate')">
          {{ task.dueDate }} <span v-if="task.shiftCode">{{ task.shiftCode }}</span>
          <el-tag v-if="task.overdue" type="danger" size="small">{{ t('eqops.task.overdue') }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item :label="t('eqops.task.status')">
          <el-tag :type="TASK_STATUS_TAG[task.status]">{{ t(`eqops.task.statusName.${task.status}`) }}</el-tag>
          <el-tag v-if="task.result" :type="task.result === 'PASS' ? 'success' : 'danger'" class="block">
            {{ t(`eqops.task.resultName.${task.result}`) }}
          </el-tag>
        </el-descriptions-item>
        <el-descriptions-item :label="t('eqops.task.plans')" :span="3">
          <span v-for="p in detail?.plans ?? []" :key="p.planId" class="plan">
            {{ p.planCode }} {{ p.planName ?? '' }}<span v-if="p.levelLabel">（{{ p.levelLabel }}）</span>
            <span class="muted">{{ p.dueDate }}</span>
          </span>
        </el-descriptions-item>
        <el-descriptions-item v-if="task.executedBy" :label="t('eqops.task.executedBy')">
          {{ task.executedBy }} {{ task.executedAt ? d(new Date(task.executedAt), 'long') : '' }}
        </el-descriptions-item>
        <el-descriptions-item v-if="task.confirmedBy" :label="t('eqops.task.confirmedBy')">
          {{ task.confirmedBy }} {{ task.confirmedAt ? d(new Date(task.confirmedAt), 'long') : '' }}
        </el-descriptions-item>
        <el-descriptions-item v-if="task.confirmRemark" :label="t('eqops.task.confirmRemark')">{{ task.confirmRemark }}</el-descriptions-item>
        <el-descriptions-item v-if="task.cancelReason" :label="t('eqops.task.cancelReasonLabel')">{{ task.cancelReason }}</el-descriptions-item>
        <el-descriptions-item v-if="task.repairOrderCode" :label="t('eqops.task.repairOrder')">{{ task.repairOrderCode }}</el-descriptions-item>
      </el-descriptions>

      <el-table :data="detail?.lines ?? []" border size="small">
        <el-table-column type="index" width="45" />
        <el-table-column :label="t('eqops.plan.item.name')" prop="name" min-width="130" />
        <el-table-column :label="t('eqops.plan.item.method')" prop="method" min-width="100" show-overflow-tooltip />
        <el-table-column :label="t('eqops.plan.item.standard')" prop="standard" min-width="140" show-overflow-tooltip />
        <el-table-column :label="t('eqops.task.limits')" width="120">
          <template #default="{ row }">{{ limitText(row) }}</template>
        </el-table-column>
        <el-table-column :label="t('eqops.task.value')" width="210">
          <template #default="{ row }">
            <template v-if="row.valueType === 'CHECK'">
              <el-radio-group v-model="inp(row.id).valueCheck" :disabled="!editable" size="small">
                <el-radio-button :value="true">{{ t('eqops.task.pass') }}</el-radio-button>
                <el-radio-button :value="false">{{ t('eqops.task.fail') }}</el-radio-button>
              </el-radio-group>
            </template>
            <el-input-number
              v-else
              v-model="inp(row.id).valueNumber"
              :disabled="!editable"
              :controls="false"
              size="small"
              class="wide"
            />
          </template>
        </el-table-column>
        <el-table-column :label="t('eqops.task.judgement')" width="90">
          <template #default="{ row }">
            <el-tag v-if="live(row)" :type="live(row) === 'PASS' ? 'success' : 'danger'" size="small">
              {{ t(`eqops.task.resultName.${live(row)}`) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column :label="t('eqops.task.lineRemark')" min-width="130">
          <template #default="{ row }">
            <el-input v-if="editable" v-model="inp(row.id).remark" size="small" maxlength="500" />
            <span v-else>{{ row.remark ?? '' }}</span>
          </template>
        </el-table-column>
      </el-table>

      <el-form v-if="editable" label-width="140px" class="block" style="margin-top: 12px">
        <el-form-item :label="t('eqops.common.remark')">
          <el-input v-model="remark" maxlength="500" />
        </el-form-item>
        <el-form-item v-if="failedCount > 0" :label="t('eqops.task.reportRepair')">
          <el-switch v-model="reportRepair" />
        </el-form-item>
      </el-form>

      <div class="toolbar" style="margin-top: 12px">
        <span class="grow" />
        <el-button v-if="canCancel && task.status === 'OPEN'" :loading="saving" data-test="cancel" @click="cancel">
          {{ t('eqops.task.cancel') }}
        </el-button>
        <el-button v-if="editable" type="primary" :loading="saving" data-test="execute" @click="execute">
          {{ t('eqops.task.execute') }}
        </el-button>
        <template v-if="canConfirm && task.status === 'PENDING_CONFIRM'">
          <el-button type="warning" :loading="saving" data-test="reject" @click="reject">{{ t('eqops.task.reject') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="approve" @click="approve">{{ t('eqops.task.confirm') }}</el-button>
        </template>
        <el-button
          v-if="canExecute && task.result === 'FAIL' && !task.repairOrderId && task.status !== 'OPEN' && task.status !== 'CANCELLED'"
          type="danger"
          :loading="saving"
          data-test="to-repair"
          @click="toRepair"
        >
          {{ t('eqops.task.toRepair') }}
        </el-button>
      </div>
    </div>
  </el-drawer>
</template>

<style scoped src="./eq.css"></style>
<style scoped>
.plan {
  margin-inline-end: 16px;
}
</style>
