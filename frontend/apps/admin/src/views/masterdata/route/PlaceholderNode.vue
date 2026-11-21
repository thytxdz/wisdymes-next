<script setup lang="ts">
// 空的段（或 NG 分支）：提示点左边的工序加到这里
import { Handle, Position } from '@vue-flow/core'
import { useI18n } from 'vue-i18n'
import type { PlaceholderNodeData } from './routeLayout'

defineProps<{ data: PlaceholderNodeData }>()
const { t } = useI18n()
</script>

<template>
  <div class="placeholder" :data-test="`placeholder-${data.branchKey}`">
    <Handle id="left" type="target" :position="Position.Left" />
    <Handle id="top" type="target" :position="Position.Top" />
    {{ t('route.node.dropHere') }}
    <Handle id="right" type="source" :position="Position.Right" />
    <Handle id="bottom" type="source" :position="Position.Bottom" />
  </div>
</template>

<style scoped>
.placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  box-sizing: border-box;
  /* 和排版用的 NODE_W（routeLayout.ts）一致 */
  width: 160px;
  height: 56px;
  border: 1px dashed var(--el-border-color-darker);
  border-radius: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
