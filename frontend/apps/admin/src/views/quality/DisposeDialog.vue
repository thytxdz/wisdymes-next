<script setup lang="ts">
// 处置弹窗（2026-11-26）：选中的在制品（或物料批次）用同一种方式处置，提交即生效。
// 在制品能用的方式取交集；返工要选回到哪道工序（按第一个在制品的流程列出，后端逐个校验）。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  dispositionApi,
  type DispositionAction,
  type DispositionDetail,
  type DispositionTargetType,
  type DispositionUnit,
  type HoldItem,
  type ReworkTarget,
} from '@/api/quality'
import { dictApi } from '@/api/dict'
import { showError, showSuccess } from '@/utils/feedback'
import { commonActions, needsReason } from './qualityModel'

const props = defineProps<{
  modelValue: boolean
  targetType: DispositionTargetType
  units: DispositionUnit[]
  lots: HoldItem[]
  holdId?: string | null
}>()
const emit = defineEmits<{ 'update:modelValue': [boolean]; done: [DispositionDetail] }>()
const { t } = useI18n()

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const reasons = ref<{ value: string; label: string }[]>([])
const targets = ref<ReworkTarget[]>([])
const saving = ref(false)
const form = reactive<{ action: DispositionAction | null; targetOperationId?: string; reasonCode?: string; remark?: string }>({
  action: null,
})

const count = computed(() => (props.targetType === 'UNIT' ? props.units.length : props.lots.length))
const actions = computed<DispositionAction[]>(() =>
  props.targetType === 'UNIT' ? commonActions(props.units) : ['CONCESSION', 'SCRAP'],
)
const actionLabel = (a: DispositionAction) =>
  props.targetType === 'UNIT' ? t(`quality.disposition.actionName.${a}`) : t(`quality.disposition.lotActionName.${a}`)

watch(visible, async (open) => {
  if (!open) return
  Object.assign(form, { action: actions.value[0] ?? null, targetOperationId: undefined, reasonCode: undefined, remark: undefined })
  targets.value = []
  try {
    reasons.value = await dictApi.options('quality.dispositionReason')
    const first = props.units[0]
    if (props.targetType === 'UNIT' && first) {
      targets.value = await dispositionApi.reworkTargets(first.code)
    }
  } catch (error) {
    showError(error)
  }
})

const refeedText = (r: ReworkTarget) =>
  r.maxRefeeds === null
    ? t('quality.disposition.refeedsUnlimited', { n: r.refeeds })
    : t('quality.disposition.refeeds', { n: r.refeeds, max: r.maxRefeeds })

async function submit() {
  if (!form.action) return
  saving.value = true
  try {
    const result = await dispositionApi.create({
      targetType: props.targetType,
      action: form.action,
      unitCodes: props.targetType === 'UNIT' ? props.units.map((u) => u.code) : [],
      lotIds: props.targetType === 'MATERIAL_LOT' ? props.lots.map((l) => l.targetId) : [],
      targetOperationId: form.action === 'REWORK' ? form.targetOperationId : undefined,
      reasonCode: form.reasonCode,
      remark: form.remark,
      holdId: props.holdId ?? undefined,
    })
    showSuccess(t('quality.disposition.done', { code: result.disposition.code }))
    visible.value = false
    emit('done', result)
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog
    v-model="visible"
    :title="t('quality.disposition.disposeTitle', { n: count, target: t(`quality.targetType.${targetType}`) })"
    width="600px"
  >
    <el-alert v-if="actions.length === 0" type="warning" :closable="false" :title="t('quality.disposition.noCommonAction')" />
    <el-form v-else label-width="110px">
      <el-form-item :label="t('quality.disposition.action')" required>
        <el-radio-group v-model="form.action" data-test="action">
          <el-radio v-for="a in actions" :key="a" :value="a">{{ actionLabel(a) }}</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item v-if="form.action === 'REWORK'" :label="t('quality.disposition.reworkTo')" required>
        <el-select v-model="form.targetOperationId" class="wide" data-test="rework-to">
          <el-option v-for="r in targets" :key="r.operationId" :value="r.operationId" :label="r.operationCode">
            <span>{{ r.operationCode }}</span>
            <el-tag v-if="r.current" size="small" class="gap">{{ t('quality.disposition.currentStep') }}</el-tag>
            <span class="muted gap">{{ refeedText(r) }}</span>
          </el-option>
        </el-select>
        <div class="muted">{{ t('quality.disposition.reworkHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('quality.disposition.reason')" :required="needsReason(form.action)">
        <el-select v-model="form.reasonCode" clearable class="wide" data-test="reason">
          <el-option v-for="r in reasons" :key="r.value" :value="r.value" :label="r.label" />
        </el-select>
        <div class="muted">{{ t('quality.disposition.reasonHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('quality.common.remark')">
        <el-input v-model="form.remark" type="textarea" :rows="2" maxlength="1000" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :disabled="!form.action" :loading="saving" data-test="submit" @click="submit">
        {{ t('common.confirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped src="./quality.css"></style>
<style scoped>
.gap {
  margin-inline-start: 8px;
}
</style>
