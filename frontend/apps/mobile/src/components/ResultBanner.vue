<script setup lang="ts">
// 结果横幅（2026-11-26）：成功绿色、提醒黄色、失败红色；网络失败时显示"重试"（用同一个请求号，不会重复提交）。
import { useI18n } from 'vue-i18n'

defineProps<{ tone: 'ok' | 'warn' | 'fail'; title: string; lines?: string[]; retry?: boolean }>()
const emit = defineEmits<{ retry: [] }>()
const { t } = useI18n()
</script>

<template>
  <div class="banner" :class="tone" data-test="banner">
    <div class="title">{{ title }}</div>
    <div v-for="(l, i) in lines ?? []" :key="i" class="line">{{ l }}</div>
    <van-button v-if="retry" size="large" block class="retry" @click="emit('retry')">{{ t('common.retry') }}</van-button>
  </div>
</template>

<style scoped>
.banner {
  padding: 12px 16px;
  border-radius: 12px;
  color: #fff;
}
.banner.ok {
  background: #2f9e44;
}
.banner.warn {
  background: #e8a317;
}
.banner.fail {
  background: #d9480f;
}
.title {
  font-size: 18px;
  font-weight: 600;
}
.line {
  margin-top: 4px;
  font-size: 15px;
}
.retry {
  margin-top: 8px;
}
</style>
