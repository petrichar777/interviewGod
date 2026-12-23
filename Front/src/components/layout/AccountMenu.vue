<script setup lang="ts">
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'

/**
 * 账户菜单（UIX-01 A01）：桌面锚定侧栏左下、移动端从顶部头像展开。
 *
 * 保留身份、连续学习、已刷题目、管理后台（仅管理员）、帮助与反馈、退出登录；
 * ESC / 点击外部关闭，关闭后焦点回到触发按钮。
 */
const props = defineProps<{ open: boolean }>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'open-help'): void
  (e: 'logout'): void
}>()

const router = useRouter()
const authStore = useAuthStore()
const panelRef = ref<HTMLElement | null>(null)
let restoreFocusEl: HTMLElement | null = null

function close() {
  emit('close')
}

function goAdmin() {
  close()
  void router.push('/admin/users')
}

function onKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape' && props.open) {
    event.preventDefault()
    close()
  }
}

watch(
  () => props.open,
  async (open) => {
    if (open) {
      restoreFocusEl = (document.activeElement as HTMLElement | null) ?? null
      document.addEventListener('keydown', onKeydown)
      await nextTick()
      panelRef.value?.querySelector<HTMLElement>('a, button')?.focus()
    } else {
      document.removeEventListener('keydown', onKeydown)
      restoreFocusEl?.focus?.()
      restoreFocusEl = null
    }
  },
)

onBeforeUnmount(() => {
  document.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <div
    v-if="open"
    class="fixed inset-0 z-[70]"
    role="presentation"
    @click.self="close"
  >
    <div
      ref="panelRef"
      class="fixed left-1/2 top-[60px] w-[calc(100%-24px)] max-w-[320px] -translate-x-1/2 rounded-2xl border border-gray-100 bg-white p-4 shadow-overlay-lg lg:inset-x-auto lg:bottom-3 lg:left-3 lg:top-auto lg:w-72 lg:max-w-none lg:translate-x-0"
      role="menu"
      aria-label="账户菜单"
    >
      <div class="flex items-center gap-3 border-b border-gray-100 pb-3">
        <span
          class="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-rose-600 to-orange-700 text-base font-extrabold text-white"
          aria-hidden="true"
        >
          {{ authStore.avatarText }}
        </span>
        <div class="min-w-0">
          <p class="m-0 truncate text-sm font-extrabold text-gray-900">
            {{ authStore.displayName || '用户' }}
          </p>
          <p class="m-0 mt-0.5 truncate text-xs font-bold text-gray-600">
            {{ authStore.displayEmail || '暂无邮箱' }}
          </p>
        </div>
      </div>

      <div class="mt-3 space-y-1.5 text-xs font-bold">
        <div class="flex items-center justify-between rounded-xl bg-rose-50 px-3 py-2">
          <span class="text-gray-700">身份</span>
          <span class="font-extrabold text-rose-700">{{ authStore.isAdmin ? '管理员' : '普通用户' }}</span>
        </div>
        <div class="flex items-center justify-between rounded-xl bg-amber-50 px-3 py-2">
          <span class="text-gray-700">连续学习</span>
          <span class="font-extrabold text-amber-800">{{ authStore.continuousCheckinDays }} 天</span>
        </div>
        <div class="flex items-center justify-between rounded-xl bg-emerald-50 px-3 py-2">
          <span class="text-gray-700">已刷题目</span>
          <span class="font-extrabold text-emerald-700">{{ authStore.doneQuestionCount }} 题</span>
        </div>
      </div>

      <div class="mt-3 space-y-1">
        <button
          v-if="authStore.isAdmin"
          type="button"
          role="menuitem"
          class="flex min-h-[44px] w-full items-center gap-2 rounded-xl border border-orange-200 bg-orange-50 px-3 py-2 text-sm font-bold text-orange-700 transition-colors hover:bg-orange-100"
          @click="goAdmin"
        >
          <UserNavIcon name="shield" size="sm" />
          进入管理后台
        </button>
        <button
          type="button"
          role="menuitem"
          class="flex min-h-[44px] w-full items-center gap-2 rounded-xl px-3 py-2 text-sm font-bold text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-700"
          @click="emit('open-help')"
        >
          <UserNavIcon name="help" size="sm" />
          帮助与反馈
        </button>
        <button
          type="button"
          role="menuitem"
          class="flex min-h-[44px] w-full items-center gap-2 rounded-xl px-3 py-2 text-sm font-bold text-red-700 transition-colors hover:bg-red-50"
          @click="emit('logout')"
        >
          <UserNavIcon name="logout" size="sm" />
          退出登录
        </button>
      </div>
    </div>
  </div>
</template>
