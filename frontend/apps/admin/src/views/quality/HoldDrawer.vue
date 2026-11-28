<script setup lang="ts">
// 冻结单详情（2026-11-26）：冻结对象列表；勾选冻结中的对象放行（必须写原因），或者把在制品转不良品处置。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { holdApi, type HoldDetail, type HoldItem, type HoldItemStatus, type HoldStatus } from '@/api/quality'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import { HOLD_STATUS_TAG, ITEM_STATUS_TAG, stateTag } from './qualityModel'

const props = defineProps<{ modelValue: boolean; holdId: string | null }>()
const emit = defineEmits<{ 'update:modelValue': [boolean]; changed: [] }>()
const { t, d } = useI18n()
const router = useRouter()
const session = useSessionStore()
const canRelease = session.can('quality.hold.release')
const canDispose = session.can('quality.disposition.dispose')

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const detail = ref<HoldDetail | null>(null)
const loading = ref(false)
const saving = ref(false)
const selected = ref<HoldItem[]>([])

const hold = computed(() => detail.value?.hold ?? null)
const heldItems = computed(() => detail.value?.items.filter((i) => i.status === 'HELD') ?? [])
const selectedUnits = computed(() => selected.value.filter((i) => i.targetType === 'UNIT'))

watch(
  () => [props.modelValue, props.holdId] as const,
  async ([open, id]) => {
    if (!open || !id) return
    selected.value = []
    loading.value = true
    try {
      detail.value = await holdApi.get(id)
    } catch (error) {
      showError(error)
    } finally {
      loading.value = false
    }
  },
)

async function release(items: HoldItem[]) {
  const h = hold.value
  if (!h) return
  if (items.length === 0) {
    showError(new Error(t('quality.hold.selectFirst')))
    return
  }
  let remark: string
  try {
    const r = await ElMessageBox.prompt(t('quality.hold.releaseRemark'), t('quality.hold.releaseTitle', { n: items.length }), {
      inputPattern: /\S/,
      inputErrorMessage: t('quality.hold.releaseRemark'),
    })
    remark = r.value
  } catch {
    return
  }
  saving.value = true
  try {
    detail.value = await holdApi.release(h.id, items.map((i) => i.id), remark)
    selected.value = []
    showSuccess(t('common.saved'))
    emit('changed')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

function toDisposition() {
  const h = hold.value
  if (!h || selectedUnits.value.length === 0) {
    showError(new Error(t('quality.hold.selectFirst')))
    return
  }
  visible.value = false
  router.push({ path: '/quality/dispositions', query: { codes: selectedUnits.value.map((i) => i.targetCode).join(','), holdId: h.id } })
}

const selectable = (row: HoldItem) => row.status === 'HELD'
const stateLabel = (state: string | null) => (state ? t(`quality.unitState.${state}`) : '')
</script>

<template>
  <el-drawer v-model="visible" size="70%" :title="hold ? t('quality.hold.detailTitle', { code: hold.code }) : ''">
    <div v-loading="loading">
      <template v-if="hold">
        <el-descriptions :column="3" border size="small" class="block">
          <el-descriptions-item :label="t('quality.hold.status')">
            <el-tag :type="HOLD_STATUS_TAG[hold.status as HoldStatus]">{{ t(`quality.hold.statusName.${hold.status}`) }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item :label="t('quality.hold.reason')">{{ hold.reasonLabel }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.hold.blockAt')">
            {{ hold.blockOperationCode ? t('quality.hold.blockBefore', { op: hold.blockOperationCode }) : t('quality.hold.blockImmediately') }}
          </el-descriptions-item>
          <el-descriptions-item :label="t('quality.hold.description')" :span="3">{{ hold.description ?? '' }}</el-descriptions-item>
          <el-descriptions-item v-if="hold.scopeNote" :label="t('quality.hold.scope')" :span="3">{{ hold.scopeNote }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.common.createdBy')">{{ hold.createdBy }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.common.createdAt')">{{ d(new Date(hold.createdAt), 'long') }}</el-descriptions-item>
          <el-descriptions-item :label="t('quality.hold.items')">{{ t('quality.hold.progress', { held: hold.heldCount, total: hold.itemCount }) }}</el-descriptions-item>
        </el-descriptions>
        <div class="toolbar">
          <el-button v-if="canRelease" type="success" :disabled="selected.length === 0" :loading="saving" data-test="release" @click="release(selected)">
            {{ t('quality.hold.releaseSelected') }}
          </el-button>
          <el-button v-if="canRelease" :disabled="heldItems.length === 0" :loading="saving" @click="release(heldItems)">
            {{ t('quality.hold.releaseAll') }}
          </el-button>
          <el-tooltip :content="t('quality.hold.toDispositionHint')">
            <el-button v-if="canDispose" type="warning" :disabled="selectedUnits.length === 0" data-test="to-disposition" @click="toDisposition">
              {{ t('quality.hold.toDisposition') }}
            </el-button>
          </el-tooltip>
        </div>
        <el-table :data="detail?.items ?? []" border size="small" max-height="520" @selection-change="(rows: HoldItem[]) => (selected = rows)">
          <el-table-column type="selection" width="40" :selectable="selectable" />
          <el-table-column :label="t('quality.disposition.targetType')" width="100">
            <template #default="{ row }">{{ t(`quality.targetType.${row.targetType}`) }}</template>
          </el-table-column>
          <el-table-column :label="t('quality.disposition.unitCode')" prop="targetCode" min-width="160" />
          <el-table-column :label="t('quality.common.material')" min-width="150">
            <template #default="{ row }">{{ row.materialCode ?? '' }} {{ row.materialName ?? '' }}</template>
          </el-table-column>
          <el-table-column :label="t('quality.common.batch')" prop="batchCode" width="140" />
          <el-table-column :label="t('quality.common.operation')" prop="operationCode" width="110" />
          <el-table-column :label="t('quality.common.state')" width="110">
            <template #default="{ row }">
              <el-tag v-if="row.currentState" size="small" :type="stateTag(row.currentState)">{{ stateLabel(row.currentState) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="t('quality.hold.status')" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="ITEM_STATUS_TAG[row.status as HoldItemStatus]">{{ t(`quality.hold.itemStatus.${row.status}`) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column :label="t('quality.hold.releasedBy')" prop="releasedBy" width="110" />
          <el-table-column :label="t('quality.hold.releasedAt')" width="150">
            <template #default="{ row }">{{ row.releasedAt ? d(new Date(row.releasedAt), 'long') : '' }}</template>
          </el-table-column>
          <el-table-column :label="t('quality.common.remark')" prop="releaseRemark" min-width="140" show-overflow-tooltip />
          <el-table-column :label="t('quality.hold.dispositionCode')" prop="dispositionCode" width="130" />
        </el-table>
      </template>
    </div>
  </el-drawer>
</template>

<style scoped src="./quality.css"></style>
