<script setup lang="ts">
// 物料组新建/编辑弹窗。只有顶层组选物料类型，子组继承；编码、上级、物料类型只有草稿能改（后端也会检查）。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { MATERIAL_TYPES, type MaterialType } from '@/api/material'
import { buildGroupTree, materialGroupApi, type MaterialGroupView } from '@/api/materialGroup'
import { codeEditable } from '@/components/status/dataStatus'
import { dictKey } from '@/stores/dict'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{
  group: MaterialGroupView | null
  /** 新建下级时预先选好的上级 */
  parentId: string | null
  all: MaterialGroupView[]
}>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const isEdit = computed(() => props.group !== null)
const isDraft = computed(() => codeEditable(props.group?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})

const form = reactive({
  code: '',
  name: '',
  parentId: null as string | null,
  materialType: null as MaterialType | null,
  sortOrder: 0,
  remark: '',
})

/** 自己和自己的下级不能当上级 */
const parentTree = computed(() => {
  const excluded = new Set<string>()
  if (props.group) {
    excluded.add(props.group.id)
    let added = true
    while (added) {
      added = false
      for (const g of props.all) {
        if (g.parentId && excluded.has(g.parentId) && !excluded.has(g.id)) {
          excluded.add(g.id)
          added = true
        }
      }
    }
  }
  return buildGroupTree(props.all.filter((g) => !excluded.has(g.id)))
})
const inherited = computed(() => props.all.find((g) => g.id === form.parentId)?.effectiveMaterialType ?? null)

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const g = props.group
  Object.assign(form, {
    code: g?.code ?? '',
    name: g?.name ?? '',
    parentId: g ? g.parentId : props.parentId,
    materialType: g?.materialType ?? null,
    sortOrder: g?.sortOrder ?? 0,
    remark: g?.remark ?? '',
  })
})

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code,
    name: form.name,
    parentId: form.parentId ?? undefined,
    materialType: form.parentId ? undefined : (form.materialType ?? undefined),
    sortOrder: form.sortOrder,
    remark: form.remark,
  }
  try {
    const g = props.group
    if (g) await materialGroupApi.update(g.id, { ...body, ext: g.ext, version: g.version })
    else await materialGroupApi.create({ ...body, ext: {}, activate })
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
  <el-dialog v-model="visible" :title="isEdit ? t('materialGroup.editTitle') : t('materialGroup.createTitle')" width="560px">
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-form label-width="110px" @submit.prevent="save()">
      <el-form-item :label="t('materialGroup.field.code')" required :error="errors.code">
        <el-input v-model="form.code" :disabled="!isDraft" maxlength="64" />
        <div class="hint">{{ isDraft ? t('materialGroup.codeHint') : t('common.codeLockedHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('materialGroup.field.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('materialGroup.field.parent')" :error="errors.parentId">
        <el-tree-select
          v-model="form.parentId"
          :data="parentTree"
          :props="{ label: (g: MaterialGroupView) => `${g.name ?? g.code}（${g.code}）`, children: 'children' }"
          node-key="id"
          value-key="id"
          check-strictly
          clearable
          filterable
          default-expand-all
          :disabled="!isDraft"
          :placeholder="t('materialGroup.topLevel')"
          style="width: 100%"
        />
      </el-form-item>
      <el-form-item :label="t('materialGroup.field.materialType')" :required="!form.parentId" :error="errors.materialType">
        <el-select v-if="!form.parentId" v-model="form.materialType" :disabled="!isDraft" style="width: 200px" data-test="material-type">
          <el-option v-for="v in MATERIAL_TYPES" :key="v" :value="v" :label="t(dictKey('masterdata.materialType', v))" />
        </el-select>
        <span v-else class="inherited">
          {{ inherited ? t(dictKey('masterdata.materialType', inherited)) : '' }}（{{ t('materialGroup.inherited') }}）
        </span>
        <div class="hint">{{ isDraft ? t('materialGroup.typeHint') : t('materialGroup.structureLockedHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('materialGroup.field.sortOrder')" :error="errors.sortOrder">
        <el-input-number v-model="form.sortOrder" :min="0" :max="99999" />
      </el-form-item>
      <el-form-item :label="t('materialGroup.field.remark')" :error="errors.remark">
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
.inherited {
  color: var(--el-text-color-regular);
}
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
