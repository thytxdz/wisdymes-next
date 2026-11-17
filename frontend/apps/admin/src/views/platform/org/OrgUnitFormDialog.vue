<script setup lang="ts">
// 组织新建/编辑弹窗。改"上级组织"就是移动：整个分支跟着一起移过去。
// 编辑时，自己和自己的下级不能选作上级（后端也会检查）。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { orgUnitApi, type OrgUnitView } from '@/api/orgUnit'
import { codeEditable } from '@/components/status/dataStatus'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import { buildOrgTree, subtreeIds, type OrgNode } from './orgTree'

const props = defineProps<{
  /** 正在编辑的组织；新建时为 null */
  org: OrgUnitView | null
  /** 新建下级时预先选好的上级 */
  parentId: number | null
  /** 全部组织，用来选上级 */
  all: OrgUnitView[]
}>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const isEdit = computed(() => props.org !== null)
const codeLocked = computed(() => !codeEditable(props.org?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})

const form = reactive({
  code: '',
  name: '',
  parentId: null as number | null,
  sortOrder: 0,
  remark: '',
})

/** 可选的上级：编辑时去掉自己和自己的下级 */
const parentOptions = computed<OrgNode[]>(() => {
  const excluded = props.org ? subtreeIds(props.all, props.org.id) : new Set<number>()
  return buildOrgTree(props.all.filter((o) => !excluded.has(o.id)))
})

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const o = props.org
  Object.assign(form, {
    code: o?.code ?? '',
    name: o?.name ?? '',
    parentId: o ? o.parentId : props.parentId,
    sortOrder: o?.sortOrder ?? 0,
    remark: o?.remark ?? '',
  })
})

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const parentId = form.parentId ?? undefined
  try {
    const o = props.org
    if (o) {
      await orgUnitApi.update(o.id, { ...form, parentId, ext: o.ext, version: o.version })
    } else {
      await orgUnitApi.create({ ...form, parentId, ext: {}, activate })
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
  <el-dialog v-model="visible" :title="isEdit ? t('org.editTitle') : t('org.createTitle')" width="560px">
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-form label-width="110px" @submit.prevent="save()">
      <el-form-item :label="t('org.field.code')" required :error="errors.code">
        <el-input v-model="form.code" :disabled="codeLocked" maxlength="64" />
        <div class="hint">{{ codeLocked ? t('common.codeLockedHint') : t('org.codeHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('org.field.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('org.field.parent')" :error="errors.parentId">
        <el-tree-select
          v-model="form.parentId"
          :data="parentOptions"
          :props="{ label: 'name', children: 'children' }"
          node-key="id"
          value-key="id"
          check-strictly
          clearable
          filterable
          default-expand-all
          :placeholder="t('org.parentPlaceholder')"
          style="width: 100%"
        />
      </el-form-item>
      <el-form-item :label="t('org.field.sortOrder')" :error="errors.sortOrder">
        <el-input-number v-model="form.sortOrder" :min="0" :max="99999" />
        <div class="hint">{{ t('org.sortOrderHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('org.field.remark')" :error="errors.remark">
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
