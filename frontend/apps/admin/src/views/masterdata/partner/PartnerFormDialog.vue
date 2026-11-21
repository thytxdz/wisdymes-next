<script setup lang="ts">
// 客户 / 供应商新建、编辑弹窗（kind 区分）。名称是"启用前必填"；联系人只保留一个；
// 国家 / 地区存两位字母代码，按当前语言显示名称；供应商多一个"供应商类型"（业务字典）。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { partnerApi, type PartnerKind, type PartnerView, type SupplierType, type TypeOption } from '@/api/partner'
import { codeEditable } from '@/components/status/dataStatus'
import { countryOptions } from '@/utils/countries'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ kind: PartnerKind; partner: PartnerView | null; types: TypeOption[] }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const p = computed(() => props.kind)
const api = computed(() => partnerApi(props.kind))
const isEdit = computed(() => props.partner !== null)
const isDraft = computed(() => codeEditable(props.partner?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const countries = computed(() => countryOptions())

const form = reactive({
  code: '',
  name: '',
  shortName: '',
  supplierTypes: [] as SupplierType[],
  country: null as string | null,
  address: '',
  contactName: '',
  contactPhone: '',
  contactEmail: '',
  remark: '',
})

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const x = props.partner
  Object.assign(form, {
    code: x?.code ?? '',
    name: x?.name ?? '',
    shortName: x?.shortName ?? '',
    supplierTypes: [...(x?.supplierTypes ?? [])],
    country: x?.country ?? null,
    address: x?.address ?? '',
    contactName: x?.contactName ?? '',
    contactPhone: x?.contactPhone ?? '',
    contactEmail: x?.contactEmail ?? '',
    remark: x?.remark ?? '',
  })
})

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const body = {
    ...form,
    supplierTypes: props.kind === 'supplier' ? form.supplierTypes : undefined,
    country: form.country ?? undefined,
    // 邮箱留空时不传，免得按"格式不对"报错
    contactEmail: form.contactEmail.trim() || undefined,
  }
  try {
    const x = props.partner
    if (x) await api.value.update(x.id, { ...body, ext: x.ext, version: x.version })
    else await api.value.create({ ...body, ext: {}, activate })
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
  <el-dialog v-model="visible" :title="isEdit ? t(`${p}.editTitle`) : t(`${p}.createTitle`)" width="620px">
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-form label-width="110px" @submit.prevent="save()">
      <el-form-item :label="t(`${p}.field.code`)" required :error="errors.code">
        <el-input v-model="form.code" :disabled="!isDraft" maxlength="64" />
        <div class="hint">{{ isDraft ? t('partner.codeHint') : t('common.codeLockedHint') }}</div>
      </el-form-item>
      <el-form-item :label="t(`${p}.field.name`)" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('partner.field.shortName')" :error="errors.shortName">
        <el-input v-model="form.shortName" maxlength="100" />
      </el-form-item>
      <el-form-item v-if="kind === 'supplier'" :label="t('supplier.field.supplierType')" required :error="errors.supplierTypes">
        <el-checkbox-group v-model="form.supplierTypes" data-test="supplier-types">
          <el-checkbox v-for="o in types" :key="o.value" :value="o.value">{{ o.label }}</el-checkbox>
        </el-checkbox-group>
        <div class="hint">{{ t('supplier.typeHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('partner.field.country')" :error="errors.country">
        <el-select v-model="form.country" filterable clearable style="width: 260px">
          <el-option v-for="c in countries" :key="c.value" :value="c.value" :label="c.label" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('partner.field.address')" :error="errors.address">
        <el-input v-model="form.address" maxlength="500" />
      </el-form-item>
      <el-form-item :label="t('partner.field.contactName')" :error="errors.contactName">
        <el-input v-model="form.contactName" maxlength="100" style="width: 220px" />
      </el-form-item>
      <el-form-item :label="t('partner.field.contactPhone')" :error="errors.contactPhone">
        <el-input v-model="form.contactPhone" maxlength="50" style="width: 220px" />
      </el-form-item>
      <el-form-item :label="t('partner.field.contactEmail')" :error="errors.contactEmail">
        <el-input v-model="form.contactEmail" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('partner.field.remark')" :error="errors.remark">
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
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
