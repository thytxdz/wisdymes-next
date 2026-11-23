<script setup lang="ts">
// 改资产状态（2026-11-21 决策）：现在手动改，填业务日期和说明，每次改动记一条记录；
// 以后到货、验收、报废、处置做成正式的业务操作，由操作来改状态。报废、已处置前要先从工位上卸下来。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ASSET_STATUSES, type AssetLog, type AssetStatus, type EquipmentView, equipmentApi } from '@/api/equipment'
import { dictKey } from '@/stores/dict'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ equipment: EquipmentView | null; canEdit: boolean }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ saved: [] }>()
const { t, d } = useI18n()

const status = ref<AssetStatus>('IN_USE')
const changedOn = ref<string | null>(null)
const remark = ref('')
const logs = ref<AssetLog[]>([])
const saving = ref(false)

watch(visible, async (open) => {
  const x = props.equipment
  if (!open || !x) return
  status.value = x.assetStatus
  changedOn.value = null
  remark.value = ''
  try {
    logs.value = await equipmentApi.assetLogs(x.id)
  } catch (error) {
    showError(error)
  }
})

const label = (s: AssetStatus | null) => (s ? t(dictKey('masterdata.assetStatus', s)) : '—')

async function save() {
  const x = props.equipment!
  saving.value = true
  try {
    await equipmentApi.changeAssetStatus(x.id, { assetStatus: status.value, changedOn: changedOn.value, remark: remark.value.trim() || null })
    showSuccess(t('common.saved'))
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
  <el-dialog v-model="visible" :title="t('equipment.asset.title', { code: equipment?.code ?? '' })" width="640px">
    <template v-if="canEdit">
      <el-form label-width="100px" @submit.prevent="save">
        <el-form-item :label="t('equipment.asset.current')">{{ label(equipment?.assetStatus ?? null) }}</el-form-item>
        <el-form-item :label="t('equipment.asset.to')">
          <el-radio-group v-model="status" data-test="asset-to">
            <el-radio-button v-for="s in ASSET_STATUSES" :key="s" :value="s">{{ label(s) }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item :label="t('equipment.asset.changedOn')">
          <el-date-picker v-model="changedOn" type="date" value-format="YYYY-MM-DD" :placeholder="t('equipment.asset.today')" />
        </el-form-item>
        <el-form-item :label="t('equipment.asset.remark')">
          <el-input v-model="remark" maxlength="500" />
        </el-form-item>
      </el-form>
      <div class="hint">{{ t('equipment.asset.hint') }}</div>
    </template>
    <div class="section">{{ t('equipment.asset.history') }}</div>
    <el-table :data="logs" border size="small" :empty-text="t('equipment.asset.empty')" data-test="asset-logs">
      <el-table-column :label="t('equipment.asset.changedOn')" width="110" prop="changedOn" />
      <el-table-column :label="t('equipment.asset.change')" min-width="160">
        <template #default="{ row }">{{ label(row.fromStatus) }} → {{ label(row.toStatus) }}</template>
      </el-table-column>
      <el-table-column :label="t('equipment.asset.remark')" min-width="140" prop="remark" />
      <el-table-column :label="t('equipment.asset.by')" width="150">
        <template #default="{ row }">{{ row.changedBy }}<div class="hint">{{ d(new Date(row.changedAt), 'long') }}</div></template>
      </el-table-column>
    </el-table>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button v-if="canEdit" type="primary" :loading="saving" :disabled="status === equipment?.assetStatus" data-test="asset-save" @click="save">
        {{ t('common.save') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.section {
  margin-block: 12px 6px;
  font-weight: 600;
}
</style>
