<script setup lang="ts">
// 扫码框（2026-11-26）：PDA 扫码头用"键盘模式"，扫完自动带回车。框一直有焦点；
// 默认不弹软键盘（inputmode=none），点键盘图标才弹出来手工输入。摄像头扫码以后做（待更新列表）。
import { nextTick, onMounted, ref } from 'vue'
import { showToast } from 'vant'
import { useI18n } from 'vue-i18n'

const props = withDefaults(defineProps<{ placeholder?: string; disabled?: boolean; keepFocus?: boolean }>(), {
  placeholder: undefined,
  disabled: false,
  keepFocus: true,
})
const emit = defineEmits<{ scan: [value: string] }>()
const { t } = useI18n()

const text = ref('')
const keyboard = ref(false)
const input = ref<HTMLInputElement | null>(null)

function focus() {
  void nextTick(() => input.value?.focus())
}
defineExpose({ focus })

function submit() {
  const value = text.value.trim()
  text.value = ''
  if (value && !props.disabled) emit('scan', value)
  focus()
}

function onBlur() {
  // 扫码页面上焦点被点走了（例如点了空白处）就拿回来；弹窗、别的输入框需要焦点时由页面关掉 keepFocus
  if (props.keepFocus && !keyboard.value) setTimeout(() => {
    if (props.keepFocus && document.activeElement === document.body) focus()
  }, 150)
}

function toggleKeyboard() {
  keyboard.value = !keyboard.value
  focus()
}

onMounted(focus)
</script>

<template>
  <div class="scan" :class="{ disabled }">
    <input
      ref="input"
      v-model="text"
      class="input"
      :placeholder="placeholder ?? t('scan.placeholder')"
      :inputmode="keyboard ? 'text' : 'none'"
      enterkeyhint="done"
      autocomplete="off"
      autocapitalize="off"
      spellcheck="false"
      :disabled="disabled"
      data-test="scan-input"
      @keyup.enter="submit"
      @blur="onBlur"
    />
    <van-icon name="edit" class="icon" :class="{ on: keyboard }" size="24" @click="toggleKeyboard" />
    <van-icon name="scan" class="icon" size="24" @click="showToast(t('scan.cameraLater'))" />
  </div>
</template>

<style scoped>
.scan {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 12px;
  border: 2px solid var(--van-primary-color);
  border-radius: 12px;
  background: #fff;
  min-height: 56px;
}
.scan.disabled {
  opacity: 0.6;
}
.input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  font-size: 20px;
  background: transparent;
}
.icon {
  color: var(--van-gray-6);
  padding: 8px;
}
.icon.on {
  color: var(--van-primary-color);
}
</style>
