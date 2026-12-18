<script setup lang="ts">
import { computed } from 'vue'
import AppModal from '@/components/common/AppModal.vue'
import { closePopup, popupState } from '@/utils/popup'

// X-03：错误语义固定 red，成功仍用 emerald；品牌 rose 不参与错误表达
const panelClass = computed(() => (popupState.tone === 'success' ? 'border-emerald-100' : 'border-red-100'))

const iconWrapClass = computed(() =>
  popupState.tone === 'success' ? 'bg-emerald-50 text-emerald-500' : 'bg-red-50 text-red-500',
)

const actionClass = computed(() =>
  popupState.tone === 'success'
    ? 'from-emerald-400 to-teal-400 hover:from-emerald-500 hover:to-teal-500 shadow-emerald-500/30'
    : 'from-red-400 to-rose-400 hover:from-red-500 hover:to-rose-500 shadow-red-500/30',
)

const mergedPanelClass = computed(
  () => `max-w-sm rounded-3xl border bg-white/95 p-6 shadow-overlay backdrop-blur-xl ${panelClass.value}`,
)
</script>

<template>
  <AppModal
    :open="popupState.visible"
    :aria-label="popupState.title"
    :panel-class="mergedPanelClass"
    @close="closePopup"
  >
    <div class="mb-4 flex items-start gap-4">
      <div class="flex h-12 w-12 flex-shrink-0 items-center justify-center rounded-2xl" :class="iconWrapClass">
        <svg v-if="popupState.tone === 'success'" class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 13l4 4L19 7" />
        </svg>
        <svg v-else class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path
            stroke-linecap="round"
            stroke-linejoin="round"
            stroke-width="2.5"
            d="M12 9v4m0 4h.01M5.07 19h13.86c1.54 0 2.5-1.67 1.73-3L13.73 4c-.77-1.33-2.69-1.33-3.46 0L3.34 16c-.77 1.33.19 3 1.73 3z"
          />
        </svg>
      </div>
      <div class="min-w-0 flex-1">
        <h3 class="text-lg font-extrabold text-gray-900">{{ popupState.title }}</h3>
        <p class="mt-2 break-words text-sm font-medium text-gray-500">{{ popupState.message }}</p>
      </div>
    </div>

    <button
      type="button"
      class="w-full rounded-2xl bg-gradient-to-r py-3 font-bold text-white shadow-[0_10px_24px] transition-all duration-300 hover:-translate-y-0.5 active:scale-95"
      :class="actionClass"
      @click="closePopup"
    >
      {{ popupState.confirmText }}
    </button>
  </AppModal>
</template>
