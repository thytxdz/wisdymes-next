<script setup lang="ts">
// 物料新建/编辑弹窗。字段校验以后端为准：后端返回的字段错误显示在对应输入框下面。
// 新建时有"保存为草稿"和"保存并启用"两个按钮；编码只有草稿时能改。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { MATERIAL_TYPES, materialApi, type MaterialType, type MaterialView } from '@/api/material'
import { codeEditable } from '@/components/status/dataStatus'
import { dictKey } from '@/stores/dict'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ material: MaterialView | null }>()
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
  type: 'RAW' as MaterialType,
  unit: '',
  remark: '',
})

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const m = props.material
  Object.assign(form, {
    code: m?.code ?? '',
    name: m?.name ?? '',
    spec: m?.spec ?? '',
    type: m?.type ?? 'RAW',
    unit: m?.unit ?? '',
    remark: m?.remark ?? '',
  })
})

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  try {
    const m = props.material
    if (m) {
      await materialApi.update(m.id, { ...form, ext: m.ext, version: m.version })
    } else {
      await materialApi.create({ ...form, ext: {}, activate })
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
  <el-dialog v-model="visible" :title="isEdit ? t('material.editTitle') : t('material.createTitle')" width="560px">
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-form label-width="110px" @submit.prevent="save()">
      <el-form-item :label="t('material.field.code')" required :error="errors.code">
        <el-input v-model="form.code" :disabled="codeLocked" maxlength="64" />
        <div class="hint">{{ codeLocked ? t('common.codeLockedHint') : t('material.codeHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('material.field.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('material.field.spec')" :error="errors.spec">
        <el-input v-model="form.spec" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('material.field.type')" required :error="errors.type">
        <el-select v-model="form.type">
          <el-option v-for="type in MATERIAL_TYPES" :key="type" :value="type" :label="t(dictKey('masterdata.materialType', type))" />
        </el-select>
      </el-form-item>
      <el-form-item :label="t('material.field.unit')" required :error="errors.unit">
        <el-input v-model="form.unit" maxlength="16" style="width: 160px" />
      </el-form-item>
      <el-form-item :label="t('material.field.remark')" :error="errors.remark">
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
.draft-hint {
  margin-block-end: 16px;
}
.hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
