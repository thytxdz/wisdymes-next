<script setup lang="ts">
// 冻结单（2026-11-26，代替旧系统的 MARKING）：新建即生效；详情里逐个或整单放行，或者把在制品转不良品处置。
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { holdApi, type Hold, type HoldSearch, type HoldStatus } from '@/api/quality'
import { useSessionStore } from '@/stores/session'
import { showError } from '@/utils/feedback'
import HoldCreateDialog from './HoldCreateDialog.vue'
import HoldDrawer from './HoldDrawer.vue'
import { HOLD_STATUS_TAG } from './qualityModel'

const { t, d } = useI18n()
const canCreate = useSessionStore().can('quality.hold.create')

const query = reactive<HoldSearch>({ page: 1, size: 20, status: 'OPEN' })
const rows = ref<Hold[]>([])
const total = ref(0)
const loading = ref(false)
const createVisible = ref(false)
const drawerVisible = ref(false)
const openId = ref<string | null>(null)

async function load() {
  loading.value = true
  try {
    const page = await holdApi.search(query)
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
  Object.assign(query, { status: 'OPEN', keyword: undefined, page: 1 })
  load()
}

function open(id: string) {
  openId.value = id
  drawerVisible.value = true
}

function created(id: string) {
  load()
  open(id)
}

const blockAt = (row: Hold) =>
  row.blockOperationCode ? t('quality.hold.blockBefore', { op: row.blockOperationCode }) : t('quality.hold.blockImmediately')

onMounted(load)
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('quality.hold.hint')" class="block" />
    <div class="toolbar">
      <el-select v-model="query.status" clearable :placeholder="t('quality.hold.status')" class="small" @change="search">
        <el-option v-for="s in ['OPEN', 'CLOSED'] as HoldStatus[]" :key="s" :value="s" :label="t(`quality.hold.statusName.${s}`)" />
      </el-select>
      <el-input v-model="query.keyword" clearable :placeholder="t('quality.common.keyword')" class="mid" @keyup.enter="search" />
      <el-button type="primary" @click="search">{{ t('common.search') }}</el-button>
      <el-button @click="reset">{{ t('common.reset') }}</el-button>
      <span class="grow" />
      <el-button v-if="canCreate" type="danger" data-test="create" @click="createVisible = true">{{ t('quality.hold.create') }}</el-button>
    </div>
    <el-table v-loading="loading" :data="rows" border @row-dblclick="(row: Hold) => open(row.id)">
      <el-table-column :label="t('quality.hold.code')" width="150">
        <template #default="{ row }">
          <el-button link type="primary" data-test="open" @click="open(row.id)">{{ row.code }}</el-button>
        </template>
      </el-table-column>
      <el-table-column :label="t('quality.hold.status')" width="90">
        <template #default="{ row }">
          <el-tag :type="HOLD_STATUS_TAG[row.status as HoldStatus]">{{ t(`quality.hold.statusName.${row.status}`) }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('quality.hold.reason')" prop="reasonLabel" width="120" />
      <el-table-column :label="t('quality.hold.items')" width="130">
        <template #default="{ row }">{{ t('quality.hold.progress', { held: row.heldCount, total: row.itemCount }) }}</template>
      </el-table-column>
      <el-table-column :label="t('quality.hold.blockAt')" width="150">
        <template #default="{ row }">{{ blockAt(row) }}</template>
      </el-table-column>
      <el-table-column :label="t('quality.hold.description')" prop="description" min-width="200" show-overflow-tooltip />
      <el-table-column :label="t('quality.hold.scope')" prop="scopeNote" min-width="180" show-overflow-tooltip />
      <el-table-column :label="t('quality.common.createdBy')" prop="createdBy" width="100" />
      <el-table-column :label="t('quality.common.createdAt')" width="160">
        <template #default="{ row }">{{ d(new Date(row.createdAt), 'long') }}</template>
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
    <HoldCreateDialog v-model="createVisible" @created="created" />
    <HoldDrawer v-model="drawerVisible" :hold-id="openId" @changed="load" />
  </el-card>
</template>

<style scoped src="./quality.css"></style>
