<script setup lang="ts">
// 化成分容配方的工步。各类型能填的：静置填时间；恒流充放电填电流 + 截止电压 / 时间 / 容量；
// 恒压充电填电压 + 截止电流 / 时间 / 容量；恒流恒压充电填电流、电压 + 截止电流 / 时间 / 容量。
// 换类型时清掉用不到的字段。"取容量"标出分容时读容量的工步（只能一个，必须是恒流放电）。
// 工步在化成柜厂家系统里维护时，这里可以不填工步，只在表头填"设备配方号"。
import { useI18n } from 'vue-i18n'
import { FORMATION_STEP_TYPES, type FormationStep } from '@/api/process'
import { type FormationField, clearFormation, formationComplete, formationFields, newFormationStep } from './processModel'

defineProps<{ readonly: boolean }>()
const steps = defineModel<FormationStep[]>('steps', { required: true })
const { t } = useI18n()

const FIELDS: { key: FormationField; unit: string }[] = [
  { key: 'currentA', unit: 'A' },
  { key: 'voltageV', unit: 'V' },
  { key: 'durationMin', unit: 'min' },
  { key: 'cutoffVoltageV', unit: 'V' },
  { key: 'cutoffCurrentA', unit: 'A' },
  { key: 'cutoffCapacityAh', unit: 'Ah' },
]

/** 取容量只能有一个：勾了这个就取消别的 */
function capacityChanged(row: FormationStep) {
  if (row.capacityStep) steps.value.forEach((s) => s !== row && (s.capacityStep = false))
}

function move(index: number, delta: number) {
  const to = index + delta
  if (to < 0 || to >= steps.value.length) return
  const copy = [...steps.value]
  const [x] = copy.splice(index, 1)
  copy.splice(to, 0, x!)
  steps.value = copy
}
</script>

<template>
  <div class="hint">{{ t('recipe.formation.hint') }}</div>
  <el-table :data="steps" border size="small" :empty-text="t('recipe.noSteps')" data-test="formation-steps">
    <el-table-column :label="t('recipe.stepNo')" width="52" align="center">
      <template #default="{ $index }">{{ $index + 1 }}</template>
    </el-table-column>
    <el-table-column :label="t('recipe.formation.stepType')" width="140">
      <template #default="{ row }">
        <el-select v-model="row.stepType" size="small" :disabled="readonly" class="cell" data-test="step-type" @change="clearFormation(row)">
          <el-option v-for="s in FORMATION_STEP_TYPES" :key="s" :value="s" :label="t(`recipe.stepType.${s}`)" />
        </el-select>
        <div v-if="!formationComplete(row)" class="warn">{{ t('recipe.incompleteStep') }}</div>
      </template>
    </el-table-column>
    <el-table-column v-for="f in FIELDS" :key="f.key" :label="`${t(`recipe.formation.${f.key}`)} (${f.unit})`" min-width="100">
      <template #default="{ row }">
        <el-input-number
          v-if="formationFields(row.stepType).has(f.key)"
          v-model="row[f.key]"
          :min="0"
          :value-on-clear="null"
          :controls="false"
          size="small"
          :disabled="readonly"
          class="cell"
        />
        <span v-else class="sub">—</span>
      </template>
    </el-table-column>
    <el-table-column :label="`${t('recipe.formation.temperatureC')} (℃)`" min-width="90">
      <template #default="{ row }">
        <el-input-number v-model="row.temperatureC" :value-on-clear="null" :controls="false" size="small" :disabled="readonly" class="cell" />
      </template>
    </el-table-column>
    <el-table-column :label="t('recipe.formation.capacityStep')" width="80" align="center">
      <template #default="{ row }">
        <el-checkbox v-if="row.stepType === 'CC_DISCHARGE'" v-model="row.capacityStep" :disabled="readonly" @change="capacityChanged(row)" />
        <span v-else class="sub">—</span>
      </template>
    </el-table-column>
    <el-table-column :label="t('process.field.remark')" min-width="120">
      <template #default="{ row }">
        <el-input v-model="row.remark" maxlength="500" size="small" :disabled="readonly" class="cell" />
      </template>
    </el-table-column>
    <el-table-column v-if="!readonly" :label="t('common.actions')" width="110" fixed="right">
      <template #default="{ $index }">
        <el-button link size="small" @click="move($index, -1)">↑</el-button>
        <el-button link size="small" @click="move($index, 1)">↓</el-button>
        <el-button link type="danger" size="small" @click="steps = steps.filter((_, i) => i !== $index)">{{ t('common.delete') }}</el-button>
      </template>
    </el-table-column>
  </el-table>
  <el-button v-if="!readonly" size="small" class="add" data-test="add-formation-step" @click="steps = [...steps, newFormationStep()]">
    {{ t('recipe.addStep') }}
  </el-button>
</template>

<style scoped>
.hint,
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.hint {
  margin-block-end: 6px;
}
.cell {
  width: 100%;
}
.warn {
  color: var(--el-color-warning);
  font-size: 12px;
}
.add {
  margin-block: 8px;
}
</style>
