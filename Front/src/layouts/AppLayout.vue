<script setup lang="ts">
import { practiceReturn } from '@/utils/practiceReturn'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { usePracticeStore } from '@/stores/practice'
import { useVersionCheck } from '@/composables/useVersionCheck'
import { showActionSuccessToast, showErrorToast } from '@/utils/toast'
import ContactDeveloperModal from '@/components/common/ContactDeveloperModal.vue'
import AppFooter from '@/components/layout/AppFooter.vue'
import UserSidebar from '@/components/layout/UserSidebar.vue'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'
import MobileBottomNav from '@/components/layout/MobileBottomNav.vue'
import AccountMenu from '@/components/layout/AccountMenu.vue'

/**
 * 用户端外壳（UIX-01 A01）。
 *
 * 三种布局模式（route.meta.layout，缺省 workspace）：
 * - workspace：桌面侧栏 + 移动底部导航 + 页脚，普通页面唯一主滚动；
 * - studio：沿用导航外壳但不渲染页脚，页内自行组织工作区（报告 / 简历优化）；
 * - focus：仅答题页与面试对话使用，无侧栏 / 底栏 / 页脚；答题页保留精简返回栏，
 *   面试对话由页面自身 h-dvh 单层滚动，避免叠加遮挡输入。
 * 路径、query、账号切换重置（RouterView :key）与更新提示逻辑保持兼容。
 */
type LayoutMode = 'workspace' | 'studio' | 'focus'

const SIDEBAR_COLLAPSED_KEY = 'uix.sidebar.collapsed'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const practiceStore = usePracticeStore()
const accountVersion = ref(0)
watch(
  () => authStore.userProfile?.id,
  (id, previous) => {
    if (previous && previous !== id) accountVersion.value++
  },
  { flush: 'sync' },
)

function readSidebarCollapsed(): boolean {
  try {
    return localStorage.getItem(SIDEBAR_COLLAPSED_KEY) === '1'
  } catch {
    return false
  }
}

const sidebarCollapsed = ref(readSidebarCollapsed())
const accountOpen = ref(false)
const contactModal = ref<InstanceType<typeof ContactDeveloperModal>>()
const { hasUpdate, applyUpdate, dismiss } = useVersionCheck()

function toggleSidebarCollapse() {
  sidebarCollapsed.value = !sidebarCollapsed.value
  try {
    localStorage.setItem(SIDEBAR_COLLAPSED_KEY, sidebarCollapsed.value ? '1' : '0')
  } catch {
    // 存储不可用时只保留本次会话状态，不影响导航
  }
}

function openHelp() {
  accountOpen.value = false
  contactModal.value?.open()
}

function onAccountActionLogout() {
  accountOpen.value = false
  void onLogout()
}

const layoutMode = computed<LayoutMode>(() => {
  const metaLayout = route.meta?.layout
  if (metaLayout === 'workspace' || metaLayout === 'studio' || metaLayout === 'focus') {
    return metaLayout
  }
  const name = route.name
  if (name === 'app-practice-detail' || name === 'app-interview-chat') return 'focus'
  if (name === 'app-reports' || name === 'app-resume-optimizer') return 'studio'
  return 'workspace'
})
const isWorkspaceMode = computed(() => layoutMode.value === 'workspace')
const isFocusMode = computed(() => layoutMode.value === 'focus')
const isPracticeDetailPage = computed(() => route.name === 'app-practice-detail')
const isMistakeMode = computed(() => route.query.mode === 'mistake')
const backTarget = computed(() => (isMistakeMode.value ? '/app/mistakes' : practiceReturn(route.query)))
const backLabel = computed(() => (isMistakeMode.value ? '返回错题本' : '返回题库'))
const currentModuleId = computed(() => String(route.params.moduleId || ''))
const currentModule = computed(() => practiceStore.modules.find((item) => item.id === currentModuleId.value))
const detailModuleTitle = computed(() => {
  const question = practiceStore.currentQuestion
  return currentModule.value?.name || (question?.moduleId === currentModuleId.value && question.moduleName) || '题库练习'
})

function closeAccountMenu() {
  accountOpen.value = false
}

function toggleAccountMenu() {
  accountOpen.value = !accountOpen.value
}

async function onLogout() {
  try {
    await authStore.doLogout()
    showActionSuccessToast('退出登录', 'top-center')
  } catch (error) {
    const message = error instanceof Error ? error.message : '退出登录失败，请稍后重试'
    showErrorToast(message, '退出登录失败', 'top-right')
  }
  await router.push('/login')
}

function goPracticeList() {
  router.push(backTarget.value)
}

watch(
  () => route.fullPath,
  () => {
    accountOpen.value = false
  },
)

onMounted(() => {
  if (authStore.isAuthed) {
    authStore.fetchCurrentUserProfile()
  }
})
</script>

<template>
  <div class="relative min-h-screen overflow-x-clip bg-[#f8f9fa] text-gray-800">
    <div
      class="pointer-events-none fixed left-0 top-0 z-0 h-64 w-64 -translate-x-1/2 -translate-y-1/2 rounded-full bg-rose-200 opacity-20 blur-3xl"
      aria-hidden="true"
    />
    <div
      class="pointer-events-none fixed bottom-0 left-0 z-0 h-80 w-80 -translate-x-1/3 translate-y-1/3 rounded-full bg-rose-400 opacity-20 blur-3xl"
      aria-hidden="true"
    />
    <div
      class="pointer-events-none fixed right-0 top-1/4 z-0 h-64 w-64 translate-x-1/3 rounded-full bg-emerald-200 opacity-20 blur-3xl"
      aria-hidden="true"
    />

    <!-- 版本更新提醒（沿用 U-01/U-04：可立即刷新或本次忽略） -->
    <Transition name="slide-down">
      <div
        v-if="hasUpdate"
        class="sticky top-0 z-[60] flex items-center justify-center gap-3 bg-rose-600 px-4 py-2.5 text-sm font-bold text-white shadow-lg"
        role="status"
        aria-live="polite"
      >
        <span>检测到新版本，建议刷新页面以获取最新功能</span>
        <button
          type="button"
          class="rounded-lg bg-white px-3 py-1 text-sm font-extrabold text-rose-700 transition-colors hover:bg-rose-50"
          @click="applyUpdate"
        >
          立即刷新
        </button>
        <button
          type="button"
          class="rounded-lg p-1 text-white transition-colors hover:bg-white/20"
          aria-label="本次忽略更新提示"
          @click="dismiss"
        >
          <UserNavIcon name="x" size="sm" />
        </button>
      </div>
    </Transition>

    <!-- 专注模式：答题页保留精简返回栏；面试对话由页面自身 h-dvh 布局 -->
    <template v-if="isFocusMode">
      <header
        v-if="isPracticeDetailPage"
        class="sticky top-0 z-30 border-b border-gray-100 bg-white/85 backdrop-blur-xl"
      >
        <div class="mx-auto flex h-14 max-w-3xl items-center gap-3 px-4 sm:px-6">
          <button
            type="button"
            class="inline-flex min-h-[40px] items-center gap-1.5 rounded-xl border border-gray-200 bg-white px-3 py-1.5 text-sm font-bold text-gray-700 transition-colors hover:bg-rose-50 hover:text-rose-700"
            @click="goPracticeList"
          >
            <UserNavIcon name="arrowLeft" size="sm" />
            {{ backLabel }}
          </button>
          <span class="h-5 w-px bg-gray-200" aria-hidden="true" />
          <span class="min-w-0 truncate text-sm font-extrabold text-gray-800">{{ detailModuleTitle }}</span>
        </div>
      </header>
      <RouterView :key="accountVersion" />
    </template>

    <!-- 普通工作台 / 专属工作区：共享侧栏 + 移动顶栏/底栏 -->
    <div v-else class="relative z-10 flex min-h-screen">
      <UserSidebar
        :collapsed="sidebarCollapsed"
        :account-open="accountOpen"
        @toggle-collapse="toggleSidebarCollapse"
        @open-help="openHelp"
        @open-account="toggleAccountMenu"
      />

      <div class="flex min-w-0 flex-1 flex-col pb-[calc(4.75rem+env(safe-area-inset-bottom))] lg:pb-0">
        <header
          class="sticky top-0 z-30 flex h-14 items-center justify-between border-b border-gray-100 bg-white/90 px-4 backdrop-blur-xl lg:hidden"
        >
          <RouterLink
            to="/app/dashboard"
            class="inline-flex min-h-[44px] items-center gap-2 rounded-xl px-1 text-rose-700"
            aria-label="面试达人 · 返回首页"
          >
            <UserNavIcon name="sparkles" />
            <span class="text-base font-extrabold tracking-tight text-gray-900">面试达人</span>
          </RouterLink>
          <button
            type="button"
            class="inline-flex h-11 w-11 items-center justify-center rounded-xl border border-gray-200 bg-white transition-colors hover:bg-rose-50"
            aria-label="账户菜单"
            aria-haspopup="menu"
            :aria-expanded="accountOpen"
            @click="toggleAccountMenu"
          >
            <span
              class="flex h-8 w-8 items-center justify-center rounded-lg bg-gradient-to-br from-rose-600 to-orange-700 text-xs font-extrabold text-white"
              aria-hidden="true"
            >
              {{ authStore.avatarText }}
            </span>
          </button>
        </header>

        <div class="flex-1">
          <RouterView :key="accountVersion" />
        </div>

        <AppFooter v-if="isWorkspaceMode" />
      </div>
    </div>

    <MobileBottomNav v-if="!isFocusMode" />
    <AccountMenu :open="accountOpen" @close="closeAccountMenu" @open-help="openHelp" @logout="onAccountActionLogout" />
    <ContactDeveloperModal ref="contactModal" />
  </div>
</template>

<style scoped>
.slide-down-enter-active,
.slide-down-leave-active {
  transition: all 0.3s ease;
}
.slide-down-enter-from,
.slide-down-leave-to {
  opacity: 0;
  transform: translateY(-100%);
}
</style>
