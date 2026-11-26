<script setup lang="ts">
// 新建、修改工装（2026-11-26）：工装型号是物料类型"工装备件"的物料；名称不填就用型号名称。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { toolingApi, type SaveTooling, type Tooling, type ToolingTypeOption } from '@/api/equipmentOps'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ modelValue: boolean; editing: Tooling | null }>()
const emit = defineEmits<{ 'update:modelValue': [boolean]; saved: [Tooling] }>()
const { t } = useI18n()

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const form = reactive<SaveTooling>({ code: '', materialId: '' })
const errors = ref<Record<string, string>>({})
const types = ref<ToolingTypeOption[]>([])
const saving = ref(false)

watch(
  () => props.modelValue,
  async (open) => {
    if (!open) return
    errors.value = {}
    const e = props.editing
    Object.assign(form, {
      code: e?.code ?? '',
      materialId: e?.materialId ?? '',
      name: e?.name ?? undefined,
      serialNo: e?.serialNo ?? undefined,
      responsible: e?.responsible ?? undefined,
      receivedDate: e?.receivedDate ?? undefined,
      remark: e?.remark ?? undefined,
      version: e?.version,
    })
    await searchTypes('')
    if (e && !types.value.some((x) => x.id === e.materialId)) {
      types.value.unshift({ id: e.materialId, code: e.materialCode, name: e.materialName, spec: null })
    }
  },
)

async function searchTypes(keyword: string) {
  try {
    types.value = await toolingApi.types(keyword || undefined)
  } catch (error) {
    showError(error)
  }
}

async function save() {
  saving.value = true
  errors.value = {}
  try {
    const body = { ...form, materialId: form.materialId || '' }
    const saved = props.editing ? await toolingApi.update(props.editing.id, body) : await toolingApi.create(body)
    showSuccess(t('common.saved'))
    visible.value = false
    emit('saved', saved)
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t(editing ? 'eqops.tooling.editTitle' : 'eqops.tooling.createTitle')" width="560px">
    <el-form label-width="110px">
      <el-form-item :label="t('eqops.tooling.code')" required :error="errors.code">
        <el-input v-model="form.code" maxlength="64" data-test="code" />
      </el-form-item>
      <el-form-item :label="t('eqops.tooling.type')" required :error="errors.materialId">
        <el-select
          v-model="form.materialId"
          filterable
          remote
          :remote-method="searchTypes"
          class="wide"
          data-test="type"
        >
          <el-option v-for="m in types" :key="m.id" :value="m.id" :label="`${m.code} ${m.name ?? ''}`">
            <span>{{ m.code }} {{ m.name ?? '' }}</span>
            <span class="muted"> {{ m.spec ?? '' }}</span>
          </el-option>
        </el-select>
      </el-form-item>
      <el-form-item :label="t('eqops.tooling.name')" :error="errors.name">
        <el-input v-model="form.name" maxlength="200" :placeholder="t('eqops.tooling.nameHint')" />
      </el-form-item>
      <el-form-item :label="t('eqops.tooling.serialNo')" :error="errors.serialNo">
        <el-input v-model="form.serialNo" maxlength="64" />
      </el-form-item>
      <el-form-item :label="t('eqops.tooling.responsible')" :error="errors.responsible">
        <el-input v-model="form.responsible" maxlength="64" />
      </el-form-item>
      <el-form-item :label="t('eqops.tooling.receivedDate')">
        <el-date-picker v-model="form.receivedDate" type="date" value-format="YYYY-MM-DD" class="wide" />
      </el-form-item>
      <el-form-item :label="t('eqops.common.remark')" :error="errors.remark">
        <el-input v-model="form.remark" type="textarea" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="save" @click="save">{{ t('common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped src="./eq.css"></style>
