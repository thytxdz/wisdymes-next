<script setup lang="ts">
// 工厂信息：一套系统一个工厂，只有这一份，所以是一个表单页，不是列表。
// 时区决定班次、生产日、日报的计算，安装时必须按工厂所在地设置好。
import { computed, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { siteApi, type SiteView } from '@/api/site'
import { LOCALES } from '@/locales'
import { useSessionStore } from '@/stores/session'
import { fieldErrorsOf, showError, showSuccess } from '@/utils/feedback'

const { t, locale } = useI18n()
const session = useSessionStore()
const canWrite = session.can('platform.site.edit')

const site = ref<SiteView | null>(null)
const loading = ref(false)
const saving = ref(false)
const errors = ref<Record<string, string>>({})
const form = reactive({
  code: '',
  name: '',
  timeZone: 'UTC',
  defaultLocale: 'zh-CN',
  country: '',
  address: '',
  remark: '',
})

/** 浏览器知道的全部 IANA 时区，加上 UTC */
const TIME_ZONES = ['UTC', ...Intl.supportedValuesOf('timeZone').filter((z) => z !== 'UTC')]

const localeOptions = computed(() =>
  (site.value?.supportedLocales ?? []).map((value) => ({
    value,
    label: LOCALES.find((l) => l.value === value)?.label ?? value,
  })),
)

/** 按选中的时区显示工厂现在几点，帮助确认没选错 */
const factoryNow = computed(() => {
  try {
    return new Intl.DateTimeFormat(locale.value, {
      timeZone: form.timeZone,
      dateStyle: 'medium',
      timeStyle: 'short',
    }).format(new Date())
  } catch {
    return ''
  }
})

function fill(view: SiteView) {
  site.value = view
  Object.assign(form, {
    code: view.code,
    name: view.name,
    timeZone: view.timeZone,
    defaultLocale: view.defaultLocale,
    country: view.country ?? '',
    address: view.address ?? '',
    remark: view.remark ?? '',
  })
}

async function load() {
  loading.value = true
  try {
    fill(await siteApi.get())
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

async function save() {
  if (!site.value) return
  saving.value = true
  errors.value = {}
  try {
    fill(await siteApi.update({ ...form, ext: site.value.ext, version: site.value.version }))
    showSuccess(t('common.saved'))
  } catch (error) {
    errors.value = fieldErrorsOf(error)
    showError(error)
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card v-loading="loading">
    <el-alert v-if="site?.timeZone === 'UTC'" type="warning" :closable="false" class="alert" data-test="utc-warning">
      {{ t('site.utcWarning') }}
    </el-alert>
    <el-form label-width="130px" class="form" :disabled="!canWrite" @submit.prevent="save">
      <el-form-item :label="t('site.field.code')" required :error="errors.code">
        <el-input v-model="form.code" maxlength="64" />
      </el-form-item>
      <el-form-item :label="t('site.field.name')" required :error="errors.name">
        <el-input v-model="form.name" maxlength="200" />
      </el-form-item>
      <el-form-item :label="t('site.field.timeZone')" required :error="errors.timeZone">
        <el-select v-model="form.timeZone" filterable data-test="time-zone">
          <el-option v-for="zone in TIME_ZONES" :key="zone" :value="zone" :label="zone" />
        </el-select>
        <div class="hint">{{ t('site.nowAt', { time: factoryNow }) }}</div>
        <div class="hint">{{ t('site.timeZoneHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('site.field.defaultLocale')" required :error="errors.defaultLocale">
        <el-select v-model="form.defaultLocale">
          <el-option v-for="l in localeOptions" :key="l.value" :value="l.value" :label="l.label" />
        </el-select>
        <div class="hint">{{ t('site.localeHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('site.field.country')" :error="errors.country">
        <el-input v-model="form.country" maxlength="2" style="width: 100px" />
        <div class="hint">{{ t('site.countryHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('site.field.address')" :error="errors.address">
        <el-input v-model="form.address" maxlength="500" />
      </el-form-item>
      <el-form-item :label="t('site.field.remark')" :error="errors.remark">
        <el-input v-model="form.remark" type="textarea" maxlength="500" />
      </el-form-item>
      <el-form-item v-if="canWrite">
        <el-button type="primary" :loading="saving" data-test="save" @click="save">{{ t('common.save') }}</el-button>
      </el-form-item>
    </el-form>
  </el-card>
</template>

<style scoped>
.alert {
  margin-block-end: 16px;
}
.form {
  max-inline-size: 720px;
}
.hint {
  inline-size: 100%;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
