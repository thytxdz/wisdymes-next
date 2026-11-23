<script setup lang="ts">
// 设备台账导入弹窗（2026-11-22 决策）：下载模板 → 选文件上传 → 显示结果。
// 按设备编码匹配，已有的更新、没有的新增；只有编码、名称必填，空着的单元格对已有设备不做修改，
// 所以可以先导入编码和名称建好台账，以后再导入或批量修改其他信息。有一行出错，整个文件都不导入。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { equipmentApi, type ImportResult } from '@/api/equipment'
import { showError, showSuccess } from '@/utils/feedback'

const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ imported: [] }>()

const { t } = useI18n()
const fileInput = ref<HTMLInputElement>()
const uploading = ref(false)
const result = ref<ImportResult | null>(null)
/** 新设备导入后直接启用（要有名称和型号）；不勾选就是草稿 */
const activateNew = ref(false)

watch(visible, (open) => {
  if (open) result.value = null
})

async function downloadTemplate() {
  try {
    await equipmentApi.downloadTemplate()
  } catch (error) {
    showError(error)
  }
}

async function upload(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  uploading.value = true
  try {
    result.value = await equipmentApi.importExcel(file, activateNew.value)
    if (result.value.errors.length === 0) {
      showSuccess(t('equipment.import.done', { created: result.value.created, updated: result.value.updated }))
      emit('imported')
    }
  } catch (error) {
    showError(error)
  } finally {
    uploading.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('equipment.import.title')" width="640px">
    <ol class="steps">
      <li>
        {{ t('equipment.import.step1') }}
        <el-button link type="primary" @click="downloadTemplate">{{ t('equipment.import.template') }}</el-button>
      </li>
      <li>{{ t('equipment.import.step2') }}</li>
      <li>{{ t('equipment.import.step3') }}</li>
    </ol>
    <el-checkbox v-model="activateNew" class="activate" data-test="activate-new">
      {{ t('equipment.import.activateNew') }}
    </el-checkbox>
    <input ref="fileInput" type="file" accept=".xlsx" hidden @change="upload" />
    <el-button type="primary" :loading="uploading" data-test="import-choose" @click="fileInput?.click()">
      {{ t('equipment.import.choose') }}
    </el-button>

    <el-alert
      v-if="result && result.errors.length === 0"
      class="result"
      type="success"
      :closable="false"
      :title="t('equipment.import.done', { created: result.created, updated: result.updated })"
    />
    <el-alert v-if="result && result.errors.length > 0" class="result" type="error" :closable="false">
      <template #title>{{ t('equipment.import.failed') }}</template>
      <ul class="errors">
        <li v-for="(error, i) in result.errors" :key="i">{{ error }}</li>
      </ul>
    </el-alert>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.close') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.steps {
  padding-inline-start: 20px;
  line-height: 1.8;
}
.result {
  margin-block-start: 16px;
}
.activate {
  display: flex;
  height: auto;
  margin-block-end: 12px;
  white-space: normal;
}
.errors {
  max-height: 240px;
  margin: 4px 0 0;
  padding-inline-start: 20px;
  overflow-y: auto;
}
</style>
