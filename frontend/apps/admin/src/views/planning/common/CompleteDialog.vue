<script setup lang="ts">
// 订单 / 工单完工：完成数不够订单数量时必须填短交原因（2026-11-24 决策，参照 SAP 技术完成）。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { qty } from '@/api/planning'

const props = defineProps<{ title: string; done: number | string; total: number | string; unit?: string | null; submit: (reason: string | null) => Promise<void> }>()
const visible = defineModel<boolean>({ required: true })
const { t } = useI18n()
const reason = ref('')
const saving = ref(false)
const short = computed(() => Number(props.done) < Number(props.total))

watch(visible, (open) => {
  if (open) reason.value = ''
})

async function save() {
  saving.value = true
  try {
    await props.submit(short.value ? reason.value.trim() || null : null)
    visible.value = false
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="title" width="520px">
    <p>{{ t('planning.order.completedQty', { done: `${qty(done)} ${unit ?? ''}`, total: `${qty(total)} ${unit ?? ''}` }) }}</p>
    <p class="hint">{{ t('planning.order.completeHint') }}</p>
    <template v-if="short">
      <el-alert type="warning" :closable="false" :title="t('planning.order.shortHint')" />
      <el-input v-model="reason" class="reason" type="textarea" maxlength="500" data-test="short-reason" />
    </template>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" :disabled="short && !reason.trim()" data-test="complete" @click="save">
        {{ t('planning.action.complete') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint {
  color: var(--el-text-color-secondary);
}
.reason {
  margin-block-start: 12px;
}
</style>
