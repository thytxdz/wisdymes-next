<script setup lang="ts">
// 生产计划（2026-11-24 决策）：月度 / 季度计划，没有状态，可以随时调整；展开一行看每个产品的计划数量、已下订单、差额。
import { ElMessageBox } from 'element-plus'
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { planApi, qty, type PlanView } from '@/api/planning'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import PlanFormDialog from './PlanFormDialog.vue'

const { t } = useI18n()
const session = useSessionStore()
const canCreate = session.can('planning.plan.create')
const canEdit = session.can('planning.plan.edit')
const canDelete = session.can('planning.plan.delete')

const rows = ref<PlanView[]>([])
const keyword = ref('')
const date = ref<string | null>(null)
const loading = ref(false)
const formVisible = ref(false)
const editing = ref<PlanView | null>(null)

async function load() {
  loading.value = true
  try {
    rows.value = await planApi.list(keyword.value || undefined, date.value ?? undefined)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

async function remove(row: PlanView) {
  try {
    await ElMessageBox.confirm(t('planning.plan.deleteConfirm', { code: row.code }), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    await planApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

onMounted(load)
</script>

<template>
  <el-card>
    <div class="toolbar">
      <el-input v-model="keyword" clearable :placeholder="`${t('planning.plan.code')} / ${t('planning.plan.name')}`" style="width: 220px" @keyup.enter="load" />
      <el-date-picker v-model="date" type="date" value-format="YYYY-MM-DD" :placeholder="t('planning.plan.coverDate')" />
      <el-button @click="load">{{ t('common.search') }}</el-button>
      <span class="spacer" />
      <el-button
        v-if="canCreate"
        type="primary"
        data-test="create"
        @click="
          editing = null;
          formVisible = true
        "
      >
        {{ t('common.create') }}
      </el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border row-key="id" data-test="plans">
      <el-table-column type="expand">
        <template #default="{ row }">
          <el-table :data="row.items" size="small" class="inner">
            <el-table-column :label="t('planning.field.product')" min-width="220">
              <template #default="{ row: i }">{{ i.productCode }} {{ i.productName ?? '' }}</template>
            </el-table-column>
            <el-table-column :label="t('planning.plan.planned')" width="160" align="right">
              <template #default="{ row: i }">{{ qty(i.quantity) }} {{ i.unit ?? '' }}</template>
            </el-table-column>
            <el-table-column :label="t('planning.plan.ordered')" width="160" align="right">
              <template #default="{ row: i }">{{ qty(i.orderedQuantity) }}</template>
            </el-table-column>
            <el-table-column :label="t('planning.plan.gap')" width="160" align="right">
              <template #default="{ row: i }">
                <span :class="{ over: Number(i.gap) < 0 }">{{ qty(i.gap) }}</span>
              </template>
            </el-table-column>
          </el-table>
        </template>
      </el-table-column>
      <el-table-column :label="t('planning.plan.code')" prop="code" width="170" />
      <el-table-column :label="t('planning.plan.name')" prop="name" min-width="200" />
      <el-table-column :label="t('planning.plan.period')" width="220">
        <template #default="{ row }">{{ row.startDate }} ~ {{ row.endDate }}</template>
      </el-table-column>
      <el-table-column :label="t('planning.plan.items')" width="100" align="right">
        <template #default="{ row }">{{ row.items.length }}</template>
      </el-table-column>
      <el-table-column :label="t('planning.plan.orderCount')" prop="orderCount" width="90" align="right" />
      <el-table-column :label="t('planning.field.remark')" prop="remark" min-width="160" />
      <el-table-column v-if="canEdit || canDelete" :label="t('common.actions')" width="140" fixed="right">
        <template #default="{ row }">
          <el-button
            v-if="canEdit"
            link
            type="primary"
            @click="
              editing = row;
              formVisible = true
            "
          >
            {{ t('common.edit') }}
          </el-button>
          <el-button v-if="canDelete && row.orderCount === 0" link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
        </template>
      </el-table-column>
    </el-table>
    <PlanFormDialog v-model="formVisible" :plan="editing" @saved="load" />
  </el-card>
</template>

<style scoped>
.toolbar {
  display: flex;
  gap: 8px;
  margin-block-end: 12px;
  flex-wrap: wrap;
}
.spacer {
  flex: 1;
}
.inner {
  margin-inline-start: 48px;
  inline-size: calc(100% - 48px);
}
.over {
  color: var(--el-color-warning);
}
</style>
