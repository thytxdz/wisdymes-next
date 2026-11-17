<script setup lang="ts">
// 登录与安全设置：会话、密码规则、账号锁定、日志。用系统配置的机制保存（配置组 platform.security）。
import { onMounted, ref } from 'vue'
import { configApi, type ConfigGroupView } from '@/api/config'
import ConfigGroupForm from '@/components/config/ConfigGroupForm.vue'
import { showError } from '@/utils/feedback'

const group = ref<ConfigGroupView | null>(null)

onMounted(async () => {
  try {
    group.value = await configApi.get('platform.security')
  } catch (error) {
    showError(error)
  }
})
</script>

<template>
  <el-card v-loading="!group" class="config-card">
    <ConfigGroupForm v-if="group" :group="group" @updated="(g) => (group = g)" />
  </el-card>
</template>

<style scoped>
/* el-card、el-card__body、el-tabs__content 默认都设了 overflow（hidden 或 auto），
   会让表单底部的固定保存栏（position: sticky）失效：sticky 要以真正滚动的 el-main 为准 */
.config-card,
.config-card :deep(.el-card__body),
.config-card :deep(.el-tabs__content) {
  overflow: visible;
}
</style>
