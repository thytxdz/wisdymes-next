<script setup lang="ts">
// 快速生成班组：选一组工序和几个班次，每个班次建一个班组（例如"匀涂" + 白班、夜班 → 匀涂白班、匀涂夜班）。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { type OperationRef, type TeamFormOptions, hhmm, teamApi } from '@/api/workforce'
import { uomName } from '@/api/uom'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ options: TeamFormOptions }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()

const { t } = useI18n()
const saving = ref(false)
const form = reactive({
  codePrefix: '',
  namePrefix: '',
  shiftIds: [] as string[],
  operationIds: [] as string[],
  lineIds: [] as string[],
  activate: true,
})

const shifts = computed(() => props.options.shifts.filter((s) => s.enabled))
const operationGroups = computed(() => {
  const groups = new Map<string, OperationRef[]>()
  for (const op of props.options.operations.filter((o) => o.status === 'ACTIVE')) {
    const key = op.areaName ?? t('team.noArea')
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key)!.push(op)
  }
  return [...groups.entries()]
})
/** 将要建的班组 */
const preview = computed(() =>
  shifts.value
    .filter((s) => form.shiftIds.includes(s.id))
    .map((s) => ({ code: `${form.codePrefix.trim()}-${s.code}`, name: `${form.namePrefix.trim()}${s.name}`, color: s.color })),
)
const ready = computed(() => form.codePrefix.trim() && form.namePrefix.trim() && form.shiftIds.length > 0 && form.operationIds.length > 0)

watch(visible, (open) => {
  if (!open) return
  Object.assign(form, { codePrefix: '', namePrefix: '', shiftIds: shifts.value.map((s) => s.id), operationIds: [], lineIds: [], activate: true })
})

async function save() {
  saving.value = true
  try {
    const created = await teamApi.generate({
      codePrefix: form.codePrefix.trim(),
      namePrefix: form.namePrefix.trim(),
      shiftIds: form.shiftIds,
      operationIds: form.operationIds,
      lineIds: form.lineIds,
      activate: form.activate,
    })
    showSuccess(t('team.generated', { n: created.length }))
    visible.value = false
    emit('saved')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('team.generateTitle')" width="640px" top="6vh">
    <el-alert class="hint-block" type="info" :closable="false" :title="t('team.generateHint')" />
    <el-form label-width="96px" @submit.prevent>
      <el-form-item :label="t('team.field.operations')" required>
        <el-select v-model="form.operationIds" multiple filterable style="width: 100%" data-test="gen-operations">
          <el-option-group v-for="[area, ops] in operationGroups" :key="area" :label="area">
            <el-option v-for="o in ops" :key="o.id" :value="o.id" :label="`${uomName(o.names, o.code)}（${o.code}）`" />
          </el-option-group>
        </el-select>
      </el-form-item>
      <el-form-item :label="t('team.field.shifts')" required>
        <el-checkbox-group v-model="form.shiftIds">
          <el-checkbox v-for="s in shifts" :key="s.id" :value="s.id">
            {{ s.name }} <span class="sub">{{ hhmm(s.startTime) }}–{{ hhmm(s.endTime) }}</span>
          </el-checkbox>
        </el-checkbox-group>
      </el-form-item>
      <el-form-item :label="t('team.namePrefix')" required>
        <el-input v-model="form.namePrefix" maxlength="60" :placeholder="t('team.namePrefixPlaceholder')" data-test="gen-name" />
      </el-form-item>
      <el-form-item :label="t('team.codePrefix')" required>
        <el-input v-model="form.codePrefix" maxlength="24" :placeholder="t('team.codePrefixPlaceholder')" data-test="gen-code" />
      </el-form-item>
      <el-form-item :label="t('team.field.lines')">
        <el-select v-model="form.lineIds" multiple filterable clearable :placeholder="t('team.allLines')" style="width: 100%">
          <el-option v-for="l in options.lines" :key="l.id" :value="l.id" :label="`${l.name ?? l.code}（${l.code}）`" />
        </el-select>
      </el-form-item>
      <el-form-item>
        <el-checkbox v-model="form.activate">{{ t('team.activateNew') }}</el-checkbox>
      </el-form-item>
      <el-form-item v-if="preview.length > 0" :label="t('team.preview')">
        <div class="preview">
          <el-tag v-for="p in preview" :key="p.code" effect="plain">
            <i class="dot" :style="{ background: p.color ?? '#8A96A3' }" />{{ p.name }}（{{ p.code }}）
          </el-tag>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" :disabled="!ready" data-test="gen-save" @click="save">
        {{ t('team.generateButton', { n: preview.length }) }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint-block {
  margin-block-end: 12px;
}
.sub {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.preview {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  margin-inline-end: 4px;
  border-radius: 50%;
}
</style>
