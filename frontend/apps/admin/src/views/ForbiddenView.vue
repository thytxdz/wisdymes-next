<script setup lang="ts">
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
</script>

<template>
  <el-result icon="warning" :title="t('error.forbidden')">
    <template #extra>
      <router-link to="/">{{ t('error.backHome') }}</router-link>
    </template>
  </el-result>
</template>
