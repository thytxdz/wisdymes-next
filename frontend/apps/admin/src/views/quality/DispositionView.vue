<script setup lang="ts">
// 不良品处置（2026-11-26）：三个页签——待处置在制品（出站 NG 的）、待处置物料批次（冻结单里冻着的）、处置记录。
// 也可以扫码处置任意在制品（例如冻结中的好品）；从冻结单"转不良品处置"过来时带着条码直接打开处置弹窗。
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import {
  dispositionApi,
  type Disposition,
  type DispositionAction,
  type DispositionDetail,
  type DispositionSearch,
  type DispositionTargetType,
  type DispositionUnit,
  type HoldItem,
  type UnitSearch,
} from '@/api/quality'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import DisposeDialog from './DisposeDialog.vue'
import DispositionDrawer from './DispositionDrawer.vue'
import { parseCodes, stateTag } from './qualityModel'

const { t, d } = useI18n()
const route = useRoute()
const router = useRouter()
const canDispose = useSessionStore().can('quality.disposition.dispose')

const tab = ref<'units' | 'lots' | 'records'>('units')

// 待处置在制品
const unitQuery = reactive<UnitSearch>({ page: 1, size: 20 })
const units = ref<DispositionUnit[]>([])
const unitTotal = ref(0)
const selectedUnits = ref<DispositionUnit[]>([])
const scanText = ref('')

// 待处置物料批次
const lots = ref<HoldItem[]>([])
const selectedLots = ref<HoldItem[]>([])

// 处置记录
const recordQuery = reactive<DispositionSearch>({ page: 1, size: 20 })
const records = ref<Disposition[]>([])
const recordTotal = ref(0)

const loading = ref(false)
const dialogVisible = ref(false)
const dialogType = ref<DispositionTargetType>('UNIT')
const dialogUnits = ref<DispositionUnit[]>([])
const dialogLots = ref<HoldItem[]>([])
const dialogHoldId = ref<string | null>(null)
const drawerVisible = ref(false)
const openId = ref<string | null>(null)

async function run(action: () => Promise<void>) {
  loading.value = true
  try {
    await action()
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

const loadUnits = () =>
  run(async () => {
    const page = await dispositionApi.pendingUnits(unitQuery)
    units.value = page.items
    unitTotal.value = page.total
  })
const loadLots = () =>
  run(async () => {
    lots.value = await dispositionApi.pendingLots()
  })
const loadRecords = () =>
  run(async () => {
    const page = await dispositionApi.search(recordQuery)
    records.value = page.items
    recordTotal.value = page.total
  })

function reload() {
  if (tab.value === 'units') loadUnits()
  else if (tab.value === 'lots') loadLots()
  else loadRecords()
}

function openUnits(list: DispositionUnit[], holdId: string | null = null) {
  dialogType.value = 'UNIT'
  dialogUnits.value = list
  dialogLots.value = []
  dialogHoldId.value = holdId
  dialogVisible.value = true
}

function openLots(list: HoldItem[]) {
  dialogType.value = 'MATERIAL_LOT'
  dialogUnits.value = []
  dialogLots.value = list
  dialogHoldId.value = null
  dialogVisible.value = true
}

/** 扫码或粘贴条码：查到的在制品直接打开处置弹窗 */
async function scan(codesText: string, holdId: string | null = null) {
  const codes = parseCodes(codesText)
  if (codes.length === 0) return
  try {
    const found = await dispositionApi.units(codes)
    const missing = codes.filter((c) => !found.some((u) => u.code === c))
    if (missing.length > 0) {
      showError(new Error(t('quality.disposition.notFound', { n: missing.length, codes: missing.slice(0, 5).join('、') })))
    }
    if (found.length > 0) openUnits(found, holdId)
    scanText.value = ''
  } catch (error) {
    showError(error)
  }
}

function done(result: DispositionDetail) {
  selectedUnits.value = []
  selectedLots.value = []
  reload()
  openId.value = result.disposition.id
  drawerVisible.value = true
}

function openRecord(id: string) {
  openId.value = id
  drawerVisible.value = true
}

const actionLabel = (row: Disposition) =>
  row.targetType === 'UNIT'
    ? t(`quality.disposition.actionName.${row.action}`)
    : t(`quality.disposition.lotActionName.${row.action as DispositionAction}`)
const stateLabel = (state: string | null) => (state ? t(`quality.unitState.${state}`) : '')

onMounted(async () => {
  await loadUnits()
  // 从冻结单"转不良品处置"过来：带着条码打开处置弹窗，然后把地址里的参数去掉
  const codes = typeof route.query.codes === 'string' ? route.query.codes : ''
  const holdId = typeof route.query.holdId === 'string' ? route.query.holdId : null
  if (codes) {
    await scan(codes, holdId)
    router.replace({ path: route.path })
  }
})
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('quality.disposition.hint')" class="block" />
    <el-tabs v-model="tab" @tab-change="reload">
      <el-tab-pane :label="t('quality.disposition.tabs.units')" name="units">
        <div class="toolbar">
          <el-input v-model="unitQuery.keyword" clearable :placeholder="t('quality.disposition.unitCode')" class="mid" @keyup.enter="loadUnits" />
          <el-button type="primary" @click="loadUnits">{{ t('common.search') }}</el-button>
          <span class="grow" />
          <template v-if="canDispose">
            <el-input v-model="scanText" clearable :placeholder="t('quality.disposition.scanHint')" class="mid" data-test="scan" @keyup.enter="scan(scanText)" />
            <el-button @click="scan(scanText)">{{ t('quality.disposition.scan') }}</el-button>
            <el-button type="warning" :disabled="selectedUnits.length === 0" data-test="dispose-units" @click="openUnits(selectedUnits)">
              {{ t('quality.disposition.disposeSelected') }}
            </el-button>
          </template>
        </div>
        <el-table v-loading="loading" :data="units" border @selection-change="(rows: DispositionUnit[]) => (selectedUnits = rows)">
          <el-table-column type="selection" width="40" />
          <el-table-column :label="t('quality.disposition.unitCode')" prop="code" min-width="160" />
          <el-table-column :label="t('quality.common.material')" min-width="150">
            <template #default="{ row }">{{ row.materialCode ?? '' }} {{ row.materialName ?? '' }}</template>
          </el-table-column>
          <el-table-column :label="t('quality.common.batch')" prop="batchCode" width="140" />
          <el-table-column :label="t('quality.common.operation')" prop="operationCode" width="110" />
          <el-table-column :label="t('quality.disposition.ngCode')" prop="ngCode" width="100" />
          <el-table-column :label="t('quality.common.state')" width="110">
            <template #default="{ row }"><el-tag size="small" :type="stateTag(row.state)">{{ stateLabel(row.state) }}</el-tag></template>
          </el-table-column>
          <el-table-column :label="t('quality.disposition.held')" width="80">
            <template #default="{ row }"><el-tag v-if="row.held" size="small" type="danger">{{ t('common.yes') }}</el-tag></template>
          </el-table-column>
          <el-table-column :label="t('quality.disposition.lastTime')" width="160">
            <template #default="{ row }">{{ row.lastTime ? d(new Date(row.lastTime), 'long') : '' }}</template>
          </el-table-column>
          <el-table-column v-if="canDispose" :label="t('quality.common.actions')" width="90">
            <template #default="{ row }">
              <el-button link type="primary" @click="openUnits([row])">{{ t('quality.disposition.dispose') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-model:current-page="unitQuery.page"
          v-model:page-size="unitQuery.size"
          class="pagination"
          :total="unitTotal"
          :page-sizes="[20, 50, 100, 500]"
          layout="total, sizes, prev, pager, next"
          @change="loadUnits"
        />
      </el-tab-pane>

      <el-tab-pane :label="t('quality.disposition.tabs.lots')" name="lots">
        <div class="toolbar">
          <el-button @click="loadLots">{{ t('common.search') }}</el-button>
          <span class="grow" />
          <el-button v-if="canDispose" type="warning" :disabled="selectedLots.length === 0" data-test="dispose-lots" @click="openLots(selectedLots)">
            {{ t('quality.disposition.disposeSelected') }}
          </el-button>
        </div>
        <el-table v-loading="loading" :data="lots" border @selection-change="(rows: HoldItem[]) => (selectedLots = rows)">
          <el-table-column type="selection" width="40" />
          <el-table-column :label="t('quality.disposition.lotNo')" prop="targetCode" min-width="160" />
          <el-table-column :label="t('quality.common.material')" min-width="180">
            <template #default="{ row }">{{ row.materialCode ?? '' }} {{ row.materialName ?? '' }}</template>
          </el-table-column>
          <el-table-column :label="t('quality.common.state')" width="110">
            <template #default="{ row }"><el-tag size="small" :type="stateTag(row.currentState)">{{ stateLabel(row.currentState) }}</el-tag></template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane :label="t('quality.disposition.tabs.records')" name="records">
        <div class="toolbar">
          <el-select v-model="recordQuery.targetType" clearable :placeholder="t('quality.disposition.targetType')" class="small">
            <el-option value="UNIT" :label="t('quality.targetType.UNIT')" />
            <el-option value="MATERIAL_LOT" :label="t('quality.targetType.MATERIAL_LOT')" />
          </el-select>
          <el-select v-model="recordQuery.action" clearable :placeholder="t('quality.disposition.action')" class="small">
            <el-option v-for="a in ['REWORK', 'RETEST', 'CONCESSION', 'SCRAP'] as DispositionAction[]" :key="a" :value="a" :label="t(`quality.disposition.actionName.${a}`)" />
          </el-select>
          <el-input v-model="recordQuery.keyword" clearable :placeholder="t('quality.common.keyword')" class="mid" @keyup.enter="loadRecords" />
          <el-button type="primary" @click="loadRecords">{{ t('common.search') }}</el-button>
        </div>
        <el-table v-loading="loading" :data="records" border @row-dblclick="(row: Disposition) => openRecord(row.id)">
          <el-table-column :label="t('quality.disposition.code')" width="150">
            <template #default="{ row }">
              <el-button link type="primary" @click="openRecord(row.id)">{{ row.code }}</el-button>
            </template>
          </el-table-column>
          <el-table-column :label="t('quality.disposition.targetType')" width="100">
            <template #default="{ row }">{{ t(`quality.targetType.${row.targetType}`) }}</template>
          </el-table-column>
          <el-table-column :label="t('quality.disposition.action')" width="110">
            <template #default="{ row }">{{ actionLabel(row) }}</template>
          </el-table-column>
          <el-table-column :label="t('quality.hold.items')" prop="itemCount" width="80" />
          <el-table-column :label="t('quality.disposition.reason')" prop="reasonLabel" width="130" />
          <el-table-column :label="t('quality.common.remark')" prop="remark" min-width="180" show-overflow-tooltip />
          <el-table-column :label="t('quality.disposition.holdCode')" prop="holdCode" width="140" />
          <el-table-column :label="t('quality.common.createdBy')" prop="createdBy" width="100" />
          <el-table-column :label="t('quality.common.createdAt')" width="160">
            <template #default="{ row }">{{ d(new Date(row.createdAt), 'long') }}</template>
          </el-table-column>
        </el-table>
        <el-pagination
          v-model:current-page="recordQuery.page"
          v-model:page-size="recordQuery.size"
          class="pagination"
          :total="recordTotal"
          :page-sizes="[20, 50, 100]"
          layout="total, sizes, prev, pager, next"
          @change="loadRecords"
        />
      </el-tab-pane>
    </el-tabs>
    <DisposeDialog
      v-model="dialogVisible"
      :target-type="dialogType"
      :units="dialogUnits"
      :lots="dialogLots"
      :hold-id="dialogHoldId"
      @done="done"
    />
    <DispositionDrawer v-model="drawerVisible" :disposition-id="openId" />
  </el-card>
</template>

<style scoped src="./quality.css"></style>
