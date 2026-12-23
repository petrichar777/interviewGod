<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AdminSidebar from '@/components/layout/AdminSidebar.vue'
import { adminNavItems, resolveAdminActiveGroup } from '@/components/layout/adminNav'
import ContactDeveloperModal from '@/components/common/ContactDeveloperModal.vue'
import AppModal from '@/components/common/AppModal.vue'
import AppFooter from '@/components/layout/AppFooter.vue'
import { useAuthStore } from '@/stores/auth'
import { showActionSuccessToast, showErrorToast } from '@/utils/toast'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const profileOpen = ref(false)
const navOpen = ref(false)
const contactModal = ref<InstanceType<typeof ContactDeveloperModal>>()
const adminNav = adminNavItems
const activeGroup = computed(() => resolveAdminActiveGroup(route.path))
const userName = computed(() => authStore.displayName || 'Admin')
const userEmail = computed(() => authStore.displayEmail || '暂无邮箱')
const userRoleText = computed(() => (authStore.role === 'ADMIN' ? '系统管理员' : '普通用户'))

const pageConfig = computed(() => {
  if (route.name === 'admin-users') {
    return { title: '用户管理', module: '用户管理', showBack: false }
  }
  if (route.name === 'admin-questions') {
    return { title: '题库管理', module: '题库管理', showBack: false }
  }
  if (route.name === 'admin-questions-import') {
    return { title: '批量导入题目', module: '批量导入', showBack: true }
  }
  if (route.name === 'admin-question-edit') {
    return { title: '添加 / 编辑题目', module: '题目编辑', showBack: true }
  }
  if (route.name === 'admin-questions-generate') {
    return { title: 'AI 智能生成', module: '题库管理', showBack: true }
  }
  if (route.name === 'admin-questions-drafts') {
    return { title: '草稿审核', module: '题库管理', showBack: true }
  }
  if (route.name === 'admin-ai-models') {
    return { title: 'AI 模型管理', module: 'AI 模型管理', showBack: false }
  }
  return { title: '管理后台', module: '管理后台', showBack: false }
})

const showSidebarBackLink = computed(() => route.name === 'admin-users' || route.name === 'admin-questions')

function closeProfileMenu() {
  profileOpen.value = false
}

function toggleProfileMenu(event: MouseEvent) {
  event.stopPropagation()
  profileOpen.value = !profileOpen.value
}

function goBack() {
  router.push('/admin/questions')
}

// L-03 / C-05：<768px 时侧边栏隐藏，原先没有任何替代导航，
// 手机端进后台等于零导航。这里补一个顶栏汉堡 + 抽屉。
function toggleNav() {
  navOpen.value = !navOpen.value
}

function closeNav() {
  navOpen.value = false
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

onMounted(() => {
  document.addEventListener('click', closeProfileMenu)
  if (authStore.isAuthed) {
    authStore.fetchCurrentUserProfile()
  }
})

onBeforeUnmount(() => {
  document.removeEventListener('click', closeProfileMenu)
})
</script>

<template>
  <div class="flex h-dvh overflow-hidden bg-slate-50 text-gray-800">
    <AdminSidebar :show-back-link="showSidebarBackLink" />

    <div class="relative flex min-w-0 flex-1 flex-col overflow-hidden bg-slate-50">
      <div class="pointer-events-none fixed left-0 top-0 -z-10 h-full w-full overflow-hidden">
        <div
          class="animate-blob absolute left-[-10%] top-[-10%] h-[40%] w-[40%] rounded-full bg-rose-400 opacity-20 mix-blend-multiply blur-3xl filter"
        />
        <div
          class="animate-blob animation-delay-2000 absolute right-[-10%] top-[-10%] h-[40%] w-[40%] rounded-full bg-emerald-400 opacity-20 mix-blend-multiply blur-3xl filter"
        />
        <div
          class="animate-blob animation-delay-4000 absolute bottom-[-20%] left-[20%] h-[40%] w-[40%] rounded-full bg-orange-400 opacity-20 mix-blend-multiply blur-3xl filter"
        />
      </div>

      <header
        class="sticky top-0 z-40 flex h-16 flex-shrink-0 items-center justify-between border-b border-white/50 bg-white/70 px-4 shadow-raised backdrop-blur-xl sm:px-8"
      >
        <div class="flex items-center">
          <button
            type="button"
            class="mr-3 rounded-xl p-2 text-gray-500 transition-colors hover:bg-rose-50 hover:text-rose-500 md:hidden"
            :aria-expanded="navOpen"
            aria-controls="admin-mobile-drawer"
            aria-label="打开后台导航"
            @click="toggleNav"
          >
            <svg class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M4 6h16M4 12h16M4 18h16" />
            </svg>
          </button>
          <button
            v-if="pageConfig.showBack"
            type="button"
            class="mr-4 flex h-8 w-8 items-center justify-center rounded-full border border-white bg-white/80 text-gray-500 shadow-sm transition-all hover:-translate-x-1 hover:bg-orange-50 hover:text-orange-500"
            aria-label="返回题库管理"
            @click="goBack"
          >
            <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M10 19l-7-7m0 0l7-7m-7 7h18" />
            </svg>
          </button>
          <h1 class="text-lg font-extrabold text-gray-800 sm:text-xl">{{ pageConfig.title }}</h1>
        </div>

        <button
          type="button"
          class="mr-3 rounded-xl px-4 py-2 text-sm font-bold text-blue-500 transition-all hover:bg-blue-50 hover:text-blue-600"
          @click="contactModal?.open()"
        >
          联系开发者
        </button>
        <div class="relative">
          <button
            type="button"
            class="flex items-center gap-3 rounded-2xl border border-white bg-white/70 p-1.5 pr-2 shadow-sm transition-all hover:bg-white hover:shadow-md"
            aria-haspopup="true"
            :aria-expanded="profileOpen"
            aria-label="账号菜单"
            @click="toggleProfileMenu"
          >
            <div class="hidden text-right sm:block">
              <div class="text-sm font-extrabold text-gray-700">{{ userName }}</div>
              <div class="text-xs font-bold text-gray-400">{{ userRoleText }}</div>
            </div>
            <div
              class="flex h-9 w-9 items-center justify-center rounded-xl border border-rose-200/50 bg-gradient-to-tr from-rose-400 to-orange-400 text-sm font-extrabold text-white shadow-sm"
            >
              {{ authStore.avatarText }}
            </div>
            <svg
              class="h-4 w-4 text-gray-400 transition-transform"
              :class="{ 'rotate-180': profileOpen }"
              fill="none"
              stroke="currentColor"
              viewBox="0 0 24 24"
            >
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M19 9l-7 7-7-7" />
            </svg>
          </button>

          <div
            v-if="profileOpen"
            class="absolute right-0 z-50 mt-2 w-72 rounded-2xl border border-white bg-white/90 p-4 shadow-overlay backdrop-blur-xl"
            @click.stop
          >
            <div class="flex items-center gap-3 border-b border-gray-100 pb-3">
              <div
                class="flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-to-tr from-rose-400 to-orange-400 font-extrabold text-white shadow-sm"
              >
                {{ authStore.avatarText }}
              </div>
              <div>
                <div class="text-sm font-extrabold text-gray-800">{{ userName }}</div>
                <div class="text-xs font-bold text-gray-500">{{ userEmail }}</div>
              </div>
            </div>
            <div class="space-y-2 pt-3 text-sm">
              <div class="flex items-center justify-between rounded-xl bg-rose-50/70 px-3 py-2">
                <span class="font-bold text-gray-600">角色</span>
                <span class="font-extrabold text-rose-500">{{ userRoleText }}</span>
              </div>
              <div class="flex items-center justify-between rounded-xl bg-orange-50/70 px-3 py-2">
                <span class="font-bold text-gray-600">当前模块</span>
                <span class="font-extrabold text-orange-500">{{ pageConfig.module }}</span>
              </div>
            </div>
            <button
              type="button"
              class="mt-3 w-full rounded-xl border border-gray-100 bg-white px-3 py-2 font-bold text-gray-600 transition-colors hover:bg-rose-50 hover:text-rose-500"
              @click="onLogout"
            >
              退出登录
            </button>
          </div>
        </div>
      </header>

      <main class="relative z-0 flex-1 overflow-y-auto">
        <RouterView />
        <AppFooter />
      </main>
    </div>

    <ContactDeveloperModal ref="contactModal" />

    <!-- L-03 / C-05：后台移动端抽屉导航 -->
    <AppModal :open="navOpen" side="left" aria-label="后台导航"
      panel-class="!w-72 flex h-full flex-col bg-white/95 shadow-overlay backdrop-blur-xl"
      @close="closeNav">
            <div class="flex items-center justify-between border-b border-gray-100 px-5 py-4">
              <span class="text-base font-extrabold tracking-tight text-gray-900">管理后台</span>
              <button
                type="button"
                class="rounded-xl p-1.5 text-gray-400 transition-colors hover:bg-rose-50 hover:text-rose-500"
                aria-label="关闭后台导航"
                @click="closeNav"
              >
                <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M6 18L18 6M6 6l12 12" />
                </svg>
              </button>
            </div>
            <nav class="flex-1 space-y-1 overflow-y-auto px-3 py-4">
              <RouterLink
                v-for="item in adminNav"
                :key="item.to"
                :to="item.to"
                class="flex items-center rounded-2xl px-4 py-3 text-sm font-bold transition-all"
                :class="
                  activeGroup === item.to
                    ? 'border border-rose-100 bg-rose-50 text-rose-500 shadow-sm'
                    : 'border border-transparent text-gray-500 hover:bg-rose-50/50 hover:text-rose-500'
                "
                @click="closeNav"
              >
                <svg class="mr-3 h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" :d="item.icon" />
                </svg>
                {{ item.label }}
              </RouterLink>
              <RouterLink
                to="/app/dashboard"
                class="mt-2 flex items-center rounded-2xl border border-gray-100 bg-white px-4 py-3 text-sm font-bold text-gray-600 transition-all hover:text-rose-500"
                @click="closeNav"
              >
                返回用户端
              </RouterLink>
            </nav>
    </AppModal>
  </div>
</template>

<style scoped>
.animate-blob {
  animation: blob 12s infinite;
}

.animation-delay-2000 {
  animation-delay: 2s;
}

.animation-delay-4000 {
  animation-delay: 4s;
}

@keyframes blob {
  0%,
  100% {
    transform: translate(0, 0) scale(1);
  }

  33% {
    transform: translate(30px, -50px) scale(1.08);
  }

  66% {
    transform: translate(-20px, 20px) scale(0.95);
  }
}
</style>
