<script setup lang="ts">
// 页面使用统计（匿名）：最近一段时间每个页面被打开了多少次，以及从来没人打开过的页面。
// 只统计次数，不记录是谁打开的（尊重欧洲关于员工行为监控的规定）。
// 没人用的页面可以考虑在"菜单定制"里隐藏。
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { pageUsageApi, type PageUsage } from '@/api/pageUsage'
import { ALL_MENU_ITEMS } from '@/layouts/menu'
import { showError } from '@/utils/feedback'

const { t, d } = useI18n()
const days = ref(30)
const usage = ref<PageUsage[]>([])
const loading = ref(false)

const titleOf = (key: string) => {
  const item = ALL_MENU_ITEMS.find((i) => i.key === key)
  return item ? t(item.title) : key
}
const max = computed(() => Math.max(1, ...usage.value.map((u) => u.views)))
const unused = computed(() => ALL_MENU_ITEMS.filter((i) => !usage.value.some((u) => u.pageKey === i.key)))

async function load() {
  loading.value = true
  try {
    usage.value = await pageUsageApi.usage(days.value)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<template>
  <el-card v-loading="loading">
    <div class="toolbar">
      <el-radio-group v-model="days" @change="load">
        <el-radio-button :value="7">{{ t('pageUsage.days', { days: 7 }) }}</el-radio-button>
        <el-radio-button :value="30">{{ t('pageUsage.days', { days: 30 }) }}</el-radio-button>
        <el-radio-button :value="90">{{ t('pageUsage.days', { days: 90 }) }}</el-radio-button>
      </el-radio-group>
      <span class="note">{{ t('pageUsage.anonymous') }}</span>
    </div>
    <el-table :data="usage" border>
      <el-table-column :label="t('pageUsage.page')" min-width="200">
        <template #default="{ row }">{{ titleOf(row.pageKey) }}</template>
      </el-table-column>
      <el-table-column :label="t('pageUsage.views')" min-width="300">
        <template #default="{ row }">
          <div class="bar-cell">
            <div class="bar" :style="{ inlineSize: `${(row.views / max) * 100}%` }" />
            <span class="value">{{ row.views }}</span>
          </div>
        </template>
      </el-table-column>
      <el-table-column :label="t('pageUsage.lastDay')" width="140">
        <template #default="{ row }">{{ d(new Date(row.lastDay), 'short') }}</template>
      </el-table-column>
    </el-table>
    <h3 class="unused-title">{{ t('pageUsage.unused', { count: unused.length }) }}</h3>
    <div class="unused">
      <el-tag v-for="item in unused" :key="item.key" type="info">{{ t(item.title) }}</el-tag>
      <span v-if="unused.length === 0" class="note">{{ t('pageUsage.allUsed') }}</span>
    </div>
  </el-card>
</template>

<style scoped>
.toolbar {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-block-end: 12px;
}
.note {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.bar-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}
.bar {
  block-size: 12px;
  min-inline-size: 2px;
  border-radius: 2px;
  background: var(--el-color-primary);
}
.value {
  font-variant-numeric: tabular-nums;
}
.unused-title {
  margin: 24px 0 12px;
  font-size: 15px;
}
.unused {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
</style>
