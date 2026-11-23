<script setup lang="ts">
// 班组新建、编辑弹窗（2026-11-22 决策）：班组 = 工序组合 + 固定班次（例如匀涂白班），可以再限定产线。
// - 班次用按钮选（带班次颜色），工序按工段分组、可以搜索；产线不选 = 所有产线；
// - 编辑时显示今天在这个班组的人（按排班规则算出来的），去"轮班排班"里调整。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { type OperationRef, type TeamFormOptions, type TeamView, hhmm, teamApi } from '@/api/workforce'
import { uomName } from '@/api/uom'
import { codeEditable } from '@/components/status/dataStatus'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ team: TeamView | null; options: TeamFormOptions }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const isEdit = computed(() => props.team !== null)
const isDraft = computed(() => codeEditable(props.team?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const form = reactive({
  code: '',
  name: '',
  shiftId: null as string | null,
  operationIds: [] as string[],
  lineIds: [] as string[],
  leaderId: null as string | null,
  remark: '',
})

/** 能选的班次：启用的 + 已经选了的（可能后来停用了） */
const shiftChoices = computed(() => props.options.shifts.filter((s) => s.enabled || s.id === props.team?.shiftId))
/** 工序按工段分组 */
const operationGroups = computed(() => {
  const groups = new Map<string, OperationRef[]>()
  for (const op of props.options.operations) {
    if (op.status === 'INACTIVE' && !form.operationIds.includes(op.id)) continue
    const key = op.areaName ?? t('team.noArea')
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key)!.push(op)
  }
  return [...groups.entries()]
})

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const x = props.team
  Object.assign(form, {
    code: x?.code ?? '',
    name: x?.name ?? '',
    shiftId: x?.shiftId ?? null,
    operationIds: x?.operations.map((o) => o.id) ?? [],
    lineIds: x?.lines.map((l) => l.id) ?? [],
    leaderId: x?.leaderId ?? null,
    remark: x?.remark ?? '',
  })
})

/** 名称没填时，按工段 + 班次给个建议，例如"匀涂白班" */
function suggestName() {
  if (form.name.trim()) return
  const shift = props.options.shifts.find((s) => s.id === form.shiftId)
  const first = props.options.operations.find((o) => o.id === form.operationIds[0])
  if (shift && first) form.name = `${first.areaName ?? uomName(first.names, first.code)}${shift.name}`
}

const statusSuffix = (status: string) => (status === 'ACTIVE' ? '' : `（${t(`status.${status}`)}）`)

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code.trim(),
    name: form.name.trim() || null,
    shiftId: form.shiftId,
    operationIds: form.operationIds,
    lineIds: form.lineIds,
    leaderId: form.leaderId,
    remark: form.remark.trim() || null,
  }
  try {
    const x = props.team
    if (x) await teamApi.update(x.id, { ...body, ext: x.ext, version: x.version })
    else await teamApi.create({ ...body, ext: {}, activate })
    showSuccess(t('common.saved'))
    visible.value = false
    emit('saved')
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="isEdit ? t('team.editTitle') : t('team.createTitle')" width="680px" top="6vh">
    <el-alert v-if="!isEdit" class="hint-block" type="info" :closable="false" :title="t('team.formHint')" />
    <el-form label-width="96px" @submit.prevent="save()">
      <el-form-item :label="t('team.field.code')" required :error="errors.code">
        <el-input v-model="form.code" :disabled="!isDraft" maxlength="32" data-test="team-code" />
      </el-form-item>
      <el-form-item :label="t('team.field.shift')" required :error="errors.shiftId">
        <el-radio-group v-model="form.shiftId" data-test="team-shift" @change="suggestName">
          <el-radio-button v-for="s in shiftChoices" :key="s.id" :value="s.id">
            <i class="dot" :style="{ background: s.color ?? '#8A96A3' }" />
            {{ s.name }} <span class="sub">{{ hhmm(s.startTime) }}–{{ hhmm(s.endTime) }}</span>
          </el-radio-button>
        </el-radio-group>
        <div v-if="shiftChoices.length === 0" class="sub">{{ t('team.noShift') }}</div>
      </el-form-item>
      <el-form-item :label="t('team.field.operations')" required :error="errors.operationIds">
        <el-select
          v-model="form.operationIds"
          multiple
          filterable
          style="width: 100%"
          data-test="team-operations"
          @change="suggestName"
        >
          <el-option-group v-for="[area, ops] in operationGroups" :key="area" :label="area">
            <el-option v-for="o in ops" :key="o.id" :value="o.id" :label="`${uomName(o.names, o.code)}（${o.code}）${statusSuffix(o.status)}`" />
          </el-option-group>
        </el-select>
      </el-form-item>
      <el-form-item :label="t('team.field.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="100" :placeholder="t('team.namePlaceholder')" data-test="team-name" />
      </el-form-item>
      <el-form-item :label="t('team.field.lines')">
        <el-select v-model="form.lineIds" multiple filterable clearable :placeholder="t('team.allLines')" style="width: 100%">
          <el-option v-for="l in options.lines" :key="l.id" :value="l.id" :label="`${l.name ?? l.code}（${l.code}）${statusSuffix(l.status)}`" />
        </el-select>
        <div class="sub">{{ t('team.linesHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('team.field.leader')">
        <el-select v-model="form.leaderId" filterable clearable :value-on-clear="null" style="width: 100%">
          <el-option v-for="e in options.employees" :key="e.id" :value="e.id" :label="`${e.name}（${e.employeeNo}）`" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('team.field.remark')">
        <el-input v-model="form.remark" maxlength="500" />
      </el-form-item>
      <el-form-item v-if="team" :label="t('team.todayMembers')">
        <div class="members">
          <el-tag v-for="m in team.members" :key="m.id" size="small" type="info">{{ m.name }}（{{ m.employeeNo }}）</el-tag>
          <span v-if="team.members.length === 0" class="sub">{{ t('team.noMembers') }}</span>
        </div>
        <div class="sub">{{ t('team.membersHint') }}</div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button v-if="!isEdit" :loading="saving" data-test="save-draft" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="save-team" @click="save(!isEdit)">
        {{ isEdit ? t('common.save') : t('common.saveAndActivate') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint-block {
  margin-block-end: 12px;
}
.dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  margin-inline-end: 4px;
  border-radius: 50%;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.members {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}
</style>
