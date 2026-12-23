<script lang="ts">
const modalStack: symbol[] = []
let inertApp: HTMLElement | null = null
let inertAdded = false

/** 弹窗打开期间让 #app 背景子树不可聚焦、不可点击（弹窗 Teleport 到 body，不受影响） */
function syncBackgroundInert() {
  if (typeof document === 'undefined') return
  if (modalStack.length > 0) {
    if (!inertApp) {
      const app = document.getElementById('app')
      if (app) {
        inertApp = app
        inertAdded = !app.hasAttribute('inert')
        app.setAttribute('inert', '')
      }
    }
    return
  }
  if (inertApp) {
    if (inertAdded) inertApp.removeAttribute('inert')
    inertApp = null
    inertAdded = false
  }
}
</script>
<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { lockBodyScroll, unlockBodyScroll } from '@/utils/scrollLock'

/**
 * 弹窗基座（X-06 / C-03 / C-04 / C-08 / F-01 / P-12 / P-23 / P-37）。
 *
 * 统一负责：遮罩 + 面板容器 + ESC 关闭 + 焦点陷阱 + body 滚动锁 + aria-modal。
 * 只提供壳，内容与尺寸由调用方通过默认插槽与 `panelClass` 决定，
 * 这样各处既有观感可以逐页收敛，而不必一次性重写视觉。
 */
const props = withDefaults(
  defineProps<{
    open: boolean
    side?: 'left' | 'right'
    /** 追加到面板上的类名（尺寸 / 圆角 / 背景 / 内边距） */
    panelClass?: string
    /** 追加到遮罩上的类名 */
    overlayClass?: string
    /** 点击遮罩是否关闭 */
    closeOnOverlay?: boolean
    /** ESC 是否关闭 */
    closeOnEsc?: boolean
    /** 读屏播报的对话框名称 */
    ariaLabel?: string
    /** 层级，默认 10000 */
    zIndex?: number
    /** 移动端是否从底部升起 */
    align?: 'center' | 'sheet'
    /** 是否锁定 body 滚动 */
    lockScroll?: boolean
  }>(),
  {
    panelClass: '',
    overlayClass: '',
    closeOnOverlay: true,
    closeOnEsc: true,
    ariaLabel: undefined,
    zIndex: 10000,
    align: 'center',
    lockScroll: true,
  },
)

const emit = defineEmits<{ close: [] }>()

const modalId = Symbol('modal')
const panelRef = ref<HTMLElement | null>(null)
let lastActive: HTMLElement | null = null
let locked = false
let listening = false

const FOCUSABLE =
  'a[href], button:not([disabled]), textarea:not([disabled]), input:not([disabled]), select:not([disabled]), [tabindex]:not([tabindex="-1"])'

const wrapperClass = computed(() => {
  if (props.side) {
    return (
      'fixed inset-0 flex h-dvh items-stretch overscroll-contain p-0 ' +
      (props.side === 'left' ? 'justify-start' : 'justify-end')
    )
  }
  if (props.align === 'sheet') {
    return 'fixed inset-0 flex items-start justify-center overflow-y-auto overscroll-contain p-0 sm:p-4'
  }
  return 'fixed inset-0 flex items-start justify-center overflow-y-auto overscroll-contain p-4'
})

/** 面板用纵向 auto 外边距替代 items-center：内容较短时居中/贴底，超高时从顶部完整滚动不裁切 */
const panelLayoutClass = computed(() => {
  if (props.side) return ''
  if (props.align === 'sheet') return 'max-sm:mt-auto sm:my-auto'
  return 'my-auto'
})

function focusables(): HTMLElement[] {
  const root = panelRef.value
  if (!root) return []
  return Array.from(root.querySelectorAll<HTMLElement>(FOCUSABLE)).filter(
    (el) => el.offsetParent !== null || el === document.activeElement,
  )
}

function onKeydown(event: KeyboardEvent) {
  if (modalStack[modalStack.length - 1] !== modalId || event.defaultPrevented) return
  if (event.key === 'Escape' && props.closeOnEsc) {
    event.preventDefault()
    event.stopImmediatePropagation()
    emit('close')
    return
  }
  if (event.key !== 'Tab') return
  const list = focusables()
  if (!list.length) {
    event.preventDefault()
    panelRef.value?.focus()
    return
  }
  const first = list[0]
  const last = list[list.length - 1]
  const active = document.activeElement as HTMLElement | null
  if (!event.shiftKey && (active === last || !panelRef.value?.contains(active))) {
    event.preventDefault()
    first.focus()
    return
  }
  if (event.shiftKey && (active === first || !panelRef.value?.contains(active))) {
    event.preventDefault()
    last.focus()
  }
}

function activate() {
  if (!modalStack.includes(modalId)) modalStack.push(modalId)
  syncBackgroundInert()
  lastActive = document.activeElement as HTMLElement | null
  if (props.lockScroll && !locked) {
    lockBodyScroll()
    locked = true
  }
  if (!listening) {
    document.addEventListener('keydown', onKeydown)
    listening = true
  }
  void nextTick(() => {
    const list = focusables()
    ;(list[0] ?? panelRef.value)?.focus()
  })
}

function deactivate() {
  const index = modalStack.indexOf(modalId)
  if (index >= 0) modalStack.splice(index, 1)
  syncBackgroundInert()
  if (listening) {
    document.removeEventListener('keydown', onKeydown)
    listening = false
  }
  if (locked) {
    unlockBodyScroll()
    locked = false
  }
  if (lastActive && document.contains(lastActive)) {
    lastActive.focus()
  }
  lastActive = null
}

watch(
  () => props.open,
  (open) => {
    if (open) {
      activate()
      return
    }
    deactivate()
  },
  { immediate: true },
)

onBeforeUnmount(deactivate)
</script>

<template>
  <Teleport to="body">
    <Transition name="app-modal">
      <div v-if="open" :class="wrapperClass" :style="{ zIndex }">
        <div
          class="fixed inset-0 bg-black/40 backdrop-blur-sm"
          :class="overlayClass"
          aria-hidden="true"
          @click="closeOnOverlay && emit('close')"
        />
        <div
          ref="panelRef"
          role="dialog"
          aria-modal="true"
          :aria-label="ariaLabel"
          tabindex="-1"
          class="relative w-full outline-none"
          :class="[panelLayoutClass, panelClass]"
        >
          <slot />
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.app-modal-enter-active,
.app-modal-leave-active {
  transition: opacity 0.2s ease;
}

.app-modal-enter-active > :last-child,
.app-modal-leave-active > :last-child {
  transition: transform 0.2s ease, opacity 0.2s ease;
}

.app-modal-enter-from,
.app-modal-leave-to {
  opacity: 0;
}

.app-modal-enter-from > :last-child {
  opacity: 0;
  transform: translateY(8px) scale(0.98);
}

.app-modal-leave-to > :last-child {
  opacity: 0;
  transform: translateY(4px) scale(0.99);
}
</style>
