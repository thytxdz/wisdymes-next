<script setup lang="ts">
// 工序导入弹窗，两种文件：工序（一行一道工序）和参数（一行一个参数，工序要先存在）。
// 下载模板 → 选文件上传 → 显示结果。有错误时逐行列出，整个文件都不导入。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { operationApi, type ImportResult } from '@/api/operation'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ kind: 'operations' | 'params' }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ imported: [] }>()

const { t } = useI18n()
const fileInput = ref<HTMLInputElement>()
const uploading = ref(false)
const result = ref<ImportResult | null>(null)
/** 新工序导入后直接启用；不勾选就是草稿（只对工序文件） */
const activateNew = ref(false)
const isParams = computed(() => props.kind === 'params')

watch(visible, (open) => {
  if (open) result.value = null
})

async function downloadTemplate() {
  try {
    await (isParams.value ? operationApi.downloadParamTemplate() : operationApi.downloadTemplate())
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
    result.value = isParams.value
      ? await operationApi.importParams(file)
      : await operationApi.importExcel(file, activateNew.value)
    if (result.value.errors.length === 0) {
      showSuccess(t('operation.import.done', { created: result.value.created, updated: result.value.updated }))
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
  <el-dialog
    v-model="visible"
    :title="t(isParams ? 'operation.import.paramsTitle' : 'operation.import.title')"
    width="600px"
  >
    <ol class="steps">
      <li>
        {{ t('operation.import.step1') }}
        <el-button link type="primary" @click="downloadTemplate">{{ t('operation.import.template') }}</el-button>
      </li>
      <li>{{ t(isParams ? 'operation.import.paramsStep2' : 'operation.import.step2') }}</li>
    </ol>
    <el-checkbox v-if="!isParams" v-model="activateNew" class="activate" data-test="activate-new">
      {{ t('operation.import.activateNew') }}
    </el-checkbox>
    <input ref="fileInput" type="file" accept=".xlsx" hidden @change="upload" />
    <el-button type="primary" :loading="uploading" @click="fileInput?.click()">
      {{ t('operation.import.choose') }}
    </el-button>

    <el-alert
      v-if="result && result.errors.length === 0"
      class="result"
      type="success"
      :closable="false"
      :title="t('operation.import.done', { created: result.created, updated: result.updated })"
    />
    <el-alert v-if="result && result.errors.length > 0" class="result" type="error" :closable="false">
      <template #title>{{ t('operation.import.failed') }}</template>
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
  margin-block-end: 12px;
}
.errors {
  max-height: 240px;
  margin: 4px 0 0;
  padding-inline-start: 20px;
  overflow-y: auto;
}
</style>
