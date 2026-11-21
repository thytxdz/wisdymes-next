<script setup lang="ts">
// 工厂结构节点的新建/编辑弹窗。厂区、工段、产线、工位、车间共用，按类型显示不同的字段：
// - 厂区：地址；产线：产线类型；工位：所在车间（只能选同一个厂区的车间）、做哪道工序（一个工位只做一道）。
// - 上级只能选规定的类型（工段和车间 → 厂区，产线 → 工段，工位 → 产线）。
// - 编码、上级、所在车间只有草稿能改（后端也会检查）。
import { computed, reactive, ref, watch } from 'vue'
import { operationApi, type OperationOption } from '@/api/operation'
import { uomName } from '@/api/uom'
import { useI18n } from 'vue-i18n'
import { LINE_TYPES, plantApi, type LineType, type PlantKind, type PlantUnitView } from '@/api/plant'
import { codeEditable } from '@/components/status/dataStatus'
import { dictKey } from '@/stores/dict'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'
import { PARENT_KIND, siteOf } from './plantTree'

const props = defineProps<{
  /** 正在编辑的节点；新建时为 null */
  unit: PlantUnitView | null
  /** 新建时的类型 */
  kind: PlantKind
  /** 新建下级时预先选好的上级 */
  parentId: string | null
  /** 在"按车间"看时新建工位，预先选好车间 */
  workshopId: string | null
  /** 全部节点，用来选上级和车间 */
  all: PlantUnitView[]
}>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const isEdit = computed(() => props.unit !== null)
const kind = computed<PlantKind>(() => props.unit?.kind ?? props.kind)
const isDraft = computed(() => codeEditable(props.unit?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})

const form = reactive({
  code: '',
  name: '',
  parentId: null as string | null,
  workshopId: null as string | null,
  operationId: null as string | null,
  lineType: 'PRODUCTION' as LineType,
  address: '',
  sortOrder: 0,
  remark: '',
})

/** 可以选的工序（启用的）；已选的工序后来被停用了也要能显示 */
const operations = ref<OperationOption[]>([])
const operationChoices = computed(() => {
  const list = operations.value.map((o) => ({ value: o.id, label: `${uomName(o.names, o.code)}（${o.code}）` }))
  if (form.operationId && !list.some((o) => o.value === form.operationId)) {
    list.push({ value: form.operationId, label: t('plant.operationUnavailable') })
  }
  return list
})

const byId = computed(() => new Map(props.all.map((u) => [u.id, u])))

/** 带上级的完整名称，例如"一厂区 / 正极 / 正极一线" */
function pathName(id: string): string {
  const parts: string[] = []
  for (let cur = byId.value.get(id); cur && parts.length < 10; cur = byId.value.get(cur.parentId ?? '')) {
    parts.unshift(cur.name ?? cur.code)
  }
  return parts.join(' / ')
}

const parentOptions = computed(() => {
  const parentKind = PARENT_KIND[kind.value]
  return props.all
    .filter((u) => u.kind === parentKind)
    .map((u) => ({ value: u.id, label: `${pathName(u.id)}（${u.code}）` }))
})

/** 工位只能选和所属产线同一个厂区的车间 */
const workshopOptions = computed(() => {
  const site = siteOf(props.all, form.parentId)
  return props.all
    .filter((u) => u.kind === 'WORKSHOP' && (site == null || u.parentId === site))
    .map((u) => ({ value: u.id, label: `${pathName(u.id)}（${u.code}）` }))
})

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const u = props.unit
  Object.assign(form, {
    code: u?.code ?? '',
    name: u?.name ?? '',
    parentId: u ? u.parentId : props.parentId,
    workshopId: u ? u.workshopId : props.workshopId,
    operationId: u?.operationId ?? null,
    lineType: u?.lineType ?? 'PRODUCTION',
    address: u?.address ?? '',
    sortOrder: u?.sortOrder ?? 0,
    remark: u?.remark ?? '',
  })
  if (kind.value === 'STATION') {
    operationApi
      .options()
      .then((list) => (operations.value = list))
      .catch(() => (operations.value = []))
  }
})

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code,
    name: form.name,
    parentId: form.parentId ?? undefined,
    workshopId: kind.value === 'STATION' ? (form.workshopId ?? undefined) : undefined,
    operationId: kind.value === 'STATION' ? (form.operationId ?? undefined) : undefined,
    lineType: kind.value === 'LINE' ? form.lineType : undefined,
    address: kind.value === 'SITE' ? form.address : undefined,
    sortOrder: form.sortOrder,
    remark: form.remark,
  }
  try {
    const u = props.unit
    if (u) {
      await plantApi.update(u.id, { ...body, ext: u.ext, version: u.version })
    } else {
      await plantApi.create({ ...body, kind: kind.value, ext: {}, activate })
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
  <el-dialog
    v-model="visible"
    :title="t(isEdit ? 'plant.editTitle' : 'plant.createTitle', { kind: t(`plant.kind.${kind}`) })"
    width="600px"
  >
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-form label-width="110px" @submit.prevent="save()">
      <el-form-item :label="t('plant.field.code')" required :error="errors.code">
        <el-input v-model="form.code" :disabled="!isDraft" maxlength="64" data-test="code" />
        <div class="hint">{{ isDraft ? t(kind === 'STATION' ? 'plant.stationCodeHint' : 'plant.codeHint') : t('common.codeLockedHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('plant.field.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" data-test="name" />
      </el-form-item>
      <el-form-item
        v-if="kind !== 'SITE'"
        :label="t(`plant.parentLabel.${kind}`)"
        required
        :error="errors.parentId"
      >
        <el-select
          v-model="form.parentId"
          :disabled="!isDraft"
          filterable
          style="width: 100%"
          data-test="parent"
          @change="kind === 'STATION' && (form.workshopId = null)"
        >
          <el-option v-for="o in parentOptions" :key="o.value" :value="o.value" :label="o.label" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="kind === 'STATION'" :label="t('plant.field.workshop')" required :error="errors.workshopId">
        <el-select v-model="form.workshopId" :disabled="!isDraft" filterable style="width: 100%" data-test="workshop">
          <el-option v-for="o in workshopOptions" :key="o.value" :value="o.value" :label="o.label" />
        </el-select>
        <div class="hint">{{ t('plant.workshopHint') }}</div>
      </el-form-item>
      <el-form-item v-if="kind === 'STATION'" :label="t('plant.field.operation')" :error="errors.operationId">
        <el-select v-model="form.operationId" clearable filterable style="width: 100%" data-test="operation">
          <el-option v-for="o in operationChoices" :key="o.value" :value="o.value" :label="o.label" />
        </el-select>
        <div class="hint">{{ t('plant.operationHint') }}</div>
      </el-form-item>
      <el-form-item v-if="!isDraft && kind !== 'SITE'" label=" ">
        <div class="hint">{{ t('plant.structureLockedHint') }}</div>
      </el-form-item>
      <el-form-item v-if="kind === 'LINE'" :label="t('plant.field.lineType')" required :error="errors.lineType">
        <el-select v-model="form.lineType" style="width: 200px">
          <el-option v-for="v in LINE_TYPES" :key="v" :value="v" :label="t(dictKey('masterdata.lineType', v))" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="kind === 'SITE'" :label="t('plant.field.address')" :error="errors.address">
        <el-input v-model="form.address" maxlength="500" />
      </el-form-item>
      <el-form-item :label="t('plant.field.sortOrder')" :error="errors.sortOrder">
        <el-input-number v-model="form.sortOrder" :min="0" :max="99999" />
        <div class="hint">{{ t(kind === 'STATION' ? 'plant.stationOrderHint' : 'plant.sortOrderHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('plant.field.remark')" :error="errors.remark">
        <el-input v-model="form.remark" type="textarea" maxlength="500" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button v-if="isEdit" type="primary" :loading="saving" @click="save()">{{ t('common.save') }}</el-button>
      <template v-else>
        <el-button :loading="saving" data-test="save-draft" @click="save(false)">{{ t('common.saveDraft') }}</el-button>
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
