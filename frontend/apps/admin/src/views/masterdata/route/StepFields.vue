<script setup lang="ts">
// 一个步骤的属性，分三组：
// - 时间：安全流转时间（这一步出站后多久内必须投入下一道）、最短/最长加工时长（烘烤、静置用）、标准节拍（模组、PACK 用）；
// - 单位折算：在制品主单位；折算成本工艺段半成品、折算成最终成品的单位和系数（1 个在制品主单位 = 多少个）；
// - 质量：标准合格率、工序复投次数（NG 以后返工再投）。
// 流程图的属性面板和表格视图的展开行共用。时间都按小时填。
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import type { UnitOption } from '@/api/route'
import { uomLabel } from '@/api/uom'
import { type EditStep, stepError } from './routeModel'

const props = defineProps<{ step: EditStep; units: UnitOption[]; readonly: boolean }>()
const { t } = useI18n()

/** 启用的单位，加上这一步已经选了、但现在停用或草稿的单位（不然下拉框里显示成编码） */
const choices = computed(() => {
  const used = new Set([props.step.wipUnit, props.step.semiUnit, props.step.finishedUnit])
  return props.units.filter((u) => u.status === 'ACTIVE' || used.has(u.code))
})
const error = computed(() => stepError(props.step))
const factorHint = (unit: string | null) =>
  props.step.wipUnit && unit ? t('route.factorHint', { wip: props.step.wipUnit, unit }) : ''

/** 清掉单位时一起清掉系数，免得留下一个没有单位的系数 */
function clearFactor(kind: 'semi' | 'finished', unit: string | null) {
  if (unit) return
  if (kind === 'semi') props.step.semiFactor = null
  else props.step.finishedFactor = null
}
</script>

<template>
  <el-form label-width="112px" size="small" :disabled="readonly" class="step-fields">
    <div class="group">{{ t('route.stepGroup.time') }}</div>
    <el-form-item :label="t('route.field.safeTransfer')">
      <el-input-number v-model="step.safeTransferHours" :min="0" :max="8760" :precision="2" :value-on-clear="null" controls-position="right" data-test="safe-transfer" />
      <span class="unit">h</span>
      <div class="hint">{{ t('route.transferHint') }}</div>
    </el-form-item>
    <el-form-item :label="t('route.field.minProcess')">
      <el-input-number v-model="step.minProcessHours" :min="0" :max="8760" :precision="2" :value-on-clear="null" controls-position="right" />
      <span class="unit">h</span>
    </el-form-item>
    <el-form-item :label="t('route.field.maxProcess')">
      <el-input-number v-model="step.maxProcessHours" :min="0" :max="8760" :precision="2" :value-on-clear="null" controls-position="right" />
      <span class="unit">h</span>
      <div class="hint">{{ t('route.processHint') }}</div>
    </el-form-item>
    <el-form-item :label="t('route.field.cycle')">
      <el-input-number v-model="step.cycleSeconds" :min="0" :precision="3" :value-on-clear="null" controls-position="right" />
      <span class="unit">s</span>
      <div class="hint">{{ t('route.cycleHint') }}</div>
    </el-form-item>

    <div class="group">{{ t('route.stepGroup.unit') }}</div>
    <el-form-item :label="t('route.field.wipUnit')" required>
      <el-select v-model="step.wipUnit" filterable clearable :value-on-clear="null" class="unit-select" data-test="wip-unit">
        <el-option v-for="u in choices" :key="u.code" :value="u.code" :label="uomLabel(u)" />
      </el-select>
    </el-form-item>
    <el-form-item :label="t('route.field.semiUnit')">
      <el-select
        v-model="step.semiUnit"
        filterable
        clearable
        :value-on-clear="null"
        class="unit-select"
        @change="clearFactor('semi', $event)"
      >
        <el-option v-for="u in choices" :key="u.code" :value="u.code" :label="uomLabel(u)" />
      </el-select>
    </el-form-item>
    <el-form-item :label="t('route.field.semiFactor')">
      <el-input-number v-model="step.semiFactor" :min="0" :precision="6" :value-on-clear="null" :disabled="!step.semiUnit" controls-position="right" />
      <span class="unit">{{ factorHint(step.semiUnit) }}</span>
      <div class="hint">{{ t('route.semiHint') }}</div>
    </el-form-item>
    <el-form-item :label="t('route.field.finishedUnit')">
      <el-select
        v-model="step.finishedUnit"
        filterable
        clearable
        :value-on-clear="null"
        class="unit-select"
        @change="clearFactor('finished', $event)"
      >
        <el-option v-for="u in choices" :key="u.code" :value="u.code" :label="uomLabel(u)" />
      </el-select>
    </el-form-item>
    <el-form-item :label="t('route.field.finishedFactor')">
      <el-input-number v-model="step.finishedFactor" :min="0" :precision="6" :value-on-clear="null" :disabled="!step.finishedUnit" controls-position="right" />
      <span class="unit">{{ factorHint(step.finishedUnit) }}</span>
      <div class="hint">{{ t('route.finishedHint') }}</div>
    </el-form-item>

    <div class="group">{{ t('route.stepGroup.quality') }}</div>
    <el-form-item :label="t('route.field.yield')">
      <el-input-number v-model="step.yieldPercent" :min="0" :max="100" :precision="2" :value-on-clear="null" controls-position="right" />
      <span class="unit">%</span>
    </el-form-item>
    <el-form-item :label="t('route.field.refeeds')">
      <el-input-number v-model="step.maxRefeeds" :min="0" :max="99" :precision="0" :value-on-clear="null" controls-position="right" />
      <div class="hint">{{ t('route.refeedsHint') }}</div>
    </el-form-item>
    <el-form-item :label="t('route.field.remark')">
      <el-input v-model="step.remark" type="textarea" maxlength="500" />
    </el-form-item>
    <div v-if="error" class="error" data-test="step-error">{{ t(error) }}</div>
  </el-form>
</template>

<style scoped>
.unit {
  margin-inline-start: 6px;
  color: var(--el-text-color-secondary);
}
.hint {
  width: 100%;
  margin-block-start: 2px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
.group {
  margin: 4px 0 8px;
  padding-block-end: 4px;
  border-block-end: 1px solid var(--el-border-color-lighter);
  color: var(--el-text-color-regular);
  font-size: 13px;
  font-weight: 600;
}
.unit-select {
  width: 180px;
}
.error {
  margin-inline-start: 112px;
  color: var(--el-color-danger);
  font-size: 12px;
}
</style>
