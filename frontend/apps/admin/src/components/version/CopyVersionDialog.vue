<script setup lang="ts">
// "复制为新版本"弹窗（BOM、工艺流程共用）：选复制给哪个产品（默认同一个产品）、填新版本号。
// 新产品照着老产品的 BOM / 流程改时，直接复制给新产品就行。
import { computed, reactive, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'

export interface CopyProduct {
  id: string
  code: string
  name: string | null
  status: string
}

const props = defineProps<{
  /** 复制的是哪一条，例如"DEMO-CELL / A01" */
  source: string
  products: CopyProduct[]
  /** 原来的产品，默认复制给它 */
  productId: string | null
  /** 确认后调用；抛出错误时弹窗不关（错误提示由调用方显示） */
  submit: (productId: string, revision: string) => Promise<void>
}>()
const visible = defineModel<boolean>({ required: true })
const { t } = useI18n()

const REVISION = /^[A-Za-z0-9._-]{1,20}$/
const form = reactive({ productId: null as string | null, revision: '' })
const saving = ref(false)
const touched = ref(false)

watch(visible, (open) => {
  if (!open) return
  form.productId = props.productId
  form.revision = ''
  touched.value = false
})

const revisionError = computed(() => (touched.value && !REVISION.test(form.revision.trim()) ? t('copyVersion.revisionHint') : ''))
const otherProduct = computed(() => !!form.productId && form.productId !== props.productId)

async function confirm() {
  touched.value = true
  if (!form.productId || revisionError.value) return
  saving.value = true
  try {
    await props.submit(form.productId, form.revision.trim())
    visible.value = false
  } catch {
    // 调用方已经提示了错误，弹窗留着让用户改
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" :title="t('copyVersion.title')" width="480px" append-to-body>
    <el-form label-width="auto" @submit.prevent="confirm">
      <el-form-item :label="t('copyVersion.source')">{{ source }}</el-form-item>
      <el-form-item :label="t('copyVersion.product')" required>
        <el-select v-model="form.productId" filterable style="width: 100%" data-test="copy-product">
          <el-option
            v-for="p in products"
            :key="p.id"
            :value="p.id"
            :label="`${p.name ?? p.code}（${p.code}）${p.status === 'ACTIVE' ? '' : `（${t(`status.${p.status}`)}）`}`"
          />
        </el-select>
        <div v-if="otherProduct" class="hint">{{ t('copyVersion.otherHint') }}</div>
      </el-form-item>
      <el-form-item :label="t('copyVersion.revision')" required :error="revisionError">
        <el-input v-model="form.revision" maxlength="20" :placeholder="t('copyVersion.revisionPlaceholder')" data-test="copy-revision" @blur="touched = true" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">{{ t('common.cancel') }}</el-button>
      <el-button type="primary" :loading="saving" data-test="copy-confirm" @click="confirm">{{ t('common.confirm') }}</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.hint {
  width: 100%;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
</style>
