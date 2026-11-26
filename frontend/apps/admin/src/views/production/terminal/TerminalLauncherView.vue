<script setup lang="ts">
// 菜单"生产管理 → 工位终端"：工位终端要在工位的工控机上全屏打开，不带左侧菜单，所以这里只做入口，
// 点按钮在新标签页打开（浏览器会拦截不是用户点击触发的弹窗，所以不自动打开）。
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
</script>

<template>
  <el-card>
    <el-alert type="info" :closable="false" :title="t('production.terminal.launcherHint')" class="note" />
    <a href="/terminal" target="_blank" rel="noopener" class="open" data-test="open-terminal">
      <el-button type="primary" size="large">{{ t('production.terminal.open') }}</el-button>
    </a>
    <ul class="steps">
      <li>{{ t('production.terminal.launcherStep1') }}</li>
      <li>{{ t('production.terminal.launcherStep2') }}</li>
      <li>{{ t('production.terminal.launcherStep3') }}</li>
    </ul>
  </el-card>
</template>

<style scoped>
.note {
  margin-bottom: 16px;
}
.open {
  display: inline-block;
  margin-bottom: 12px;
}
.steps {
  margin: 0;
  padding-inline-start: 20px;
  color: var(--el-text-color-regular);
  line-height: 2;
}
</style>
