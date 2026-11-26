<script setup lang="ts">
// 停线时段：某个时间段整线停下来（保养、盘点……），全厂或指定产线。只用来算计划时间、归类计划停机，不拦截生产。
import { reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { calendarApi, type DowntimeView, type LineOption } from '@/api/calendar'
import { dictApi } from '@/api/dict'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ downtime: DowntimeView | null; lines: LineOption[]; day?: string | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()
const { t } = useI18n()

/** 停线原因是业务字典，客户可以自己加 */
const REASON = 'masterdata.downtimeReason'
const reasons = ref<{ value: string; label: string }[]>([])
const saving = ref(false)
const form = reactive({
  startAt: null as string | null,
  endAt: null as string | null,
  allLines: true,
  lineIds: [] as string[],
  reason: 'MAINTENANCE',
  remark: '',
})

watch(visible, (open) => {
  if (!open) return
  dictApi
    .options(REASON)
    .then((o) => (reasons.value = o))
    .catch(showError)
  const d = props.downtime
  const day = props.day ?? new Date().toISOString().slice(0, 10)
  Object.assign(form, {
    startAt: d?.startAt ?? `${day}T08:00:00`,
    endAt: d?.endAt ?? `${day}T12:00:00`,
    allLines: d?.allLines ?? true,
    lineIds: d?.lines.map((l) => l.id) ?? [],
    reason: d?.reason ?? 'MAINTENANCE',
    remark: d?.remark ?? '',
  })
})

async function save() {
  saving.value = true
  const body = {
    // 工厂时区的当地时间，原样发给后端（不按浏览器所在时区换算）
    startAt: form.startAt as string,
    endAt: form.endAt as string,
    allLines: form.allLines,
    lineIds: form.allLines ? [] : form.lineIds,
    reason: form.reason,
    remark: form.remark || undefined,
    version: props.downtime?.version,
  }
  try {
    if (props.downtime) await calendarApi.updateDowntime(props.downtime.id, body)
    else await calendarApi.createDowntime(body)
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
  <el-dialog v-model="visible" :title="downtime ? t('calendar.downtimeEdit') : t('calendar.downtimeCreate')" width="560px">
    <p class="hint">{{ t('calendar.downtimeHint') }}</p>
    <el-form label-width="90px" @submit.prevent="save">
      <el-form-item :label="t('calendar.downtimeStart')" required>
        <el-date-picker v-model="form.startAt" type="datetime" format="YYYY-MM-DD HH:mm" value-format="YYYY-MM-DDTHH:mm:ss" />
      </el-form-item>
      <el-form-item :label="t('calendar.downtimeEnd')" required>
        <el-date-picker v-model="form.endAt" type="datetime" format="YYYY-MM-DD HH:mm" value-format="YYYY-MM-DDTHH:mm:ss" />
      </el-form-item>
      <el-form-item :label="t('calendar.downtimeScope')">
        <el-radio-group v-model="form.allLines">
          <el-radio :value="true">{{ t('calendar.allLines') }}</el-radio>
          <el-radio :value="false">{{ t('calendar.someLines') }}</el-radio>
        </el-radio-group>
        <el-select v-if="!form.allLines" v-model="form.lineIds" multiple filterable style="width: 100%; margin-block-start: 6px">
          <el-option v-for="l in lines" :key="l.id" :value="l.id" :label="`${l.code} ${l.name}`" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('calendar.reason')" required>
        <el-select v-model="form.reason" style="width: 220px" data-test="reason">
          <el-option v-for="o in reasons" :key="o.value" :value="o.value" :label="o.label" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('calendar.remark')">
        <el-input v-model="form.remark" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="save-downtime" @click="save">{{ t('common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint {
  color: var(--el-text-color-secondary);
  margin-block-start: 0;
}
</style>
