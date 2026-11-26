<script setup lang="ts">
// 新建 / 编辑批次（手动分批）。草稿可以改编号、数量；已下达只能改日期和备注。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { batchApi, type BatchView } from '@/api/planning'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{
  batch: BatchView | null
  /** 新建时：属于哪个订单，或哪个不属于订单的工单 */
  orderId?: string | null
  workOrderId?: string | null
  unit?: string | null
}>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()
const { t } = useI18n()

const isEdit = computed(() => props.batch !== null)
const locked = computed(() => props.batch !== null && props.batch.status !== 'DRAFT')
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const form = reactive({
  code: '',
  quantity: null as number | null,
  planStart: null as string | null,
  planEnd: null as string | null,
  remark: '',
})

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const b = props.batch
  Object.assign(form, {
    code: b?.code ?? '',
    quantity: b ? Number(b.quantity) : null,
    planStart: b?.planStart ?? null,
    planEnd: b?.planEnd ?? null,
    remark: b?.remark ?? '',
  })
})

async function save() {
  saving.value = true
  errors.value = {}
  const body = {
    orderId: props.batch?.orderId ?? props.orderId ?? undefined,
    workOrderId: props.batch ? undefined : (props.workOrderId ?? undefined),
    code: form.code || undefined,
    quantity: form.quantity as number,
    planStart: form.planStart ?? undefined,
    planEnd: form.planEnd ?? undefined,
    remark: form.remark || undefined,
    version: props.batch?.version,
  }
  try {
    if (props.batch) await batchApi.update(props.batch.id, body)
    else await batchApi.create(body)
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
  <el-dialog
    v-model="visible"
    :title="isEdit ? t('planning.batch.editTitle') : t('planning.batch.createTitle')"
    width="520px"
  >
    <el-alert v-if="locked" class="hint-alert" type="info" :closable="false" :title="t('planning.batch.releasedEditHint')" />
    <el-form label-width="100px" @submit.prevent="save">
      <el-form-item :label="t('planning.field.code')" :error="errors.code">
        <el-input v-model="form.code" :disabled="locked" maxlength="64" :placeholder="t('planning.codeHint')" />
      </el-form-item>
      <el-form-item :label="t('planning.field.quantity')" required :error="errors.quantity">
        <el-input-number
          v-model="form.quantity"
          :disabled="locked"
          :min="0"
          :precision="3"
          :controls="false"
          :value-on-clear="null"
          style="width: 200px"
          data-test="quantity"
        />
        <span class="unit">{{ batch?.unit ?? unit ?? '' }}</span>
        <div class="hint">{{ t('planning.batch.quantityHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('planning.field.planStart')">
        <el-date-picker v-model="form.planStart" type="date" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item :label="t('planning.field.planEnd')">
        <el-date-picker v-model="form.planEnd" type="date" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item :label="t('planning.field.remark')">
        <el-input v-model="form.remark" type="textarea" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="save" @click="save">{{ t('common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.unit {
  margin-inline-start: 8px;
  color: var(--el-text-color-secondary);
}
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.hint-alert {
  margin-block-end: 16px;
}
</style>
