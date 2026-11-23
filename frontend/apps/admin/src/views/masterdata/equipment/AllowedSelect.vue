<script setup lang="ts">
// 允许的物料：一个下拉框里同时能选物料组（例如"铝箔"）和具体物料，可以搜索编码或名称。
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { type Allowed, type FpRef, allowedFromKey, allowedKey } from '@/api/feedingPoint'

const props = defineProps<{ materials: FpRef[]; groups: FpRef[]; disabled?: boolean; size?: 'small' | 'default' }>()
const model = defineModel<Allowed[]>({ required: true })
const { t } = useI18n()

const keys = computed({
  get: () => model.value.map(allowedKey),
  set: (list: string[]) => (model.value = list.map(allowedFromKey)),
})
const label = (r: FpRef) => `${r.name ?? r.code}（${r.code}）`
</script>

<template>
  <el-select
    v-model="keys"
    multiple
    filterable
    collapse-tags
    collapse-tags-tooltip
    :max-collapse-tags="3"
    :disabled="disabled"
    :size="size"
    :placeholder="t('feedingPoint.anyMaterial')"
    style="width: 100%"
  >
    <el-option-group :label="t('feedingPoint.groups')">
      <el-option v-for="g in props.groups" :key="`g:${g.id}`" :value="`g:${g.id}`" :label="`📁 ${label(g)}`" />
    </el-option-group>
    <el-option-group :label="t('feedingPoint.materials')">
      <el-option v-for="m in props.materials" :key="`m:${m.id}`" :value="`m:${m.id}`" :label="label(m)" />
    </el-option-group>
  </el-select>
</template>
