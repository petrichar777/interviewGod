<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useAttrs, useId, type CSSProperties } from 'vue'

/**
 * 自研下拉（C-02）。
 *
 * 键盘行为对齐原生 select：↑/↓ 移动、Enter/Space 选中、Home/End 首尾、Esc 关闭。
 * 语义上用 combobox + listbox，选中态收敛到 rose（orange 变体用 orange），
 * 不再是全站唯一的近黑色块。
 *
 * 菜单通过 Teleport 渲染到 body 并使用 fixed 定位：
 * 避免被父级 overflow-hidden 卡片、滚动容器或弹窗面板裁切；
 * 空间不足时自动向上展开，滚动 / 缩放时跟随触发元素重新定位。
 */
type SelectValue = string | number

interface SelectOption {
  label: string
  value: SelectValue
}

defineOptions({ inheritAttrs: false })

const props = withDefaults(
  defineProps<{
    modelValue: SelectValue | null
    options: SelectOption[]
    placeholder?: string
    variant?: 'rose' | 'orange'
    disabled?: boolean
    /** 读屏用的控件名称（无可见 label 时必填） */
    ariaLabel?: string
  }>(),
  {
    placeholder: '请选择',
    variant: 'rose',
    disabled: false,
    ariaLabel: undefined,
  },
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: SelectValue): void
  (e: 'change', value: SelectValue): void
}>()

const attrs = useAttrs()
const uid = useId()
const triggerId = computed(() => {
  const attrId = attrs.id
  return typeof attrId === 'string' && attrId ? attrId : `select-trigger-${uid}`
})
const listboxId = `select-listbox-${uid}`

const rootRef = ref<HTMLElement | null>(null)
const triggerRef = ref<HTMLButtonElement | null>(null)
const listRef = ref<HTMLElement | null>(null)
const open = ref(false)
const activeIndex = ref(-1)
const placement = ref<'bottom' | 'top'>('bottom')
const menuStyle = ref<CSSProperties>({})
const menuMaxHeight = ref(288)

const MENU_GAP = 8
const VIEWPORT_MARGIN = 8
const MENU_MAX_HEIGHT = 288

const selectedOption = computed(() => props.options.find((item) => item.value === props.modelValue))
const selectedIndex = computed(() => props.options.findIndex((item) => item.value === props.modelValue))

// 注意：Tailwind 是静态扫描，类名必须写成完整字符串，不能拼接
const borderClass = computed(() => {
  if (props.variant === 'orange') {
    return open.value
      ? 'border-orange-400 ring-1 ring-orange-400'
      : 'border-white hover:border-orange-300 focus-visible:border-orange-400 focus-visible:ring-1 focus-visible:ring-orange-400'
  }
  return open.value
    ? 'border-rose-400 ring-1 ring-rose-400'
    : 'border-white hover:border-rose-300 focus-visible:border-rose-400 focus-visible:ring-1 focus-visible:ring-rose-400'
})

const optionActiveClass = computed(() =>
  props.variant === 'orange' ? 'bg-orange-50 text-orange-600' : 'bg-rose-50 text-rose-600',
)
const optionHoverClass = computed(() =>
  props.variant === 'orange' ? 'hover:bg-orange-50 hover:text-orange-600' : 'hover:bg-rose-50 hover:text-rose-600',
)

function optionId(index: number) {
  return `${listboxId}-opt-${index}`
}

function removeGlobalListeners() {
  window.removeEventListener('resize', updatePosition)
  window.removeEventListener('scroll', onWindowScroll, true)
}

function close() {
  if (!open.value) return
  open.value = false
  activeIndex.value = -1
  removeGlobalListeners()
}

function updatePosition() {
  const trigger = triggerRef.value
  if (!trigger) return
  const rect = trigger.getBoundingClientRect()
  const vh = window.innerHeight || document.documentElement.clientHeight
  const vw = window.innerWidth || document.documentElement.clientWidth
  // 无布局尺寸（测试环境或尚未完成布局）时保持打开，避免误关
  if (rect.width === 0 && rect.height === 0) return
  if (rect.bottom <= 0 || rect.top >= vh) {
    close()
    return
  }
  const spaceBelow = vh - rect.bottom - MENU_GAP - VIEWPORT_MARGIN
  const spaceAbove = rect.top - MENU_GAP - VIEWPORT_MARGIN
  const desiredHeight = Math.min(MENU_MAX_HEIGHT, props.options.length * 44 + 16)
  const nextPlacement: 'bottom' | 'top' = spaceBelow < desiredHeight && spaceAbove > spaceBelow ? 'top' : 'bottom'
  placement.value = nextPlacement
  const available = nextPlacement === 'bottom' ? spaceBelow : spaceAbove
  menuMaxHeight.value = Math.max(88, Math.min(MENU_MAX_HEIGHT, available))
  const width = Math.min(rect.width, vw - VIEWPORT_MARGIN * 2)
  const left = Math.min(Math.max(VIEWPORT_MARGIN, rect.left), Math.max(VIEWPORT_MARGIN, vw - width - VIEWPORT_MARGIN))
  const style: CSSProperties = {
    position: 'fixed',
    left: `${left}px`,
    width: `${width}px`,
    zIndex: 10050,
  }
  if (nextPlacement === 'bottom') {
    style.top = `${rect.bottom + MENU_GAP}px`
  } else {
    style.bottom = `${vh - rect.top + MENU_GAP}px`
  }
  menuStyle.value = style
}

function openList() {
  if (props.disabled) return
  open.value = true
  activeIndex.value = selectedIndex.value >= 0 ? selectedIndex.value : 0
  updatePosition()
  window.addEventListener('resize', updatePosition)
  window.addEventListener('scroll', onWindowScroll, true)
  void nextTick(() => {
    updatePosition()
    scrollActiveIntoView()
  })
}

function toggle() {
  if (props.disabled) return
  if (open.value) {
    close()
    return
  }
  openList()
}

function scrollActiveIntoView() {
  const list = listRef.value
  if (!list || activeIndex.value < 0) return
  const el = list.querySelector<HTMLElement>(`#${CSS.escape(optionId(activeIndex.value))}`)
  el?.scrollIntoView({ block: 'nearest' })
}

function moveActive(delta: number) {
  if (!props.options.length) return
  const total = props.options.length
  const current = activeIndex.value < 0 ? (delta > 0 ? -1 : 0) : activeIndex.value
  activeIndex.value = (current + delta + total) % total
  void nextTick(() => scrollActiveIntoView())
}

function selectOption(value: SelectValue) {
  emit('update:modelValue', value)
  emit('change', value)
  close()
}

function selectActive() {
  const option = props.options[activeIndex.value]
  if (option) selectOption(option.value)
}

function onTriggerKeydown(event: KeyboardEvent) {
  if (props.disabled) return
  switch (event.key) {
    case 'ArrowDown':
      event.preventDefault()
      open.value ? moveActive(1) : openList()
      break
    case 'ArrowUp':
      event.preventDefault()
      open.value ? moveActive(-1) : openList()
      break
    case 'Home':
      if (!open.value) return
      event.preventDefault()
      activeIndex.value = 0
      void nextTick(() => scrollActiveIntoView())
      break
    case 'End':
      if (!open.value) return
      event.preventDefault()
      activeIndex.value = props.options.length - 1
      void nextTick(() => scrollActiveIntoView())
      break
    case 'Enter':
    case ' ':
      event.preventDefault()
      open.value ? selectActive() : openList()
      break
    case 'Escape':
      if (open.value) {
        event.preventDefault()
        close()
      }
      break
    case 'Tab':
      close()
      break
    default:
      break
  }
}

function onWindowScroll(event: Event) {
  if (!open.value) return
  const target = event.target
  // 菜单自身内部滚动不重算位置
  if (target instanceof Node && listRef.value?.contains(target)) return
  updatePosition()
}

function onDocumentPointerDown(event: Event) {
  if (!open.value) return
  const target = event.target as Node
  if (!rootRef.value?.contains(target) && !listRef.value?.contains(target)) {
    close()
  }
}

onMounted(() => {
  document.addEventListener('pointerdown', onDocumentPointerDown)
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', onDocumentPointerDown)
  removeGlobalListeners()
})
</script>

<template>
  <div ref="rootRef" class="relative">
    <button
      ref="triggerRef"
      v-bind="$attrs"
      :id="triggerId"
      type="button"
      role="combobox"
      aria-haspopup="listbox"
      :aria-expanded="open"
      :aria-controls="listboxId"
      :aria-activedescendant="open && activeIndex >= 0 ? optionId(activeIndex) : undefined"
      :aria-label="ariaLabel"
      class="flex w-full items-center justify-between rounded-2xl bg-white/80 px-4 py-2.5 text-left text-sm font-bold text-gray-700 shadow-sm transition-all outline-none"
      :class="[borderClass, disabled ? 'cursor-not-allowed opacity-50' : 'cursor-pointer']"
      :disabled="disabled"
      @click="toggle"
      @keydown="onTriggerKeydown"
    >
      <span class="truncate">{{ selectedOption?.label || placeholder }}</span>
      <svg
        class="h-4 w-4 text-gray-400 transition-transform duration-200"
        :class="{ 'rotate-180': open }"
        fill="none"
        stroke="currentColor"
        viewBox="0 0 24 24"
        aria-hidden="true"
      >
        <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M19 9l-7 7-7-7" />
      </svg>
    </button>

    <Teleport to="body">
      <Transition name="select-pop">
        <div
          v-if="open"
          :id="listboxId"
          ref="listRef"
          role="listbox"
          :aria-labelledby="triggerId"
          class="overflow-hidden rounded-2xl border border-white bg-white/95 shadow-overlay backdrop-blur-xl"
          :class="placement === 'top' ? 'origin-bottom' : 'origin-top'"
          :style="menuStyle"
        >
          <div class="overflow-y-auto overscroll-contain p-1.5" :style="{ maxHeight: `${menuMaxHeight}px` }">
            <button
              v-for="(item, index) in options"
              :id="optionId(index)"
              :key="String(item.value)"
              type="button"
              role="option"
              tabindex="-1"
              :aria-selected="modelValue === item.value"
              class="flex w-full items-center justify-between rounded-xl px-3.5 py-2.5 text-left text-sm font-bold transition-colors"
              :class="[
                modelValue === item.value ? optionActiveClass : ['text-gray-700', optionHoverClass],
                index === activeIndex ? 'ring-1 ring-inset ring-rose-200' : '',
              ]"
              @mousedown.prevent
              @click="selectOption(item.value)"
              @mouseenter="activeIndex = index"
            >
              <span class="truncate">{{ item.label }}</span>
              <svg
                v-if="modelValue === item.value"
                class="h-4 w-4"
                fill="none"
                stroke="currentColor"
                viewBox="0 0 24 24"
                aria-hidden="true"
              >
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 13l4 4L19 7" />
              </svg>
            </button>
          </div>
        </div>
      </Transition>
    </Teleport>
  </div>
</template>

<style scoped>
.select-pop-enter-active,
.select-pop-leave-active {
  transition: opacity 0.16s ease, transform 0.16s ease;
}

.select-pop-enter-from,
.select-pop-leave-to {
  opacity: 0;
  transform: translateY(-4px) scale(0.98);
}
</style>
