<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'
import { itemGroupToneClass, resolveActiveNavKey, userNavGroups } from '@/components/layout/userNav'

/**
 * 桌面用户端侧栏（UIX-01 A01，lg=1024px 起显示）。
 *
 * 宽 224px（w-56），折叠 64px（w-16）；只列已有入口，管理后台仅管理员可见。
 * 折叠后的图标按钮保留 title / aria-label 与 44px 触控区。
 */
defineProps<{
  collapsed: boolean
  accountOpen: boolean
}>()

const emit = defineEmits<{
  (e: 'toggle-collapse'): void
  (e: 'open-help'): void
  (e: 'open-account'): void
}>()

const route = useRoute()
const authStore = useAuthStore()

const activeKey = computed(() => resolveActiveNavKey(route))
const userName = computed(() => authStore.displayName || '用户')
const userEmail = computed(() => authStore.displayEmail || '暂无邮箱')
const userRoleText = computed(() => (authStore.role === 'ADMIN' ? '管理员' : '普通用户'))
</script>

<template>
  <!-- 背景轨随整页高度拉伸（长页面/短页面都连续），内部导航粘在视口内 -->
  <div
    class="hidden shrink-0 border-r border-gray-100 bg-white/85 backdrop-blur-xl transition-[width] duration-200 ease-out lg:block"
    :class="collapsed ? 'w-16' : 'w-56'"
  >
    <aside
      class="sticky top-0 flex h-dvh flex-col overflow-hidden transition-[padding] duration-200 ease-out"
      :class="collapsed ? 'px-2 py-4' : 'px-3 py-4'"
      aria-label="主导航"
    >
      <RouterLink
      to="/app/dashboard"
      class="mb-2 flex min-h-[44px] shrink-0 items-center gap-2.5 rounded-xl px-2.5 py-1.5 transition-colors hover:bg-rose-50"
      :class="collapsed ? 'justify-center px-0' : ''"
      :aria-label="collapsed ? '面试达人 · 返回首页' : undefined"
    >
      <span
        class="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-rose-600 to-orange-700 text-white shadow-sm"
      >
        <UserNavIcon name="sparkles" size="sm" />
      </span>
      <span v-if="!collapsed" class="text-base font-extrabold tracking-tight text-gray-900">面试达人</span>
    </RouterLink>

    <div class="min-h-0 flex-1 overflow-y-auto overscroll-contain pb-2">
      <nav aria-label="站内导航">
        <div v-for="group in userNavGroups" :key="group.label" class="pt-3">
          <p
            v-if="!collapsed"
            class="m-0 px-3 pb-1.5 text-[11px] font-bold tracking-wide text-gray-500"
          >
            {{ group.label }}
          </p>
          <RouterLink
            v-for="item in group.items"
            :key="item.key"
            :to="item.to"
            :title="collapsed ? item.label : undefined"
            :aria-label="item.label"
            :aria-current="activeKey === item.key ? 'page' : undefined"
            class="mb-0.5 flex min-h-[44px] items-center gap-2.5 rounded-xl px-3 text-sm font-bold transition-colors"
            :class="[
              collapsed ? 'justify-center px-0' : '',
              activeKey === item.key
                ? 'bg-rose-50 font-extrabold text-rose-700'
                : 'text-gray-600 hover:bg-rose-50/60 hover:text-rose-700',
            ]"
          >
            <span :class="activeKey === item.key ? 'text-rose-700' : itemGroupToneClass(item.key)">
              <UserNavIcon :name="item.icon" />
            </span>
            <span v-if="!collapsed" class="truncate">{{ item.label }}</span>
          </RouterLink>
        </div>
      </nav>
    </div>

    <div class="mt-2 shrink-0 space-y-0.5 border-t border-gray-100 pt-2">
      <button
        type="button"
        class="flex min-h-[44px] w-full items-center gap-2.5 rounded-xl px-3 text-sm font-bold text-gray-600 transition-colors hover:bg-rose-50/60 hover:text-rose-700"
        :class="collapsed ? 'justify-center px-0' : ''"
        :title="collapsed ? '帮助与反馈' : undefined"
        aria-label="帮助与反馈"
        @click="emit('open-help')"
      >
        <UserNavIcon name="help" />
        <span v-if="!collapsed">帮助与反馈</span>
      </button>

      <RouterLink
        v-if="authStore.isAdmin"
        to="/admin/users"
        class="flex min-h-[44px] items-center gap-2.5 rounded-xl px-3 text-sm font-bold text-orange-700 transition-colors hover:bg-orange-50"
        :class="collapsed ? 'justify-center px-0' : ''"
        :title="collapsed ? '管理后台' : undefined"
        aria-label="管理后台"
      >
        <UserNavIcon name="shield" />
        <span v-if="!collapsed">管理后台</span>
      </RouterLink>

      <button
        type="button"
        class="flex min-h-[52px] w-full items-center gap-2.5 rounded-xl px-2 py-1 text-left transition-colors hover:bg-rose-50"
        :class="collapsed ? 'justify-center px-0' : ''"
        :title="collapsed ? `${userName} · 账户菜单` : undefined"
        :aria-label="`账户菜单：${userName}，${userRoleText}`"
        aria-haspopup="menu"
        :aria-expanded="accountOpen"
        @click="emit('open-account')"
      >
        <span
          class="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-rose-600 to-orange-700 text-sm font-extrabold text-white"
          aria-hidden="true"
        >
          {{ authStore.avatarText }}
        </span>
        <span v-if="!collapsed" class="min-w-0 flex-1">
          <span class="block truncate text-sm font-extrabold text-gray-800">{{ userName }}</span>
          <span class="block truncate text-xs font-bold text-gray-500">{{ userRoleText }} · {{ userEmail }}</span>
        </span>
      </button>

      <button
        type="button"
        class="flex min-h-[44px] w-full items-center gap-2.5 rounded-xl px-3 text-xs font-bold text-gray-600 transition-colors hover:bg-gray-50 hover:text-gray-800"
        :class="collapsed ? 'justify-center px-0' : ''"
        :aria-label="collapsed ? '展开侧边栏' : '收起侧边栏'"
        :aria-expanded="!collapsed"
        :title="collapsed ? '展开侧边栏' : undefined"
        @click="emit('toggle-collapse')"
      >
        <UserNavIcon :name="collapsed ? 'chevronRight' : 'chevronLeft'" size="sm" />
        <span v-if="!collapsed">收起侧边栏</span>
      </button>
    </div>
    </aside>
  </div>
</template>
