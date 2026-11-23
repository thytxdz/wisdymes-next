<script setup lang="ts">
// 工艺流程编辑页（2026-11-20 决策）。流程图要大画布，所以不用弹窗，用单独的页面：/masterdata/routes/:id（新建是 new）。
// - 上面是基本信息（产品、版本、名称），下面是流程：可以在"流程图"和"表格"两种视图之间切换，改的是同一份数据；
// - 只有草稿能改；启用过的版本只读，要改就"复制为新版本"；
// - 工序在所属段的产线上没有工位只提示（按当前编辑的内容实时算），不阻止启用。
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { routeApi, type FormOptions, type RouteView } from '@/api/route'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import CopyVersionDialog from '@/components/version/CopyVersionDialog.vue'
import { LOCALES } from '@/locales'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import RouteGraph from './RouteGraph.vue'
import RouteTable from './RouteTable.vue'
import { useRouteEditor } from './routeEditor'
import {
  type EditBranch,
  type EditLimit,
  fromView,
  limitError,
  stepError,
  limitsFromView,
  liveGaps,
  toInputs,
  toLimitInputs,
} from './routeModel'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const canCreate = session.can('masterdata.route.create')
const canEdit = session.can('masterdata.route.edit')

const loading = ref(false)
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const current = ref<RouteView | null>(null)
const options = ref<FormOptions>({ products: [], operations: [], lines: [], units: [] })
const view = ref<'graph' | 'table'>('graph')
const form = reactive({ productId: null as string | null, revision: '', names: {} as Record<string, string>, remark: '' })
const branches = ref<EditBranch[]>(fromView([]))
/** 跨工序时间限制 */
const limits = ref<EditLimit[]>([])
const editor = useRouteEditor(branches, options)
let saved = ''

const readonly = computed(() =>
  current.value ? current.value.status !== 'DRAFT' || !canEdit : !canCreate,
)
const gapMap = computed(() => liveGaps(branches.value, editor.operations.value))
const gaps = computed(() => new Set(gapMap.value.keys()))
// 没有工位的提示：最多列 5 个，其余说"等 N 个"
const gapText = computed(() => {
  const lineCode = (id: string) => options.value.lines.find((l) => String(l.id) === id)?.code ?? id
  const list = [...gapMap.value].map(
    ([opId, lines]) => `${editor.operations.value.get(opId)?.code ?? opId}（${lines.map(lineCode).join('、')}）`,
  )
  if (list.length <= 5) return list.join('、')
  return `${list.slice(0, 5).join('、')} ${t('route.andMore', { n: list.length })}`
})
const productName = computed(() => {
  const p = options.value.products.find((x) => x.id === form.productId)
  return p ? `${p.name ?? p.code}` : ''
})
const snapshot = () => JSON.stringify([form, branches.value, limits.value])
const dirty = computed(() => !readonly.value && snapshot() !== saved)

onMounted(load)

async function load() {
  loading.value = true
  try {
    const id = route.params.id as string
    const [opts, detail] = await Promise.all([
      routeApi.formOptions(),
      id === 'new' ? Promise.resolve(null) : routeApi.get(id),
    ])
    options.value = opts
    fill(detail)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function fill(r: RouteView | null) {
  current.value = r
  Object.assign(form, {
    productId: r?.productId ?? null,
    revision: r?.revision ?? '',
    names: Object.fromEntries(LOCALES.map((l) => [l.value, r?.names[l.value] ?? ''])),
    remark: r?.remark ?? '',
  })
  branches.value = fromView(r?.branches ?? [])
  limits.value = limitsFromView(r?.timeLimits ?? [])
  editor.selection.value = null
  saved = snapshot()
}

async function save(activate = false) {
  if (!form.productId) {
    errors.value = { productId: t('route.productRequired') }
    return
  }
  // 步骤字段、时间限制有问题时先在页面上改正（规则和后端一样，省得保存后才报错）
  for (const step of branches.value.flatMap((b) => b.steps)) {
    const problem = stepError(step)
    if (problem) {
      const code = options.value.operations.find((o) => o.id === step.operationId)?.code ?? step.operationId
      ElMessage.warning(t('route.stepFixFirst', { code, text: t(problem) }))
      return
    }
  }
  const bad = limits.value.findIndex((_, i) => limitError(branches.value, limits.value, i))
  if (bad >= 0) {
    ElMessage.warning(t('route.limit.fixFirst', { row: bad + 1, text: t(limitError(branches.value, limits.value, bad)!) }))
    return
  }
  saving.value = true
  errors.value = {}
  const body = {
    productId: form.productId,
    revision: form.revision.trim(),
    names: form.names,
    remark: form.remark,
    branches: toInputs(branches.value),
    timeLimits: toLimitInputs(limits.value),
  }
  try {
    const r = current.value
    let result: RouteView
    if (r) {
      result = await routeApi.update(r.id, { ...body, ext: r.ext, version: r.version })
      if (activate) {
        await routeApi.activate([r.id])
        result = await routeApi.get(r.id)
      }
    } else {
      result = await routeApi.create({ ...body, ext: {}, activate })
    }
    showSuccess(t(activate ? 'common.activated' : 'common.saved'))
    fill(result)
    if (!r) router.replace({ name: 'route-edit', params: { id: result.id } })
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

// 复制为新版本：可以复制给别的产品
const copyVisible = ref(false)

async function submitCopy(productId: string, revision: string) {
  try {
    const created = await routeApi.copy(current.value!.id, revision, productId)
    showSuccess(t('route.copied'))
    await router.push({ name: 'route-edit', params: { id: created.id } })
    fill(created)
  } catch (error) {
    showError(error)
    throw error
  }
}

onBeforeRouteLeave(async () => {
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm(t('route.leaveConfirm'), t('common.confirmTitle'), { type: 'warning' })
    return true
  } catch {
    return false
  }
})
</script>

<template>
  <el-card v-loading="loading">
    <div class="header">
      <el-button link @click="router.push({ name: 'route' })">← {{ t('route.backToList') }}</el-button>
      <span class="title">
        {{ current ? `${current.productCode ?? ''} / ${current.revision}` : t('route.createTitle') }}
      </span>
      <DataStatusTag v-if="current" :status="current.status" :missing="current.missing" />
      <span class="spacer" />
      <el-radio-group v-model="view" size="small" data-test="view-switch">
        <el-radio-button value="graph">{{ t('route.view.graph') }}</el-radio-button>
        <el-radio-button value="table">{{ t('route.view.table') }}</el-radio-button>
      </el-radio-group>
      <template v-if="!readonly">
        <el-button :loading="saving" data-test="save" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
        <el-button type="primary" :loading="saving" data-test="save-activate" @click="save(true)">
          {{ t('common.saveAndActivate') }}
        </el-button>
      </template>
      <el-button v-if="current && canCreate" data-test="copy" @click="copyVisible = true">
        {{ t('route.copy') }}
      </el-button>
    </div>

    <el-alert v-if="current && current.status !== 'DRAFT'" type="info" :closable="false" :title="t('route.lockedHint')" class="note" />
    <el-alert
      v-if="current && current.missing.length > 0"
      type="warning"
      :closable="false"
      class="note"
      :title="t('route.missingHint', { fields: current.missing.map((f) => t(`route.missing.${f}`)).join('、') })"
    />
    <el-alert v-if="gapText" type="warning" :closable="false" class="note" :title="t('route.gapHint', { list: gapText })" />

    <el-form label-width="auto" :disabled="readonly" class="basic" @submit.prevent>
      <el-form-item :label="t('route.field.product')" required :error="errors.productId">
        <el-select v-model="form.productId" filterable :disabled="!!current && current.status !== 'DRAFT'" data-test="product">
          <el-option
            v-for="p in options.products"
            :key="p.id"
            :value="p.id"
            :label="`${p.name ?? p.code}（${p.code}）${p.status === 'ACTIVE' ? '' : `（${t(`status.${p.status}`)}）`}`"
          />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('route.field.revision')" required :error="errors.revision">
        <el-input v-model="form.revision" maxlength="20" style="width: 140px" data-test="revision" />
      </el-form-item>
      <el-form-item
        v-for="(l, i) in LOCALES"
        :key="l.value"
        :label="t('route.field.nameIn', { lang: l.label })"
        :required="i === 0"
        :error="i === 0 ? errors.names : undefined"
      >
        <el-input v-model="form.names[l.value]" maxlength="100" style="width: 220px" />
      </el-form-item>
      <el-form-item :label="t('route.field.remark')">
        <el-input v-model="form.remark" maxlength="500" style="width: 260px" />
      </el-form-item>
    </el-form>

    <RouteGraph
      v-if="view === 'graph'"
      v-model:limits="limits"
      :branches="branches"
      :options="options"
      :editor="editor"
      :readonly="readonly"
      :gaps="gaps"
      :product-name="productName"
    />
    <RouteTable v-else v-model:limits="limits" :branches="branches" :options="options" :editor="editor" :readonly="readonly" :gaps="gaps" />
    <CopyVersionDialog
      v-if="current"
      v-model="copyVisible"
      :source="`${current.productCode ?? ''} / ${current.revision}`"
      :products="options.products"
      :product-id="current.productId"
      :submit="submitCopy"
    />
  </el-card>
</template>

<style scoped>
.header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-block-end: 12px;
}
.header :deep(.el-button + .el-button) {
  margin-inline-start: 0;
}
.title {
  font-size: 16px;
  font-weight: 600;
}
.spacer {
  flex: 1;
}
.note {
  margin-block-end: 10px;
}
.basic {
  display: flex;
  flex-wrap: wrap;
  column-gap: 8px;
}
.basic :deep(.el-select) {
  width: 260px;
}
</style>
