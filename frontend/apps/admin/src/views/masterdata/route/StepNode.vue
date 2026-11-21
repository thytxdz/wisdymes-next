<script setup lang="ts">
// 流程图里的一个步骤：按极性着色；角标显示"可判定"、"可选"、"没有工位"、"未启用"。
import { Handle, Position } from '@vue-flow/core'
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { uomName } from '@/api/uom'
import type { StepNodeData } from './routeLayout'

const props = defineProps<{ data: StepNodeData; selected?: boolean }>()
const { t } = useI18n()
const name = computed(() => (props.data.op ? uomName(props.data.op.names, props.data.op.code) : props.data.operationId))
const tone = computed(() => {
  if (props.data.branchKind === 'NG') return 'ng'
  const polarity = props.data.op?.polarity
  return polarity === 'CATHODE' ? 'cathode' : polarity === 'ANODE' ? 'anode' : 'neutral'
})
</script>

<template>
  <div
    class="step"
    :class="[`tone-${tone}`, { selected }]"
    :data-test="`node-${data.op?.code ?? data.operationId}`"
  >
    <Handle id="left" type="target" :position="Position.Left" />
    <Handle id="top" type="target" :position="Position.Top" />
    <Handle id="bottom-in" type="target" :position="Position.Bottom" class="bottom-in" />
    <div class="name" :title="name">{{ name }}</div>
    <div class="code">{{ data.op?.code }}</div>
    <div class="badges">
      <span v-if="data.op?.judgeable" class="badge judge">{{ t('route.node.judge') }}</span>
      <span v-if="data.gap" class="badge warn" :title="t('route.node.gapHint')">{{ t('route.node.gap') }}</span>
      <span v-if="data.op && data.op.status !== 'ACTIVE'" class="badge warn">{{ t(`status.${data.op.status}`) }}</span>
    </div>
    <Handle id="right" type="source" :position="Position.Right" />
    <Handle id="bottom" type="source" :position="Position.Bottom" />
  </div>
</template>

<style scoped>
.step {
  box-sizing: border-box;
  /* 和排版用的 NODE_W（routeLayout.ts）一致，否则会超出泳道 */
  width: 160px;
  padding: 8px 10px;
  border: 1px solid var(--el-border-color);
  border-inline-start: 4px solid var(--tone);
  border-radius: 6px;
  background: var(--el-bg-color);
  font-size: 12px;
  line-height: 1.4;
  --tone: var(--el-color-info);
}
.step.selected {
  box-shadow: 0 0 0 2px var(--el-color-primary);
}
.tone-cathode {
  --tone: #d9534f;
}
.tone-anode {
  --tone: #3a7bd5;
}
.tone-neutral {
  --tone: #6b7d8f;
}
.tone-ng {
  --tone: var(--el-color-warning);
  background: var(--el-color-warning-light-9);
}
.name {
  overflow: hidden;
  font-weight: 600;
  white-space: nowrap;
  text-overflow: ellipsis;
}
.code {
  color: var(--el-text-color-secondary);
}
.badges {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  margin-block-start: 4px;
}
.badge {
  padding: 0 4px;
  border-radius: 3px;
  background: var(--el-fill-color);
  font-size: 11px;
}
.badge.judge {
  background: var(--el-color-success-light-8);
}
.badge.warn {
  background: var(--el-color-danger-light-8);
  color: var(--el-color-danger);
}
.bottom-in {
  inset-inline-start: 70%;
}
</style>
