<script setup lang="ts">
// 新建 / 编辑生产订单。草稿可以改全部；下达后只能改计划日期、所属计划和备注（要改产品、数量请先撤回）。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { orderApi, planApi, type OrderView, type PlanOption, type ProductRef } from '@/api/planning'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import ProductSelect from '../common/ProductSelect.vue'

const props = defineProps<{ order: OrderView | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [order: OrderView] }>()
const { t } = useI18n()

const isEdit = computed(() => props.order !== null)
const locked = computed(() => props.order !== null && props.order.status !== 'DRAFT')
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const plans = ref<PlanOption[]>([])
const product = ref<ProductRef | null>(null)
const form = reactive({
  code: '',
  planId: null as string | null,
  productId: null as string | null,
  quantity: null as number | null,
  planStart: null as string | null,
  planEnd: null as string | null,
  remark: '',
})

watch(visible, async (open) => {
  if (!open) return
  errors.value = {}
  const o = props.order
  product.value = o?.product ?? null
  Object.assign(form, {
    code: o?.code ?? '',
    planId: o?.planId ?? null,
    productId: o?.product.id ?? null,
    quantity: o ? Number(o.quantity) : null,
    planStart: o?.planStart ?? null,
    planEnd: o?.planEnd ?? null,
    remark: o?.remark ?? '',
  })
  try {
    plans.value = await planApi.options()
  } catch {
    plans.value = []
  }
})

async function save() {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code || undefined,
    planId: form.planId ?? undefined,
    productId: form.productId as string,
    quantity: form.quantity as number,
    planStart: form.planStart ?? undefined,
    planEnd: form.planEnd ?? undefined,
    remark: form.remark || undefined,
    version: props.order?.version,
  }
  try {
    const saved = props.order ? await orderApi.update(props.order.id, body) : await orderApi.create(body)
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
  <el-dialog v-model="visible" :title="isEdit ? t('planning.order.editTitle') : t('planning.order.createTitle')" width="620px">
    <el-alert v-if="locked" class="hint-alert" type="info" :closable="false" :title="t('planning.order.releasedEditHint')" />
    <el-form label-width="100px" @submit.prevent="save">
      <el-form-item :label="t('planning.field.code')" :error="errors.code">
        <el-input v-model="form.code" :disabled="locked" maxlength="64" :placeholder="t('planning.codeHint')" data-test="code" />
      </el-form-item>
      <el-form-item :label="t('planning.field.product')" required :error="errors.productId">
        <ProductSelect v-model="form.productId" :initial="order?.product" :disabled="locked" @picked="(p) => (product = p)" />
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
        <span class="unit">{{ product?.unit ?? '' }}</span>
      </el-form-item>
      <el-form-item :label="t('planning.field.planStart')" :error="errors.planStart">
        <el-date-picker v-model="form.planStart" type="date" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item :label="t('planning.field.planEnd')">
        <el-date-picker v-model="form.planEnd" type="date" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item :label="t('planning.field.plan')">
        <el-select v-model="form.planId" clearable filterable style="width: 100%">
          <el-option v-for="p in plans" :key="p.id" :value="p.id" :label="`${p.code} ${p.name}`" />
        </el-select>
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
