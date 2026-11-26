<script setup lang="ts">
// 出站结果：大按钮 OK / NG。NG 先选不良代码；工序有要人工录入的结果参数时一起填（必填的不填不能提交）。
import { reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import type { TerminalOperation } from '@/api/terminal'
import { collectParams, type ParamValue } from './terminalModel'

const props = defineProps<{ unitCode: string; operation: TerminalOperation }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{
  submit: [value: { result: 'OK' | 'NG'; ngCode?: string; params?: Record<string, string | number | boolean> }]
}>()
const { t, locale } = useI18n()

const texts = reactive<Record<string, string>>({})
const flags = reactive<Record<string, boolean>>({})
const ngCode = ref<string | null>(null)
const choosingNg = ref(false)
const problems = ref<string[]>([])

watch(visible, (open) => {
  if (!open) return
  Object.keys(texts).forEach((k) => delete texts[k])
  Object.keys(flags).forEach((k) => delete flags[k])
  ngCode.value = null
  choosingNg.value = false
  problems.value = []
})

function name(names: Record<string, string>, code: string) {
  return names[locale.value] ?? names['zh-CN'] ?? code
}

function submit(result: 'OK' | 'NG') {
  const values: Record<string, ParamValue> = { ...texts, ...flags }
  const { params, missing, invalid } = collectParams(props.operation.resultParams, values)
  problems.value = [...missing, ...invalid]
  if (problems.value.length > 0) return
  if (result === 'NG' && !ngCode.value) {
    choosingNg.value = true
    return
  }
  emit('submit', {
    result,
    ngCode: result === 'NG' ? (ngCode.value ?? undefined) : undefined,
    params: Object.keys(params).length > 0 ? params : undefined,
  })
  visible.value = false
}

function pickNg(code: string) {
  ngCode.value = code
  submit('NG')
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('production.terminal.resultTitle', { code: unitCode })" width="640px">
    <el-form v-if="operation.resultParams.length > 0" label-width="150px" class="params" @submit.prevent>
      <el-form-item
        v-for="p in operation.resultParams"
        :key="p.code"
        :label="name(p.names, p.code)"
        :required="p.required"
        :error="problems.includes(p.code) ? t('production.terminal.paramInvalid') : ''"
      >
        <el-switch v-if="p.dataType === 'BOOLEAN'" v-model="flags[p.code]" />
        <el-input v-else v-model="texts[p.code]" size="large" :data-test="`param-${p.code}`">
          <template v-if="p.unit" #append>{{ p.unit }}</template>
        </el-input>
      </el-form-item>
    </el-form>

    <div v-if="choosingNg" class="ng-codes">
      <div class="ng-title">{{ t('production.terminal.chooseNg') }}</div>
      <el-button
        v-for="n in operation.ngCodes"
        :key="n.code"
        size="large"
        class="ng-code"
        :data-test="`ng-${n.code}`"
        @click="pickNg(n.code)"
      >
        {{ n.code }} {{ name(n.names, '') }}
      </el-button>
      <el-empty v-if="operation.ngCodes.length === 0" :description="t('production.terminal.noNgCodes')" />
    </div>

    <div v-else class="results">
      <button type="button" class="big ok" data-test="result-ok" @click="submit('OK')">OK</button>
      <button type="button" class="big ng" data-test="result-ng" @click="submit('NG')">NG</button>
    </div>
  </el-dialog>
</template>

<style scoped>
.params {
  margin-bottom: 8px;
}
.results {
  display: flex;
  gap: 16px;
}
.big {
  flex: 1;
  height: 96px;
  border: none;
  border-radius: 12px;
  font-size: 32px;
  font-weight: 600;
  color: #fff;
  cursor: pointer;
}
.big.ok {
  background: var(--el-color-success);
}
.big.ng {
  background: var(--el-color-danger);
}
.ng-title {
  margin-bottom: 12px;
  color: var(--el-text-color-secondary);
}
.ng-codes {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}
.ng-title {
  flex-basis: 100%;
}
.ng-code {
  margin: 0;
  min-width: 160px;
  height: 56px;
  font-size: 16px;
}
</style>
