<script setup lang="ts">
// 选产品（启用的、类型是产品的物料）：输入编码或名称远程查找。
import { onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { orderApi, type ProductRef } from '@/api/planning'
import { showError } from '@/utils/feedback'

// anyMaterial 为真时查所有启用的物料（裂变选新物料用），否则只查产品
const props = defineProps<{ initial?: ProductRef | null; disabled?: boolean; anyMaterial?: boolean }>()
const model = defineModel<string | null>({ required: true })
const emit = defineEmits<{ picked: [product: ProductRef | null] }>()
const { t } = useI18n()

const options = ref<ProductRef[]>([])
const loading = ref(false)

async function search(keyword: string) {
  loading.value = true
  try {
    const found = props.anyMaterial
      ? await orderApi.materials(keyword || undefined)
      : await orderApi.products(keyword || undefined)
    const current = props.initial && !found.some((p) => p.id === props.initial?.id) ? [props.initial] : []
    options.value = [...current, ...found]
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function label(p: ProductRef) {
  return `${p.code}  ${p.name ?? ''}${p.spec ? `（${p.spec}）` : ''}`
}

watch(model, (id) => emit('picked', options.value.find((p) => p.id === id) ?? null))
onMounted(() => search(''))
</script>

<template>
  <el-select
    v-model="model"
    filterable
    remote
    clearable
    :remote-method="search"
    :loading="loading"
    :disabled="disabled"
    :placeholder="t('planning.productPlaceholder')"
    style="width: 100%"
    data-test="product"
  >
    <el-option v-for="p in options" :key="p.id" :value="p.id" :label="label(p)" />
  </el-select>
</template>
