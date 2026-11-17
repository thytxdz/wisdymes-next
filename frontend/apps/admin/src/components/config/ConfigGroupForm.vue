<script setup lang="ts">
// 一组系统配置的编辑表单：按分段显示，按类型给开关、数字框、文本框或下拉框。
// 只提交改动过的配置项。还没保存的修改用橙色标出，并显示修改前的值，保存前能看清改了哪些。没有修改权限时只读。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { configApi, type ConfigGroupView, type ConfigItemView, type ConfigValue } from '@/api/config'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ group: ConfigGroupView }>()
const emit = defineEmits<{ updated: [group: ConfigGroupView] }>()

const { t } = useI18n()
const values = reactive<Record<string, ConfigValue>>({})
const saving = ref(false)

watch(
  () => props.group,
  (group) => {
    for (const section of group.sections) for (const item of section.items) values[item.key] = item.value as ConfigValue
  },
  { immediate: true },
)

const items = computed(() => props.group.sections.flatMap((s) => s.items))
const changed = computed(() => items.value.filter((i) => dirty(i)))

function dirty(item: ConfigItemView) {
  return values[item.key] !== item.value
}

function display(item: ConfigItemView, value: unknown) {
  if (item.type === 'BOOLEAN') return value ? t('common.yes') : t('common.no')
  if (item.type === 'OPTION') return item.options.find((o) => o.value === value)?.label ?? String(value)
  return String(value)
}

async function save() {
  if (changed.value.length === 0) return
  saving.value = true
  try {
    const group = await configApi.save(
      props.group.code,
      changed.value.map((i) => ({ key: i.key, value: values[i.key] as ConfigValue, version: i.version })),
    )
    showSuccess(t('common.saved'))
    emit('updated', group)
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

function cancel() {
  for (const item of items.value) values[item.key] = item.value as ConfigValue
}
</script>

<template>
  <div>
    <section v-for="section in group.sections" :key="section.code" class="section">
      <h3>{{ section.label }}</h3>
      <el-form label-width="260px" label-position="left">
        <el-form-item
          v-for="item in section.items"
          :key="item.key"
          :label="item.label"
          :data-test="item.key"
          :class="{ dirty: dirty(item) }"
        >
          <div class="field">
            <el-switch v-if="item.type === 'BOOLEAN'" v-model="values[item.key] as boolean" :disabled="!group.canEdit" />
            <el-input-number
              v-else-if="item.type === 'INTEGER'"
              v-model="values[item.key] as number"
              :min="item.min ?? undefined"
              :max="item.max ?? undefined"
              :disabled="!group.canEdit"
              step-strictly
            />
            <el-select
              v-else-if="item.type === 'OPTION'"
              v-model="values[item.key] as string"
              :disabled="!group.canEdit"
              style="width: 200px"
            >
              <el-option v-for="o in item.options" :key="o.value" :value="o.value" :label="o.label" />
            </el-select>
            <el-input
              v-else
              v-model="values[item.key] as string"
              :maxlength="item.max ?? undefined"
              :disabled="!group.canEdit"
              style="width: 320px"
            />
            <span class="default">{{ t('config.default', { value: display(item, item.defaultValue) }) }}</span>
            <span v-if="dirty(item)" class="was" data-test="was">
              {{ t('config.was', { value: display(item, item.value) }) }}
            </span>
          </div>
          <div class="hint">{{ item.hint }}</div>
        </el-form-item>
      </el-form>
    </section>
    <div v-if="group.canEdit" class="actions">
      <span v-if="changed.length > 0" class="pending" data-test="pending">
        {{ t('config.pending', { count: changed.length }) }}
      </span>
      <el-button :disabled="changed.length === 0" @click="cancel">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :disabled="changed.length === 0" :loading="saving" data-test="save" @click="save">
        {{ t('common.save') }}
      </el-button>
    </div>
  </div>
</template>

<style scoped>
.section h3 {
  margin: 8px 0 16px;
  font-size: 15px;
}
.field {
  display: flex;
  align-items: center;
  gap: 12px;
}
.default {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
/* 还没保存的修改：标签、输入框、开关都用橙色 */
.dirty :deep(.el-form-item__label) {
  font-weight: 600;
  color: var(--el-color-warning);
}
.dirty :deep(.el-input__wrapper),
.dirty :deep(.el-select__wrapper) {
  box-shadow: 0 0 0 1px var(--el-color-warning) inset;
}
.dirty :deep(.el-input__inner) {
  color: var(--el-color-warning);
  font-weight: 600;
}
.dirty :deep(.el-switch) {
  --el-switch-on-color: var(--el-color-warning);
  --el-switch-off-color: var(--el-color-warning-light-5);
}
.was {
  font-size: 12px;
  color: var(--el-color-warning);
}
.hint {
  inline-size: 100%;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.actions {
  /* 保存栏固定在可见区域底部：改了上面的配置不用滚到最下面才能保存 */
  /* el-main 有内边距（--el-main-padding），sticky 只贴到内边距上沿，下面会漏出滚动的内容；
     往下多贴一个内边距，并用同样高度的底部内边距把这段空隙盖住 */
  position: sticky;
  bottom: calc(-1 * var(--el-main-padding, 20px));
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  padding: 12px 0 calc(12px + var(--el-main-padding, 20px));
  margin-bottom: calc(-1 * var(--el-main-padding, 20px));
  border-top: 1px solid var(--el-border-color-lighter);
  background: var(--el-bg-color);
}
.pending {
  margin-right: auto;
  font-size: 12px;
  color: var(--el-color-warning);
}
</style>
