<script setup lang="ts">
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { useSessionStore } from '@/stores/session'

const { t } = useI18n()
const session = useSessionStore()

/** 按当前时间问候：5～12 点上午，12～18 点下午，其余晚上 */
const greeting = computed(() => {
  const hour = new Date().getHours()
  const period = hour >= 5 && hour < 12 ? 'morning' : hour >= 12 && hour < 18 ? 'afternoon' : 'evening'
  const name = session.me?.displayName
  return name ? t(`home.greeting.${period}`, { name }) : t(`home.greetingNoName.${period}`)
})
</script>

<!-- 首页暂时只有欢迎区；首页的业务内容（快捷按钮、图表卡片）见待更新列表 U-007～009 -->
<template>
  <div class="home">
    <div class="glow" aria-hidden="true" />
    <div class="hero">
      <h1 class="greeting">{{ greeting }}</h1>
      <p class="welcome">{{ t('app.welcome') }}</p>
    </div>
  </div>
</template>

<style scoped>
.home {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 100%;
  overflow: hidden;
}
.glow {
  position: absolute;
  inset: 0;
  background: var(--wm-glow);
  pointer-events: none;
}
.hero {
  position: relative;
  text-align: center;
  padding-block-end: 8vh;
}
.greeting {
  margin: 0;
  font-size: 44px;
  font-weight: 400;
  line-height: 1.25;
  letter-spacing: -0.02em;
  background: var(--wm-gradient-text);
  background-clip: text;
  -webkit-background-clip: text;
  color: transparent;
}
.welcome {
  margin: 8px 0 0;
  font-size: 36px;
  font-weight: 400;
  line-height: 1.3;
  letter-spacing: -0.01em;
  color: #c4c7c5;
}
</style>
