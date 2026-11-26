<script setup lang="ts">
// 线边库存（2026-11-26）：每个线边库里每个批次的结存（物料的基本单位），点批次看流水（收料、退料、期初……）。
// 线边库存不按工单隔离：同一个线边库里同一批次大家共用。期初导入从 Excel 粘贴。
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { lineStockApi, type StockMovement, type StockRow, type StockSearch, type WarehouseOption } from '@/api/lineSide'
import PasteImportDialog from '@/views/masterdata/workforce/PasteImportDialog.vue'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import { formatQty, parseStockImport } from './lineSideModel'

const { t, d } = useI18n()
const session = useSessionStore()
const canImport = session.can('production.lineStock.import')

const query = reactive<StockSearch>({ page: 1, size: 20, includeZero: false })
const rows = ref<StockRow[]>([])
const total = ref(0)
const loading = ref(false)
const warehouses = ref<WarehouseOption[]>([])
const importVisible = ref(false)

const movementsVisible = ref(false)
const movementsOf = ref<StockRow | null>(null)
const movements = ref<StockMovement[]>([])

const importColumns = computed(() => [
  { key: 'warehouseCode' as const, label: t('lineSide.stock.warehouseCode') },
  { key: 'materialCode' as const, label: t('lineSide.stock.materialCode') },
  { key: 'lotNo' as const, label: t('lineSide.stock.lotNo') },
  { key: 'quantity' as const, label: t('lineSide.stock.qty') },
  { key: 'supplierLot' as const, label: t('lineSide.stock.supplierLot') },
  { key: 'expiryDate' as const, label: t('lineSide.stock.expiryDate') },
])

async function load() {
  loading.value = true
  try {
    const page = await lineStockApi.search(query)
    rows.value = page.items
    total.value = page.total
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function search() {
  query.page = 1
  load()
}

function reset() {
  Object.assign(query, { warehouseId: undefined, keyword: undefined, includeZero: false, page: 1 })
  load()
}

async function openMovements(row: StockRow) {
  movementsOf.value = row
  movements.value = []
  movementsVisible.value = true
  try {
    movements.value = await lineStockApi.movements(row.lotId, row.warehouseId)
  } catch (error) {
    showError(error)
  }
}

onMounted(async () => {
  try {
    warehouses.value = await lineStockApi.warehouses()
  } catch (error) {
    showError(error)
  }
  load()
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('lineSide.stock.hint')" class="block" />
    <div class="toolbar">
      <el-select v-model="query.warehouseId" clearable filterable :placeholder="t('lineSide.request.warehouse')" class="mid">
        <el-option v-for="w in warehouses" :key="w.id" :value="w.id" :label="`${w.code} ${w.name ?? ''}`" />
      </el-select>
      <el-input v-model="query.keyword" clearable :placeholder="t('lineSide.stock.keyword')" class="wide" @keyup.enter="search" />
      <el-checkbox v-model="query.includeZero">{{ t('lineSide.stock.includeZero') }}</el-checkbox>
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
      <span class="grow" />
      <el-button v-if="canImport" data-test="import" @click="importVisible = true">{{ t('lineSide.stock.import') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border>
      <el-table-column :label="t('lineSide.request.warehouse')" min-width="150">
        <template #default="{ row }">{{ row.warehouseCode }} {{ row.warehouseName ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.request.material')" min-width="200">
        <template #default="{ row }">{{ row.materialCode ?? '' }} {{ row.materialName ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.stock.lotNo')" min-width="150">
        <template #default="{ row }">
          <el-button link type="primary" data-test="lot" @click="openMovements(row)">{{ row.lotNo }}</el-button>
        </template>
      </el-table-column>
      <el-table-column :label="t('lineSide.stock.qty')" width="120" align="right">
        <template #default="{ row }">{{ formatQty(row.qty) }}</template>
      </el-table-column>
      <el-table-column :label="t('lineSide.request.unit')" prop="unit" width="70" />
      <el-table-column :label="t('lineSide.stock.quality')" width="90">
        <template #default="{ row }">
          <el-tag :type="row.quality === 'RELEASED' ? 'success' : 'danger'" size="small">
            {{ t(`lineSide.stock.qualityName.${row.quality}`) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('lineSide.stock.supplierLot')" prop="supplierLot" width="130" />
      <el-table-column :label="t('lineSide.stock.expiryDate')" prop="expiryDate" width="110" />
      <el-table-column :label="t('lineSide.stock.updatedAt')" width="160">
        <template #default="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      </el-table-column>
    </el-table>
    <el-pagination
      v-model:current-page="query.page"
      v-model:page-size="query.size"
      class="pagination"
      :total="total"
      :page-sizes="[20, 50, 100]"
      layout="total, sizes, prev, pager, next"
      @change="load"
    />

    <el-drawer
      v-model="movementsVisible"
      :title="movementsOf ? t('lineSide.stock.movementsTitle', { lot: movementsOf.lotNo, warehouse: movementsOf.warehouseCode }) : ''"
      size="60%"
    >
      <el-table :data="movements" border size="small">
        <el-table-column :label="t('lineSide.stock.time')" width="160">
          <template #default="{ row }">{{ d(new Date(row.createdAt), 'long') }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.stock.movementType')" width="110">
          <template #default="{ row }">{{ t(`lineSide.stock.movement.${row.type}`) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.stock.delta')" width="100" align="right">
          <template #default="{ row }">{{ row.qtyDelta > 0 ? '+' : '' }}{{ formatQty(row.qtyDelta) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.stock.after')" width="100" align="right">
          <template #default="{ row }">{{ formatQty(row.qtyAfter) }}</template>
        </el-table-column>
        <el-table-column :label="t('lineSide.stock.doc')" prop="refDocCode" width="150" />
        <el-table-column :label="t('lineSide.stock.by')" prop="createdBy" width="100" />
        <el-table-column :label="t('lineSide.request.remark')" prop="remark" min-width="120" />
      </el-table>
    </el-drawer>

    <PasteImportDialog
      v-model="importVisible"
      :title="t('lineSide.stock.importTitle')"
      :hint="t('lineSide.stock.importHint')"
      :columns="importColumns"
      :parse="parseStockImport"
      :submit="lineStockApi.importRows"
      @done="load"
    />
  </el-card>
</template>

<style scoped>
.block {
  margin-block-end: 12px;
}
.toolbar {
  display: flex;
  gap: 8px;
  align-items: center;
  margin-block-end: 12px;
  flex-wrap: wrap;
}
.grow {
  flex: 1;
}
.mid {
  width: 200px;
}
.wide {
  width: 260px;
}
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
</style>
