<script setup lang="ts">
// 变更记录（抽屉）：谁、什么时候、改了哪一行、改前改后、来源 MES 还是 ERP。最新的在前。
import { ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { bomApi, type Change, type ChangeView } from '@/api/bom'
import { showError } from '@/utils/feedback'

const props = defineProps<{ bomId: string }>()
const visible = defineModel<boolean>({ required: true })
const { t, d, te } = useI18n()
const list = ref<ChangeView[]>([])
const loading = ref(false)

watch(visible, async (open) => {
  if (!open) return
  loading.value = true
  try {
    list.value = await bomApi.changes(props.bomId)
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
})

/** target 是 HEADER，或"行号/物料编码"、"行号/物料编码/替代料编码" */
function target(c: Change) {
  if (c.target === 'HEADER') return t('bom.change.header')
  const [line, material, alternate] = c.target.split('/')
  const main = t('bom.change.line', { line, material })
  return alternate ? `${main} · ${t('bom.change.alternate', { code: alternate })}` : main
}
const field = (c: Change) => (te(`bom.change.field.${c.field}`) ? t(`bom.change.field.${c.field}`) : c.field)
/** 状态等枚举值翻译一下，其他原样显示，空值显示"（空）" */
function value(c: Change, v: string | null) {
  if (v === null || v === '') return t('bom.change.empty')
  if (c.field === 'status') return t(`status.${v}`)
  if (c.field === 'allowMix') return t(v === 'true' ? 'common.yes' : 'common.no')
  return v
}
</script>

<template>
  <el-drawer v-model="visible" :title="t('bom.change.title')" size="560px">
    <div v-loading="loading">
      <el-empty v-if="list.length === 0 && !loading" :description="t('bom.change.none')" />
      <el-timeline>
        <el-timeline-item
          v-for="(entry, i) in list"
          :key="i"
          :timestamp="`${d(new Date(entry.changedAt), 'long')} · ${entry.changedBy} · ${t(`bom.source.${entry.source}`)}`"
          placement="top"
        >
          <div class="action">{{ t(`bom.change.action.${entry.action}`) }}</div>
          <ul v-if="entry.changes.length > 0" class="changes">
            <li v-for="(c, k) in entry.changes" :key="k">
              <span class="target">{{ target(c) }}</span>
              <template v-if="c.field === 'ADDED'">{{ t('bom.change.added') }} {{ c.after }}</template>
              <template v-else-if="c.field === 'REMOVED'">{{ t('bom.change.removed') }} {{ c.before }}</template>
              <template v-else>{{ field(c) }}：{{ value(c, c.before) }} → {{ value(c, c.after) }}</template>
            </li>
          </ul>
        </el-timeline-item>
      </el-timeline>
    </div>
  </el-drawer>
</template>

<style scoped>
.action {
  font-weight: 600;
}
.changes {
  margin: 4px 0 0;
  padding-inline-start: 18px;
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.7;
}
.target {
  margin-inline-end: 6px;
  color: var(--el-text-color-secondary);
}
</style>
