<script setup lang="ts">
import { useI18n } from 'vue-i18n'

const { t } = useI18n()
</script>

<template>
  <el-result icon="info" :title="t('error.notFound')">
    <template #extra>
      <router-link to="/">{{ t('error.backHome') }}</router-link>
    </template>
  </el-result>
</template>
