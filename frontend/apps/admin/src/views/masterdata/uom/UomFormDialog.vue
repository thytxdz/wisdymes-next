<script setup lang="ts">
// 计量单位新建/编辑弹窗。换算系数 = 1 个本单位等于多少个类别基准单位（质量 kg、长度 m……），包装类不填。
// 编码、类别、换算系数只有草稿能改（后端也会检查）。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { CATEGORY_BASE, UOM_CATEGORIES, uomApi, type UomCategory, type UomView } from '@/api/uom'
import { codeEditable } from '@/components/status/dataStatus'
import { LOCALES } from '@/locales'
import { dictKey } from '@/stores/dict'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ uom: UomView | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const isEdit = computed(() => props.uom !== null)
const isDraft = computed(() => codeEditable(props.uom?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})

const form = reactive({
  code: '',
  names: {} as Record<string, string>,
  category: null as UomCategory | null,
  factor: null as number | null,
  decimals: 3,
  standardCode: '',
  remark: '',
})
const isPackage = computed(() => form.category === 'PACKAGE')
const baseUnit = computed(() => (form.category ? CATEGORY_BASE[form.category] : null))

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const u = props.uom
  Object.assign(form, {
    code: u?.code ?? '',
    names: Object.fromEntries(LOCALES.map((l) => [l.value, u?.names[l.value] ?? ''])),
    category: u?.category ?? null,
    factor: u?.factor ?? null,
    decimals: u?.decimals ?? 3,
    standardCode: u?.standardCode ?? '',
    remark: u?.remark ?? '',
  })
})

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code,
    names: form.names,
    category: form.category ?? undefined,
    factor: isPackage.value ? undefined : (form.factor ?? undefined),
    decimals: form.decimals,
    standardCode: form.standardCode,
    remark: form.remark,
  }
  try {
    const u = props.uom
    if (u) await uomApi.update(u.id, { ...body, ext: u.ext, version: u.version })
    else await uomApi.create({ ...body, ext: {}, activate })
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
  <el-dialog v-model="visible" :title="isEdit ? t('uom.editTitle') : t('uom.createTitle')" width="600px">
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-form label-width="120px" @submit.prevent="save()">
      <el-form-item :label="t('uom.field.code')" required :error="errors.code">
        <el-input v-model="form.code" :disabled="!isDraft" maxlength="16" style="width: 200px" />
        <div class="hint">{{ isDraft ? t('uom.codeHint') : t('common.codeLockedHint') }}</div>
      </el-form-item>
      <el-form-item
        v-for="(l, i) in LOCALES"
        :key="l.value"
        :label="t('uom.field.nameIn', { lang: l.label })"
        :required="i === 0"
        :error="i === 0 ? errors.names : undefined"
      >
        <el-input v-model="form.names[l.value]" maxlength="50" />
      </el-form-item>
      <el-form-item :label="t('uom.field.category')" required :error="errors.category">
        <el-select v-model="form.category" :disabled="!isDraft" style="width: 200px" data-test="category">
          <el-option v-for="c in UOM_CATEGORIES" :key="c" :value="c" :label="t(dictKey('masterdata.uomCategory', c))" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="!isPackage" :label="t('uom.field.factor')" required :error="errors.factor">
        <el-input-number v-model="form.factor" :disabled="!isDraft" :min="0" :precision="6" :controls="false" :value-on-clear="null" style="width: 200px" />
        <span v-if="baseUnit" class="unit">{{ t('uom.factorUnit', { base: baseUnit }) }}</span>
        <div class="hint">{{ t('uom.factorHint') }}</div>
      </el-form-item>
      <el-form-item v-else label=" "><div class="hint">{{ t('uom.packageHint') }}</div></el-form-item>
      <el-form-item v-if="!isDraft" label=" "><div class="hint">{{ t('uom.conversionLockedHint') }}</div></el-form-item>
      <el-form-item :label="t('uom.field.decimals')" :error="errors.decimals">
        <el-input-number v-model="form.decimals" :min="0" :max="6" />
      </el-form-item>
      <el-form-item :label="t('uom.field.standardCode')" :error="errors.standardCode">
        <el-input v-model="form.standardCode" maxlength="16" style="width: 200px" />
        <div class="hint">{{ t('uom.standardCodeHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('uom.field.remark')" :error="errors.remark">
        <el-input v-model="form.remark" type="textarea" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button v-if="isEdit" type="primary" :loading="saving" @click="save()">{{ t('common.save') }}</el-button>
      <template v-else>
        <el-button :loading="saving" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
        <el-button type="primary" :loading="saving" @click="save(true)">{{ t('common.saveAndActivate') }}</el-button>
      </template>
    </template>
  </el-dialog>
</template>

<style scoped>
.draft-hint {
  margin-block-end: 16px;
}
.unit {
  margin-inline-start: 8px;
  color: var(--el-text-color-secondary);
}
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
