<script setup lang="ts">
// 物料列表页：主数据页面的样板。查询条件 + 表格 + 分页 + 新建/编辑弹窗 + 删除 + 导入导出，
// 按钮按权限显示。新的主数据页面照着这个文件写。
import { ElMessageBox } from 'element-plus'
import { onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { MATERIAL_TYPES, materialApi, type MaterialSearch, type MaterialView } from '@/api/material'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'
import MaterialFormDialog from './MaterialFormDialog.vue'
import MaterialImportDialog from './MaterialImportDialog.vue'

const { t, d } = useI18n()
const session = useSessionStore()
const canWrite = session.can('masterdata.material.write')
const canImport = session.can('masterdata.material.import')
const canExport = session.can('masterdata.material.export')

const query = reactive<MaterialSearch>({ keyword: undefined, type: undefined, enabled: undefined, page: 1, size: 20 })
const rows = ref<MaterialView[]>([])
const total = ref(0)
const loading = ref(false)

const formVisible = ref(false)
const editing = ref<MaterialView | null>(null)
const importVisible = ref(false)

async function load() {
  loading.value = true
  try {
    const page = await materialApi.search(query)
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
  Object.assign(query, { keyword: undefined, type: undefined, enabled: undefined, page: 1 })
  load()
}

function openCreate() {
  editing.value = null
  formVisible.value = true
}

function openEdit(row: MaterialView) {
  editing.value = row
  formVisible.value = true
}

async function remove(row: MaterialView) {
  try {
    await ElMessageBox.confirm(t('material.deleteConfirm', { code: row.code }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  try {
    await materialApi.remove(row.id)
    showSuccess(t('common.deleted'))
    load()
  } catch (error) {
    showError(error)
  }
}

async function exportExcel() {
  try {
    await materialApi.exportExcel({ ...query, page: undefined, size: undefined })
  } catch (error) {
    showError(error)
  }
}

onMounted(load)
</script>

<template>
  <el-card>
    <el-form inline @submit.prevent="search">
      <el-form-item>
        <el-input v-model="query.keyword" :placeholder="t('material.keywordPlaceholder')" clearable />
      </el-form-item>
      <el-form-item :label="t('material.field.type')">
        <el-select v-model="query.type" :placeholder="t('common.all')" clearable style="width: 140px">
          <el-option v-for="type in MATERIAL_TYPES" :key="type" :value="type" :label="t(`material.type.${type}`)" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('material.field.enabled')">
        <el-select v-model="query.enabled" :placeholder="t('common.all')" clearable style="width: 100px">
          <el-option :value="true" :label="t('common.enabled')" />
          <el-option :value="false" :label="t('common.disabled')" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-button type="primary" native-type="submit">{{ t('common.search') }}</el-button>
        <el-button @click="reset">{{ t('common.reset') }}</el-button>
      </el-form-item>
    </el-form>

    <div class="toolbar">
      <el-button v-if="canWrite" type="primary" data-test="create" @click="openCreate">
        {{ t('common.create') }}
      </el-button>
      <el-button v-if="canImport" data-test="import" @click="importVisible = true">{{ t('common.import') }}</el-button>
      <el-button v-if="canExport" data-test="export" @click="exportExcel">{{ t('common.export') }}</el-button>
    </div>

    <el-table v-loading="loading" :data="rows" border stripe>
      <el-table-column prop="code" :label="t('material.field.code')" min-width="140" />
      <el-table-column prop="name" :label="t('material.field.name')" min-width="180" />
      <el-table-column prop="spec" :label="t('material.field.spec')" min-width="140" />
      <el-table-column :label="t('material.field.type')" width="120">
        <template #default="{ row }">{{ row.type ? t(`material.type.${row.type}`) : '' }}</template>
      </el-table-column>
      <el-table-column prop="unit" :label="t('material.field.unit')" width="90" />
      <el-table-column :label="t('material.field.enabled')" width="90">
        <template #default="{ row }">
          <el-tag :type="row.enabled ? 'success' : 'info'">
            {{ row.enabled ? t('common.enabled') : t('common.disabled') }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="updatedBy" :label="t('common.updatedBy')" width="110" />
      <el-table-column :label="t('common.updatedAt')" width="170">
        <template #default="{ row }">{{ d(new Date(row.updatedAt), 'long') }}</template>
      </el-table-column>
      <el-table-column v-if="canWrite" :label="t('common.actions')" width="140" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" @click="openEdit(row)">{{ t('common.edit') }}</el-button>
          <el-button link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
        </template>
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

    <MaterialFormDialog v-model="formVisible" :material="editing" @saved="load" />
    <MaterialImportDialog v-model="importVisible" @imported="load" />
  </el-card>
</template>

<style scoped>
.toolbar {
  margin-block-end: 12px;
}
.pagination {
  margin-block-start: 12px;
  justify-content: flex-end;
}
</style>
