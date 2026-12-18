<script setup lang="ts">
/**
 * 统一错误态（C-01）。错误色固定 red（X-03），品牌色仍归 rose，二者不交叉。
 */
withDefaults(
  defineProps<{
    message?: string
    /** 重试按钮文案 */
    retryText?: string
  }>(),
  {
    message: '请求失败，请稍后重试',
    retryText: '重试',
  },
)

const emit = defineEmits<{
  retry: []
}>()
</script>

<template>
  <div
    class="rounded-card border border-red-100 bg-red-50/70 p-6 text-center backdrop-blur-sm"
    role="alert"
  >
    <div class="mx-auto mb-3 flex h-12 w-12 items-center justify-center rounded-2xl bg-red-100 text-red-500">
      <svg class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
        <path
          stroke-linecap="round"
          stroke-linejoin="round"
          stroke-width="2"
          d="M12 9v4m0 4h.01M10.29 3.86L1.82 18a2 2 0 001.71 3h16.94a2 2 0 001.71-3L13.71 3.86a2 2 0 00-3.42 0z"
        />
      </svg>
    </div>
    <p class="text-sm font-bold text-red-700">{{ message }}</p>
    <button
      type="button"
      class="mt-4 rounded-xl bg-red-500 px-5 py-2 text-sm font-extrabold text-white shadow-sm transition-colors hover:bg-red-600"
      @click="emit('retry')"
    >
      {{ retryText }}
    </button>
  </div>
</template>
