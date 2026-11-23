<script setup lang="ts">
// BOM 编辑页（2026-11-21 决策）：/masterdata/boms/:id（新建是 new）。
// - 上面是表头：产品、用途、版本、基本数量和单位、生效日期；产品和用途保存后不能改；
// - 下面两个标签页："物料清单"（主料 + 替代料）和"多层展开"（只读，按保存后的数据）；
// - 草稿、启用、停用的版本都能直接改，改动记在"变更记录"里；启用的版本改完也要是完整的。
import { ElMessage, ElMessageBox } from 'element-plus'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { BOM_USAGES, bomApi, type BomUsage, type BomView, type FormOptions, type OperationGroup } from '@/api/bom'
import { uomLabel } from '@/api/uom'
import DataStatusTag from '@/components/status/DataStatusTag.vue'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import CopyVersionDialog from '@/components/version/CopyVersionDialog.vue'
import BomChanges from './BomChanges.vue'
import BomItemTable from './BomItemTable.vue'
import BomTree from './BomTree.vue'
import { type EditItem, convertibleUnits, defaultUnit, fromView, itemErrors, toInputs } from './bomModel'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()
const session = useSessionStore()
const canCreate = session.can('masterdata.bom.create')
const canEdit = session.can('masterdata.bom.edit')

const loading = ref(false)
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const current = ref<BomView | null>(null)
const options = ref<FormOptions>({ materials: [], operations: [], units: [] })
const groups = ref<OperationGroup[]>([])
const tab = ref<'items' | 'tree'>('items')
const changesVisible = ref(false)
const form = reactive({
  materialId: null as string | null,
  usage: 'STANDARD' as BomUsage,
  revision: '',
  baseQuantity: 1 as number | null,
  baseUnit: null as string | null,
  effectiveDate: today() as string | null,
  remark: '',
})
const items = ref<EditItem[]>([])
let saved = ''

const readonly = computed(() => (current.value ? !canEdit : !canCreate))
const products = computed(() => options.value.materials.filter((m) => m.type === 'PRODUCT'))
const product = computed(() => options.value.materials.find((m) => m.id === form.materialId))
const baseUnits = computed(() =>
  convertibleUnits(product.value, options.value.units).map(
    (code) => options.value.units.find((u) => u.code === code) ?? { code, names: {} },
  ),
)
const snapshot = () => JSON.stringify([form, items.value])
const dirty = computed(() => !readonly.value && snapshot() !== saved)
const title = computed(() =>
  current.value
    ? `${current.value.materialName ?? ''}（${current.value.materialCode ?? ''}）/ ${t(`bom.usage.${current.value.usage}`)} / ${current.value.revision}`
    : t('bom.createTitle'),
)

onMounted(load)

function today() {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

async function load() {
  loading.value = true
  try {
    const id = route.params.id as string
    const [opts, detail] = await Promise.all([bomApi.formOptions(), id === 'new' ? Promise.resolve(null) : bomApi.get(id)])
    options.value = opts
    fill(detail)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

function fill(b: BomView | null) {
  current.value = b
  Object.assign(form, {
    materialId: b?.materialId ?? null,
    usage: b?.usage ?? 'STANDARD',
    revision: b?.revision ?? '',
    baseQuantity: b?.baseQuantity ?? 1,
    baseUnit: b?.baseUnit ?? null,
    effectiveDate: b ? b.effectiveDate : today(),
    remark: b?.remark ?? '',
  })
  items.value = fromView(b?.items ?? [])
  saved = snapshot()
}

// 换了产品：重新取工序分组；基本单位换算不了就换成新产品的 BOM 默认单位
watch(
  () => form.materialId,
  async (id) => {
    groups.value = []
    if (!id) return
    // 只有新建时能换产品；打开已有的 BOM 时不动它的基本单位
    const allowed = convertibleUnits(product.value, options.value.units)
    if (!current.value && (!form.baseUnit || !allowed.includes(form.baseUnit))) {
      form.baseUnit = defaultUnit(product.value)
    }
    try {
      groups.value = await bomApi.operationGroups(id)
    } catch (error) {
      showError(error)
    }
  },
)

async function save(activate = false) {
  if (!form.materialId) {
    errors.value = { materialId: t('bom.productRequired') }
    return
  }
  const problems = itemErrors(items.value)
  if (problems.size > 0) {
    ElMessage.warning(t('bom.fixFirst', { text: t([...problems.values()][0]!) }))
    return
  }
  saving.value = true
  errors.value = {}
  const body = {
    revision: form.revision.trim(),
    baseQuantity: form.baseQuantity,
    baseUnit: form.baseUnit,
    effectiveDate: form.effectiveDate,
    items: toInputs(items.value),
    remark: form.remark.trim() || null,
  }
  try {
    const b = current.value
    let result: BomView
    if (b) {
      result = await bomApi.update(b.id, { ...body, ext: b.ext, version: b.version })
      // 保存已经成功：先按新数据刷新，启用被拒绝时页面上的版本号也是新的
      fill(result)
      if (activate) {
        await bomApi.activate([b.id])
        result = await bomApi.get(b.id)
      }
    } else {
      result = await bomApi.create({ ...body, materialId: form.materialId, usage: form.usage, ext: {}, activate })
    }
    showSuccess(t(activate ? 'common.activated' : 'common.saved'))
    fill(result)
    if (!b) router.replace({ name: 'bom-edit', params: { id: result.id } })
    else treeRef.value?.load()
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

const treeRef = ref<InstanceType<typeof BomTree> | null>(null)

// 复制为新版本：可以复制给别的产品
const copyVisible = ref(false)

async function submitCopy(productId: string, revision: string) {
  try {
    const created = await bomApi.copy(current.value!.id, revision, productId)
    showSuccess(t('bom.copied'))
    await router.push({ name: 'bom-edit', params: { id: created.id } })
    fill(created)
  } catch (error) {
    showError(error)
    throw error
  }
}

onBeforeRouteLeave(async () => {
  if (!dirty.value) return true
  try {
    await ElMessageBox.confirm(t('bom.leaveConfirm'), t('common.confirmTitle'), { type: 'warning' })
    return true
  } catch {
    return false
  }
})
</script>

<template>
  <el-card v-loading="loading">
    <div class="header">
      <el-button link @click="router.push({ name: 'bom' })">← {{ t('bom.backToList') }}</el-button>
      <span class="title">{{ title }}</span>
      <template v-if="current">
        <DataStatusTag :status="current.status" :missing="current.missing" />
        <el-tag v-if="current.source === 'ERP'" size="small" effect="plain">{{ t('bom.source.ERP') }}</el-tag>
      </template>
      <span class="spacer" />
      <el-button v-if="current" data-test="changes" @click="changesVisible = true">{{ t('bom.change.title') }}</el-button>
      <template v-if="!readonly">
        <template v-if="!current || current.status === 'DRAFT'">
          <el-button :loading="saving" data-test="save" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="save-activate" @click="save(true)">
            {{ t('common.saveAndActivate') }}
          </el-button>
        </template>
        <el-button v-else type="primary" :loading="saving" data-test="save" @click="save(false)">{{ t('common.save') }}</el-button>
      </template>
      <el-button v-if="current && canCreate" data-test="copy" @click="copyVisible = true">{{ t('bom.copy') }}</el-button>
    </div>

    <el-alert v-if="current && current.status !== 'DRAFT' && !readonly" type="info" :closable="false" :title="t('bom.activeEditHint')" class="note" />
    <el-alert
      v-if="current && current.missing.length > 0"
      type="warning"
      :closable="false"
      class="note"
      :title="t('bom.missingHint', { fields: current.missing.map((f) => t(`bom.missing.${f}`)).join('、') })"
    />

    <el-form label-width="auto" :disabled="readonly" class="basic" @submit.prevent>
      <el-form-item :label="t('bom.field.product')" required :error="errors.materialId">
        <el-select v-model="form.materialId" filterable :disabled="!!current" class="wide" data-test="product">
          <el-option
            v-for="p in products"
            :key="p.id"
            :value="p.id"
            :label="`${p.name ?? p.code}（${p.code}）${p.status === 'ACTIVE' ? '' : `（${t(`status.${p.status}`)}）`}`"
          />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('bom.field.usage')" required>
        <el-radio-group v-model="form.usage" :disabled="!!current" data-test="usage">
          <el-radio-button v-for="u in BOM_USAGES" :key="u" :value="u">{{ t(`bom.usage.${u}`) }}</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item :label="t('bom.field.revision')" required :error="errors.revision">
        <el-input v-model="form.revision" maxlength="20" style="width: 120px" data-test="revision" />
      </el-form-item>
      <el-form-item :label="t('bom.field.base')" required :error="errors.baseQuantity">
        <el-input-number v-model="form.baseQuantity" :min="0.000001" :controls="false" style="width: 110px" data-test="base-quantity" />
        <el-select v-model="form.baseUnit" style="width: 130px; margin-inline-start: 6px" data-test="base-unit">
          <el-option v-for="u in baseUnits" :key="u.code" :value="u.code" :label="uomLabel(u)" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('bom.field.effectiveDate')" required>
        <el-date-picker v-model="form.effectiveDate" type="date" value-format="YYYY-MM-DD" style="width: 150px" data-test="effective-date" />
      </el-form-item>
      <el-form-item :label="t('bom.field.remark')">
        <el-input v-model="form.remark" maxlength="500" style="width: 240px" />
      </el-form-item>
    </el-form>
    <div class="base-hint">{{ t('bom.baseHint') }}</div>

    <el-tabs v-model="tab">
      <el-tab-pane :label="t('bom.tab.items')" name="items">
        <BomItemTable
          v-model:items="items"
          :options="options"
          :groups="groups"
          :readonly="readonly"
          :parent-id="form.materialId"
          :rework="form.usage === 'REWORK'"
        />
      </el-tab-pane>
      <el-tab-pane :label="t('bom.tab.tree')" name="tree" :disabled="!current">
        <BomTree v-if="current && tab === 'tree'" ref="treeRef" :bom-id="current.id" :dirty="dirty" :top-label="`1 ${current.baseUnit ?? ''} ${current.materialName ?? current.materialCode ?? ''}`" />
      </el-tab-pane>
    </el-tabs>

    <BomChanges v-if="current" v-model="changesVisible" :bom-id="current.id" />
    <CopyVersionDialog
      v-if="current"
      v-model="copyVisible"
      :source="title"
      :products="products"
      :product-id="current.materialId"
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
.wide {
  width: 260px;
}
.base-hint {
  margin-block: -8px 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
</style>
