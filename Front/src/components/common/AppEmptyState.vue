<script setup lang="ts">
/**
 * 统一空态（C-01）。与全站卡片同一套视觉语言：白透明卡 + 虚线框 + rose 强调。
 */
withDefaults(
  defineProps<{
    message?: string
    /** 补充说明 */
    hint?: string
  }>(),
  {
    message: '暂无数据',
    hint: '',
  },
)
</script>

<template>
  <div class="rounded-card border border-dashed border-gray-200 bg-white/70 p-8 text-center backdrop-blur-sm">
    <div class="mx-auto mb-3 flex h-12 w-12 items-center justify-center rounded-2xl bg-rose-50 text-rose-400">
      <svg class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
        <path
          stroke-linecap="round"
          stroke-linejoin="round"
          stroke-width="1.8"
          d="M20 13V6a2 2 0 00-2-2H6a2 2 0 00-2 2v7m16 0v5a2 2 0 01-2 2H6a2 2 0 01-2-2v-5m16 0h-4l-2 3H10l-2-3H4"
        />
      </svg>
    </div>
    <p class="text-sm font-extrabold text-gray-500">{{ message }}</p>
    <p v-if="hint" class="mt-1 text-xs font-medium text-gray-400">{{ hint }}</p>
  </div>
</template>
