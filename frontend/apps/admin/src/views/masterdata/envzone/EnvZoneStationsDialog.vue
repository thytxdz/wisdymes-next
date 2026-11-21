<script setup lang="ts">
// 区域覆盖的工位（带有效期）。工位从普通区挪进干燥房时，在旧区域"移出"、在新区域"移入"，
// 追溯时按生产时间就能查到当时所在的区域。同一个工位同一时间只能在一个区域里（后端检查）。
// 已经移出的记录作为历史保留；录错的记录可以删除。
import { ElMessageBox } from 'element-plus'
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { envZoneApi, type ChoiceView, type CoverageView, type EnvZoneView } from '@/api/envZone'
import { showError, showSuccess } from '@/utils/feedback'

const props = defineProps<{ zone: EnvZoneView | null; canEdit: boolean }>()
const visible = defineModel<boolean>({ required: true })
const emit = defineEmits<{ changed: [] }>()

const { t, d } = useI18n()
const rows = ref<CoverageView[]>([])
const options = ref<ChoiceView[]>([])
const loading = ref(false)
const adding = ref({ stationIds: [] as string[], validFrom: null as Date | null })
const ending = ref<{ row: CoverageView; validTo: Date | null } | null>(null)

/** 已经在这个区域里的工位不再出现在选项里 */
const available = computed(() => {
  const current = new Set(rows.value.filter((r) => !r.validTo).map((r) => r.stationId))
  return options.value.filter((o) => !current.has(o.id))
})

watch(visible, async (open) => {
  if (!open || !props.zone) return
  adding.value = { stationIds: [], validFrom: null }
  ending.value = null
  loading.value = true
  try {
    ;[rows.value, options.value] = await Promise.all([
      envZoneApi.stations(props.zone.id),
      props.canEdit ? envZoneApi.stationOptions(props.zone.id) : Promise.resolve([]),
    ])
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
})

async function run(action: () => Promise<CoverageView[]>) {
  try {
    rows.value = await action()
    showSuccess(t('common.saved'))
    emit('changed')
  } catch (error) {
    showError(error)
  }
}

async function add() {
  const zone = props.zone
  if (!zone || adding.value.stationIds.length === 0) return
  const from = adding.value.validFrom?.toISOString() ?? null
  await run(() => envZoneApi.addStations(zone.id, adding.value.stationIds, from))
  adding.value = { stationIds: [], validFrom: null }
}

async function end() {
  const zone = props.zone
  const target = ending.value
  if (!zone || !target) return
  await run(() => envZoneApi.endCoverage(zone.id, target.row.id, target.validTo?.toISOString() ?? null))
  ending.value = null
}

async function remove(row: CoverageView) {
  const zone = props.zone
  if (!zone) return
  try {
    await ElMessageBox.confirm(t('envZone.removeCoverageConfirm', { name: row.stationName }), t('common.confirmTitle'), {
      type: 'warning',
    })
  } catch {
    return
  }
  await run(() => envZoneApi.removeCoverage(zone.id, row.id))
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('envZone.stationsTitle', { name: zone?.name ?? '' })" width="900px">
    <div v-if="canEdit" class="add">
      <el-select
        v-model="adding.stationIds"
        multiple
        filterable
        collapse-tags
        collapse-tags-tooltip
        :placeholder="t('envZone.pickStations')"
        style="width: 420px"
        data-test="pick-stations"
      >
        <el-option v-for="o in available" :key="o.id" :value="o.id" :label="`${o.name}（${o.code}）`">
          <span>{{ o.name }}（{{ o.code }}）</span>
          <span class="desc">{{ o.description }}</span>
        </el-option>
      </el-select>
      <el-date-picker
        v-model="adding.validFrom"
        type="datetime"
        :placeholder="t('envZone.fromNow')"
        style="width: 200px"
      />
      <el-button type="primary" :disabled="adding.stationIds.length === 0" @click="add">
        {{ t('envZone.addStations') }}
      </el-button>
    </div>
    <div v-if="canEdit" class="hint">{{ t('envZone.coverageHint') }}</div>

    <el-table v-loading="loading" :data="rows" border max-height="460">
      <el-table-column :label="t('envZone.field.station')" min-width="200">
        <template #default="{ row }">{{ row.stationName }}（{{ row.stationCode }}）</template>
      </el-table-column>
      <el-table-column :label="t('envZone.field.line')" min-width="140">
        <template #default="{ row }">{{ row.lineName }}</template>
      </el-table-column>
      <el-table-column :label="t('envZone.field.validFrom')" width="170">
        <template #default="{ row }">{{ d(new Date(row.validFrom), 'long') }}</template>
      </el-table-column>
      <el-table-column :label="t('envZone.field.validTo')" width="170">
        <template #default="{ row }">
          <span v-if="row.validTo">{{ d(new Date(row.validTo), 'long') }}</span>
          <el-tag v-else type="success" size="small">{{ t('envZone.current') }}</el-tag>
        </template>
      </el-table-column>
      <el-table-column v-if="canEdit" :label="t('common.actions')" width="150">
        <template #default="{ row }">
          <el-button v-if="!row.validTo" link type="warning" @click="ending = { row, validTo: null }">
            {{ t('envZone.endCoverage') }}
          </el-button>
          <el-button link type="danger" @click="remove(row)">{{ t('common.delete') }}</el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog
      :model-value="ending !== null"
      :title="t('envZone.endTitle', { name: ending?.row.stationName ?? '' })"
      width="420px"
      append-to-body
      @update:model-value="(v: boolean) => !v && (ending = null)"
    >
      <el-date-picker
        v-if="ending"
        v-model="ending.validTo"
        type="datetime"
        :placeholder="t('envZone.toNow')"
        style="width: 100%"
      />
      <template #footer>
        <el-button @click="ending = null">{{ t('common.cancel') }}</el-button>
        <el-button type="primary" @click="end">{{ t('common.confirm') }}</el-button>
      </template>
    </el-dialog>
  </el-dialog>
</template>

<style scoped>
.add {
  display: flex;
  gap: 8px;
  margin-block-end: 4px;
}
.desc {
  float: right;
  margin-inline-start: 16px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.hint {
  margin-block-end: 12px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
