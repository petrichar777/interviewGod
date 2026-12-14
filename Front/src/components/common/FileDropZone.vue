<script setup lang="ts">
import { ref } from 'vue'

/**
 * 简历/文件上传区（P-13 / P-27）。
 *
 * 原写法是「视觉按钮没有 click 逻辑 + 透明 input 盖在上面」，
 * 鼠标可用但键盘用户 Tab 到按钮按 Enter 毫无反应 —— 简历是综合面试必填项，
 * 等于把键盘用户挡在门外。
 *
 * 现在：真实 `<button>` 负责键盘与焦点环，透明 input 只负责指针（iOS Safari 的
 * 程序化 click 不可靠，保留覆盖式 input 才点得开文件选择器）。
 * input 加 `tabindex="-1"`，保证只有按钮一个 Tab 停靠点。
 */
const props = withDefaults(
  defineProps<{
    accept?: string
    disabled?: boolean
    /** 无障碍名称，默认「上传文件」 */
    ariaLabel?: string
    /** 追加到按钮上的类名（各页保留自己的视觉） */
    buttonClass?: string
  }>(),
  {
    accept: '.pdf,.doc,.docx',
    disabled: false,
    ariaLabel: '上传文件',
    buttonClass: '',
  },
)

const emit = defineEmits<{
  change: [file: File]
}>()

const inputRef = ref<HTMLInputElement | null>(null)

function openPicker() {
  if (props.disabled) return
  inputRef.value?.click()
}

function onChange(event: Event) {
  const target = event.target as HTMLInputElement
  const file = target.files?.[0]
  if (file) {
    emit('change', file)
  }
  // 允许重复选择同一个文件
  target.value = ''
}
</script>

<template>
  <div class="relative">
    <button
      type="button"
      class="w-full text-left transition-all focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-rose-400 focus-visible:ring-offset-2"
      :class="[buttonClass, disabled ? 'cursor-not-allowed opacity-70' : 'cursor-pointer']"
      :disabled="disabled"
      :aria-label="ariaLabel"
      @click="openPicker"
    >
      <slot />
    </button>
    <input
      ref="inputRef"
      type="file"
      :accept="accept"
      class="absolute inset-0 cursor-pointer opacity-0"
      tabindex="-1"
      aria-hidden="true"
      :disabled="disabled"
      @change="onChange"
    />
  </div>
</template>
