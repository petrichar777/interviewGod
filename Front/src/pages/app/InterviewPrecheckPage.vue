<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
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

async function submit(skipped: boolean) {
  if (submitting.value || !sessionId.value) {
    return
  }
  submitting.value = true
  try {
    const payload = skipped ? [] : collectAnswers()
    await interviewStore.submitPrecheck(payload, skipped || payload.length === 0)
    const mode = interviewStore.interviewMode === 'algorithm' ? 'algorithm' : 'comprehensive'
    await router.replace(`/app/interview/${sessionId.value}?mode=${mode}`)
  } catch (error) {
    showErrorToast(
      error instanceof Error ? error.message : '提交预检失败，请稍后重试。',
      '操作失败',
      'top-right',
    )
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  // 预检流失率的分母：进过预检页（含稍后直接关页面走人的情况），此处只报到达
  track('interview_precheck_shown', { sessionKey: sessionId.value })
  // 直接打开链接（刷新页面）时 store 可能没有预检数据：回源拉一次会话信息
  if (!precheck.value && sessionId.value) {
    try {
      await interviewStore.restoreSession(sessionId.value)
    } catch {
      if (stopped) return
      await router.replace('/app/interview/setup')
      return
    }
  }
  if (stopped) return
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
})
</script>

<template>
  <main class="mx-auto w-full max-w-3xl flex-grow px-4 py-8 sm:px-6 sm:py-12">
    <div
      class="fade-in-up relative overflow-hidden rounded-3xl border border-white bg-white/80 p-6 shadow-raised backdrop-blur-md sm:p-9"
    >
      <div class="absolute -right-16 -top-16 h-48 w-48 rounded-full bg-rose-50 opacity-60 blur-3xl" />
      <div class="absolute -bottom-16 -left-16 h-48 w-48 rounded-full bg-sky-50 opacity-60 blur-3xl" />

      <div class="relative z-10">
        <p class="mb-2 text-xs font-extrabold tracking-widest text-rose-400">Step 1 / 资料预检</p>
        <h1 class="mb-2 text-2xl font-extrabold tracking-tight text-gray-800 sm:text-3xl">开始前，确认一下我的情况</h1>
        <p class="mb-2 text-sm text-gray-500">约 30 秒，补充信息可跳过</p>
        <p class="text-sm font-medium leading-relaxed text-gray-500">
          面试官已根据你填的岗位与简历整理出下面的信息。补充下面几个问题能让追问更准；也可以直接跳过。
        </p>

        <!-- 生成中提示：8 秒后仍没结果，明确告诉用户可以跳过 -->
        <div
          v-if="isPending"
          class="mt-5 flex items-center justify-between gap-3 rounded-2xl border border-sky-100 bg-sky-50/70 px-4 py-3 text-xs font-bold text-sky-700"
        >
          <span class="flex items-center gap-2">
            <span class="h-2 w-2 animate-pulse rounded-full bg-sky-400" />
            正在整理你的资料…
          </span>
          <span v-if="slowHint" class="text-sky-500">生成较慢，可以直接跳过开始面试</span>
        </div>

        <!-- 降级提示：预检超时/失败时告知已按固定轮次进行 -->
        <div
          v-if="precheck?.degraded && !isPending"
          class="mt-5 flex items-start gap-2 rounded-2xl border border-amber-100 bg-amber-50/80 px-4 py-3 text-xs font-bold text-amber-700"
        >
          <svg class="mt-0.5 h-4 w-4 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v2m0 4h.01m-6.938 4h13.856c1.54 0 2.502-1.667 1.732-2.5L13.732 4.5c-.77-.833-1.538-1.833-1.732-2.5z" />
          </svg>
          <span>资料预检未在时限内完成，已按固定轮次进行面试，不影响作答。</span>
        </div>

        <!-- AI 整理出的画像 -->
        <section v-if="hasBrief" class="mt-6 rounded-2xl border border-sky-100 bg-sky-50/60 p-5">
          <h2 class="mb-3 text-sm font-extrabold text-sky-800">我理解到的你是这样的</h2>
          <p v-if="brief?.summary" class="text-sm font-medium leading-relaxed text-sky-900/90">
            {{ brief.summary }}
          </p>
          <div class="mt-4 grid gap-4 sm:grid-cols-3">
            <div v-if="brief?.requirements?.length">
              <p class="mb-2 text-xs font-extrabold text-sky-700">岗位要求</p>
              <ul class="space-y-1.5">
                <li v-for="(item, index) in brief.requirements" :key="index" class="text-xs font-medium text-sky-900/80">
                  · {{ item }}
                </li>
              </ul>
            </div>
            <div v-if="brief?.highlights?.length">
              <p class="mb-2 text-xs font-extrabold text-emerald-700">简历亮点</p>
              <ul class="space-y-1.5">
                <li v-for="(item, index) in brief.highlights" :key="index" class="text-xs font-medium text-emerald-900/80">
                  · {{ item }}
                </li>
              </ul>
            </div>
            <div v-if="brief?.gaps?.length">
              <p class="mb-2 text-xs font-extrabold text-amber-700">还想确认</p>
              <ul class="space-y-1.5">
                <li v-for="(item, index) in brief.gaps" :key="index" class="text-xs font-medium text-amber-900/80">
                  · {{ item }}
                </li>
              </ul>
            </div>
          </div>
        </section>

        <!-- 本场将覆盖的能力 -->
        <section v-if="abilities.length" class="mt-5 rounded-2xl border border-teal-100 bg-teal-50/60 p-5">
          <h2 class="mb-3 text-sm font-extrabold text-teal-800">
            本场将重点考察（{{ abilities.length }} 项）
          </h2>
          <div class="flex flex-wrap gap-2">
            <span
              v-for="(item, index) in abilities"
              :key="index"
              class="rounded-full border border-teal-200 bg-white/80 px-3 py-1 text-xs font-bold text-teal-700"
            >
              {{ item.ability }}
            </span>
          </div>
        </section>

        <!-- 澄清问题：最多 2 条 -->
        <section v-if="questions.length" class="mt-5 space-y-4">
          <h2 class="text-sm font-extrabold text-gray-700">
            补充 {{ questions.length }} 个信息（选填）
          </h2>
          <div v-for="(item, index) in questions" :key="index" class="rounded-2xl border border-gray-100 bg-white/90 p-4">
            <p class="text-sm font-extrabold text-gray-700">{{ item.question }}</p>
            <p v-if="item.reason" class="mt-1 text-xs font-medium text-gray-400">{{ item.reason }}</p>
            <textarea
              v-model="answers[item.question]"
              rows="2"
              maxlength="500"
              class="mt-3 w-full resize-none rounded-xl border border-gray-100 bg-gray-50 p-3 text-sm font-medium leading-relaxed text-gray-700 focus:border-rose-200 focus:bg-white focus:outline-none focus:ring-2 focus:ring-rose-100"
              placeholder="一句话说明即可，也可以不填"
            />
          </div>
        </section>

        <div class="mt-8 flex flex-col gap-3 border-t border-gray-100 pt-6 sm:flex-row-reverse">
          <button
            type="button"
            class="flex w-full items-center justify-center gap-2 rounded-2xl bg-gradient-to-r from-rose-400 to-orange-400 py-3.5 text-base font-extrabold text-white shadow-[0_8px_20px_rgba(244,63,94,0.25)] transition-all active:scale-95 hover:from-rose-500 hover:to-orange-500 disabled:cursor-not-allowed disabled:opacity-70 sm:w-auto sm:px-8"
            :disabled="submitting || (loading && !slowHint)"
            @click="submit(false)"
          >
            {{ submitting ? '正在准备...' : isPending ? '直接开始面试' : '开始面试' }}
            <svg v-if="!submitting" class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 12h14m-6-6l6 6-6 6" />
            </svg>
          </button>
          <!-- P-16：文案说「可以直接跳过」，按钮就不能跟着 loading 一起禁用 -->
          <button
            type="button"
            class="w-full rounded-2xl border border-gray-200 bg-white py-3.5 text-sm font-extrabold text-gray-500 transition hover:bg-gray-50 disabled:cursor-not-allowed disabled:opacity-60 sm:w-auto sm:px-6"
            :disabled="submitting"
            @click="submit(true)"
          >
            跳过预检，直接开始
          </button>
        </div>
        <p class="mt-4 text-center text-xs font-medium text-gray-400">
          预检结果只用于调整追问方向，不会计入你的评分。
        </p>
      </div>
    </div>
  </main>
</template>
