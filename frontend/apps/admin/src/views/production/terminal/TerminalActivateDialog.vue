<script setup lang="ts">
// 工位终端上激活、更换批次（班组长在现场用，需要"设备激活"权限）。和"生产管理 → 设备激活"调同一个接口、同样的规则。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { activationApi, type ActivationCandidate } from '@/api/production'
import type { TerminalEquipment } from '@/api/terminal'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ equipment: TerminalEquipment }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ activated: [] }>()
const { t } = useI18n()

const candidates = ref<ActivationCandidate[]>([])
const batchId = ref<string | null>(null)
const searching = ref(false)
const saving = ref(false)

async function search(keyword = '') {
  searching.value = true
  try {
    candidates.value = await activationApi.candidates([props.equipment.id], keyword || undefined)
  } catch (error) {
    showError(error)
  } finally {
    searching.value = false
  }
}

watch(visible, (open) => {
  if (!open) return
  batchId.value = null
  candidates.value = []
  void search()
})

function label(c: ActivationCandidate) {
  return [c.code, c.productCode, c.productName].filter(Boolean).join(' ')
}

async function submit() {
  if (!batchId.value) return
  saving.value = true
  try {
    await activationApi.activate({ equipmentIds: [props.equipment.id], batchId: batchId.value, remark: '' })
    showSuccess(t('production.terminal.activated'))
    visible.value = false
    emit('activated')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('production.terminal.activateTitle', { code: equipment.code })" width="560px">
    <el-select
      v-model="batchId"
      filterable
      remote
      :remote-method="search"
      :loading="searching"
      size="large"
      class="wide"
      :placeholder="t('production.activation.batchPlaceholder')"
      :no-data-text="t('production.activation.noCandidates')"
      data-test="terminal-batch"
    >
      <el-option v-for="c in candidates" :key="c.id" :value="c.id" :label="label(c)" />
    </el-select>
    <el-alert
      v-if="equipment.batch && batchId && batchId !== equipment.batch.id"
      type="warning"
      :closable="false"
      class="replace"
      :title="t('production.terminal.replaceWarning', { batch: equipment.batch.code })"
    />
    <template #footer>
      <el-button size="large" @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button size="large" type="primary" :disabled="!batchId" :loading="saving" @click="submit">
        {{ t('production.activation.activate') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.wide {
  width: 100%;
}
.replace {
  margin-top: 12px;
}
</style>
