<script setup lang="ts">
import { computed } from 'vue'

/**
 * 统一加载态（C-01）。
 *
 * 两种变体：`skeleton`（默认，内容区占位）与 `spinner`（按钮/局部等待）。
 * 页面不再手写「正在加载…」文字条，也不再靠外部 class 兜宽度。
 */
const props = withDefaults(
  defineProps<{
    variant?: 'skeleton' | 'spinner'
    size?: 'sm' | 'md' | 'lg'
    /** 骨架行数，仅 skeleton 生效 */
    rows?: number
    /** 辅助文案 */
    text?: string
  }>(),
  {
    variant: 'skeleton',
    size: 'md',
    rows: 3,
    text: '',
  },
)

const skeletonRows = computed(() => Math.max(1, Math.min(props.rows, 8)))

const barHeight = computed(() => {
  if (props.size === 'sm') return 'h-2.5'
  if (props.size === 'lg') return 'h-4'
  return 'h-3'
})

const spinnerSize = computed(() => {
  if (props.size === 'sm') return 'h-5 w-5 border-2'
  if (props.size === 'lg') return 'h-10 w-10 border-[3px]'
  return 'h-7 w-7 border-2'
})

const padding = computed(() => {
  if (props.size === 'sm') return 'p-4'
  if (props.size === 'lg') return 'p-8 sm:p-10'
  return 'p-6'
})

const widths = ['w-2/3', 'w-full', 'w-5/6', 'w-3/4', 'w-11/12', 'w-4/5', 'w-full', 'w-3/5']
</script>

<template>
  <div v-if="variant === 'spinner'" class="flex items-center justify-center gap-3" role="status" aria-live="polite">
    <span
      class="animate-spin rounded-full border-rose-100 border-t-rose-500"
      :class="spinnerSize"
      aria-hidden="true"
    />
    <span class="text-sm font-bold text-gray-400">{{ text || '加载中…' }}</span>
  </div>

  <div
    v-else
    class="rounded-card border border-white bg-white/80 backdrop-blur-md shadow-card"
    :class="padding"
    role="status"
    aria-live="polite"
  >
    <span class="sr-only">{{ text || '加载中…' }}</span>
    <div class="space-y-3" aria-hidden="true">
      <div
        v-for="row in skeletonRows"
        :key="row"
        class="animate-pulse rounded-full bg-gray-100"
        :class="[barHeight, widths[(row - 1) % widths.length]]"
      />
    </div>
  </div>
</template>
