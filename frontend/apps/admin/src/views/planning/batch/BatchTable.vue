<script setup lang="ts">
// 批次表格：订单详情、工单详情里用。每行按状态和权限显示动作：下达、撤回、暂停 / 继续、完工、裂变、编辑、删除。
import { ElMessageBox } from 'element-plus'
import { ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { batchActions, batchApi, qty, type BatchAction, type BatchView } from '@/api/planning'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import ProductionStatusTag from '../common/ProductionStatusTag.vue'
import BatchDetailDrawer from './BatchDetailDrawer.vue'
import BatchFormDialog from './BatchFormDialog.vue'
import SplitDialog from './SplitDialog.vue'

defineProps<{ batches: BatchView[]; showOrder?: boolean }>()
const emit = defineEmits<{ changed: [] }>()
const { t, locale } = useI18n()
const session = useSessionStore()
const canEdit = session.can('planning.batch.edit')
const canDelete = session.can('planning.batch.delete')
const canSplit = session.can('planning.batch.split')
const PERMISSION: Record<BatchAction, string> = {
  release: 'planning.batch.release',
  withdraw: 'planning.batch.withdraw',
  pause: 'planning.batch.pause',
  resume: 'planning.batch.pause',
  complete: 'planning.batch.complete',
}

const formVisible = ref(false)
const editing = ref<BatchView | null>(null)
const splitVisible = ref(false)
const splitting = ref<BatchView | null>(null)
const detailVisible = ref(false)
const detailId = ref<string | null>(null)

function allowed(b: BatchView) {
  return batchActions(b.status).filter((a) => session.can(PERMISSION[a]))
}

async function act(b: BatchView, action: BatchAction) {
  try {
    await ElMessageBox.confirm(t(`planning.actionConfirm.${action}`, { code: b.code }), t('common.confirmTitle'), {
      type: action === 'complete' ? 'warning' : 'info',
    })
  } catch {
    return
  }
  try {
    await batchApi.act(b.id, action, b.version)
    showSuccess(t(`planning.actionDone.${action}`))
    emit('changed')
  } catch (error) {
    showError(error)
  }
}

async function remove(b: BatchView) {
  try {
    await ElMessageBox.confirm(t('planning.batch.deleteConfirm', { code: b.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await batchApi.remove(b.id)
    showSuccess(t('common.deleted'))
    emit('changed')
  } catch (error) {
    showError(error)
  }
}

function openDetail(b: BatchView) {
  detailId.value = b.id
  detailVisible.value = true
}

function opName(b: BatchView) {
  const n = b.startOperationNames as Record<string, string>
  return n[locale.value] ?? n['zh-CN'] ?? b.startOperationCode ?? ''
}
</script>

<template>
  <el-table :data="batches" border size="small" row-key="id" data-test="batch-table">
    <el-table-column :label="t('planning.field.code')" width="190">
      <template #default="{ row }">
        <el-button link type="primary" @click="openDetail(row)">{{ row.code }}</el-button>
        <div v-if="row.parentCode" class="sub">
          {{ t(`planning.splitReason.${row.splitReason}`) }} · {{ opName(row) }}
        </div>
      </template>
    </el-table-column>
    <el-table-column v-if="showOrder" :label="t('planning.field.order')" prop="orderCode" width="160" />
    <el-table-column :label="t('planning.field.quantity')" width="130" align="right">
      <template #default="{ row }">{{ qty(row.quantity) }} {{ row.unit ?? '' }}</template>
    </el-table-column>
    <el-table-column :label="t('planning.field.workOrders')" min-width="240">
      <template #default="{ row }">
        <div v-for="w in row.workOrders" :key="w.workOrderId" class="wo">
          {{ w.workOrderCode }} · {{ w.material.name ?? w.material.code }}：{{ qty(w.quantity) }} {{ w.unit }}
        </div>
      </template>
    </el-table-column>
    <el-table-column :label="t('planning.field.planStart')" width="200">
      <template #default="{ row }">{{ row.planStart ?? '' }}<template v-if="row.planEnd"> ~ {{ row.planEnd }}</template></template>
    </el-table-column>
    <el-table-column :label="t('planning.field.status')" width="100">
      <template #default="{ row }"><ProductionStatusTag :status="row.status" /></template>
    </el-table-column>
    <el-table-column :label="t('common.actions')" min-width="240" fixed="right">
      <template #default="{ row }">
        <div class="actions">
          <el-button
            v-for="a in allowed(row)"
            :key="a"
            link
            :type="a === 'complete' ? 'success' : a === 'pause' ? 'warning' : 'primary'"
            :data-test="`batch-${a}`"
            @click="act(row, a)"
          >
            {{ t(`planning.action.${a}`) }}
          </el-button>
          <el-button
            v-if="canSplit && ['RELEASED', 'IN_PROGRESS', 'PAUSED'].includes(row.status)"
            link
            type="primary"
            data-test="batch-split"
            @click="
              splitting = row;
              splitVisible = true
            "
          >
            {{ t('planning.action.split') }}
          </el-button>
          <el-button
            v-if="canEdit && row.status !== 'COMPLETED'"
            link
            type="primary"
            @click="
              editing = row;
              formVisible = true
            "
          >
            {{ t('common.edit') }}
          </el-button>
          <el-button v-if="canDelete && row.status === 'DRAFT'" link type="danger" data-test="batch-delete" @click="remove(row)">
            {{ t('common.delete') }}
          </el-button>
        </div>
      </template>
    </el-table-column>
  </el-table>
  <BatchFormDialog v-model="formVisible" :batch="editing" @saved="emit('changed')" />
  <SplitDialog v-model="splitVisible" :parent="splitting" @saved="emit('changed')" />
  <BatchDetailDrawer v-model="detailVisible" :batch-id="detailId" />
</template>

<style scoped>
.sub {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.wo {
  font-size: 12px;
  line-height: 18px;
}
.actions {
  display: flex;
  flex-wrap: wrap;
  column-gap: 12px;
}
.actions :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
</style>
