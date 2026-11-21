<script setup lang="ts">
// 左侧组织树：选一个组织就按它（含下级）筛选用户。最上面是"全部"，最下面是"未分配组织"
// （所属组织不是必填，不管理组织架构的客户也能用）。用户管理和"关联用户"弹窗共用。
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { orgUnitApi, type OrgUnitView } from '@/api/orgUnit'
import { buildOrgTree } from '@/views/platform/org/orgTree'

/** 选中的组织：组织 ID（字符串），null 表示全部，'unassigned' 表示未分配组织（ID 是纯数字，不会和它混淆） */
export type OrgSelection = string | 'unassigned' | null

const emit = defineEmits<{ select: [selection: OrgSelection] }>()
const { t } = useI18n()
const orgs = ref<OrgUnitView[]>([])
const selected = ref<OrgSelection>(null)
const tree = computed(() => buildOrgTree(orgs.value))

onMounted(async () => {
  // 没有组织架构的查看权限时只显示"全部"和"未分配组织"
  orgs.value = await orgUnitApi.list().catch(() => [])
})

function choose(selection: OrgSelection) {
  selected.value = selection
  emit('select', selection)
}
</script>

<template>
  <div class="org-panel">
    <div class="item" :class="{ active: selected === null }" data-test="org-all" @click="choose(null)">
      {{ t('user.allOrgs') }}
    </div>
    <el-tree
      :data="tree"
      :props="{ label: 'name', children: 'children' }"
      node-key="id"
      default-expand-all
      highlight-current
      :expand-on-click-node="false"
      @node-click="(node: OrgUnitView) => choose(node.id)"
    />
    <div class="item" :class="{ active: selected === 'unassigned' }" data-test="org-unassigned" @click="choose('unassigned')">
      {{ t('user.unassigned') }}
    </div>
  </div>
</template>

<style scoped>
.org-panel {
  inline-size: 220px;
  flex: none;
  padding-inline-end: 12px;
  border-inline-end: 1px solid var(--el-border-color-lighter);
}
.item {
  padding: 6px 8px;
  cursor: pointer;
  border-radius: 4px;
}
.item.active,
.item:hover {
  background: var(--el-fill-color-light);
}
</style>
