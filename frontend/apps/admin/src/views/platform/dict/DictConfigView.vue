<script setup lang="ts">
// 字典配置：一个页面两个 Tab（2026-11-16 用户决定）。
// - 系统字典：值由程序决定，不能增删、不能改编码，只能改各语言的显示名称（行内编辑），留空就恢复默认；
// - 业务字典：值由客户维护，有数据状态（草稿 → 启用 → 停用），只有草稿能删除。
// 左边是字典列表（按模块分组，上面的搜索框按字典名称、编码或模块即时筛选），右边是选中字典的值（有自己的查询栏）。
// 只显示有查看权限的模块的字典。
import { computed, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { dictApi, type DictKind, type DictView } from '@/api/dict'
import BusinessValuePanel from './BusinessValuePanel.vue'
import SystemValuePanel from './SystemValuePanel.vue'

const { t } = useI18n()
const kind = ref<DictKind>('SYSTEM')
const dicts = ref<DictView[]>([])
const current = ref<DictView | null>(null)
const loading = ref(false)
const dictKeyword = ref('')

const byModule = computed(() => {
  const groups = new Map<string, DictView[]>()
  const keyword = dictKeyword.value.trim().toLowerCase()
  const list = keyword
    ? dicts.value.filter((d) => [d.name, d.code, d.moduleName].some((s) => s.toLowerCase().includes(keyword)))
    : dicts.value
  for (const d of list) groups.set(d.moduleName, [...(groups.get(d.moduleName) ?? []), d])
  return [...groups.entries()]
})

async function load() {
  loading.value = true
  try {
    dicts.value = await dictApi.list(kind.value)
    current.value = dicts.value.find((d) => d.code === current.value?.code) ?? dicts.value[0] ?? null
  } finally {
    loading.value = false
  }
}

watch(kind, () => {
  current.value = null
  dictKeyword.value = ''
  load()
})
onMounted(load)
</script>

<template>
  <el-card>
    <el-tabs v-model="kind">
      <el-tab-pane name="SYSTEM" :label="t('dictConfig.system')" />
      <el-tab-pane name="BUSINESS" :label="t('dictConfig.business')" />
    </el-tabs>
    <el-alert
      type="info"
      :closable="false"
      class="note"
      :title="kind === 'SYSTEM' ? t('dictConfig.systemHint') : t('dictConfig.businessHint')"
    />
    <div v-loading="loading" class="layout">
      <aside class="dicts">
        <el-input v-model="dictKeyword" :placeholder="t('dictConfig.searchDict')" clearable data-test="dict-search" />
        <el-empty
          v-if="!loading && byModule.length === 0"
          :description="dicts.length === 0 ? t('dictConfig.empty') : t('dictConfig.noMatch')"
          :image-size="60"
        />
        <div v-for="[module, list] in byModule" :key="module" class="module">
          <div class="module-name">{{ module }}</div>
          <div
            v-for="d in list"
            :key="d.code"
            class="dict"
            :class="{ active: current?.code === d.code }"
            :data-test="d.code"
            @click="current = d"
          >
            <span>{{ d.name }}</span>
            <span class="count">{{ d.valueCount }}</span>
          </div>
        </div>
      </aside>
      <section v-if="current" class="detail">
        <h3>{{ current.name }} <small>{{ current.code }}</small></h3>
        <p class="hint">{{ current.hint }}</p>
        <SystemValuePanel v-if="current.kind === 'SYSTEM'" :dict="current" />
        <BusinessValuePanel v-else :dict="current" @changed="load" />
      </section>
    </div>
  </el-card>
</template>

<style scoped>
.note {
  margin-block-end: 12px;
}
.layout {
  display: flex;
  gap: 16px;
  min-block-size: 300px;
}
.dicts {
  inline-size: 240px;
  flex: none;
  border-inline-end: 1px solid var(--el-border-color-lighter);
  padding-inline-end: 12px;
}
.module-name {
  margin: 8px 0 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.dict {
  display: flex;
  justify-content: space-between;
  padding: 6px 8px;
  cursor: pointer;
  border-radius: 4px;
}
.dict.active,
.dict:hover {
  background: var(--el-fill-color-light);
}
.count {
  color: var(--el-text-color-secondary);
}
.detail {
  flex: 1;
  min-inline-size: 0;
}
.detail h3 {
  margin: 0;
}
.detail small {
  font-weight: normal;
  color: var(--el-text-color-secondary);
}
.hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
