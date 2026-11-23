<script setup lang="ts">
// 物料新建/编辑弹窗。字段校验以后端为准：后端返回的字段错误显示在对应输入框下面。
// 新建时有"保存为草稿"和"保存并启用"两个按钮；编码只有草稿时能改。
// 单位（2026-11-17 决策）：基本单位从计量单位里选（启用后不能改）；和基本单位同类别的单位自动换算，
// 跨类别的（卷、桶、箱……）在"物料换算"里维护；库存默认单位、BOM 默认单位只能选能换算的，不选就是基本单位。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { materialApi, SUPPLIER_TYPE_OF, type MaterialView } from '@/api/material'
import { buildGroupTree, materialGroupApi, type MaterialGroupView } from '@/api/materialGroup'
import { supplierApi, type SupplierOption } from '@/api/partner'
import { uomApi, uomLabel, type UomOption } from '@/api/uom'
import { codeEditable } from '@/components/status/dataStatus'
import { dictKey } from '@/stores/dict'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import { SCOPES, type MaterialScope } from './materialScope'

const props = withDefaults(defineProps<{ material: MaterialView | null; scope?: MaterialScope }>(), {
  scope: 'material',
})
const scope = computed(() => SCOPES[props.scope])
const p = computed(() => scope.value.i18n)
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const isEdit = computed(() => props.material !== null)
const codeLocked = computed(() => !codeEditable(props.material?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})

const form = reactive({
  code: '',
  name: '',
  spec: '',
  revision: '',
  groupId: null as string | null,
  supplierIds: [] as string[],
  unit: null as string | null,
  stockUnit: null as string | null,
  bomUnit: null as string | null,
  conversions: [] as { unit: string | null; factor: number | null }[],
  remark: '',
})

const units = ref<UomOption[]>([])
const groups = ref<MaterialGroupView[]>([])
const suppliers = ref<SupplierOption[]>([])
/**
 * 供应商选项：启用的、类型对得上的供应商（物料 → 物料类，工装备件 → 工装备件类），
 * 加上已经关联着的（后来停用了或去掉了这个类型的，不然编辑时会显示成 ID）
 */
const supplierOptions = computed(() => {
  const wanted = derivedType.value ? SUPPLIER_TYPE_OF[derivedType.value] : null
  const options = suppliers.value
    .filter((s) => wanted !== null && s.supplierTypes.includes(wanted))
    .map((s) => ({ id: s.id, label: `${s.name ?? s.code}（${s.code}）` }))
  for (const s of props.material?.suppliers ?? []) {
    if (!options.some((o) => o.id === s.id)) options.push({ id: s.id, label: `${s.name ?? s.code}（${s.code}）` })
  }
  return options
})
/** 只能选这个页面管理的物料类型的物料组（停用的组不能选） */
const groupTree = computed(() =>
  buildGroupTree(
    groups.value,
    (g) => g.status !== 'INACTIVE' && !!g.effectiveMaterialType && scope.value.types.includes(g.effectiveMaterialType),
  ),
)
/** 选中的物料组带出的物料类型 */
const derivedType = computed(() => groups.value.find((g) => g.id === form.groupId)?.effectiveMaterialType ?? null)
const unitOf = computed(() => new Map(units.value.map((u) => [u.code, u])))
const base = computed(() => (form.unit ? unitOf.value.get(form.unit) : undefined))
/** 和基本单位同一类别、能自动换算的单位（包装类没有通用换算） */
const sameCategory = (code: string) => {
  const u = unitOf.value.get(code)
  return !!u && !!base.value && base.value.category !== 'PACKAGE' && u.category === base.value.category
}
/** 物料换算里可以选的单位：和基本单位不同类别的 */
const conversionOptions = computed(() => units.value.filter((u) => u.code !== form.unit && !sameCategory(u.code)))
/** 默认单位可以选的：同类别的单位 + 物料换算过的单位 */
const defaultUnitOptions = computed(() => {
  const converted = new Set(form.conversions.map((c) => c.unit))
  return units.value.filter((u) => u.code === form.unit || sameCategory(u.code) || converted.has(u.code))
})
const baseLocked = computed(() => !codeEditable(props.material?.status))

function addConversion() {
  form.conversions.push({ unit: null, factor: null })
}

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const m = props.material
  Object.assign(form, {
    code: m?.code ?? '',
    name: m?.name ?? '',
    spec: m?.spec ?? '',
    revision: m?.revision ?? '',
    groupId: m?.groupId ?? null,
    supplierIds: (m?.suppliers ?? []).map((s) => s.id),
    unit: m?.unit ?? null,
    stockUnit: m?.stockUnit ?? null,
    bomUnit: m?.bomUnit ?? null,
    conversions: (m?.conversions ?? []).map((c) => ({ unit: c.unit, factor: c.factor })),
    remark: m?.remark ?? '',
  })
  uomApi
    .options()
    .then((list) => (units.value = list))
    .catch(showError)
  materialGroupApi
    .list()
    .then((list) => (groups.value = list))
    .catch(showError)
  if (props.scope === 'material') {
    supplierApi
      .options()
      .then((list) => (suppliers.value = list))
      .catch(showError)
  }
})

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const body = {
    ...form,
    groupId: form.groupId ?? undefined,
    unit: form.unit ?? undefined,
    stockUnit: form.stockUnit ?? undefined,
    bomUnit: form.bomUnit ?? undefined,
    // 没选单位或没填系数的空行不提交
    // 产品页面不管供应商：不传就是不改
    supplierIds: props.scope === 'material' ? form.supplierIds : undefined,
    conversions: form.conversions
      .filter((c) => c.unit && c.factor)
      .map((c) => ({ unit: c.unit as string, factor: c.factor as number })),
  }
  try {
    const m = props.material
    if (m) {
      await materialApi.update(m.id, { ...body, ext: m.ext, version: m.version })
    } else {
      await materialApi.create({ ...body, ext: {}, activate })
    }
    showSuccess(t('common.saved'))
    visible.value = false
    emit('saved')
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="isEdit ? t(`${p}.editTitle`) : t(`${p}.createTitle`)" width="680px">
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-form label-width="110px" @submit.prevent="save()">
      <el-form-item :label="t(`${p}.field.code`)" required :error="errors.code">
        <el-input v-model="form.code" :disabled="codeLocked" maxlength="64" />
        <div class="hint">{{ codeLocked ? t('common.codeLockedHint') : t(`${p}.codeHint`) }}</div>
      </el-form-item>
      <el-form-item :label="t(`${p}.field.name`)" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t(`${p}.field.spec`)" :error="errors.spec">
        <el-input v-model="form.spec" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t(`${p}.field.revision`)" :error="errors.revision">
        <el-input v-model="form.revision" maxlength="16" style="width: 160px" data-test="revision" />
      </el-form-item>
      <el-form-item :label="t(`${p}.field.group`)" required :error="errors.group">
        <el-tree-select
          v-model="form.groupId"
          :data="groupTree"
          :props="{ label: (g: MaterialGroupView) => `${g.name ?? g.code}（${g.code}）`, children: 'children' }"
          node-key="id"
          value-key="id"
          check-strictly
          filterable
          clearable
          default-expand-all
          style="width: 100%"
          data-test="group"
        />
        <div class="hint">
          {{ t('material.groupHint') }}
          <template v-if="derivedType">· {{ t(`${p}.field.type`) }}：{{ t(dictKey('masterdata.materialType', derivedType)) }}</template>
        </div>
      </el-form-item>
      <el-form-item v-if="scope.i18n === 'material'" :label="t('material.field.suppliers')" :error="errors.supplierIds">
        <el-select
          v-model="form.supplierIds"
          :disabled="!derivedType && form.supplierIds.length === 0"
          multiple
          filterable
          collapse-tags
          collapse-tags-tooltip
          style="width: 100%"
          data-test="suppliers"
        >
          <el-option v-for="o in supplierOptions" :key="o.id" :value="o.id" :label="o.label" />
        </el-select>
        <div class="hint">{{ derivedType ? t('material.supplierHint') : t('material.supplierNeedsGroup') }}</div>
      </el-form-item>
      <el-form-item :label="t(`${p}.field.unit`)" required :error="errors.unit">
        <el-select v-model="form.unit" :disabled="baseLocked" filterable clearable style="width: 220px" data-test="unit">
          <el-option v-for="u in units" :key="u.code" :value="u.code" :label="uomLabel(u)" />
        </el-select>
        <div class="hint">{{ baseLocked ? t('material.unit.baseLockedHint') : t('material.unit.baseHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('material.unit.conversions')">
        <div class="conversions">
          <div v-for="(c, i) in form.conversions" :key="i" class="conversion">
            <span>1</span>
            <el-select v-model="c.unit" filterable style="width: 160px" :placeholder="t('material.unit.pick')">
              <el-option v-for="u in conversionOptions" :key="u.code" :value="u.code" :label="uomLabel(u)" />
            </el-select>
            <span>=</span>
            <el-input-number v-model="c.factor" :min="0" :precision="6" :controls="false" :value-on-clear="null" style="width: 140px" />
            <span class="base">{{ form.unit ?? '' }}</span>
            <el-button link type="danger" @click="form.conversions.splice(i, 1)">{{ t('common.delete') }}</el-button>
          </div>
          <el-button link type="primary" :disabled="!form.unit" data-test="add-conversion" @click="addConversion">
            {{ t('material.unit.addConversion') }}
          </el-button>
          <div class="hint">{{ t('material.unit.conversionHint') }}</div>
        </div>
      </el-form-item>
      <el-form-item :label="t('material.unit.stockUnit')" :error="errors.stockUnit">
        <el-select v-model="form.stockUnit" :disabled="!form.unit" clearable style="width: 220px" :placeholder="t('material.unit.sameAsBase')">
          <el-option v-for="u in defaultUnitOptions" :key="u.code" :value="u.code" :label="uomLabel(u)" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('material.unit.bomUnit')" :error="errors.bomUnit">
        <el-select v-model="form.bomUnit" :disabled="!form.unit" clearable style="width: 220px" :placeholder="t('material.unit.sameAsBase')">
          <el-option v-for="u in defaultUnitOptions" :key="u.code" :value="u.code" :label="uomLabel(u)" />
        </el-select>
        <div class="hint">{{ t('material.unit.defaultHint') }}</div>
      </el-form-item>
      <el-form-item :label="t(`${p}.field.remark`)" :error="errors.remark">
        <el-input v-model="form.remark" type="textarea" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button v-if="isEdit" type="primary" :loading="saving" @click="save()">{{ t('common.save') }}</el-button>
      <template v-else>
        <el-button :loading="saving" data-test="save-draft" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
        <el-button type="primary" :loading="saving" data-test="save-activate" @click="save(true)">
          {{ t('common.saveAndActivate') }}
        </el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.conversions {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
  inline-size: 100%;
}
.conversion {
  display: flex;
  align-items: center;
  gap: 8px;
}
.base {
  min-inline-size: 32px;
  color: var(--el-text-color-secondary);
}
.draft-hint {
  margin-block-end: 16px;
}
.hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
