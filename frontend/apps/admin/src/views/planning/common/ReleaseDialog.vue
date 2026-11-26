<script setup lang="ts">
// 下达（2026-11-24 决策）：按当前使用的 BOM 一层层展开，每个半成品拆成一个下层工单；
// 每个工单选工艺流程版本（默认最新启用的）；按库存备货的半成品可以去掉勾，不在这张订单里生产。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { qty, type ReleaseNode } from '@/api/planning'
import { showError } from '@/utils/feedback'

const props = defineProps<{
  code: string
  /** 不属于订单的工单只有一个节点，不能去掉 */
  single?: boolean
  load: () => Promise<{ nodes: ReleaseNode[] }>
  submit: (routes: Record<string, string>, excluded: string[]) => Promise<void>
}>()
const visible = defineModel<boolean>({ required: true })
const { t, locale } = useI18n()

const nodes = ref<ReleaseNode[]>([])
const routes = reactive<Record<string, string>>({})
const excluded = ref<Set<string>>(new Set())
const loading = ref(false)
const saving = ref(false)

watch(visible, async (open) => {
  if (!open) return
  loading.value = true
  excluded.value = new Set()
  for (const k of Object.keys(routes)) delete routes[k]
  try {
    nodes.value = (await props.load()).nodes
    for (const n of nodes.value) if (n.routes[0]) routes[n.path] = n.routes[0].id
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
})

/** 被去掉的节点和它下面的节点都不显示问题、不下达 */
function hidden(n: ReleaseNode) {
  return [...excluded.value].some((p) => n.path.startsWith(`${p}.`))
}
const visibleNodes = computed(() => nodes.value.filter((n) => !hidden(n)))
const blocked = computed(() =>
  visibleNodes.value.some((n) => !excluded.value.has(n.path) && n.problems.length > 0),
)

function toggle(n: ReleaseNode, include: boolean) {
  const next = new Set(excluded.value)
  if (include) next.delete(n.path)
  else next.add(n.path)
  excluded.value = next
}

function routeLabel(r: ReleaseNode['routes'][number]) {
  const names = r.names as Record<string, string>
  return `${r.revision} ${names[locale.value] ?? names['zh-CN'] ?? ''}`
}

async function save() {
  saving.value = true
  try {
    const chosen: Record<string, string> = {}
    for (const n of visibleNodes.value) {
      const route = routes[n.path]
      if (route) chosen[n.path] = route
    }
    await props.submit(chosen, [...excluded.value])
    visible.value = false
  } catch (error) {
    showError(error)
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('planning.release.title', { code })" width="960px">
    <el-alert class="hint-alert" type="info" :closable="false" :title="t('planning.release.hint')" />
    <el-table v-loading="loading" :data="visibleNodes" border size="small" data-test="release-nodes">
      <el-table-column v-if="!single" :label="t('planning.release.include')" width="70" align="center">
        <template #default="{ row }">
          <el-checkbox
            v-if="row.level > 1"
            :model-value="!excluded.has(row.path)"
            @update:model-value="(v: boolean | string | number) => toggle(row, Boolean(v))"
          />
        </template>
      </el-table-column>
      <el-table-column :label="t('planning.field.material')" min-width="220">
        <template #default="{ row }">
          <span :style="{ paddingInlineStart: `${(row.level - 1) * 18}px` }">
            {{ row.material.code }} {{ row.material.name ?? '' }}
          </span>
        </template>
      </el-table-column>
      <el-table-column :label="t('planning.field.quantity')" width="150" align="right">
        <template #default="{ row }">{{ qty(row.quantity) }} {{ row.unit ?? '' }}</template>
      </el-table-column>
      <el-table-column :label="t('planning.field.bom')" width="100">
        <template #default="{ row }">{{ row.bomRevision ?? t('planning.release.noBom') }}</template>
      </el-table-column>
      <el-table-column :label="t('planning.field.route')" width="230">
        <template #default="{ row }">
          <el-select v-if="!excluded.has(row.path)" v-model="routes[row.path]" size="small" style="width: 100%">
            <el-option v-for="r in row.routes" :key="r.id" :value="r.id" :label="routeLabel(r)" />
          </el-select>
        </template>
      </el-table-column>
      <el-table-column :label="t('planning.release.problems')" min-width="200">
        <template #default="{ row }">
          <template v-if="!excluded.has(row.path)">
            <div v-for="(p, i) in row.problems" :key="i" class="problem">{{ p }}</div>
          </template>
        </template>
      </el-table-column>
    </el-table>
    <template #footer>
      <span v-if="blocked" class="blocked">{{ t('planning.release.blocked') }}</span>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" :disabled="loading || blocked" data-test="release-confirm" @click="save">
        {{ t('planning.release.confirm') }}
      </el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint-alert {
  margin-block-end: 12px;
}
.problem {
  color: var(--el-color-danger);
  font-size: 12px;
}
.blocked {
  margin-inline-end: 12px;
  color: var(--el-color-danger);
}
</style>
