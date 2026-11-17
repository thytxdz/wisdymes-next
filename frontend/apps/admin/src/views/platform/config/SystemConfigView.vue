<script setup lang="ts">
// 系统配置：各模块在代码里声明的配置项，按模块分组显示。客户只能改值、恢复默认，不能新增或删除配置项。
// 只显示当前用户有查看权限的组；有独立页面的组（例如登录与安全设置）不在这里。
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { configApi, type ConfigGroupView } from '@/api/config'
import ConfigGroupForm from '@/components/config/ConfigGroupForm.vue'
import { showError } from '@/utils/feedback'

const { t } = useI18n()
const groups = ref<ConfigGroupView[]>([])
const active = ref('')
const loading = ref(true)

onMounted(async () => {
  try {
    groups.value = await configApi.list(false)
    active.value = groups.value[0]?.code ?? ''
  } catch (error) {
    showError(error)
  } finally {
    loading.value = false
  }
})

function replace(updated: ConfigGroupView) {
  groups.value = groups.value.map((g) => (g.code === updated.code ? updated : g))
}
</script>

<template>
  <el-card v-loading="loading" class="config-card">
    <el-empty v-if="!loading && groups.length === 0" :description="t('config.empty')" />
    <el-tabs v-else v-model="active">
      <el-tab-pane v-for="group in groups" :key="group.code" :name="group.code" :label="group.label">
        <ConfigGroupForm :group="group" @updated="replace" />
      </el-tab-pane>
    </el-tabs>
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
