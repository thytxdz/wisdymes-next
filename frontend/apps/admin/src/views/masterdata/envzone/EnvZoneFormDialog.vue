<script setup lang="ts">
// 区域（环境区）新建/编辑弹窗。环境标准每一项的上下限都可以不填，不填就不检查。
// 编码和所属厂区只有草稿能改（后端也会检查）。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { envZoneApi, type ChoiceView, type EnvZoneView, type Limits } from '@/api/envZone'
import { codeEditable } from '@/components/status/dataStatus'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{
  zone: EnvZoneView | null
  sites: ChoiceView[]
}>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

/** 环境标准的三项：露点、温度、湿度，各有上下限；粉尘颗粒度只有上限，单独一行 */
const LIMITS = [
  { key: 'dewPoint', unit: '℃', min: -100, max: 100 },
  { key: 'temperature', unit: '℃', min: -100, max: 200 },
  { key: 'humidity', unit: '%', min: 0, max: 100 },
] as const

const { t } = useI18n()
const isEdit = computed(() => props.zone !== null)
const isDraft = computed(() => codeEditable(props.zone?.status))
const saving = ref(false)
const errors = ref<Record<string, string>>({})

const emptyLimits = (): Limits => ({
  dewPointMin: null,
  dewPointMax: null,
  temperatureMin: null,
  temperatureMax: null,
  humidityMin: null,
  humidityMax: null,
  particleMax: null,
})

const form = reactive({
  code: '',
  name: '',
  siteId: null as string | null,
  limits: emptyLimits(),
  remark: '',
})

watch(visible, (open) => {
  if (!open) return
  errors.value = {}
  const z = props.zone
  Object.assign(form, {
    code: z?.code ?? '',
    name: z?.name ?? '',
    siteId: z?.siteId ?? (props.sites.length === 1 ? props.sites[0]!.id : null),
    limits: z ? { ...z.limits } : emptyLimits(),
    remark: z?.remark ?? '',
  })
})

async function save(activate = false) {
  saving.value = true
  errors.value = {}
  const body = {
    code: form.code,
    name: form.name,
    siteId: form.siteId as string,
    limits: form.limits,
    remark: form.remark,
  }
  try {
    const z = props.zone
    if (z) await envZoneApi.update(z.id, { ...body, ext: z.ext, version: z.version })
    else await envZoneApi.create({ ...body, ext: {}, activate })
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
  <el-dialog v-model="visible" :title="isEdit ? t('envZone.editTitle') : t('envZone.createTitle')" width="640px">
    <el-alert v-if="!isEdit" class="draft-hint" type="info" :closable="false" :title="t('common.draftHint')" />
    <el-form label-width="110px" @submit.prevent="save()">
      <el-form-item :label="t('envZone.field.code')" required :error="errors.code">
        <el-input v-model="form.code" :disabled="!isDraft" maxlength="64" />
        <div v-if="!isDraft" class="hint">{{ t('common.codeLockedHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('envZone.field.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('envZone.field.site')" required :error="errors.siteId">
        <el-select v-model="form.siteId" :disabled="!isDraft" style="width: 100%">
          <el-option v-for="s in sites" :key="s.id" :value="s.id" :label="`${s.name}（${s.code}）`" />
        </el-select>
        <div v-if="sites.length === 0" class="hint">{{ t('envZone.noSiteHint') }}</div>
      </el-form-item>
      <el-form-item v-for="l in LIMITS" :key="l.key" :label="t(`envZone.limit.${l.key}`)">
        <div class="range">
          <el-input-number
            v-model="form.limits[`${l.key}Min`]"
            :min="l.min"
            :max="l.max"
            :precision="2"
            :value-on-clear="null"
            controls-position="right"
            :placeholder="t('envZone.lower')"
          />
          <span>~</span>
          <el-input-number
            v-model="form.limits[`${l.key}Max`]"
            :min="l.min"
            :max="l.max"
            :precision="2"
            :value-on-clear="null"
            controls-position="right"
            :placeholder="t('envZone.upper')"
          />
          <span class="unit">{{ l.unit }}</span>
        </div>
      </el-form-item>
      <el-form-item :label="t('envZone.limit.particle')">
        <div class="range">
          <span>≤</span>
          <el-input-number
            v-model="form.limits.particleMax"
            :min="0"
            :max="99999999999999"
            :precision="0"
            :value-on-clear="null"
            controls-position="right"
            :placeholder="t('envZone.upper')"
            data-test="particle-max"
          />
          <span class="unit">{{ t('envZone.particleUnit') }}</span>
        </div>
      </el-form-item>
      <el-form-item label=" "><div class="hint">{{ t('envZone.limitHint') }}</div></el-form-item>
      <el-form-item :label="t('envZone.field.remark')" :error="errors.remark">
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
.range {
  display: flex;
  align-items: center;
  gap: 8px;
}
.unit {
  color: var(--el-text-color-secondary);
}
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
