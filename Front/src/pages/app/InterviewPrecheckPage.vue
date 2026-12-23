<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useInterviewStore } from '@/stores/interview'
import { showErrorToast } from '@/utils/toast'
import { track } from '@/utils/track'

/**
 * 资料预检页（T-11 / FR-04）。
 *
 * <p>创建会话后先到这里：确认 AI 整理出的画像与覆盖能力，回答（可跳过）后才会开始面试。
 * 预检失败或降级时也走这里，页面会提示已按固定轮次进行。</p>
 */
const route = useRoute()
const router = useRouter()
const interviewStore = useInterviewStore()

const submitting = ref(false)
const answers = reactive<Record<string, string>>({})
const loading = ref(true)
const slowHint = ref(false)
const loadError = ref(false)
const submitError = ref('')

/**
 * P-17：轮询循环的卸载守卫。
 * 原先离开页面后循环仍会跑完 8 次请求，catch 分支还可能把用户从别的页面强行带走。
 */
let stopped = false
onBeforeUnmount(() => {
  stopped = true
})

const sessionId = computed(() => String(route.params.sessionId || interviewStore.sessionId || ''))
const precheck = computed(() => interviewStore.precheck)
const brief = computed(() => precheck.value?.brief)
const questions = computed(() => precheck.value?.questions ?? [])
const abilities = computed(() => precheck.value?.abilities ?? [])
const status = computed(() => precheck.value?.status ?? 'PENDING')
const isPending = computed(() => status.value === 'PENDING')

const hasBrief = computed(() => {
  const value = brief.value
  if (!value) return false
  return Boolean(
    value.summary ||
      value.requirements?.length ||
      value.highlights?.length ||
      value.gaps?.length,
  )
})

function answerOf(question: string) {
  return answers[question] ?? ''
}

function collectAnswers() {
  return (questions.value ?? [])
    .filter((item) => answerOf(item.question).trim())
    .map((item) => ({ question: item.question, answer: answerOf(item.question).trim() }))
}

watch(
  answers,
  () => {
    if (submitError.value) submitError.value = ''
  },
  { deep: true },
)

async function submit(skipped: boolean) {
  if (submitting.value || !sessionId.value) {
    return
  }
  submitting.value = true
  submitError.value = ''
  try {
    const payload = skipped ? [] : collectAnswers()
    await interviewStore.submitPrecheck(payload, skipped || payload.length === 0)
    const mode = interviewStore.interviewMode === 'algorithm' ? 'algorithm' : 'comprehensive'
    await router.replace(`/app/interview/${sessionId.value}?mode=${mode}`)
  } catch (error) {
    submitError.value =
      error instanceof Error && error.message ? error.message : '提交预检失败，请稍后重试。'
    showErrorToast(submitError.value, '操作失败', 'top-right')
  } finally {
    submitting.value = false
  }
}

function retryLoad() {
  loadError.value = false
  loading.value = true
  slowHint.value = false
  void initPage()
}

async function initPage() {
  // 直接打开链接（刷新页面）时 store 可能没有预检数据：回源拉一次会话信息
  if (!precheck.value && sessionId.value) {
    try {
      await interviewStore.restoreSession(sessionId.value)
    } catch {
      if (stopped) return
      loadError.value = true
      loading.value = false
      return
    }
  }
  if (stopped) return
  const phase = interviewStore.interviewPhase
  // 已进入问答/评估的会话不再停留在预检，避免对已开始场次重复提交预检
  if (!precheck.value && phase && phase !== 'PRECHECK') {
    const mode = interviewStore.interviewMode === 'algorithm' ? 'algorithm' : 'comprehensive'
    await router.replace(`/app/interview/${sessionId.value}?mode=${mode}`)
    return
  }
  // 预检在后台生成：轮询直到就绪；8 秒后提示可跳过，绝不把用户卡在加载态
  const startedAt = Date.now()
  for (let attempt = 0; attempt < 8; attempt += 1) {
    if (stopped) return
    if (!isPending.value) {
      break
    }
    if (Date.now() - startedAt >= 8000) {
      slowHint.value = true
    }
    await new Promise((resolve) => setTimeout(resolve, 2000))
    if (stopped) return
    try {
      await interviewStore.refreshPrecheck()
    } catch {
      // 单次轮询失败不中断，继续等或跳过
    }
  }
  if (stopped) return
  loading.value = false
}

onMounted(async () => {
  // 预检流失率的分母：进过预检页（含稍后直接关页面走人的情况），此处只报到达
  track('interview_precheck_shown', { sessionKey: sessionId.value })
  await initPage()
})
</script>

<template>
  <main class="mx-auto w-full max-w-[820px] px-4 py-6 sm:px-6 lg:py-8">
    <header class="mb-5">
      <p class="mb-1.5 text-xs font-extrabold tracking-[0.16em] text-rose-700">开始前 · 约 30 秒</p>
      <h1 class="text-2xl font-extrabold tracking-tight text-gray-900 sm:text-3xl">确认一下我的情况</h1>
      <p class="mt-2 max-w-2xl text-sm font-medium leading-relaxed text-gray-600">
        面试官已根据你填的岗位与简历整理出下面的信息。补充几个问题能让追问更准；也可以直接跳过。
      </p>
    </header>

    <!-- 生成中提示：8 秒后仍没结果，明确告诉用户可以跳过 -->
    <div
      v-if="isPending && !loadError"
      role="status"
      class="mb-4 flex flex-wrap items-center justify-between gap-2 rounded-2xl border border-sky-200 bg-sky-50/80 px-4 py-3 text-xs font-bold text-sky-800"
    >
      <span class="flex items-center gap-2">
        <span class="h-3.5 w-3.5 animate-spin rounded-full border-2 border-sky-200 border-t-sky-600" aria-hidden="true" />
        正在整理你的资料…
      </span>
      <span v-if="slowHint" class="font-extrabold text-sky-800">生成较慢，可以直接跳过开始面试</span>
    </div>

    <!-- 降级提示：预检超时/失败时告知已按固定轮次进行 -->
    <div
      v-if="precheck?.degraded && !isPending"
      role="status"
      class="mb-4 flex items-start gap-2 rounded-2xl border border-amber-200 bg-amber-50/90 px-4 py-3 text-xs font-bold leading-relaxed text-amber-800"
    >
      <svg class="mt-0.5 h-4 w-4 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
        <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01M5.07 19h13.86a2 2 0 001.74-2.99L13.74 4a2 2 0 00-3.48 0L3.33 16.01A2 2 0 005.07 19z" />
      </svg>
      <span>资料预检未在时限内完成，已按固定轮次进行面试，不影响作答。</span>
    </div>

    <!-- 读取失败：明确说明并按用户选择重试或返回配置，不静默跳走 -->
    <section v-if="loadError" class="rounded-3xl border border-white bg-white/90 p-8 text-center shadow-raised backdrop-blur-md" role="alert">
      <div class="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-red-50 text-red-600">
        <svg class="h-7 w-7" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4m0 4h.01M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
        </svg>
      </div>
      <h2 class="mt-4 text-lg font-extrabold text-gray-900">没有找到这场面试的预检信息</h2>
      <p class="mx-auto mt-2 max-w-md text-sm font-medium leading-relaxed text-gray-600">
        会话可能已失效或不属于当前账号。可以重新加载，或返回面试配置重新创建一场；读取失败不会额外消耗次数。
      </p>
      <div class="mt-5 flex flex-col justify-center gap-2 sm:flex-row">
        <button
          type="button"
          class="inline-flex min-h-[48px] items-center justify-center rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-6 text-sm font-extrabold text-white shadow-[0_6px_18px_rgba(190,18,60,0.28)] transition hover:from-rose-700 hover:to-orange-800"
          @click="retryLoad"
        >
          重新加载
        </button>
        <button
          type="button"
          class="inline-flex min-h-[48px] items-center justify-center rounded-2xl border border-gray-200 bg-white px-6 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50"
          @click="router.push('/app/interview/setup')"
        >
          返回面试配置
        </button>
      </div>
    </section>

    <template v-if="!loadError">
      <!-- AI 整理出的画像 -->
      <section v-if="hasBrief && !isPending" class="rounded-3xl border border-sky-100 bg-sky-50/70 p-5 shadow-card sm:p-6">
        <h2 class="text-sm font-extrabold text-sky-800">我理解到的你是这样的</h2>
        <p v-if="brief?.summary" class="mt-2.5 text-sm font-medium leading-relaxed text-sky-900">
          {{ brief.summary }}
        </p>
        <div class="mt-4 grid gap-4 sm:grid-cols-3">
          <div v-if="brief?.requirements?.length">
            <p class="mb-2 text-xs font-extrabold text-sky-800">岗位要求</p>
            <ul class="space-y-1.5">
              <li v-for="(item, index) in brief.requirements" :key="index" class="relative pl-3 text-xs font-medium leading-relaxed text-sky-900">
                <span class="absolute left-0 top-2 h-1 w-1 rounded-full bg-sky-600" aria-hidden="true" />
                {{ item }}
              </li>
            </ul>
          </div>
          <div v-if="brief?.highlights?.length">
            <p class="mb-2 text-xs font-extrabold text-emerald-800">简历亮点</p>
            <ul class="space-y-1.5">
              <li v-for="(item, index) in brief.highlights" :key="index" class="relative pl-3 text-xs font-medium leading-relaxed text-emerald-900">
                <span class="absolute left-0 top-2 h-1 w-1 rounded-full bg-emerald-600" aria-hidden="true" />
                {{ item }}
              </li>
            </ul>
          </div>
          <div v-if="brief?.gaps?.length">
            <p class="mb-2 text-xs font-extrabold text-amber-800">还想确认</p>
            <ul class="space-y-1.5">
              <li v-for="(item, index) in brief.gaps" :key="index" class="relative pl-3 text-xs font-medium leading-relaxed text-amber-900">
                <span class="absolute left-0 top-2 h-1 w-1 rounded-full bg-amber-600" aria-hidden="true" />
                {{ item }}
              </li>
            </ul>
          </div>
        </div>
      </section>

      <!-- 本场将覆盖的能力 -->
      <section v-if="abilities.length && !isPending" class="mt-4 rounded-3xl border border-teal-100 bg-teal-50/70 p-5 shadow-card sm:p-6">
        <h2 class="text-sm font-extrabold text-teal-800">本场将重点考察（{{ abilities.length }} 项）</h2>
        <div class="mt-3 flex flex-wrap gap-2">
          <span
            v-for="(item, index) in abilities"
            :key="index"
            class="inline-flex items-center rounded-full border border-teal-200 bg-white px-3 py-1 text-xs font-extrabold text-teal-800"
          >
            {{ item.ability }}
          </span>
        </div>
      </section>

      <!-- 澄清问题：最多 2 条 -->
      <section v-if="questions.length && !isPending" class="mt-4 space-y-3">
        <h2 class="text-sm font-extrabold text-gray-800">
          补充 {{ questions.length }} 个信息
          <span class="font-semibold text-gray-500">（选填，一句话即可）</span>
        </h2>
        <div v-for="(item, index) in questions" :key="index" class="rounded-2xl border border-gray-100 bg-white/95 p-4 shadow-card">
          <label class="block text-sm font-extrabold text-gray-800" :for="`precheck-q-${index}`">{{ item.question }}</label>
          <p v-if="item.reason" class="mt-1 text-xs font-medium leading-relaxed text-gray-600">{{ item.reason }}</p>
          <textarea
            :id="`precheck-q-${index}`"
            v-model="answers[item.question]"
            rows="2"
            maxlength="500"
            class="mt-3 w-full resize-y rounded-xl border border-gray-200 bg-gray-50 p-3 text-sm font-medium leading-relaxed text-gray-800 placeholder:text-gray-500 focus:border-rose-300 focus:bg-white focus:outline-none focus:ring-2 focus:ring-rose-100"
            placeholder="一句话说明即可，也可以不填"
          />
          <div class="mt-1.5 flex items-center justify-between text-xs font-semibold text-gray-600">
            <span>不填也可以直接开始面试</span>
            <span>{{ answerOf(item.question).length }} / 500</span>
          </div>
        </div>
      </section>

      <!-- 生成中骨架 -->
      <div v-if="isPending" class="mt-4 space-y-4" aria-hidden="true">
        <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-card sm:p-6">
          <div class="h-4 w-40 animate-pulse rounded bg-gray-100" />
          <div class="mt-3 h-3 w-[92%] animate-pulse rounded bg-gray-100" />
          <div class="mt-2 h-3 w-[78%] animate-pulse rounded bg-gray-100" />
          <div class="mt-5 grid gap-4 sm:grid-cols-3">
            <div v-for="n in 3" :key="n">
              <div class="h-3 w-16 animate-pulse rounded bg-gray-100" />
              <div class="mt-2 h-2.5 w-24 animate-pulse rounded bg-gray-100" />
              <div class="mt-1.5 h-2.5 w-20 animate-pulse rounded bg-gray-100" />
            </div>
          </div>
        </div>
        <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-card sm:p-6">
          <div class="h-4 w-36 animate-pulse rounded bg-gray-100" />
          <div class="mt-3 flex gap-2">
            <div class="h-7 w-24 animate-pulse rounded-full bg-gray-100" />
            <div class="h-7 w-28 animate-pulse rounded-full bg-gray-100" />
            <div class="h-7 w-20 animate-pulse rounded-full bg-gray-100" />
          </div>
        </div>
      </div>

      <!-- 提交失败提示：紧贴操作区，保留输入 -->
      <div
        v-if="submitError"
        role="alert"
        class="mt-4 flex items-start gap-2 rounded-2xl border border-rose-200 bg-rose-50 px-4 py-3 text-xs font-bold leading-relaxed text-rose-700"
      >
        <svg class="mt-0.5 h-4 w-4 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
          <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01M21 12a9 9 0 11-18 0 9 9 0 0118 0z" />
        </svg>
        <span>提交预检失败：{{ submitError }}。你填写的内容已保留，可直接重试。</span>
      </div>

      <!-- 操作区 -->
      <div class="mt-5 rounded-3xl border border-white bg-white/90 p-5 shadow-raised backdrop-blur-md">
        <div class="flex flex-col-reverse gap-2.5 sm:flex-row sm:items-center sm:justify-end">
          <button
            type="button"
            class="inline-flex min-h-[48px] w-full items-center justify-center rounded-2xl border border-gray-200 bg-white px-6 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-60 sm:w-auto"
            :disabled="submitting"
            @click="submit(true)"
          >
            {{ isPending ? '跳过等待，直接开始' : '跳过预检，直接开始' }}
          </button>
          <button
            type="button"
            class="inline-flex min-h-[48px] w-full items-center justify-center gap-2 rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-7 text-base font-extrabold text-white shadow-[0_8px_20px_rgba(190,18,60,0.28)] transition hover:from-rose-700 hover:to-orange-800 disabled:cursor-not-allowed disabled:opacity-60 disabled:shadow-none sm:w-auto"
            :disabled="submitting || (loading && !slowHint)"
            @click="submit(false)"
          >
            <span v-if="submitting" class="h-4 w-4 animate-spin rounded-full border-2 border-white/40 border-t-white" aria-hidden="true" />
            {{ submitting ? '正在准备...' : isPending ? '直接开始面试' : '开始面试' }}
            <svg v-if="!submitting" class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 12h14m-6-6l6 6-6 6" />
            </svg>
          </button>
        </div>
        <p class="mt-3 text-center text-xs font-semibold text-gray-600">
          预检结果只用于调整追问方向，不会计入你的评分；开始后可在对话页继续作答。
        </p>
      </div>
    </template>
  </main>
</template>
