<script setup lang="ts">
// 终点：主线的产出（产品），或 NG 分支的"待处置"
import { Handle, Position } from '@vue-flow/core'
import type { TerminalNodeData } from './routeLayout'

defineProps<{ data: TerminalNodeData }>()
</script>

<template>
  <div class="terminal" :class="data.variant">
    <Handle id="left" type="target" :position="Position.Left" />
    {{ data.text }}
  </div>
</template>

<style scoped>
.terminal {
  max-width: 150px;
  padding: 8px 14px;
  border-radius: 18px;
  font-size: 12px;
  text-align: center;
}
.output {
  background: var(--el-color-success-light-8);
  color: var(--el-color-success-dark-2);
}
.hold {
  background: var(--el-fill-color-dark);
  color: var(--el-text-color-regular);
}
</style>
