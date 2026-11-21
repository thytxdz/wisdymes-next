<script setup lang="ts">
// 流程图里的一条泳道：一段或一条 NG 分支。
// 段的泳道头上直接选产线（工序面板按这一段的产线筛选），右边是"下一段"：接一个新段，或者合并到别的段。
import { ArrowRight, Close } from '@element-plus/icons-vue'
import { computed, inject } from 'vue'
import { useI18n } from 'vue-i18n'
import { uomName } from '@/api/uom'
import { dictKey } from '@/stores/dict'
import { ROUTE_CONTEXT } from './routeContext'
import type { LaneNodeData } from './routeLayout'
import { finals, incoming, nextChoices, segmentNo, segmentPolarity } from './routeModel'

const props = defineProps<{ data: LaneNodeData }>()
const { t } = useI18n()
const ctx = inject(ROUTE_CONTEXT)!
const { editor } = ctx

const branch = computed(() => ctx.branches.value.find((b) => b.key === props.data.branchKey))
const active = computed(() => editor.active.value?.key === props.data.branchKey)
const no = (key: string) => segmentNo(ctx.branches.value, key)
const polarity = computed(() => (branch.value ? segmentPolarity(branch.value, editor.operations.value) : 'NONE'))
const isFinal = computed(
  () => !!branch.value && branch.value.kind === 'SEGMENT' && !branch.value.nextKey && finals(ctx.branches.value).length === 1,
)
const isMergeTarget = computed(() => !!branch.value && incoming(ctx.branches.value, branch.value.key).length > 1)
const choices = computed(() =>
  branch.value ? nextChoices(ctx.branches.value, branch.value, editor.operations.value) : [],
)
const source = computed(() => {
  const id = branch.value?.targetOperationId
  const op = id ? editor.operations.value.get(id) : undefined
  return op ? uomName(op.names, op.code) : ''
})
const statusSuffix = (status: string) => (status === 'ACTIVE' ? '' : `（${t(`status.${status}`)}）`)

function onNext(command: string) {
  const b = branch.value
  if (!b) return
  if (command === 'new') editor.addSegment(b.key)
  else if (command === 'none') editor.setNext(b.key, null)
  else editor.setNext(b.key, command)
}
</script>

<template>
  <div
    v-if="branch"
    class="lane"
    :class="[`kind-${branch.kind}`, `pol-${polarity}`, { active }]"
    :style="{ width: `${data.width}px`, height: `${data.height}px` }"
    :data-test="`lane-${branch.kind}-${branch.kind === 'SEGMENT' ? no(branch.key) : branch.targetOperationId}`"
  >
    <div class="head">
      <template v-if="branch.kind === 'SEGMENT'">
        <i class="dot" />
        <span class="title">{{ t('route.segmentNo', { n: no(branch.key) }) }}</span>
        <span v-if="polarity !== 'NONE'" class="tag">{{ t(dictKey('masterdata.polarity', polarity)) }}</span>
        <span v-if="isMergeTarget" class="tag">{{ t('route.lane.merge') }}</span>
        <span v-if="isFinal" class="tag final">{{ t('route.lane.final') }}</span>
        <span class="spacer" />
        <el-dropdown
          v-if="!ctx.readonly.value"
          trigger="click"
          class="nodrag nopan"
          :data-test="`next-${no(branch.key)}`"
          @command="onNext"
        >
          <el-button size="small" link type="primary" :icon="ArrowRight">
            {{ branch.nextKey ? t('route.segmentNo', { n: no(branch.nextKey) }) : t('route.lane.next') }}
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="new" data-test="next-new">{{ t('route.lane.addNext') }}</el-dropdown-item>
              <el-dropdown-item
                v-for="c in choices"
                :key="c.key"
                :command="c.key"
                :disabled="c.key === branch.nextKey"
                :data-test="`next-to-${no(c.key)}`"
              >
                {{ t('route.lane.mergeTo', { n: no(c.key) }) }}
              </el-dropdown-item>
              <el-dropdown-item v-if="branch.nextKey" command="none" divided>{{ t('route.lane.makeFinal') }}</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </template>
      <template v-else>
        <span class="title">{{ t('route.kind.NG') }} · {{ source }}</span>
        <span class="spacer" />
      </template>
      <el-button
        v-if="!ctx.readonly.value"
        size="small"
        link
        :icon="Close"
        class="nodrag nopan"
        :title="t(branch.kind === 'SEGMENT' ? 'route.removeSegment' : 'route.removeBranch')"
        @click.stop="editor.removeBranch(branch.key)"
      />
    </div>
    <div class="lines nodrag nopan">
      <el-select
        v-if="branch.kind === 'SEGMENT'"
        v-model="branch.lineIds"
        multiple
        collapse-tags
        collapse-tags-tooltip
        filterable
        size="small"
        :disabled="ctx.readonly.value"
        :placeholder="t('route.lane.chooseLines')"
        :class="{ empty: branch.lineIds.length === 0 }"
        :data-test="`lines-${no(branch.key)}`"
      >
        <el-option
          v-for="l in ctx.options.value.lines"
          :key="l.id"
          :value="String(l.id)"
          :label="`${l.name ?? l.code}${statusSuffix(l.status)}`"
        />
      </el-select>
      <span v-else class="muted">{{ t('route.ngLinesHint') }}</span>
    </div>
  </div>
</template>

<style scoped>
.lane {
  box-sizing: border-box;
  padding: 6px 10px;
  border: 1px solid var(--el-border-color);
  border-block-start: 3px solid var(--pol);
  border-radius: 8px;
  background: color-mix(in srgb, var(--pol) 5%, var(--el-bg-color));
  --pol: #6b7d8f;
}
.lane.active {
  border-color: var(--el-color-primary);
  border-block-start-color: var(--el-color-primary);
  box-shadow: 0 0 0 2px var(--el-color-primary-light-7);
}
.pol-CATHODE {
  --pol: #d9534f;
}
.pol-ANODE {
  --pol: #3a7bd5;
}
.kind-NG {
  --pol: var(--el-color-warning);
  border-style: dashed;
  border-block-start-style: solid;
}
.head {
  display: flex;
  align-items: center;
  gap: 4px;
  height: 24px;
  font-size: 12px;
  white-space: nowrap;
}
.head :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
.dot {
  width: 8px;
  height: 8px;
  border-radius: 2px;
  background: var(--pol);
}
.title {
  overflow: hidden;
  font-weight: 600;
  text-overflow: ellipsis;
}
.tag {
  padding: 0 4px;
  border-radius: 3px;
  background: var(--el-fill-color);
  color: var(--el-text-color-regular);
  font-size: 11px;
}
.tag.final {
  background: var(--el-color-success-light-8);
  color: var(--el-color-success-dark-2);
}
.spacer {
  flex: 1;
}
.lines {
  margin-block-start: 4px;
}
.lines :deep(.el-select) {
  width: 100%;
}
.lines .empty :deep(.el-select__wrapper) {
  box-shadow: 0 0 0 1px var(--el-color-danger) inset;
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 11px;
}
</style>
