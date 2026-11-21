<script setup lang="ts">
// 一段或一条 NG 分支的属性。
// 段：适用产线、下一段（接一个新段，或者合并到别的段；不选就是最后一段）、产出物料（合并时启用前必填）。
// NG 分支：结束方式、返回点、次数；产线跟着来源那段。
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { NG_ENDS, type FormOptions } from '@/api/route'
import { uomName } from '@/api/uom'
import type { RouteEditor } from './routeEditor'
import { type EditBranch, isMerge, nextChoices, returnChoices, segmentNo } from './routeModel'

const props = defineProps<{
  branch: EditBranch
  branches: EditBranch[]
  options: FormOptions
  editor: RouteEditor
  readonly: boolean
}>()
const { t } = useI18n()

const opLabel = (id: string | null) => {
  const op = id ? props.editor.operations.value.get(id) : undefined
  return op ? `${uomName(op.names, op.code)}（${op.code}）` : (id ?? '')
}
const backChoices = computed(() => returnChoices(props.branches, props.branch))
const choices = computed(() => nextChoices(props.branches, props.branch, props.editor.operations.value))
/** "最后一段"在下拉框里的值（空字符串会被当成没选） */
const FINAL = '__final__'
const merge = computed(() => isMerge(props.branches, props.branch))
const no = (key: string) => segmentNo(props.branches, key)
const statusSuffix = (status: string) => (status === 'ACTIVE' ? '' : `（${t(`status.${status}`)}）`)
</script>

<template>
  <el-form label-position="top" size="small" :disabled="readonly" class="branch-fields">
    <template v-if="branch.kind === 'SEGMENT'">
      <el-form-item :label="t('route.field.lines')" :required="true">
        <el-select
          v-model="branch.lineIds"
          multiple
          filterable
          :placeholder="t('route.lane.chooseLines')"
          data-test="branch-lines"
        >
          <el-option
            v-for="l in options.lines"
            :key="l.id"
            :value="String(l.id)"
            :label="`${l.name ?? l.code}（${l.code}）${statusSuffix(l.status)}`"
          />
        </el-select>
        <div class="hint">{{ t('route.linesHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('route.field.next')">
        <div class="next">
          <el-select
            :model-value="branch.nextKey ?? FINAL"
            data-test="branch-next"
            @update:model-value="(v: string) => editor.setNext(branch.key, v === FINAL ? null : v)"
          >
            <el-option :value="FINAL" :label="t('route.lane.isFinal')" />
            <el-option
              v-for="c in choices"
              :key="c.key"
              :value="c.key"
              :label="t('route.segmentNo', { n: no(c.key) })"
            />
          </el-select>
          <el-button v-if="!readonly" data-test="add-next" @click="editor.addSegment(branch.key)">
            {{ t('route.lane.addNext') }}
          </el-button>
        </div>
        <div class="hint">{{ t('route.nextHint') }}</div>
      </el-form-item>
      <el-form-item v-if="branch.nextKey" :label="t('route.field.output')" :required="merge">
        <el-select v-model="branch.outputMaterialId" filterable clearable data-test="branch-output">
          <el-option
            v-for="p in options.products"
            :key="p.id"
            :value="p.id"
            :label="`${p.name ?? p.code}（${p.code}）${statusSuffix(p.status)}`"
          />
        </el-select>
        <div class="hint">{{ t(merge ? 'route.outputMergeHint' : 'route.outputHint') }}</div>
      </el-form-item>
    </template>
    <template v-if="branch.kind === 'NG'">
      <el-form-item :label="t('route.field.source')">
        <span>{{ opLabel(branch.targetOperationId) }}</span>
      </el-form-item>
      <el-form-item :label="t('route.field.endType')">
        <el-radio-group v-model="branch.endType" data-test="ng-end">
          <el-radio v-for="e in NG_ENDS" :key="e" :value="e">{{ t(`route.ngEnd.${e}`) }}</el-radio>
        </el-radio-group>
      </el-form-item>
      <template v-if="branch.endType === 'RETURN'">
        <el-form-item :label="t('route.field.returnTo')">
          <el-select v-model="branch.returnOperationId">
            <el-option v-for="id in backChoices" :key="id" :value="id" :label="opLabel(id)" />
          </el-select>
        </el-form-item>
        <div class="hint">{{ t('route.refeedHint') }}</div>
      </template>
      <div class="hint">{{ t('route.ngLinesHint') }}</div>
    </template>
    <el-button
      v-if="!readonly"
      size="small"
      type="danger"
      plain
      class="remove"
      data-test="remove-branch"
      @click="editor.removeBranch(branch.key)"
    >
      {{ t(branch.kind === 'SEGMENT' ? 'route.removeSegment' : 'route.removeBranch') }}
    </el-button>
  </el-form>
</template>

<style scoped>
.branch-fields :deep(.el-select) {
  width: 100%;
}
.next {
  display: flex;
  gap: 6px;
  width: 100%;
}
.next :deep(.el-select) {
  flex: 1;
}
.hint {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
.remove {
  margin-block-start: 6px;
}
</style>
