<script setup lang="ts">
// 编码规则（第一版只做框架）：规则由各模块在代码里声明，客户在这里改格式。
// 格式由几段拼成：固定文本、日期（按工厂时区和换日时间算生产日）、流水号（位数、起始值、归零周期），
// 每段后面可以加分隔符。编辑时实时预览接下来的编号；流水号由数据库保证不重复，用完会报错，不会悄悄变长。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { codeRuleApi, DATE_PATTERNS, SEPARATORS, type CodeFormat, type CodeRuleView, type CodeSegment } from '@/api/codeRule'
import { ApiError } from '@/api/http'
import { showError, showSuccess } from '@/utils/feedback'

const { t } = useI18n()
const rules = ref<CodeRuleView[]>([])
const current = ref<CodeRuleView | null>(null)
const format = ref<CodeFormat>({ dayStart: null, segments: [] })
const preview = ref('')
const previewError = ref('')
const saving = ref(false)
const loading = ref(true)

const dirty = computed(() => current.value !== null && JSON.stringify(format.value) !== JSON.stringify(current.value.format))

function select(rule: CodeRuleView) {
  current.value = rule
  format.value = JSON.parse(JSON.stringify(rule.format)) as CodeFormat
}

async function load() {
  try {
    rules.value = await codeRuleApi.list()
    const again = rules.value.find((r) => r.code === current.value?.code) ?? rules.value[0]
    if (again) select(again)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function add(type: CodeSegment['type']) {
  const segment: CodeSegment =
    type === 'TEXT'
      ? { type, text: 'A', separator: '' }
      : type === 'DATE'
        ? { type, pattern: 'yyyyMMdd', separator: '' }
        : { type, length: 4, start: 1, reset: 'DAILY', separator: '' }
  format.value.segments.push(segment)
}

function move(index: number, step: number) {
  const list = format.value.segments
  const [item] = list.splice(index, 1)
  if (item) list.splice(index + step, 0, item)
}

// 改动后半秒刷新预览（预览不占号）
let timer: ReturnType<typeof setTimeout> | undefined
watch(
  format,
  () => {
    clearTimeout(timer)
    timer = setTimeout(async () => {
      if (!current.value) return
      try {
        const result = await codeRuleApi.preview(current.value.code, format.value)
        preview.value = [result.next, ...result.following].join('，')
        previewError.value = ''
      } catch (error) {
        preview.value = ''
        previewError.value = error instanceof ApiError ? error.message : String(error)
      }
    }, 500)
  },
  { deep: true },
)

async function save() {
  if (!current.value) return
  saving.value = true
  try {
    const saved = await codeRuleApi.save(current.value.code, format.value, current.value.version)
    rules.value = rules.value.map((r) => (r.code === saved.code ? saved : r))
    select(saved)
    showSuccess(t('common.saved'))
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

async function restore() {
  if (!current.value) return
  try {
    await ElMessageBox.confirm(t('codeRule.restoreConfirm'), t('common.confirmTitle'), { type: 'warning' })
  } catch {
    return
  }
  try {
    const saved = await codeRuleApi.reset(current.value.code)
    rules.value = rules.value.map((r) => (r.code === saved.code ? saved : r))
    select(saved)
  } catch (error) {
    showError(error)
  }
}

onMounted(load)
</script>

<template>
  <el-card v-loading="loading">
    <el-alert type="info" :closable="false" :title="t('codeRule.hint')" class="note" />
    <el-empty v-if="!loading && rules.length === 0" :description="t('codeRule.empty')" />
    <div v-else class="layout">
      <aside class="rules">
        <div
          v-for="rule in rules"
          :key="rule.code"
          class="rule"
          :class="{ active: current?.code === rule.code }"
          @click="select(rule)"
        >
          <div>{{ rule.name }}</div>
          <div class="sub">{{ rule.preview }}</div>
        </div>
      </aside>
      <section v-if="current" class="detail">
        <h3>
          {{ current.name }} <small>{{ current.code }}</small>
          <el-tag v-if="current.overridden" size="small" type="warning">{{ t('config.overridden') }}</el-tag>
        </h3>
        <p class="hint">{{ current.hint }}</p>
        <el-form label-width="120px">
          <el-form-item :label="t('codeRule.dayStart')">
            <el-time-select
              v-model="format.dayStart"
              :disabled="!current.canEdit"
              start="00:00"
              end="12:00"
              step="00:30"
              clearable
              :placeholder="'00:00'"
            />
            <span class="field-hint">{{ t('codeRule.dayStartHint') }}</span>
          </el-form-item>
        </el-form>
        <el-table :data="format.segments" border>
          <el-table-column :label="t('codeRule.segmentType')" width="120">
            <template #default="{ row }">{{ t(`codeRule.type.${row.type}`) }}</template>
          </el-table-column>
          <el-table-column :label="t('codeRule.content')">
            <template #default="{ row }">
              <el-input v-if="row.type === 'TEXT'" v-model="row.text" :disabled="!current.canEdit" maxlength="20" style="width: 160px" />
              <el-select v-else-if="row.type === 'DATE'" v-model="row.pattern" :disabled="!current.canEdit" style="width: 160px">
                <el-option v-for="p in DATE_PATTERNS" :key="p" :value="p" :label="p" />
              </el-select>
              <div v-else class="serial">
                <span>{{ t('codeRule.length') }}</span>
                <el-input-number v-model="row.length" :disabled="!current.canEdit" :min="1" :max="12" size="small" />
                <span>{{ t('codeRule.start') }}</span>
                <el-input-number v-model="row.start" :disabled="!current.canEdit" :min="0" size="small" />
                <span>{{ t('codeRule.reset') }}</span>
                <el-select v-model="row.reset" :disabled="!current.canEdit" size="small" style="width: 110px">
                  <el-option v-for="r in ['NEVER', 'DAILY', 'MONTHLY', 'YEARLY']" :key="r" :value="r" :label="t(`codeRule.resetOption.${r}`)" />
                </el-select>
              </div>
            </template>
          </el-table-column>
          <el-table-column :label="t('codeRule.separator')" width="110">
            <template #default="{ row }">
              <el-select v-model="row.separator" :disabled="!current.canEdit">
                <el-option v-for="s in SEPARATORS" :key="s" :value="s" :label="s || t('codeRule.none')" />
              </el-select>
            </template>
          </el-table-column>
          <el-table-column v-if="current.canEdit" width="150">
            <template #default="{ $index }">
              <el-button link :disabled="$index === 0" @click="move($index, -1)">↑</el-button>
              <el-button link :disabled="$index === format.segments.length - 1" @click="move($index, 1)">↓</el-button>
              <el-button link type="danger" @click="format.segments.splice($index, 1)">{{ t('common.delete') }}</el-button>
            </template>
          </el-table-column>
        </el-table>
        <div v-if="current.canEdit" class="add">
          <el-button size="small" @click="add('TEXT')">+ {{ t('codeRule.type.TEXT') }}</el-button>
          <el-button size="small" @click="add('DATE')">+ {{ t('codeRule.type.DATE') }}</el-button>
          <el-button size="small" @click="add('SERIAL')">+ {{ t('codeRule.type.SERIAL') }}</el-button>
        </div>
        <div class="preview">
          <span>{{ t('codeRule.preview') }}</span>
          <strong v-if="preview" data-test="preview">{{ preview }}</strong>
          <el-text v-else type="danger">{{ previewError }}</el-text>
        </div>
        <div v-if="current.canEdit" class="actions">
          <el-button v-if="current.overridden" @click="restore">{{ t('config.restore') }}</el-button>
          <el-button :disabled="!dirty" @click="select(current)">{{ t('menuCustom.discard') }}</el-button>
          <el-button type="primary" :disabled="!dirty" :loading="saving" @click="save">{{ t('common.save') }}</el-button>
        </div>
      </section>
    </div>
  </el-card>
</template>

<style scoped>
.note {
  margin-block-end: 12px;
}
.layout {
  display: flex;
  gap: 16px;
}
.rules {
  inline-size: 240px;
  flex: none;
  border-inline-end: 1px solid var(--el-border-color-lighter);
  padding-inline-end: 12px;
}
.rule {
  padding: 8px;
  cursor: pointer;
  border-radius: 4px;
}
.rule.active,
.rule:hover {
  background: var(--el-fill-color-light);
}
.sub,
.hint,
.field-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.field-hint {
  margin-inline-start: 12px;
}
.detail {
  flex: 1;
  min-inline-size: 0;
}
.detail h3 {
  margin: 0;
}
.detail small {
  font-weight: normal;
  color: var(--el-text-color-secondary);
}
.serial {
  display: flex;
  align-items: center;
  gap: 6px;
}
.add,
.preview,
.actions {
  margin-block-start: 12px;
}
.preview {
  display: flex;
  gap: 8px;
}
.actions {
  display: flex;
  justify-content: flex-end;
}
</style>
