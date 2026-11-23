<script setup lang="ts">
// 工序的上岗资质要求：列在这里的工序，没有有效资质（等级够、在有效期内）的人不能在这道工序的工位登录、开工
// （以后做生产执行时校验）；资质到期前多少天提醒。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { SKILL_LEVELS, type OperationRef, employeeApi } from '@/api/workforce'
import { uomName } from '@/api/uom'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ operations: OperationRef[]; canEdit: boolean }>()
const visible = defineModel<boolean>({ required: true })

interface Row {
  key: number
  operationId: string | null
  minLevel: number
  remindDays: number
}

const { t } = useI18n()
const rows = ref<Row[]>([])
const saving = ref(false)
let nextKey = 1

watch(visible, async (open) => {
  if (!open) return
  try {
    rows.value = (await employeeApi.skillRules()).map((r) => ({ key: nextKey++, operationId: r.operationId, minLevel: r.minLevel, remindDays: r.remindDays }))
  } catch (error) {
    showError(error)
  }
})

const add = () => rows.value.push({ key: nextKey++, operationId: null, minLevel: 2, remindDays: 30 })

async function save() {
  saving.value = true
  try {
    await employeeApi.saveSkillRules(
      rows.value.filter((r) => r.operationId).map((r) => ({ operationId: r.operationId!, minLevel: r.minLevel, remindDays: r.remindDays })),
    )
    showSuccess(t('common.saved'))
    visible.value = false
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('employee.rulesTitle')" width="640px">
    <el-alert type="info" :closable="false" :title="t('employee.rulesHint')" class="block" />
    <el-table :data="rows" row-key="key" border size="small" :empty-text="t('employee.noRules')">
      <el-table-column :label="t('employee.skill.operation')" min-width="220">
        <template #default="{ row }">
          <el-select v-model="row.operationId" filterable size="small" style="width: 100%" :disabled="!canEdit">
            <el-option v-for="o in props.operations.filter((x) => x.status !== 'INACTIVE')" :key="o.id" :value="o.id" :label="`${uomName(o.names, o.code)}（${o.code}）`" />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column :label="t('employee.minLevel')" width="130">
        <template #default="{ row }">
          <el-select v-model="row.minLevel" size="small" :disabled="!canEdit">
            <el-option v-for="l in SKILL_LEVELS" :key="l" :value="l" :label="t(`employee.level.${l}`)" />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column :label="t('employee.remindDays')" width="130">
        <template #default="{ row }"><el-input-number v-model="row.remindDays" :min="0" :max="365" size="small" controls-position="right" :disabled="!canEdit" /></template>
      </el-table-column>
      <el-table-column v-if="canEdit" :label="t('common.actions')" width="70">
        <template #default="{ $index }"><el-button link type="danger" size="small" @click="rows.splice($index, 1)">{{ t('common.delete') }}</el-button></template>
      </el-table-column>
    </el-table>
    <el-button v-if="canEdit" size="small" class="add" @click="add">{{ t('employee.addRule') }}</el-button>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button v-if="canEdit" type="primary" :loading="saving" @click="save">{{ t('common.save') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.block {
  margin-block-end: 10px;
}
.add {
  margin-block-start: 8px;
}
</style>
