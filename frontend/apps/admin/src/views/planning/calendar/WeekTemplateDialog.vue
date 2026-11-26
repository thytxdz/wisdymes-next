<script setup lang="ts">
// 周模板：周几开哪些班次（勾上的生产）。只记不生产的格子，新加的班次默认每天都生产。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { calendarApi, type CalendarShift } from '@/api/calendar'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ canEdit: boolean }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()
const { t } = useI18n()

const shifts = ref<CalendarShift[]>([])
/** key = 周几:班次 ID，值为 true 表示生产 */
const working = ref<Record<string, boolean>>({})
const saving = ref(false)
const DAYS = [1, 2, 3, 4, 5, 6, 7]

watch(visible, async (open) => {
  if (!open) return
  try {
    const template = await calendarApi.weekTemplate()
    shifts.value = template.shifts
    const next: Record<string, boolean> = {}
    for (const d of DAYS) for (const s of template.shifts) next[`${d}:${s.id}`] = true
    for (const off of template.offs) next[`${off.weekday}:${off.shiftId}`] = false
    working.value = next
  } catch (error) {
    showError(error)
  }
})

async function save() {
  saving.value = true
  try {
    const offs = Object.entries(working.value)
      .filter(([, on]) => !on)
      .map(([key]) => {
        const [weekday, shiftId] = key.split(':')
        return { weekday: Number(weekday), shiftId: shiftId ?? '' }
      })
    await calendarApi.saveWeekTemplate(offs)
    showSuccess(t('common.saved'))
    visible.value = false
    emit('saved')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('calendar.weekTemplate')" width="640px">
    <p class="hint">{{ t('calendar.weekTemplateHint') }}</p>
    <table class="matrix">
      <thead>
        <tr>
          <th />
          <th v-for="d in DAYS" :key="d">{{ t(`calendar.weekday.w${d}`) }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="s in shifts" :key="s.id">
          <th>
            <span class="dot" :style="{ background: s.color ?? 'var(--el-color-primary)' }" />{{ s.name }}
          </th>
          <td v-for="d in DAYS" :key="d">
            <el-checkbox v-model="working[`${d}:${s.id}`]" :disabled="!props.canEdit" />
          </td>
        </tr>
      </tbody>
    </table>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button v-if="props.canEdit" type="primary" :loading="saving" data-test="save-template" @click="save">{{ t('common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint {
  color: var(--el-text-color-secondary);
}
.matrix {
  inline-size: 100%;
  border-collapse: collapse;
}
.matrix th,
.matrix td {
  border: 1px solid var(--el-border-color-lighter);
  padding: 6px;
  text-align: center;
}
.matrix tbody th {
  text-align: start;
  white-space: nowrap;
}
.dot {
  display: inline-block;
  inline-size: 8px;
  block-size: 8px;
  border-radius: 50%;
  margin-inline-end: 6px;
}
</style>
