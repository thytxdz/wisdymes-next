<script setup lang="ts">
// 工单工艺快照（2026-11-29，用户定）：下达时从基础数据复制工艺标准和配方（像从主线打分支），
// 生产中要改工艺就在这里升版——改值、填原因，新版立即生效，旧版同时失效。过站时系统自动记下当时的版本。
import { ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  workOrderSpecApi,
  type OperationSpec,
  type SpecItem,
  type SpecItemChange,
  type SpecRevision,
} from '@/api/planning'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ workOrderId: string; editable: boolean }>()
const { t, d, locale } = useI18n()

const revisions = ref<SpecRevision[]>([])
const viewing = ref<number | null>(null)
const items = ref<OperationSpec[]>([])
const loading = ref(false)
const editing = ref(false)
const reason = ref('')
// 编辑中的值：项 ID → 新值（字符串，方便输入）
const edits = reactive<Record<string, { lower: string; target: string; upper: string; targetText: string }>>({})

const active = computed(() => revisions.value.find((r) => r.status === 'ACTIVE') ?? null)
const changedCount = computed(() => changes().length)

async function load(rev?: number) {
  loading.value = true
  try {
    revisions.value = await workOrderSpecApi.revisions(props.workOrderId)
    viewing.value = rev ?? active.value?.revision ?? null
    items.value = viewing.value ? await workOrderSpecApi.items(props.workOrderId, viewing.value) : []
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function str(v: number | null | undefined) {
  return v === null || v === undefined ? '' : String(Number(v))
}

function startEdit() {
  if (!active.value) return
  load(active.value.revision).then(() => {
    Object.keys(edits).forEach((k) => delete edits[k])
    items.value.forEach((op) =>
      [...op.limits, ...op.settings].forEach((it) => {
        edits[it.id] = { lower: str(it.lower), target: str(it.target), upper: str(it.upper), targetText: it.targetText ?? '' }
      }),
    )
    reason.value = ''
    editing.value = true
  })
}

function num(v: string): number | null {
  const s = v.trim()
  return s === '' ? null : Number(s)
}

/** 和当前版本比，改了值的项 */
function changes(): SpecItemChange[] {
  if (!editing.value) return []
  const out: SpecItemChange[] = []
  items.value.forEach((op) =>
    [...op.limits, ...op.settings].forEach((it) => {
      const e = edits[it.id]
      if (!e) return
      const c = { itemId: it.id, lower: num(e.lower), target: num(e.target), upper: num(e.upper), targetText: e.targetText.trim() || null }
      if (c.lower !== (it.lower == null ? null : Number(it.lower)) || c.target !== (it.target == null ? null : Number(it.target))
        || c.upper !== (it.upper == null ? null : Number(it.upper)) || c.targetText !== (it.targetText ?? null)) {
        out.push(c)
      }
    }),
  )
  return out
}

async function save() {
  try {
    await ElMessageBox.confirm(t('planning.workOrder.spec.confirm'), { type: 'warning' })
  } catch {
    return
  }
  try {
    const r = await workOrderSpecApi.upgrade(props.workOrderId, reason.value, changes())
    editing.value = false
    showSuccess(t('planning.workOrder.spec.upgraded', { n: r.revision }))
    await load()
  } catch (error) {
    showError(error)
  }
}

function name(it: SpecItem) {
  return it.names[locale.value] ?? it.names['zh-CN'] ?? it.paramCode
}

function fmt(v: string) {
  return d(new Date(v), 'long')
}

onMounted(() => load())
</script>

<template>
  <el-card v-loading="loading" data-test="spec-card">
    <template #header>
      <div class="head">
        <span>
          {{ t('planning.workOrder.spec.title') }}
          <el-tag v-if="active" size="small" type="success" class="ml">v{{ active.revision }} · {{ t('planning.workOrder.spec.current') }}</el-tag>
        </span>
        <span v-if="editable && active && items.length">
          <template v-if="editing">
            <el-button size="small" @click="editing = false">{{ t('planning.workOrder.spec.cancel') }}</el-button>
            <el-button size="small" type="primary" :disabled="!reason.trim() || !changedCount" data-test="spec-save" @click="save">
              {{ t('planning.workOrder.spec.save') }}
            </el-button>
          </template>
          <el-button v-else size="small" type="primary" plain data-test="spec-change" @click="startEdit">
            {{ t('planning.workOrder.spec.change') }}
          </el-button>
        </span>
      </div>
    </template>
    <p class="sub">{{ t('planning.workOrder.spec.hint') }}</p>

    <el-table :data="revisions" border size="small" class="revs" data-test="spec-revisions">
      <el-table-column :label="t('planning.workOrder.spec.revision')" width="90">
        <template #default="{ row }">
          <el-button link :type="row.revision === viewing ? 'primary' : 'default'" :disabled="editing" @click="load(row.revision)">
            v{{ row.revision }}
          </el-button>
        </template>
      </el-table-column>
      <el-table-column width="90">
        <template #default="{ row }">
          <el-tag size="small" :type="row.status === 'ACTIVE' ? 'success' : 'info'">
            {{ row.status === 'ACTIVE' ? t('planning.workOrder.spec.current') : t('planning.workOrder.spec.superseded') }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('planning.workOrder.spec.reason')" min-width="240">
        <template #default="{ row }">
          {{ row.reason ?? t('planning.workOrder.spec.initial') }}
          <span v-if="!row.reason && row.standardRevision" class="sub">{{ t('planning.workOrder.spec.source', { rev: row.standardRevision }) }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="t('planning.workOrder.spec.items')" prop="itemCount" width="70" align="right" />
      <el-table-column :label="t('planning.workOrder.spec.by')" prop="createdBy" width="100" />
      <el-table-column :label="t('planning.workOrder.spec.at')" width="170">
        <template #default="{ row }">{{ fmt(row.createdAt) }}</template>
      </el-table-column>
    </el-table>

    <el-input
      v-if="editing"
      v-model="reason"
      type="textarea"
      :rows="2"
      :placeholder="t('planning.workOrder.spec.reasonPlaceholder')"
      class="reason"
      data-test="spec-reason"
    />
    <div v-if="editing" class="sub">{{ t('planning.workOrder.spec.changed', { n: changedCount }) }}</div>

    <el-empty v-if="!items.length && !loading" :description="t('planning.workOrder.spec.empty')" :image-size="60" />
    <el-collapse v-else>
      <el-collapse-item v-for="op in items" :key="op.operationId" :name="op.operationId">
        <template #title>
          <b>{{ op.operationCode }}</b>
          <span class="sub">{{ t('planning.workOrder.spec.limits') }} {{ op.limits.length }} · {{ t('planning.workOrder.spec.settings') }} {{ op.settings.length }}</span>
        </template>
        <template v-for="group in [{ key: 'limits', list: op.limits }, { key: 'settings', list: op.settings }]" :key="group.key">
          <div v-if="group.list.length" class="group">
            <div class="group-title">{{ t(`planning.workOrder.spec.${group.key}`) }}</div>
            <el-table :data="group.list" border size="small" max-height="360">
              <el-table-column :label="t('planning.workOrder.spec.code')" prop="paramCode" width="80" />
              <el-table-column :label="t('planning.workOrder.spec.name')" min-width="200">
                <template #default="{ row }">{{ name(row) }}</template>
              </el-table-column>
              <el-table-column v-for="f in ['lower', 'target', 'upper']" :key="f" :label="t(`planning.workOrder.spec.${f}`)" width="120" align="right">
                <template #default="{ row }">
                  <el-input v-if="editing && edits[row.id]" v-model="edits[row.id]![f as 'lower']" size="small" />
                  <span v-else>{{ str(row[f]) }}</span>
                </template>
              </el-table-column>
              <el-table-column :label="t('planning.workOrder.spec.text')" width="120">
                <template #default="{ row }">
                  <el-input v-if="editing && edits[row.id]" v-model="edits[row.id]!.targetText" size="small" />
                  <span v-else>{{ row.targetText ?? '' }}</span>
                </template>
              </el-table-column>
              <el-table-column :label="t('planning.workOrder.spec.unit')" prop="unit" width="80" />
            </el-table>
          </div>
        </template>
      </el-collapse-item>
    </el-collapse>
  </el-card>
</template>

<style scoped>
.head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.ml {
  margin-left: 8px;
}
.sub {
  margin: 0 0 8px;
  margin-left: 6px;
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}
p.sub {
  margin-left: 0;
}
.revs {
  margin-bottom: 12px;
}
.reason {
  margin-bottom: 4px;
}
.group {
  margin-bottom: 10px;
}
.group-title {
  margin: 4px 0 6px;
  font-weight: 500;
}
</style>
