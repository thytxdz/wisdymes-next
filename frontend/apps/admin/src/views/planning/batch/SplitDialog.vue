<script setup lang="ts">
// 裂变（2026-11-24 决策）：工艺变更、物料验证时从父批次分出一个子批次，从某道工序开始用新的物料或工艺。
// 子批次挂在同一个订单下、单独统计，创建后是草稿，下达后到对应工序的设备上激活。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { batchApi, SPLIT_REASONS, type BatchView, type SplitOption, type SplitReason } from '@/api/planning'
import { showError, showSuccess } from '@/utils/feedback'
import ProductSelect from '../common/ProductSelect.vue'

const props = defineProps<{ parent: BatchView | null }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()
const { t, locale } = useI18n()

const options = ref<SplitOption[]>([])
const saving = ref(false)
const form = reactive({
  startOperationId: null as string | null,
  code: '',
  quantity: null as number | null,
  reason: 'MATERIAL_TRIAL' as SplitReason,
  deviation: '',
  changes: [] as { fromMaterialId: string | null; toMaterialId: string | null }[],
})

const chosen = computed(() => options.value.find((o) => o.operationId === form.startOperationId) ?? null)

watch(visible, async (open) => {
  if (!open || !props.parent) return
  Object.assign(form, { startOperationId: null, code: '', quantity: null, reason: 'MATERIAL_TRIAL', deviation: '', changes: [] })
  try {
    options.value = await batchApi.splitOptions(props.parent.id)
  } catch (error) {
    showError(error)
  }
})

function opName(o: SplitOption) {
  return o.operationNames[locale.value] ?? o.operationNames['zh-CN'] ?? o.operationCode
}

async function save() {
  if (!props.parent) return
  saving.value = true
  try {
    const child = await batchApi.split({
      parentId: props.parent.id,
      startOperationId: form.startOperationId as string,
      code: form.code || undefined,
      quantity: form.quantity as number,
      reason: form.reason,
      deviation: form.deviation || undefined,
      materialChanges: form.changes
        .filter((c) => c.toMaterialId)
        .map((c) => ({ fromMaterialId: c.fromMaterialId ?? undefined, toMaterialId: c.toMaterialId as string })),
    })
    showSuccess(t('planning.batch.splitDone', { code: child.code }))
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
  <el-dialog v-model="visible" :title="t('planning.batch.splitTitle', { code: parent?.code ?? '' })" width="680px">
    <el-alert class="hint-alert" type="info" :closable="false" :title="t('planning.batch.splitHint')" />
    <el-form label-width="100px" @submit.prevent="save">
      <el-form-item :label="t('planning.field.startOperation')" required>
        <el-select v-model="form.startOperationId" filterable style="width: 100%" data-test="start-operation">
          <el-option
            v-for="o in options"
            :key="o.operationId"
            :value="o.operationId"
            :label="`${o.workOrderCode} · ${opName(o)}（${o.operationCode}）`"
          />
        </el-select>
        <div class="hint">{{ t('planning.batch.startOperationHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('planning.field.quantity')" required>
        <el-input-number v-model="form.quantity" :min="0" :precision="3" :controls="false" :value-on-clear="null" style="width: 200px" />
        <span class="unit">{{ parent?.unit ?? '' }}</span>
      </el-form-item>
      <el-form-item :label="t('planning.field.code')">
        <el-input v-model="form.code" maxlength="64" :placeholder="`${parent?.code ?? ''}-1`" />
      </el-form-item>
      <el-form-item :label="t('planning.field.splitReason')" required>
        <el-radio-group v-model="form.reason">
          <el-radio-button v-for="r in SPLIT_REASONS" :key="r" :value="r">{{ t(`planning.splitReason.${r}`) }}</el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item :label="t('planning.field.deviation')">
        <el-input v-model="form.deviation" type="textarea" maxlength="1000" :placeholder="t('planning.batch.deviationPlaceholder')" />
      </el-form-item>
      <el-form-item :label="t('planning.batch.materialChanges')">
        <div class="changes">
          <div v-for="(c, i) in form.changes" :key="i" class="change">
            <el-select v-model="c.fromMaterialId" clearable filterable :placeholder="t('planning.batch.from')" style="width: 220px">
              <el-option
                v-for="m in chosen?.bomMaterials ?? []"
                :key="m.id"
                :value="m.id"
                :label="`${m.code} ${m.name ?? ''}`"
              />
            </el-select>
            <span>→</span>
            <div style="width: 240px"><ProductSelect v-model="c.toMaterialId" any-material /></div>
            <el-button link type="danger" @click="form.changes.splice(i, 1)">{{ t('common.delete') }}</el-button>
          </div>
          <el-button link type="primary" @click="form.changes.push({ fromMaterialId: null, toMaterialId: null })">
            {{ t('planning.batch.addChange') }}
          </el-button>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" :disabled="!form.startOperationId || !form.quantity" data-test="split" @click="save">
        {{ t('planning.batch.split') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint-alert {
  margin-block-end: 16px;
}
.hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.unit {
  margin-inline-start: 8px;
  color: var(--el-text-color-secondary);
}
.changes {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 6px;
}
.change {
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
