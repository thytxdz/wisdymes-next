<script setup lang="ts">
// 新建 / 编辑不属于订单的工单（ERP 直接下发工单、又不带上级订单号时手工补录）。
// 订单下的工单由订单下达时自动拆出来，这里只能改计划日期和备注。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { orderApi, workOrderApi, type ProductRef, type RouteOption, type WorkOrderView } from '@/api/planning'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import ProductSelect from '../common/ProductSelect.vue'

const props = defineProps<{ workOrder: WorkOrderView | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [wo: WorkOrderView] }>()
const { t, locale } = useI18n()

const isEdit = computed(() => props.workOrder !== null)
const locked = computed(() => props.workOrder !== null && (props.workOrder.status !== 'DRAFT' || props.workOrder.orderId !== null))
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const product = ref<ProductRef | null>(null)
const routes = ref<RouteOption[]>([])
const form = reactive({
  code: '',
  materialId: null as string | null,
  quantity: null as number | null,
  routeId: null as string | null,
  planStart: null as string | null,
  planEnd: null as string | null,
  remark: '',
})

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const w = props.workOrder
  product.value = w?.material ?? null
  Object.assign(form, {
    code: w?.code ?? '',
    materialId: w?.material.id ?? null,
    quantity: w ? Number(w.quantity) : null,
    routeId: null,
    planStart: w?.planStart ?? null,
    planEnd: w?.planEnd ?? null,
    remark: w?.remark ?? '',
  })
})

watch(
  () => form.materialId,
  async (id) => {
    routes.value = []
    if (!id) return
    try {
      routes.value = await orderApi.routes(id)
    } catch (error) {
      showError(error)
    }
  },
)

function routeLabel(r: RouteOption) {
  const n = r.names as Record<string, string>
  return `${r.revision} ${n[locale.value] ?? n['zh-CN'] ?? ''}`
}

async function save() {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code || undefined,
    materialId: form.materialId as string,
    quantity: form.quantity as number,
    routeId: form.routeId ?? undefined,
    planStart: form.planStart ?? undefined,
    planEnd: form.planEnd ?? undefined,
    remark: form.remark || undefined,
    version: props.workOrder?.version,
  }
  try {
    const saved = props.workOrder ? await workOrderApi.update(props.workOrder.id, body) : await workOrderApi.create(body)
    showSuccess(t('common.saved'))
    visible.value = false
    emit('saved', saved)
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="isEdit ? t('planning.workOrder.editTitle') : t('planning.workOrder.createTitle')" width="620px">
    <el-alert v-if="!isEdit" class="hint-alert" type="info" :closable="false" :title="t('planning.workOrder.standaloneHint')" />
    <el-form label-width="100px" @submit.prevent="save">
      <el-form-item :label="t('planning.field.code')" :error="errors.code">
        <el-input v-model="form.code" :disabled="locked" maxlength="64" :placeholder="t('planning.codeHint')" />
      </el-form-item>
      <el-form-item :label="t('planning.field.product')" required>
        <ProductSelect v-model="form.materialId" :initial="workOrder?.material" :disabled="locked" @picked="(p) => (product = p)" />
      </el-form-item>
      <el-form-item :label="t('planning.field.quantity')" required :error="errors.quantity">
        <el-input-number v-model="form.quantity" :disabled="locked" :min="0" :precision="3" :controls="false" :value-on-clear="null" style="width: 200px" />
        <span class="unit">{{ product?.unit ?? '' }}</span>
      </el-form-item>
      <el-form-item v-if="!locked" :label="t('planning.field.route')">
        <el-select v-model="form.routeId" clearable :placeholder="t('planning.workOrder.routeDefault')" style="width: 100%">
          <el-option v-for="r in routes" :key="r.id" :value="r.id" :label="routeLabel(r)" />
        </el-select>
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
.hint-alert {
  margin-block-end: 16px;
}
.unit {
  margin-inline-start: 8px;
  color: var(--el-text-color-secondary);
}
</style>
