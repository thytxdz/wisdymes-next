<script setup lang="ts">
// 领料收料 · 单据列表（2026-11-26）：选线边库（记在这台设备上），列出已提交、等收料的领料单和补料单。
import { onMounted, ref, watch } from 'vue'
import { showFailToast } from 'vant'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { ApiError } from '@/api/http'
import { receiveApi, type MaterialRequest, type WarehouseOption } from '@/api/receive'

const WAREHOUSE_KEY = 'wisdymes.mobile.receiveWarehouse'
const { t } = useI18n()
const router = useRouter()
const warehouses = ref<WarehouseOption[]>([])
const warehouseId = ref<string | null>(null)
const requests = ref<MaterialRequest[]>([])
const loading = ref(false)
const picker = ref(false)

function saved(): string | null {
  try {
    return localStorage.getItem(WAREHOUSE_KEY)
  } catch {
    return null
  }
}

async function load() {
  if (!warehouseId.value) return
  loading.value = true
  try {
    requests.value = await receiveApi.pending(warehouseId.value)
  } catch (error) {
    showFailToast(error instanceof ApiError ? error.message : t('common.networkError'))
  } finally {
    loading.value = false
  }
}

function pick(item: { value: string }) {
  warehouseId.value = item.value
  picker.value = false
  try {
    localStorage.setItem(WAREHOUSE_KEY, item.value)
  } catch {
    // 不让存就每次选
  }
}

watch(warehouseId, load)

onMounted(async () => {
  try {
    warehouses.value = await receiveApi.warehouses()
  } catch (error) {
    showFailToast(error instanceof ApiError ? error.message : t('common.networkError'))
  }
  const s = saved()
  warehouseId.value = warehouses.value.some((w) => w.id === s) ? s : (warehouses.value[0]?.id ?? null)
})

function warehouseLabel(id: string | null) {
  const w = warehouses.value.find((x) => x.id === id)
  return w ? `${w.code} ${w.name ?? ''}` : t('receive.chooseWarehouse')
}
</script>

<template>
  <van-nav-bar :title="t('receive.title')" left-arrow @click-left="router.back()" />
  <div class="page">
    <van-cell-group inset>
      <van-cell :title="t('receive.warehouse')" :value="warehouseLabel(warehouseId)" is-link @click="picker = true" />
    </van-cell-group>
    <van-pull-refresh :model-value="loading" @refresh="load">
      <van-cell-group inset>
        <van-cell
          v-for="r in requests"
          :key="r.id"
          is-link
          :title="r.code"
          :label="`${t('receive.workOrder')} ${r.workOrderCode ?? ''}`"
          :value="t(`receive.type.${r.type}`)"
          data-test="request"
          @click="router.push({ name: 'receive-detail', params: { id: r.id } })"
        />
      </van-cell-group>
      <van-empty v-if="!loading && requests.length === 0" :description="t('receive.empty')" />
    </van-pull-refresh>
  </div>
  <van-action-sheet
    v-model:show="picker"
    :title="t('receive.chooseWarehouse')"
    :actions="warehouses.map((w) => ({ name: `${w.code} ${w.name ?? ''}`, value: w.id }))"
    @select="pick"
  />
</template>
