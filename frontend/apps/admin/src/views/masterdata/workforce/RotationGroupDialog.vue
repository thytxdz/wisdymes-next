<script setup lang="ts">
// 轮换组新建、编辑（2026-11-22 决策）：一批人按同一个循环在班组之间轮换。
// - 循环的每一步是一天或一周，每一步选一个班组或"休息"，点按钮就加一步；
// - 常用写法一键生成：一周白一周夜、做二休二、白二夜二休四（四班两倒）；
// - 下面预览接下来几周每天在哪个班组，填完马上能看出对不对。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { type CycleUnit, type RosterRow, type RotationGroupView, type TeamChip, rosterApi } from '@/api/workforce'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import { addDays, mondayOf, stepIndex, todayString } from './workforceModel'

const props = defineProps<{
  group: RotationGroupView | null
  teams: TeamChip[]
  /** 在职人员（排班表的行），用来选成员；显示已经在别的轮换组里的 */
  people: RosterRow[]
}>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const form = reactive({
  code: '',
  name: '',
  cycleUnit: 'WEEK' as CycleUnit,
  startDate: '',
  steps: [] as (string | null)[],
  memberIds: [] as string[],
  remark: '',
})
const presetDay = ref<string | null>(null)
const presetNight = ref<string | null>(null)

const teamOf = (id: string | null) => props.teams.find((x) => x.id === id)
const label = (id: string | null) => (id === null ? t('roster.rest') : (teamOf(id)?.name ?? teamOf(id)?.code ?? '?'))
const color = (id: string | null) => (id === null ? 'transparent' : (teamOf(id)?.shiftColor ?? '#8A96A3'))
/** 成员选项：已经在别的轮换组里的标出来 */
const memberChoices = computed(() =>
  props.people.map((p) => ({
    id: p.employeeId,
    label: `${p.name}（${p.employeeNo}）`,
    other: p.rotationGroupId && p.rotationGroupId !== props.group?.id ? p.rotationGroupName : null,
  })),
)

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const g = props.group
  Object.assign(form, {
    code: g?.code ?? '',
    name: g?.name ?? '',
    cycleUnit: g?.cycleUnit ?? 'WEEK',
    startDate: g?.startDate ?? mondayOf(todayString()),
    steps: g?.steps.map((s) => s.teamId) ?? [],
    memberIds: g?.members.map((m) => m.id) ?? [],
    remark: g?.remark ?? '',
  })
  // 预设里的"白班 / 夜班"默认取两个不同班次的班组
  const byShift = new Map<string, string>()
  for (const tm of props.teams) if (tm.shiftId && !byShift.has(tm.shiftId)) byShift.set(tm.shiftId, tm.id)
  // 编辑时优先用循环里已有的班组
  const used = [...new Set(form.steps.filter((x): x is string => x !== null))]
  const firstTwo = used.length > 0 ? used : [...byShift.values()]
  presetDay.value = firstTwo[0] ?? null
  presetNight.value = firstTwo[1] ?? null
})

/** 常用的循环：一周白一周夜；做二休二；白二夜二休四（四班两倒） */
function preset(kind: 'weekly' | 'twoOn' | 'fourCrew') {
  const d = presetDay.value
  const n = presetNight.value
  if (kind === 'weekly') {
    form.cycleUnit = 'WEEK'
    form.steps = [d, n]
  } else if (kind === 'twoOn') {
    form.cycleUnit = 'DAY'
    form.steps = [d, d, null, null]
  } else {
    form.cycleUnit = 'DAY'
    form.steps = [d, d, n, n, null, null, null, null]
  }
}

/** 预览：从开始日期（或本周一）起 4 周 */
const previewStart = computed(() => {
  const today = mondayOf(todayString())
  return form.startDate && form.startDate > today ? form.startDate : today
})
const preview = computed(() =>
  Array.from({ length: 28 }, (_, i) => {
    const day = addDays(previewStart.value, i)
    const index = form.startDate ? stepIndex(form.startDate, form.cycleUnit, form.steps.length, day) : null
    return { day, teamId: index === null ? undefined : form.steps[index]! }
  }),
)

async function save() {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code.trim(),
    name: form.name.trim(),
    cycleUnit: form.cycleUnit,
    startDate: form.startDate,
    steps: form.steps,
    memberIds: form.memberIds,
    remark: form.remark.trim() || null,
  }
  try {
    const g = props.group
    if (g) await rosterApi.updateGroup(g.id, { ...body, version: g.version })
    else await rosterApi.createGroup(body)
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

const weekday = (day: string) => t(`roster.weekday.${new Date(`${day}T00:00:00Z`).getUTCDay()}`)
</script>

<template>
  <el-dialog v-model="visible" :title="group ? t('roster.editGroup') : t('roster.createGroup')" width="860px" top="4vh">
    <el-form label-width="96px" @submit.prevent>
      <div class="two">
        <el-form-item :label="t('roster.field.name')" required :error="errors.name">
          <el-input v-model="form.name" maxlength="100" :placeholder="t('roster.namePlaceholder')" data-test="group-name" />
        </el-form-item>
        <el-form-item :label="t('roster.field.code')" required :error="errors.code">
          <el-input v-model="form.code" maxlength="32" data-test="group-code" />
        </el-form-item>
        <el-form-item :label="t('roster.field.unit')">
          <el-radio-group v-model="form.cycleUnit">
            <el-radio-button value="DAY">{{ t('roster.unit.DAY') }}</el-radio-button>
            <el-radio-button value="WEEK">{{ t('roster.unit.WEEK') }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="t('roster.field.startDate')" required>
          <el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" :clearable="false" />
        </el-form-item>
      </div>
      <el-form-item :label="t('roster.field.steps')" required>
        <div class="steps">
          <div v-for="(s, i) in form.steps" :key="i" class="step" :class="{ rest: s === null }" :style="{ borderColor: color(s) }">
            <span class="step-no">{{ t(form.cycleUnit === 'WEEK' ? 'roster.weekNo' : 'roster.dayNo', { n: i + 1 }) }}</span>
            <span><i class="dot" :style="{ background: color(s) }" />{{ label(s) }}</span>
            <el-button link size="small" @click="form.steps.splice(i, 1)">✕</el-button>
          </div>
          <el-dropdown trigger="click" @command="(id: string) => form.steps.push(id === '__rest' ? null : id)">
            <el-button size="small" data-test="add-step">+ {{ t('roster.addStep') }}</el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item v-for="tm in teams" :key="tm.id" :command="tm.id">
                  <i class="dot" :style="{ background: tm.shiftColor ?? '#8A96A3' }" />{{ tm.name ?? tm.code }}
                </el-dropdown-item>
                <el-dropdown-item command="__rest" divided>{{ t('roster.rest') }}</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
        <div class="presets">
          <span class="sub">{{ t('roster.presetHint') }}</span>
          <el-select v-model="presetDay" size="small" style="width: 130px" :placeholder="t('roster.presetDay')">
            <el-option v-for="tm in teams" :key="tm.id" :value="tm.id" :label="tm.name ?? tm.code" />
          </el-select>
          <el-select v-model="presetNight" size="small" clearable style="width: 130px" :placeholder="t('roster.presetNight')">
            <el-option v-for="tm in teams" :key="tm.id" :value="tm.id" :label="tm.name ?? tm.code" />
          </el-select>
          <el-button size="small" :disabled="!presetDay || !presetNight" @click="preset('weekly')">{{ t('roster.preset.weekly') }}</el-button>
          <el-button size="small" :disabled="!presetDay" @click="preset('twoOn')">{{ t('roster.preset.twoOn') }}</el-button>
          <el-button size="small" :disabled="!presetDay || !presetNight" @click="preset('fourCrew')">{{ t('roster.preset.fourCrew') }}</el-button>
        </div>
      </el-form-item>
      <el-form-item :label="t('roster.preview')">
        <div class="preview">
          <div v-for="p in preview" :key="p.day" class="pday" :title="p.day">
            <span class="pdate">{{ p.day.slice(5) }} {{ weekday(p.day) }}</span>
            <span v-if="p.teamId === undefined" class="sub">—</span>
            <span v-else class="pteam" :style="{ background: p.teamId ? color(p.teamId) : 'var(--el-fill-color)' }">{{ label(p.teamId) }}</span>
          </div>
        </div>
      </el-form-item>
      <el-form-item :label="t('roster.field.members')">
        <el-select v-model="form.memberIds" multiple filterable collapse-tags collapse-tags-tooltip :max-collapse-tags="12" style="width: 100%" data-test="group-members">
          <el-option v-for="m in memberChoices" :key="m.id" :value="m.id" :label="m.label" :disabled="!!m.other">
            {{ m.label }} <span v-if="m.other" class="sub">（{{ t('roster.inOtherGroup', { name: m.other }) }}）</span>
          </el-option>
        </el-select>
        <div class="sub">{{ t('roster.membersHint', { n: form.memberIds.length }) }}</div>
      </el-form-item>
      <el-form-item :label="t('roster.field.remark')">
        <el-input v-model="form.remark" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" :disabled="form.steps.length === 0" data-test="save-group" @click="save">{{ t('common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.two {
  display: grid;
  grid-template-columns: 1fr 1fr;
  column-gap: 12px;
}
.steps {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
}
.step {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 2px 4px 2px 8px;
  border: 1px solid;
  border-radius: 4px;
  font-size: 12px;
}
.step.rest {
  border-style: dashed;
  border-color: var(--el-border-color) !important;
}
.step-no {
  color: var(--el-text-color-secondary);
}
.presets {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  margin-block-start: 8px;
}
.presets :deep(.el-button + .el-button) {
  margin-inline-start: 0;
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
.preview {
  display: grid;
  grid-template-columns: repeat(7, 1fr);
  gap: 4px;
  width: 100%;
}
.pday {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 2px 4px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  font-size: 11px;
}
.pdate {
  color: var(--el-text-color-secondary);
}
.pteam {
  overflow: hidden;
  padding: 0 4px;
  border-radius: 3px;
  color: #fff;
  white-space: nowrap;
  text-overflow: ellipsis;
}
</style>
