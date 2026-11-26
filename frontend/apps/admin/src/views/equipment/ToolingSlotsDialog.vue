<script setup lang="ts">
// 设备装机（2026-11-26）：选设备，看每个工装位置上装着什么；空位置"装上"，有工装的"更换"或"拆下"。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  toolingApi,
  type RemovedTo,
  type Tooling,
  type ToolingEquipmentOption,
  type ToolingSlot,
} from '@/api/equipmentOps'
import { useSessionStore } from '@/stores/session'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ modelValue: boolean; equipmentId?: string | null }>()
const emit = defineEmits<{ 'update:modelValue': [boolean]; changed: [] }>()
const { t, d } = useI18n()
const canInstall = useSessionStore().can('equipment.tooling.install')

const visible = computed({ get: () => props.modelValue, set: (v) => emit('update:modelValue', v) })
const equipment = ref<ToolingEquipmentOption[]>([])
const equipmentId = ref<string | undefined>()
const slots = ref<ToolingSlot[]>([])
const loading = ref(false)
const idle = ref<Tooling[]>([])
const REMOVED_TO: RemovedTo[] = ['IDLE', 'REPAIR', 'SCRAPPED']

type Mode = 'install' | 'replace' | 'remove'
const action = reactive<{ mode: Mode | null; slot: ToolingSlot | null; toolingId?: string; to: RemovedTo; reason?: string }>({
  mode: null,
  slot: null,
  to: 'IDLE',
})
const saving = ref(false)

watch(
  () => props.modelValue,
  async (open) => {
    if (!open) return
    action.mode = null
    await searchEquipment('')
    if (props.equipmentId) {
      equipmentId.value = props.equipmentId
      await loadSlots()
    }
  },
)

async function searchEquipment(keyword: string) {
  try {
    equipment.value = await toolingApi.equipment(keyword || undefined)
  } catch (error) {
    showError(error)
  }
}

async function loadSlots() {
  action.mode = null
  if (!equipmentId.value) {
    slots.value = []
    return
  }
  loading.value = true
  try {
    slots.value = await toolingApi.slots(equipmentId.value)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

async function searchIdle(keyword: string) {
  try {
    idle.value = (await toolingApi.search({ state: 'IDLE', keyword: keyword || undefined, size: 50 })).items
  } catch (error) {
    showError(error)
  }
}

async function start(mode: Mode, slot: ToolingSlot) {
  Object.assign(action, { mode, slot, toolingId: undefined, to: 'IDLE', reason: undefined })
  if (mode !== 'remove') await searchIdle('')
}

async function submit() {
  const slot = action.slot
  if (!slot || !equipmentId.value) return
  saving.value = true
  try {
    if (action.mode === 'install' && action.toolingId) {
      const tl = await toolingApi.get(action.toolingId)
      await toolingApi.install(tl.id, equipmentId.value, slot.positionId, tl.version)
    } else if (action.mode === 'replace' && action.toolingId) {
      await toolingApi.replace({
        equipmentId: equipmentId.value,
        positionId: slot.positionId,
        newToolingId: action.toolingId,
        to: action.to,
        reason: action.reason,
      })
    } else if (action.mode === 'remove' && slot.toolingId) {
      const tl = await toolingApi.get(slot.toolingId)
      await toolingApi.unmount(tl.id, action.to, tl.version, action.reason)
    } else {
      return
    }
    showSuccess(t('common.saved'))
    emit('changed')
    await loadSlots()
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}

const actionTitle = computed(() => {
  const s = action.slot
  if (!s) return ''
  const position = `${s.positionCode} ${s.positionName}`
  if (action.mode === 'install') return t('eqops.slots.installTitle', { position })
  if (action.mode === 'replace') return t('eqops.slots.replaceTitle', { position })
  return t('eqops.tooling.unmountTitle', { code: s.toolingCode ?? '' })
})
</script>

<template>
  <el-dialog v-model="visible" :title="t('eqops.slots.title')" width="820px">
    <el-alert type="info" :closable="false" :title="t('eqops.slots.hint')" class="block" />
    <div class="toolbar">
      <el-select
        v-model="equipmentId"
        filterable
        remote
        :remote-method="searchEquipment"
        :placeholder="t('eqops.tooling.chooseEquipment')"
        class="mid"
        data-test="equipment"
        @change="loadSlots"
      >
        <el-option v-for="e in equipment" :key="e.id" :value="e.id" :label="`${e.code} ${e.name ?? ''}`" />
      </el-select>
    </div>
    <el-empty v-if="equipmentId && !loading && slots.length === 0" :description="t('eqops.tooling.noPosition')" />
    <el-table v-else v-loading="loading" :data="slots" border>
      <el-table-column :label="t('eqops.tooling.position')" min-width="160">
        <template #default="{ row }">{{ row.positionCode }} {{ row.positionName }}</template>
      </el-table-column>
      <el-table-column :label="t('nav.tooling')" min-width="200">
        <template #default="{ row }">
          <span v-if="row.toolingCode">{{ row.toolingCode }} {{ row.toolingName ?? '' }}</span>
          <span v-else class="muted">{{ t('eqops.slots.empty') }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="t('eqops.tooling.installedAt')" width="160">
        <template #default="{ row }">{{ row.installedAt ? d(new Date(row.installedAt), 'long') : '' }}</template>
      </el-table-column>
      <el-table-column v-if="canInstall" :label="t('eqops.common.actions')" width="170">
        <template #default="{ row }">
          <el-button v-if="!row.toolingId" link type="primary" data-test="install" @click="start('install', row)">
            {{ t('eqops.tooling.install') }}
          </el-button>
          <template v-else>
            <el-button link type="primary" data-test="replace" @click="start('replace', row)">{{ t('eqops.slots.replace') }}</el-button>
            <el-button link type="warning" data-test="remove" @click="start('remove', row)">{{ t('eqops.tooling.unmount') }}</el-button>
          </template>
        </template>
      </el-table-column>
    </el-table>

    <template v-if="action.mode">
      <div class="section-title">{{ actionTitle }}</div>
      <el-form label-width="120px">
        <el-form-item v-if="action.mode !== 'remove'" :label="t('eqops.slots.newTooling')" required>
          <el-select
            v-model="action.toolingId"
            filterable
            remote
            :remote-method="searchIdle"
            class="mid"
            data-test="new-tooling"
          >
            <el-option v-for="x in idle" :key="x.id" :value="x.id" :label="`${x.code} ${x.name}`" />
          </el-select>
        </el-form-item>
        <template v-if="action.mode !== 'install'">
          <el-form-item :label="t('eqops.tooling.to')" required>
            <el-radio-group v-model="action.to">
              <el-radio v-for="x in REMOVED_TO" :key="x" :value="x">{{ t(`eqops.tooling.removedTo.${x}`) }}</el-radio>
            </el-radio-group>
          </el-form-item>
          <el-form-item :label="t('eqops.common.reason')">
            <el-input v-model="action.reason" maxlength="500" />
          </el-form-item>
        </template>
        <el-form-item>
          <el-button @click="action.mode = null">{{ t('common.cancel') }}</el-button>
          <el-button type="primary" :loading="saving" data-test="submit" @click="submit">{{ t('common.confirm') }}</el-button>
        </el-form-item>
      </el-form>
    </template>
  </el-dialog>
</template>

<style scoped src="./eq.css"></style>
