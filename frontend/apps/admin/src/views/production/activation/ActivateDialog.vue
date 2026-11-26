<script setup lang="ts">
// 激活批次弹窗：列出选中的设备，批次只能从"这些设备都能做的批次"里选（后端按工序、产线、批次状态筛好）。
// 已经在做别的批次的设备会被顶替，这里提前提示。
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { activationApi, replacedBy, type ActivationCandidate, type EquipmentActivationView } from '@/api/production'
import { qty } from '@/api/planning'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ equipment: EquipmentActivationView[] }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ activated: [] }>()
const { t } = useI18n()

const candidates = ref<ActivationCandidate[]>([])
const searching = ref(false)
const batchId = ref<string | null>(null)
const remark = ref('')
const saving = ref(false)

const replaced = computed(() => replacedBy(props.equipment, batchId.value))

async function searchCandidates(keyword = '') {
  searching.value = true
  try {
    candidates.value = await activationApi.candidates(
      props.equipment.map((e) => e.equipmentId),
      keyword || undefined,
    )
  } catch (error) {
    showError(error)
  } finally {
    searching.value = false
  }
}

watch(visible, (open) => {
  if (!open) return
  batchId.value = null
  remark.value = ''
  candidates.value = []
  searchCandidates()
})

function label(c: ActivationCandidate) {
  return [c.code, c.productCode, c.productName].filter(Boolean).join(' ')
}

async function submit() {
  if (!batchId.value) return
  saving.value = true
  try {
    const result = await activationApi.activate({
      equipmentIds: props.equipment.map((e) => e.equipmentId),
      batchId: batchId.value,
      remark: remark.value,
    })
    showSuccess(t('production.activation.activatedCount', { n: result.length }))
    visible.value = false
    emit('activated')
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('production.activation.dialogTitle')" width="620px" destroy-on-close>
    <el-form label-width="90px">
      <el-form-item :label="t('production.activation.selectedEquipment')">
        <div class="equipment">
          <el-tag v-for="e in equipment" :key="e.equipmentId" type="info" data-test="equipment-tag">
            {{ e.code }} {{ e.name ?? '' }}
          </el-tag>
        </div>
      </el-form-item>
      <el-form-item :label="t('production.activation.chooseBatch')" required>
        <el-select
          v-model="batchId"
          filterable
          remote
          :remote-method="searchCandidates"
          :loading="searching"
          :placeholder="t('production.activation.batchPlaceholder')"
          :no-data-text="t('production.activation.noCandidates')"
          class="wide"
          data-test="batch"
        >
          <el-option v-for="c in candidates" :key="c.id" :value="c.id" :label="label(c)">
            <span>{{ label(c) }}</span>
            <span class="option-extra">
              {{ qty(c.quantity) }} {{ c.unit ?? '' }} · {{ t(`production.activation.batchStatus.${c.status}`) }}
            </span>
          </el-option>
        </el-select>
      </el-form-item>
      <el-form-item :label="t('production.activation.remark')">
        <el-input v-model="remark" maxlength="500" :placeholder="t('production.activation.remarkPlaceholder')" />
      </el-form-item>
    </el-form>
    <el-alert
      v-if="replaced.length > 0"
      type="warning"
      :closable="false"
      data-test="replace-warning"
      :title="
        t('production.activation.replaceWarning', {
          list: replaced.map((r) => `${r.code}（${r.activation?.batchCode}）`).join('、'),
        })
      "
    />
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :disabled="!batchId" :loading="saving" data-test="submit" @click="submit">
        {{ t('production.activation.activate') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.equipment {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.wide {
  width: 100%;
}
.option-extra {
  float: inline-end;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-inline-start: 12px;
}
</style>
