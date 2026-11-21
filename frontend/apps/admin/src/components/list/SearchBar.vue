<script setup lang="ts">
// 列表页的查询栏：按用户设置显示查询条件，右边是查询、重置、设置三个按钮。
// 没有个人设置的页面（例如菜单定制、字典配置）传 :settings="false"，不显示"设置"按钮。
import { useI18n } from 'vue-i18n'
import SearchFieldInput from './SearchFieldInput.vue'
import type { ResolvedField } from './types'

withDefaults(defineProps<{ fields: ResolvedField[]; settings?: boolean }>(), { settings: true })
const query = defineModel<Record<string, unknown>>({ required: true })
const emit = defineEmits<{ search: []; reset: []; settings: [] }>()
const { t } = useI18n()
</script>

<template>
  <el-form inline class="search-bar" @submit.prevent="emit('search')">
    <template v-for="field in fields" :key="field.key">
      <el-form-item v-if="field.visible" :label="field.type === 'text' ? undefined : t(field.label)">
        <SearchFieldInput v-model="query[field.key]" :field="field" />
      </el-form-item>
    </template>
    <el-form-item>
      <el-button type="primary" native-type="submit">{{ t('common.search') }}</el-button>
      <el-button @click="emit('reset')">{{ t('common.reset') }}</el-button>
      <el-button v-if="settings" data-test="view-settings" @click="emit('settings')">{{ t('common.settings') }}</el-button>
    </el-form-item>
  </el-form>
</template>
