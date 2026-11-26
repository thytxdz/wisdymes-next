<script setup lang="ts">
// 新建 / 编辑生产计划：期间 + 产品和数量。计划只用来汇总订单下了多少，可以随时调整。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { planApi, type PlanView, type ProductRef } from '@/api/planning'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import ProductSelect from '../common/ProductSelect.vue'

const props = defineProps<{ plan: PlanView | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()
const { t } = useI18n()

interface Row {
  productId: string | null
  product: ProductRef | null
  quantity: number | null
  remark: string
}

const isEdit = computed(() => props.plan !== null)
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const form = reactive({ code: '', name: '', startDate: null as string | null, endDate: null as string | null, remark: '' })
const items = ref<Row[]>([])

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const p = props.plan
  Object.assign(form, {
    code: p?.code ?? '',
    name: p?.name ?? '',
    startDate: p?.startDate ?? null,
    endDate: p?.endDate ?? null,
    remark: p?.remark ?? '',
  })
  items.value = (p?.items ?? []).map((i) => ({
    productId: i.productId,
    product: { id: i.productId, code: i.productCode ?? '', name: i.productName, spec: null, unit: i.unit },
    quantity: Number(i.quantity),
    remark: i.remark ?? '',
  }))
  if (!items.value.length) items.value.push({ productId: null, product: null, quantity: null, remark: '' })
})

async function save() {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code,
    name: form.name,
    startDate: form.startDate as string,
    endDate: form.endDate as string,
    remark: form.remark || undefined,
    items: items.value
      .filter((i) => i.productId)
      .map((i) => ({ productId: i.productId as string, quantity: i.quantity as number, remark: i.remark || undefined })),
    version: props.plan?.version,
  }
  try {
    if (props.plan) await planApi.update(props.plan.id, body)
    else await planApi.create(body)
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
  <el-dialog v-model="visible" :title="isEdit ? t('planning.plan.editTitle') : t('planning.plan.createTitle')" width="760px">
    <el-alert class="hint-alert" type="info" :closable="false" :title="t('planning.plan.hint')" />
    <el-form label-width="100px" @submit.prevent="save">
      <el-form-item :label="t('planning.plan.code')" required :error="errors.code">
        <el-input v-model="form.code" maxlength="64" data-test="code" />
      </el-form-item>
      <el-form-item :label="t('planning.plan.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" data-test="name" />
      </el-form-item>
      <el-form-item :label="t('planning.plan.period')" required>
        <el-date-picker v-model="form.startDate" type="date" value-format="YYYY-MM-DD" />
        <span class="sep">~</span>
        <el-date-picker v-model="form.endDate" type="date" value-format="YYYY-MM-DD" />
      </el-form-item>
      <el-form-item :label="t('planning.plan.items')">
        <div class="items">
          <div v-for="(row, i) in items" :key="i" class="item">
            <div class="product"><ProductSelect v-model="row.productId" :initial="row.product" @picked="(p) => (row.product = p)" /></div>
            <el-input-number v-model="row.quantity" :min="0" :precision="3" :controls="false" :value-on-clear="null" style="width: 150px" />
            <span class="unit">{{ row.product?.unit ?? '' }}</span>
            <el-button link type="danger" @click="items.splice(i, 1)">{{ t('common.delete') }}</el-button>
          </div>
          <el-button link type="primary" @click="items.push({ productId: null, product: null, quantity: null, remark: '' })">
            {{ t('planning.plan.addItem') }}
          </el-button>
        </div>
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
.sep {
  margin-inline: 8px;
}
.items {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  inline-size: 100%;
}
.item {
  display: flex;
  align-items: center;
  gap: 8px;
  inline-size: 100%;
}
.product {
  flex: 1;
}
.unit {
  min-inline-size: 36px;
  color: var(--el-text-color-secondary);
}
</style>
