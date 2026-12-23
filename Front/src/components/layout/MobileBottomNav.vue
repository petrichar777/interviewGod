<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import UserNavIcon from '@/components/layout/UserNavIcon.vue'
import {
  mobileNavItems,
  resolveActiveNavKey,
  resolveMobileActiveKey,
} from '@/components/layout/userNav'

/**
 * 移动端底部导航（UIX-01 A01，<1024px 显示；focus 模式不渲染）。
 *
 * 首页 / 学习 / 面试 / 求职 / 我的，每项 ≥52px 高并适配底部安全区；
 * 「我的」直达已有学习概览，账户操作在顶部栏头像菜单。
 */
const route = useRoute()
const activeMobileKey = computed(() => resolveMobileActiveKey(resolveActiveNavKey(route)))
</script>

<template>
  <nav
    class="fixed inset-x-0 bottom-0 z-40 border-t border-gray-100 bg-white/95 pb-[env(safe-area-inset-bottom)] backdrop-blur-xl lg:hidden"
    aria-label="底部导航"
  >
    <div class="mx-auto grid max-w-xl grid-cols-5 gap-0.5 px-1.5 pt-1">
      <RouterLink
        v-for="item in mobileNavItems"
        :key="item.key"
        :to="item.to"
        :aria-current="activeMobileKey === item.key ? 'page' : undefined"
        class="flex min-h-[52px] flex-col items-center justify-center gap-0.5 rounded-xl px-1 text-[11px] font-bold transition-colors"
        :class="
          activeMobileKey === item.key
            ? 'bg-rose-50 font-extrabold text-rose-700'
            : 'text-gray-600 hover:text-rose-700'
        "
      >
        <UserNavIcon :name="item.icon" size="sm" :stroke-width="2.2" />
        <span>{{ item.label }}</span>
      </RouterLink>
    </div>
  </nav>
</template>
