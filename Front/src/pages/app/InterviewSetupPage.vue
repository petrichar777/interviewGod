<script setup lang="ts">
import { checkResumeContent } from '@/utils/resumeFile'
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  getInterviewFeatureFlags,
  parseInterviewResume,
  type InterviewFeatureFlags,
  type InterviewRound,
  type InterviewSimulationMode,
  type InterviewTargetLevel,
} from '@/api/modules/interview'
import { getDashboardSummary } from '@/api/modules/dashboard'
import { useInterviewStore } from '@/stores/interview'
import AppSelect from '@/components/common/AppSelect.vue'
import FileDropZone from '@/components/common/FileDropZone.vue'
import { showErrorToast, showSuccessToast } from '@/utils/toast'

const router = useRouter()
const interviewStore = useInterviewStore()

// ── 额度（面试次数）──
const remainingDailyInterviews = ref<number | null>(null)
const quotaUnavailable = ref(false)
const maxDailyInterviews = ref(6)
const continuousCheckinDays = ref(0)
const remainingLoading = ref(true)
const hasCheckinReward = computed(() => continuousCheckinDays.value >= 7)

function isValidRemaining(v: number | null | undefined): v is number {
  return typeof v === 'number' && Number.isFinite(v)
}

const remainingLabel = computed(() => {
  if (!isValidRemaining(remainingDailyInterviews.value)) return ''
  if (remainingDailyInterviews.value <= 0) return '今日面试次数已用完'
  return `今日剩余面试次数 ${remainingDailyInterviews.value}/${maxDailyInterviews.value} 次`
})

const remainingPillClass = computed(() => {
  const remaining = remainingDailyInterviews.value
  if (!isValidRemaining(remaining)) return 'border-gray-200 bg-gray-50 text-gray-600'
  if (remaining <= 0) return 'border-red-200 bg-red-50 text-red-700'
  if (remaining <= 1) return 'border-orange-200 bg-orange-50 text-orange-800'
  if (remaining <= 3) return 'border-amber-200 bg-amber-50 text-amber-800'
  return 'border-emerald-200 bg-emerald-50 text-emerald-700'
})

// ── 表单（默认值与原实现一致）──
const form = reactive({
  jobTitle: '',
  jobDescription: '',
  resumeHighlights: '',
  algorithmDirection: '数组、双指针、动态规划',
  // FR-02：默认综合模式；岗位/简历仅综合模式必填，算法方向仍必填
  mode: 'COMPREHENSIVE' as 'COMPREHENSIVE' | 'ALGORITHM',
  style: 'GUIDED' as 'GUIDED' | 'PRESSURE',
  // FR-01：场景字段，默认 中级 / 一面 / 空公司，不阻塞流程
  targetLevel: 'MID' as InterviewTargetLevel,
  interviewRound: 'FIRST' as InterviewRound,
  targetCompany: '',
})
const levelOptions = [
  { label: '实习', value: 'INTERN' },
  { label: '初级', value: 'JUNIOR' },
  { label: '中级', value: 'MID' },
  { label: '高级', value: 'SENIOR' },
  { label: '专家', value: 'EXPERT' },
]
const roundOptions = [
  { label: '一面', value: 'FIRST' },
  { label: '二面', value: 'SECOND' },
  { label: '三面', value: 'THIRD' },
  { label: '终面', value: 'FINAL' },
  { label: 'HR 面', value: 'HR' },
]
const styleOptions = [
  { value: 'GUIDED' as const, label: '循序渐进', desc: '导师式提问，给提示方向，先肯定再建议。' },
  { value: 'PRESSURE' as const, label: '压力面试', desc: '终面级追问，要量化证据、不给提示。' },
]

// 训练双模（FR-03）：默认全真，开关未对该用户放开时整个区块不显示
const simulationMode = ref<InterviewSimulationMode>('FULL_SIM')
const featureFlags = ref<InterviewFeatureFlags | null>(null)
const expectedTurns = computed(() => {
  const flags = featureFlags.value
  if (flags?.coverageDriven && flags.minTurns && flags.maxTurns) return `预计 ${flags.minTurns}–${flags.maxTurns} 轮`
  return flags?.fallbackTurns ? `约 ${flags.fallbackTurns} 轮` : '轮次将在资料预检后确认'
})
const trainingModeAvailable = computed(() => featureFlags.value?.trainingMode === true)

// ── 简历上传 ──
const resumeFile = ref<File | null>(null)
const resumeFileId = ref('')
const extractedResumeText = ref('')
const resumeUploading = ref(false)
const hasResumeSource = computed(() => !!(resumeFileId.value || extractedResumeText.value.trim()))
const resumeUploadStatusTone = ref<'default' | 'success' | 'error'>('default')
const resumeUploadStatusText = ref('')
const isAlgorithmMode = computed(() => form.mode === 'ALGORITHM')
const resumeFileDetail = computed(() => {
  if (!resumeFile.value) return ''
  const typeText = resumeFile.value.type || '未知'
  return `类型：${typeText} · 大小：${formatFileSize(resumeFile.value.size)}`
})
const resumeStatusText = computed(() => {
  if (resumeUploading.value) return '简历上传识别中，请稍候...'
  if (hasResumeSource.value) return '简历已上传，开始面试后将自动发送给 AI 面试官。'
  return isAlgorithmMode.value ? '算法模式可不传简历' : '请上传简历文件'
})

function formatFileSize(size: number) {
  if (size < 1024) return `${size} B`
  if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`
  return `${(size / (1024 * 1024)).toFixed(1)} MB`
}

async function handleResumeFile(file: File) {
  const validationError = await checkResumeContent(file)
  if (validationError) {
    resumeFile.value = null
    resumeFileId.value = ''
    extractedResumeText.value = ''
    resumeUploadStatusTone.value = 'error'
    resumeUploadStatusText.value = validationError
    showErrorToast(validationError, '上传失败', 'top-right')
    return
  }
  resumeUploading.value = true
  resumeFile.value = file
  try {
    const data = await parseInterviewResume(file)
    resumeFileId.value = data.resumeFileId
    extractedResumeText.value = data.extractedText?.trim() || ''
    if (data.extractedText?.trim() && !form.resumeHighlights.trim()) {
      form.resumeHighlights = data.extractedText.trim()
    }
    const warningText = data.warnings.filter((item) => item.trim()).join('；')
    if (data.parseStatus === 'FAILED') {
      resumeFileId.value = ''
      extractedResumeText.value = ''
      resumeFile.value = null
      resumeUploadStatusTone.value = 'error'
      resumeUploadStatusText.value = warningText || '简历识别失败，请更换文件重试。'
      showErrorToast(resumeUploadStatusText.value, '上传失败', 'top-right')
      return
    }
    if (data.parseStatus === 'PARTIAL') {
      resumeUploadStatusTone.value = 'success'
      resumeUploadStatusText.value = warningText || '简历上传成功，文本已部分识别。'
      showSuccessToast('简历上传成功，已完成部分识别', '上传成功', 'top-right')
      return
    }
    resumeUploadStatusTone.value = 'success'
    resumeUploadStatusText.value = warningText || '简历上传成功，开始面试后将自动发送给 AI 面试官。'
    showSuccessToast('简历上传并识别成功', '上传成功', 'top-right')
  } catch (error) {
    resumeFileId.value = ''
    extractedResumeText.value = ''
    resumeUploadStatusTone.value = 'error'
    resumeUploadStatusText.value = error instanceof Error ? error.message : '简历上传失败，请稍后重试。'
    showErrorToast(resumeUploadStatusText.value, '上传失败', 'top-right')
    resumeFile.value = null
  } finally {
    resumeUploading.value = false
  }
}

// ── 三步流程：① 选择模式 → ② 准备资料 → ③ 确认设置 ──
type StepNo = 1 | 2 | 3
const currentStep = ref<StepNo>(1)
const steps: Array<{ no: StepNo; title: string; mobileTitle: string; hint: string }> = [
  { no: 1, title: '选择模式', mobileTitle: '选模式', hint: '综合 / 算法' },
  { no: 2, title: '准备资料', mobileTitle: '填资料', hint: '岗位与简历' },
  { no: 3, title: '确认设置', mobileTitle: '确认', hint: '风格 · 方式 · 开始' },
]
const advancedOpen = ref(false)
const algoExtraOpen = ref(false)

const errors = reactive({
  jobTitle: '',
  jobDescription: '',
  algorithmDirection: '',
  resume: '',
})
const jobTitleRef = ref<HTMLInputElement | null>(null)
const jobDescRef = ref<HTMLTextAreaElement | null>(null)
const algoRef = ref<HTMLInputElement | null>(null)
const resumeFieldRef = ref<HTMLElement | null>(null)

const levelLabel = computed(() => levelOptions.find((item) => item.value === form.targetLevel)?.label || '中级')
const roundLabel = computed(() => roundOptions.find((item) => item.value === form.interviewRound)?.label || '一面')
const sceneSummary = computed(() => {
  const company = form.targetCompany.trim()
  return `${levelLabel.value} · ${roundLabel.value} · ${company || '未填公司'}`
})
const algoExtraSummary = computed(() => {
  const parts = [hasResumeSource.value ? '已上传简历' : '未上传简历']
  if (form.resumeHighlights.trim()) parts.push('已填亮点')
  return parts.join(' · ')
})

function clearErrors() {
  errors.jobTitle = ''
  errors.jobDescription = ''
  errors.algorithmDirection = ''
  errors.resume = ''
}

watch(() => form.mode, () => {
  clearErrors()
})

function validateProfile(): string {
  clearErrors()
  let firstError = ''
  if (!isAlgorithmMode.value && !form.jobTitle.trim()) {
    errors.jobTitle = '请填写意向岗位'
    firstError = firstError || errors.jobTitle
  }
  if (!isAlgorithmMode.value && !form.jobDescription.trim()) {
    errors.jobDescription = '请填写岗位要求'
    firstError = firstError || errors.jobDescription
  }
  if (isAlgorithmMode.value) {
    const normalized = form.algorithmDirection
      .split(/[，,]/)
      .map((item) => item.trim())
      .filter((item) => item)
      .join('，')
    if (!normalized) {
      errors.algorithmDirection = '算法模式请填写算法方向'
      firstError = firstError || errors.algorithmDirection
    }
  }
  // 简历仅综合模式必填（FR-02），文案按模式区分，避免算法模式被要求上传简历
  if (!isAlgorithmMode.value && !hasResumeSource.value) {
    errors.resume = '综合面试请先上传简历，AI 需要依据简历追问项目细节'
    firstError = firstError || errors.resume
  }
  return firstError
}

function scrollTop() {
  if (typeof window !== 'undefined' && typeof window.scrollTo === 'function') {
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }
}

function focusFirstError() {
  void nextTick(() => {
    if (errors.jobTitle) {
      jobTitleRef.value?.focus()
      return
    }
    if (errors.jobDescription) {
      jobDescRef.value?.focus()
      return
    }
    if (errors.algorithmDirection) {
      algoRef.value?.focus()
      return
    }
    const target = resumeFieldRef.value?.querySelector<HTMLElement>('button, input')
    if (resumeFieldRef.value) resumeFieldRef.value.scrollIntoView({ block: 'center' })
    target?.focus()
  })
}

function goStep(step: StepNo) {
  if (step === currentStep.value) return
  currentStep.value = step
  scrollTop()
}

/** 只能回看已经过的步骤；向前必须经过校验 */
function onStepClick(step: StepNo) {
  if (step < currentStep.value) goStep(step)
}

function nextToProfile() {
  goStep(2)
}

function nextToConfirm() {
  const firstError = validateProfile()
  if (firstError) {
    showErrorToast(firstError, '请完善资料', 'top-right')
    focusFirstError()
    return
  }
  goStep(3)
}

const creatingSession = ref(false)

async function onCreateSession() {
  if (creatingSession.value) return
  const firstError = validateProfile()
  if (firstError) {
    currentStep.value = 2
    scrollTop()
    showErrorToast(firstError, '请完善资料', 'top-right')
    focusFirstError()
    return
  }
  const resumeHighlights = form.resumeHighlights.trim()
  const normalizedJobTitle = form.jobTitle.trim()
  const normalizedJdText = form.jobDescription.trim()
  const normalizedAlgorithmDirection = form.algorithmDirection
    .split(/[，,]/)
    .map((item) => item.trim())
    .filter((item) => item)
    .join('，')
  const normalizedExtractedResumeText = extractedResumeText.value || resumeHighlights
  creatingSession.value = true
  try {
    await interviewStore.initSession({
      jobTitle: isAlgorithmMode.value ? undefined : normalizedJobTitle,
      jdText: isAlgorithmMode.value ? undefined : normalizedJdText,
      resumeFileId: resumeFileId.value || undefined,
      extractedResumeText: normalizedExtractedResumeText || undefined,
      resumeText: resumeHighlights || undefined,
      algorithmDirection: isAlgorithmMode.value ? normalizedAlgorithmDirection : undefined,
      mode: form.mode,
      style: form.style,
      simulationMode: trainingModeAvailable.value ? simulationMode.value : undefined,
      targetLevel: form.targetLevel,
      interviewRound: form.interviewRound,
      targetCompany: form.targetCompany.trim() || undefined,
    })
    const mode = interviewStore.interviewMode === 'algorithm' ? 'algorithm' : 'comprehensive'
    // T-11：创建后先做资料预检，按 store 实际返回决定是否跳转预检，预检完成或跳过后才进入聊天
    if (interviewStore.precheck) {
      await router.push(`/app/interview/${interviewStore.sessionId}/precheck?mode=${mode}`)
      return
    }
    await router.push(`/app/interview/${interviewStore.sessionId}?mode=${mode}`)
  } catch (error) {
    showErrorToast(error instanceof Error ? error.message : '创建面试会话失败，请稍后重试。', '创建失败', 'top-right')
    return
  } finally {
    creatingSession.value = false
  }
}

async function loadQuota() {
  remainingLoading.value = true
  quotaUnavailable.value = false
  try {
    const data = await getDashboardSummary()
    const quotaUnknown = data.interviewQuotaAvailable === false || data.remainingDailyInterviews == null
    quotaUnavailable.value = quotaUnknown
    remainingDailyInterviews.value = quotaUnknown ? null : data.remainingDailyInterviews
    maxDailyInterviews.value = data.maxDailyInterviews ?? 6
    continuousCheckinDays.value = data.continuousCheckinDays ?? 0
  } catch {
    quotaUnavailable.value = true
    remainingDailyInterviews.value = null
  } finally {
    remainingLoading.value = false
  }
}

function retryQuota() {
  void loadQuota()
}

onMounted(async () => {
  window.scrollTo(0, 0)
  // 功能位与服务端同一分桶规则，失败时按「全关」降级（区块隐藏、一律全真）
  getInterviewFeatureFlags()
    .then((flags) => {
      featureFlags.value = flags
    })
    .catch(() => {
      featureFlags.value = null
    })
  await loadQuota()
})
</script>

<template>
  <main class="mx-auto w-full max-w-[860px] px-4 py-6 sm:px-6 lg:py-8">
    <!-- 页头：标题 + 额度状态（加载 / 用完 / 不可用分别展示） -->
    <header class="mb-5 flex flex-wrap items-start justify-between gap-3">
      <div class="min-w-0">
        <div class="mb-3 inline-flex h-11 w-11 items-center justify-center rounded-2xl bg-gradient-to-br from-rose-600 to-orange-700 text-white shadow-[0_8px_20px_rgba(190,18,60,0.25)]">
          <svg class="h-6 w-6" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M8 10h.01M12 10h.01M16 10h.01M9 16H5a2 2 0 01-2-2V6a2 2 0 012-2h14a2 2 0 012 2v8a2 2 0 01-2 2h-5l-5 5v-5z" />
          </svg>
        </div>
        <h1 class="text-2xl font-extrabold tracking-tight text-gray-900 sm:text-3xl">配置您的模拟面试</h1>
        <p class="mt-1.5 text-sm font-medium text-gray-600">
          三步完成配置：选择模式 → 准备资料 → 确认设置，让 AI 面试官更有针对性地提问。
        </p>
      </div>

      <div class="flex flex-wrap items-center gap-2 sm:justify-end">
        <!-- F01：始终可见的次级面试记录入口，不依赖额度/首页数据是否可用 -->
        <button
          type="button"
          data-testid="setup-reports-entry"
          class="inline-flex min-h-[44px] flex-shrink-0 items-center gap-1.5 rounded-2xl border border-violet-200 bg-white px-3.5 text-xs font-extrabold text-violet-800 shadow-sm transition hover:bg-violet-50"
          aria-label="查看面试记录"
          @click="router.push('/app/reports')"
        >
          <svg class="h-4 w-4 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 8v4l3 2m6-2a9 9 0 11-18 0 9 9 0 0118 0z" />
          </svg>
          面试记录
        </button>
        <div class="flex flex-col items-start gap-1.5 sm:items-end">
          <div v-if="remainingLoading" class="h-10 w-44 animate-pulse rounded-2xl bg-gray-100" aria-hidden="true" />
          <div
            v-else-if="quotaUnavailable"
            class="inline-flex items-center gap-2 rounded-2xl border border-amber-200 bg-amber-50 px-3.5 py-2 text-xs font-extrabold text-amber-800"
            role="status"
          >
            面试额度暂不可用
            <button type="button" class="rounded-lg bg-white px-2 py-1 text-amber-800 underline decoration-amber-300 underline-offset-2 hover:bg-amber-100" @click="retryQuota">
              重试
            </button>
          </div>
          <div
            v-else-if="isValidRemaining(remainingDailyInterviews)"
            class="inline-flex items-center gap-2 rounded-2xl border px-3.5 py-2 text-xs font-extrabold"
            :class="remainingPillClass"
          >
            <svg v-if="remainingDailyInterviews <= 0" class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.2" d="M12 9v2m0 4h.01M5.07 19h13.86a2 2 0 001.74-2.99L13.74 4a2 2 0 00-3.48 0L3.33 16.01A2 2 0 005.07 19z" />
            </svg>
            <svg v-else class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.2" d="M9 12l2 2 4-4m5.618-4.016A11.955 11.955 0 0112 2.944a11.955 11.955 0 01-8.618 3.04A12.02 12.02 0 003 9c0 5.591 3.824 10.29 9 11.622 5.176-1.332 9-6.03 9-11.622 0-1.042-.133-2.052-.382-3.016z" />
            </svg>
            <span>{{ remainingLabel }}</span>
          </div>
          <span
            v-if="hasCheckinReward && !remainingLoading && isValidRemaining(remainingDailyInterviews)"
            class="inline-flex items-center gap-1 rounded-full border border-amber-200 bg-amber-50 px-2.5 py-1 text-[11px] font-extrabold text-amber-800"
          >
            签到奖励 +1 次
          </span>
        </div>
      </div>
    </header>

    <!-- 步骤条 -->
    <nav aria-label="面试配置步骤" class="mb-5 flex items-center gap-1.5 rounded-3xl border border-white bg-white/85 p-2 shadow-card backdrop-blur-md sm:gap-2 sm:p-2.5">
      <template v-for="(item, index) in steps" :key="item.no">
        <button
          type="button"
          class="flex min-h-[48px] min-w-0 flex-1 items-center gap-2 rounded-2xl px-1.5 py-1.5 text-left transition-colors sm:gap-2.5 sm:px-3"
          :class="item.no === currentStep ? 'bg-rose-50' : item.no < currentStep ? 'hover:bg-emerald-50' : 'cursor-default'"
          :aria-current="item.no === currentStep ? 'step' : undefined"
          :aria-label="`步骤 ${item.no}：${item.title}${item.no === currentStep ? '（当前）' : item.no < currentStep ? '（已完成）' : '（未解锁）'}`"
          :disabled="item.no > currentStep"
          :data-step="item.no"
          @click="onStepClick(item.no)"
        >
          <span
            class="flex h-7 w-7 flex-shrink-0 items-center justify-center rounded-full text-xs font-extrabold"
            :class="item.no === currentStep
              ? 'bg-gradient-to-br from-rose-600 to-orange-700 text-white shadow-sm'
              : item.no < currentStep
                ? 'bg-emerald-100 text-emerald-700'
                : 'bg-gray-100 text-gray-500'"
          >
            <svg v-if="item.no < currentStep" class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="3" d="M5 13l4 4L19 7" />
            </svg>
            <template v-else>{{ item.no }}</template>
          </span>
          <span class="min-w-0">
            <span
              class="block truncate text-xs font-extrabold sm:hidden"
              :class="item.no === currentStep ? 'text-gray-900' : item.no < currentStep ? 'text-gray-700' : 'text-gray-500'"
            >{{ item.mobileTitle }}</span>
            <span
              class="hidden truncate text-sm font-extrabold sm:block"
              :class="item.no === currentStep ? 'text-gray-900' : item.no < currentStep ? 'text-gray-700' : 'text-gray-500'"
            >{{ item.title }}</span>
            <span
              class="hidden text-[11px] font-semibold sm:block"
              :class="item.no === currentStep ? 'text-gray-600' : 'text-gray-500'"
            >{{ item.hint }}</span>
          </span>
        </button>
        <span v-if="index < steps.length - 1" class="h-0.5 w-2 flex-shrink-0 rounded-full sm:w-4" :class="item.no < currentStep ? 'bg-emerald-300' : 'bg-gray-200'" aria-hidden="true" />
      </template>
    </nav>

    <!-- ============ 步骤 1：选择模式（只突出面试类型） ============ -->
    <section v-if="currentStep === 1" class="space-y-4" aria-label="步骤 1：选择面试模式">
      <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
        <div class="mb-4">
          <h2 class="text-base font-extrabold text-gray-900">面试模式 <span class="text-rose-700">*</span></h2>
          <p class="mt-1 text-sm font-medium text-gray-600">不同模式的必填资料与提问方式不同，后续步骤可随时返回修改。</p>
        </div>
        <div class="grid grid-cols-1 gap-3 sm:grid-cols-2" role="radiogroup" aria-label="面试模式">
          <label
            class="choice-card relative block cursor-pointer rounded-2xl border-2 p-4 transition-colors"
            :class="form.mode === 'COMPREHENSIVE' ? 'border-rose-300 bg-rose-50' : 'border-gray-100 bg-white hover:border-rose-200'"
          >
            <input v-model="form.mode" type="radio" class="sr-only" value="COMPREHENSIVE" />
            <span class="flex items-center gap-2.5">
              <span class="flex h-9 w-9 flex-shrink-0 items-center justify-center rounded-xl" :class="form.mode === 'COMPREHENSIVE' ? 'bg-rose-100 text-rose-700' : 'bg-rose-50 text-rose-600'">
                <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M7 8h10M7 12h6m-6 4h10M5 4h14a2 2 0 012 2v12a2 2 0 01-2 2H5a2 2 0 01-2-2V6a2 2 0 012-2z" />
                </svg>
              </span>
              <span class="text-base font-extrabold text-gray-900">综合面试模式</span>
              <span v-if="form.mode === 'COMPREHENSIVE'" class="ml-auto flex h-5 w-5 items-center justify-center rounded-full bg-rose-600 text-white">
                <svg class="h-3.5 w-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="3" d="M5 13l4 4L19 7" />
                </svg>
              </span>
            </span>
            <span class="mt-2.5 block text-[13px] font-medium leading-relaxed text-gray-600">覆盖基础知识、项目经历、系统设计等综合问题；需要岗位信息与简历。</span>
          </label>

          <label
            class="choice-card relative block cursor-pointer rounded-2xl border-2 p-4 transition-colors"
            :class="form.mode === 'ALGORITHM' ? 'border-violet-400 bg-violet-50' : 'border-gray-100 bg-white hover:border-violet-200'"
          >
            <input v-model="form.mode" type="radio" class="sr-only" value="ALGORITHM" />
            <span class="flex items-center gap-2.5">
              <span class="flex h-9 w-9 flex-shrink-0 items-center justify-center rounded-xl" :class="form.mode === 'ALGORITHM' ? 'bg-violet-200 text-violet-700' : 'bg-violet-50 text-violet-600'">
                <svg class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M8 8l-4 4 4 4M16 8l4 4-4 4M13 5l-2 14" />
                </svg>
              </span>
              <span class="text-base font-extrabold text-gray-900">算法面试模式</span>
              <span v-if="form.mode === 'ALGORITHM'" class="ml-auto flex h-5 w-5 items-center justify-center rounded-full bg-violet-600 text-white">
                <svg class="h-3.5 w-3.5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="3" d="M5 13l4 4L19 7" />
                </svg>
              </span>
            </span>
            <span class="mt-2.5 block text-[13px] font-medium leading-relaxed text-gray-600">聚焦算法高频题表达、复杂度分析、边界条件与追问变式；只需填写算法方向，可不传简历。</span>
          </label>
        </div>
        <p class="mt-3 text-xs font-semibold leading-relaxed text-gray-600">
          <template v-if="form.mode === 'ALGORITHM'">算法模式下一步只需填写算法方向；意向岗位、岗位要求与简历均为选填。</template>
          <template v-else>综合模式下一步需要填写意向岗位、岗位要求并上传简历，AI 会据此追问项目细节。</template>
        </p>
      </div>

      <div class="rounded-2xl border border-sky-100 bg-sky-50/80 px-4 py-3 text-xs font-semibold leading-relaxed text-sky-800">
        开始前会先进入「资料预检」：确认 AI 整理出的画像与考察能力，约 30 秒，可跳过；预检结果只影响追问方向，不计入评分。
      </div>

      <div class="flex items-center justify-end pt-1">
        <button type="button" class="inline-flex min-h-[48px] items-center gap-2 rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-6 text-sm font-extrabold text-white shadow-[0_6px_18px_rgba(190,18,60,0.28)] transition hover:from-rose-700 hover:to-orange-800 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-rose-600 active:scale-[0.99]" @click="nextToProfile">
          下一步：准备资料
          <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 12h14m-6-6l6 6-6 6" />
          </svg>
        </button>
      </div>
    </section>

    <!-- ============ 步骤 2：准备资料 ============ -->
    <section v-else-if="currentStep === 2" class="space-y-4" aria-label="步骤 2：准备资料">
      <!-- 综合模式 -->
      <template v-if="!isAlgorithmMode">
        <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
          <div class="mb-4">
            <h2 class="text-base font-extrabold text-gray-900">岗位信息 <span class="text-rose-700">*</span></h2>
            <p class="mt-1 text-sm font-medium text-gray-600">AI 面试官会围绕岗位要求，结合你的简历追问项目细节。</p>
          </div>

          <div>
            <label class="mb-1.5 block text-sm font-extrabold text-gray-700" for="setup-job-title">
              <span class="text-rose-700">*</span> 意向岗位
            </label>
            <input
              id="setup-job-title"
              ref="jobTitleRef"
              v-model="form.jobTitle"
              type="text"
              class="w-full rounded-2xl border bg-white px-4 py-3 text-sm font-medium text-gray-800 transition-colors placeholder:text-gray-500 focus:outline-none focus:ring-2"
              :class="errors.jobTitle ? 'border-rose-400 ring-2 ring-rose-100' : 'border-gray-200 focus:border-rose-300 focus:ring-rose-100'"
              placeholder="请输入你面试的目标岗位"
              :aria-invalid="errors.jobTitle ? 'true' : undefined"
              aria-describedby="setup-job-title-err"
              @input="errors.jobTitle = ''"
            />
            <p v-if="errors.jobTitle" id="setup-job-title-err" role="alert" class="mt-1.5 flex items-center gap-1 text-xs font-bold text-rose-700">
              <svg class="h-3.5 w-3.5 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v3m0 3h.01M12 3a9 9 0 100 18 9 9 0 000-18z" />
              </svg>
              {{ errors.jobTitle }}
            </p>
          </div>

          <div class="mt-4">
            <label class="mb-1.5 block text-sm font-extrabold text-gray-700" for="setup-job-desc">
              <span class="text-rose-700">*</span> 岗位要求
              <span class="font-semibold text-gray-500">（粘贴 JD 的核心技能要求）</span>
            </label>
            <textarea
              id="setup-job-desc"
              ref="jobDescRef"
              v-model="form.jobDescription"
              rows="4"
              class="w-full resize-y rounded-2xl border bg-white px-4 py-3 text-sm font-medium leading-relaxed text-gray-800 transition-colors placeholder:text-gray-500 focus:outline-none focus:ring-2"
              :class="errors.jobDescription ? 'border-rose-400 ring-2 ring-rose-100' : 'border-gray-200 focus:border-rose-300 focus:ring-rose-100'"
              placeholder="粘贴岗位描述中的核心技能要求，以便 AI 针对性提问。"
              :aria-invalid="errors.jobDescription ? 'true' : undefined"
              aria-describedby="setup-job-desc-err"
              @input="errors.jobDescription = ''"
            />
            <p v-if="errors.jobDescription" id="setup-job-desc-err" role="alert" class="mt-1.5 flex items-center gap-1 text-xs font-bold text-rose-700">
              <svg class="h-3.5 w-3.5 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v3m0 3h.01M12 3a9 9 0 100 18 9 9 0 000-18z" />
              </svg>
              {{ errors.jobDescription }}
            </p>
          </div>
        </div>

        <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
          <div class="mb-4">
            <h2 class="text-base font-extrabold text-gray-900">上传简历 <span class="text-rose-700">*</span></h2>
            <p class="mt-1 text-sm font-medium text-gray-600">支持 PDF、Word（DOC、DOCX），最大 5MB；上传后将作为面试上下文发送给 AI。</p>
          </div>

          <div ref="resumeFieldRef" data-resume-field>
            <FileDropZone
              accept=".pdf,.doc,.docx"
              :disabled="resumeUploading"
              aria-label="上传简历（PDF 或 Word）"
              :button-class="[
                'flex min-h-[72px] w-full items-center gap-3.5 rounded-2xl border-2 px-4 py-3.5 text-left transition-colors',
                resumeUploading ? 'cursor-wait border-rose-200 bg-rose-50/70' : '',
                !resumeUploading && hasResumeSource ? 'border-emerald-200 bg-emerald-50' : '',
                !resumeUploading && !hasResumeSource ? 'border-dashed border-rose-300 bg-white hover:border-rose-400 hover:bg-rose-50/50' : '',
              ].join(' ')"
              @change="handleResumeFile"
            >
              <span
                class="flex h-11 w-11 flex-shrink-0 items-center justify-center rounded-xl"
                :class="resumeUploading ? 'bg-rose-100 text-rose-700' : hasResumeSource ? 'bg-emerald-100 text-emerald-700' : 'bg-rose-100 text-rose-700'"
              >
                <svg v-if="resumeUploading" class="h-5 w-5 animate-spin" fill="none" viewBox="0 0 24 24" aria-hidden="true">
                  <circle class="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" stroke-width="4" />
                  <path class="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4z" />
                </svg>
                <svg v-else-if="hasResumeSource" class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.2" d="M5 13l4 4L19 7" />
                </svg>
                <svg v-else class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                  <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.2" d="M7 16a4 4 0 01-.88-7.903A5 5 0 1115.9 6L16 6a5 5 0 011 9.9M9 19l3 3m0 0l3-3-3 3V10" />
                </svg>
              </span>
              <span class="min-w-0 flex-1">
                <span class="block truncate text-sm font-extrabold text-gray-800">
                  {{ resumeUploading ? '简历识别中...' : resumeFile ? resumeFile.name : hasResumeSource ? '简历已上传，点击可重新上传' : '点击上传简历' }}
                </span>
                <span class="mt-0.5 block text-xs font-semibold text-gray-600">
                  {{ resumeFile && resumeFileDetail ? resumeFileDetail : '仅支持 PDF / Word（DOC、DOCX），最大 5MB' }}
                </span>
              </span>
              <span
                v-if="hasResumeSource && !resumeUploading"
                class="flex-shrink-0 rounded-full border border-emerald-200 bg-white px-2.5 py-1 text-xs font-extrabold text-emerald-700"
              >已上传</span>
              <span
                v-else-if="!resumeUploading && !hasResumeSource"
                class="flex-shrink-0 rounded-full border border-rose-200 bg-white px-2.5 py-1 text-xs font-extrabold text-rose-700"
              >未上传</span>
            </FileDropZone>

            <div
              v-if="!resumeUploading && resumeUploadStatusTone === 'error' && resumeUploadStatusText"
              role="alert"
              class="mt-2.5 flex items-start gap-1.5 rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs font-bold leading-relaxed text-rose-700"
            >
              <svg class="mt-0.5 h-3.5 w-3.5 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v3m0 3h.01M12 3a9 9 0 100 18 9 9 0 000-18z" />
              </svg>
              <span>{{ resumeUploadStatusText }}<template v-if="errors.resume"> · {{ errors.resume }}</template></span>
            </div>
            <p
              v-else-if="errors.resume"
              role="alert"
              class="mt-2.5 flex items-start gap-1.5 rounded-xl border border-rose-200 bg-rose-50 px-3 py-2 text-xs font-bold leading-relaxed text-rose-700"
            >
              <svg class="mt-0.5 h-3.5 w-3.5 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v3m0 3h.01M12 3a9 9 0 100 18 9 9 0 000-18z" />
              </svg>
              <span>{{ errors.resume }}</span>
            </p>
            <p
              v-else-if="!resumeUploading"
              class="mt-2.5 text-xs font-bold"
              :class="hasResumeSource ? 'text-emerald-700' : 'text-gray-600'"
            >{{ resumeStatusText }}</p>
          </div>

          <!-- 简历亮点：上传后会被提取文本自动填充 -->
          <div class="mt-5 border-t border-gray-100 pt-4">
            <label class="mb-1.5 block text-sm font-extrabold text-gray-700" for="setup-highlights">
              简历亮点 <span class="font-semibold text-gray-500">（选填）</span>
            </label>
            <textarea
              id="setup-highlights"
              v-model="form.resumeHighlights"
              rows="3"
              class="w-full resize-y rounded-2xl border border-gray-200 bg-white px-4 py-3 text-sm font-medium leading-relaxed text-gray-800 transition-colors placeholder:text-gray-500 focus:border-rose-300 focus:outline-none focus:ring-2 focus:ring-rose-100"
              placeholder="可补充项目成绩、亮点数字和技术栈，帮助 AI 更精准追问。"
            />
            <p class="mt-1.5 text-xs font-semibold text-gray-600">
              上传简历后会自动填入识别文本，可精简为 2–3 条最想被追问的亮点。
            </p>
          </div>
        </div>
      </template>

      <!-- 算法模式 -->
      <template v-else>
        <div class="rounded-2xl border border-violet-100 bg-violet-50/80 px-4 py-3 text-xs font-semibold leading-relaxed text-violet-800">
          算法面试模式不需要意向岗位、岗位要求与简历，只需填写<b>算法方向</b>；仍可补充简历以获得更贴近经历的追问。
        </div>

        <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
          <h2 class="text-base font-extrabold text-gray-900">算法方向 <span class="text-rose-700">*</span></h2>
          <div class="mt-3">
            <label class="sr-only" for="setup-algo-dir">算法方向</label>
            <input
              id="setup-algo-dir"
              ref="algoRef"
              v-model="form.algorithmDirection"
              type="text"
              class="w-full rounded-2xl border bg-white px-4 py-3 text-sm font-medium text-gray-800 transition-colors placeholder:text-gray-500 focus:outline-none focus:ring-2"
              :class="errors.algorithmDirection ? 'border-rose-400 ring-2 ring-rose-100' : 'border-gray-200 focus:border-violet-300 focus:ring-violet-100'"
              placeholder="例如：二叉树、动态规划、滑动窗口"
              :aria-invalid="errors.algorithmDirection ? 'true' : undefined"
              @input="errors.algorithmDirection = ''"
            />
            <p v-if="errors.algorithmDirection" role="alert" class="mt-1.5 flex items-center gap-1 text-xs font-bold text-rose-700">
              <svg class="h-3.5 w-3.5 flex-shrink-0" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2" d="M12 9v3m0 3h.01M12 3a9 9 0 100 18 9 9 0 000-18z" />
              </svg>
              {{ errors.algorithmDirection }}
            </p>
            <p class="mt-1.5 text-xs font-semibold text-gray-600">多个方向可用顿号或逗号分隔，AI 会按方向逐层深入。</p>
          </div>
        </div>

        <div class="overflow-hidden rounded-2xl border border-gray-100 bg-white/85">
          <button
            type="button"
            class="flex min-h-[48px] w-full items-center justify-between gap-3 px-4 py-3 text-left"
            :aria-expanded="algoExtraOpen"
            aria-controls="setup-algo-extra"
            @click="algoExtraOpen = !algoExtraOpen"
          >
            <span class="text-sm font-extrabold text-gray-800">补充资料 <span class="font-semibold text-gray-500">（选填）</span></span>
            <span class="flex items-center gap-2 text-xs font-bold text-gray-600">
              {{ algoExtraSummary }}
              <svg class="h-4 w-4 text-gray-500 transition-transform" :class="algoExtraOpen ? 'rotate-180' : ''" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.4" d="M6 9l6 6 6-6" />
              </svg>
            </span>
          </button>
          <div v-if="algoExtraOpen" id="setup-algo-extra" class="space-y-4 border-t border-gray-100 p-4">
            <div>
              <p class="mb-1.5 text-sm font-extrabold text-gray-700">上传简历 <span class="font-semibold text-gray-500">（选填）</span></p>
              <FileDropZone
                accept=".pdf,.doc,.docx"
                :disabled="resumeUploading"
                aria-label="上传简历（选填，PDF 或 Word）"
                :button-class="[
                  'flex min-h-[64px] w-full items-center gap-3 rounded-2xl border-2 px-4 py-3 text-left transition-colors',
                  resumeUploading ? 'cursor-wait border-rose-200 bg-rose-50/70' : hasResumeSource ? 'border-emerald-200 bg-emerald-50' : 'border-dashed border-gray-300 bg-white hover:border-rose-300',
                ].join(' ')"
                @change="handleResumeFile"
              >
                <span class="flex h-9 w-9 flex-shrink-0 items-center justify-center rounded-xl" :class="hasResumeSource ? 'bg-emerald-100 text-emerald-700' : 'bg-gray-100 text-gray-600'">
                  <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
                    <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.2" d="M7 16a4 4 0 01-.88-7.903A5 5 0 1115.9 6L16 6a5 5 0 011 9.9M9 19l3 3m0 0l3-3-3 3V10" />
                  </svg>
                </span>
                <span class="min-w-0 flex-1">
                  <span class="block truncate text-sm font-bold text-gray-800">{{ resumeUploading ? '简历识别中...' : resumeFile ? resumeFile.name : hasResumeSource ? '简历已上传，点击可重新上传' : '点击上传简历' }}</span>
                  <span class="mt-0.5 block text-xs font-semibold text-gray-600">{{ resumeStatusText }}</span>
                </span>
              </FileDropZone>
            </div>
            <div>
              <label class="mb-1.5 block text-sm font-extrabold text-gray-700" for="setup-algo-highlights">简历亮点 <span class="font-semibold text-gray-500">（选填）</span></label>
              <textarea
                id="setup-algo-highlights"
                v-model="form.resumeHighlights"
                rows="3"
                class="w-full resize-y rounded-2xl border border-gray-200 bg-white px-4 py-3 text-sm font-medium leading-relaxed text-gray-800 placeholder:text-gray-500 focus:border-violet-300 focus:outline-none focus:ring-2 focus:ring-violet-100"
                placeholder="可补充项目成绩、亮点数字和技术栈，帮助 AI 更精准追问。"
              />
            </div>
          </div>
        </div>
      </template>

      <div class="flex flex-wrap items-center justify-between gap-2 pt-1">
        <button type="button" class="inline-flex min-h-[48px] items-center gap-1.5 rounded-2xl border border-gray-200 bg-white px-5 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50" @click="goStep(1)">
          <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M19 12H5m6-6l-6 6 6 6" />
          </svg>
          上一步
        </button>
        <div class="flex flex-1 flex-wrap items-center justify-end gap-2 pl-2">
          <p class="hidden text-xs font-semibold text-gray-600 sm:block">带 <span class="text-rose-700">*</span> 为必填项，切换步骤不会丢失已填内容</p>
          <button type="button" class="inline-flex min-h-[48px] items-center gap-2 rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-6 text-sm font-extrabold text-white shadow-[0_6px_18px_rgba(190,18,60,0.28)] transition hover:from-rose-700 hover:to-orange-800 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-rose-600 active:scale-[0.99]" @click="nextToConfirm">
            下一步：确认设置
            <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M5 12h14m-6-6l6 6-6 6" />
            </svg>
          </button>
        </div>
      </div>
    </section>

    <!-- ============ 步骤 3：确认设置（风格 / 方式 / 场景默认值 / 开始） ============ -->
    <section v-else class="space-y-4" aria-label="步骤 3：确认设置">
      <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
        <div class="mb-3 flex flex-wrap items-center justify-between gap-2">
          <h2 class="text-base font-extrabold text-gray-900">已填资料</h2>
          <span class="rounded-full bg-violet-50 px-2.5 py-1 text-xs font-extrabold text-violet-700">确认后才会创建面试</span>
        </div>
        <dl class="divide-y divide-dashed divide-gray-100 text-sm">
          <div class="flex items-start justify-between gap-3 py-2.5">
            <dt class="w-[76px] flex-shrink-0 pt-0.5 text-xs font-extrabold text-gray-500">面试模式</dt>
            <dd class="min-w-0 flex-1">
              <span class="font-extrabold text-gray-900">{{ isAlgorithmMode ? '算法面试模式' : '综合面试模式' }}</span>
              <span class="mt-0.5 block text-xs font-semibold text-gray-600">{{ isAlgorithmMode ? '高频题思路、复杂度分析、边界条件与追问变式' : '基础知识、项目经历、系统设计等综合问题' }}</span>
            </dd>
            <button type="button" class="flex-shrink-0 rounded-lg px-2 py-1 text-xs font-extrabold text-rose-700 hover:bg-rose-50" @click="goStep(1)">修改</button>
          </div>
          <div class="flex items-start justify-between gap-3 py-2.5">
            <dt class="w-[76px] flex-shrink-0 pt-0.5 text-xs font-extrabold text-gray-500">{{ isAlgorithmMode ? '算法方向' : '岗位信息' }}</dt>
            <dd class="min-w-0 flex-1">
              <template v-if="isAlgorithmMode">
                <span class="break-words font-extrabold text-gray-900">{{ form.algorithmDirection }}</span>
              </template>
              <template v-else>
                <span class="break-words font-extrabold text-gray-900">{{ form.jobTitle }}</span>
                <span class="mt-0.5 block break-words text-xs font-semibold leading-relaxed text-gray-600">{{ form.jobDescription }}</span>
              </template>
            </dd>
            <button type="button" class="flex-shrink-0 rounded-lg px-2 py-1 text-xs font-extrabold text-rose-700 hover:bg-rose-50" @click="goStep(2)">修改</button>
          </div>
          <div class="flex items-start justify-between gap-3 py-2.5">
            <dt class="w-[76px] flex-shrink-0 pt-0.5 text-xs font-extrabold text-gray-500">简历</dt>
            <dd class="min-w-0 flex-1">
              <template v-if="hasResumeSource">
                <span class="break-words font-extrabold text-gray-900">{{ resumeFile ? resumeFile.name : '已补充简历内容' }}</span>
                <span class="mt-0.5 block text-xs font-semibold text-gray-600">
                  {{ resumeFile ? resumeFileDetail : '已填写简历亮点' }}
                  <template v-if="form.resumeHighlights.trim()"> · 亮点 {{ form.resumeHighlights.trim().length }} 字</template>
                </span>
              </template>
              <span v-else class="font-semibold text-gray-600">{{ isAlgorithmMode ? '未上传（算法模式可不传简历）' : '未上传' }}</span>
            </dd>
            <button type="button" class="flex-shrink-0 rounded-lg px-2 py-1 text-xs font-extrabold text-rose-700 hover:bg-rose-50" @click="goStep(2)">修改</button>
          </div>
        </dl>
      </div>

      <!-- 面试官风格：默认值可直接确认 -->
      <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
        <h2 class="text-base font-extrabold text-gray-900">面试官风格 <span class="text-rose-700">*</span></h2>
        <div class="mt-3 grid grid-cols-1 gap-2.5 sm:grid-cols-2" role="radiogroup" aria-label="面试官风格">
          <label
            v-for="opt in styleOptions"
            :key="opt.value"
            class="choice-card relative flex cursor-pointer items-start gap-2.5 rounded-2xl border-2 p-3.5 transition-colors"
            :class="form.style === opt.value ? 'border-orange-300 bg-orange-50' : 'border-gray-100 bg-white hover:border-orange-200'"
          >
            <input v-model="form.style" type="radio" class="sr-only" :value="opt.value" />
            <span class="mt-1 flex h-4 w-4 flex-shrink-0 items-center justify-center rounded-full border-2" :class="form.style === opt.value ? 'border-orange-600 bg-orange-600' : 'border-gray-300 bg-white'">
              <span v-if="form.style === opt.value" class="h-1.5 w-1.5 rounded-full bg-white" />
            </span>
            <span class="min-w-0">
              <span class="block text-sm font-extrabold text-gray-900">{{ opt.label }}</span>
              <span class="mt-0.5 block text-xs font-medium leading-relaxed text-gray-600">{{ opt.desc }}</span>
            </span>
          </label>
        </div>
      </div>

      <!-- 面试方式：仅功能位对该用户放开时显示（FR-03），默认全真 -->
      <div v-if="trainingModeAvailable" class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
        <h2 class="text-base font-extrabold text-gray-900">面试方式 <span class="font-semibold text-gray-500">（选填，默认全真）</span></h2>
        <div class="mt-3 grid grid-cols-1 gap-2.5 sm:grid-cols-2" role="radiogroup" aria-label="面试方式">
          <label
            class="choice-card relative flex cursor-pointer items-start gap-2.5 rounded-2xl border-2 p-3.5 transition-colors"
            :class="simulationMode === 'FULL_SIM' ? 'border-sky-300 bg-sky-50' : 'border-gray-100 bg-white hover:border-sky-200'"
          >
            <input v-model="simulationMode" type="radio" class="sr-only" value="FULL_SIM" />
            <span class="mt-1 flex h-4 w-4 flex-shrink-0 items-center justify-center rounded-full border-2" :class="simulationMode === 'FULL_SIM' ? 'border-sky-600 bg-sky-600' : 'border-gray-300 bg-white'">
              <span v-if="simulationMode === 'FULL_SIM'" class="h-1.5 w-1.5 rounded-full bg-white" />
            </span>
            <span class="min-w-0">
              <span class="block text-sm font-extrabold text-gray-900">全真模式</span>
              <span class="mt-0.5 block text-xs font-medium leading-relaxed text-gray-600">流程与真实面试一致，不提供任何提示。考前模拟推荐。</span>
            </span>
          </label>
          <label
            class="choice-card relative flex cursor-pointer items-start gap-2.5 rounded-2xl border-2 p-3.5 transition-colors"
            :class="simulationMode === 'TRAINING' ? 'border-emerald-300 bg-emerald-50' : 'border-gray-100 bg-white hover:border-emerald-200'"
          >
            <input v-model="simulationMode" type="radio" class="sr-only" value="TRAINING" />
            <span class="mt-1 flex h-4 w-4 flex-shrink-0 items-center justify-center rounded-full border-2" :class="simulationMode === 'TRAINING' ? 'border-emerald-600 bg-emerald-600' : 'border-gray-300 bg-white'">
              <span v-if="simulationMode === 'TRAINING'" class="h-1.5 w-1.5 rounded-full bg-white" />
            </span>
            <span class="min-w-0">
              <span class="block text-sm font-extrabold text-gray-900">训练模式</span>
              <span class="mt-0.5 block text-xs font-medium leading-relaxed text-gray-600">每题可用「给点提示」「换个角度问」，各 2 次；用过提示的本轮评级不高于「待改进」。</span>
            </span>
          </label>
        </div>
      </div>

      <!-- 场景与轮次（选填，已有默认值） -->
      <div class="overflow-hidden rounded-2xl border border-gray-100 bg-white/85">
        <button
          type="button"
          class="flex min-h-[48px] w-full items-center justify-between gap-3 px-4 py-3 text-left"
          :aria-expanded="advancedOpen"
          aria-controls="setup-scene-panel"
          @click="advancedOpen = !advancedOpen"
        >
          <span class="text-sm font-extrabold text-gray-800">场景与轮次 <span class="font-semibold text-gray-500">（选填，已有默认值）</span></span>
          <span class="flex items-center gap-2 text-xs font-bold text-gray-600">
            {{ sceneSummary }}
            <svg class="h-4 w-4 text-gray-500 transition-transform" :class="advancedOpen ? 'rotate-180' : ''" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
              <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.4" d="M6 9l6 6 6-6" />
            </svg>
          </span>
        </button>
        <div v-if="advancedOpen" id="setup-scene-panel" class="border-t border-gray-100 p-4">
          <div class="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <div>
              <label class="mb-1.5 block text-xs font-extrabold text-gray-700" for="setup-level">目标职级</label>
              <AppSelect id="setup-level" v-model="form.targetLevel" :options="levelOptions" />
            </div>
            <div>
              <label class="mb-1.5 block text-xs font-extrabold text-gray-700" for="setup-round">面试轮次</label>
              <AppSelect id="setup-round" v-model="form.interviewRound" :options="roundOptions" />
            </div>
          </div>
          <div class="mt-3">
            <label class="mb-1.5 block text-xs font-extrabold text-gray-700" for="setup-company">目标公司 <span class="font-semibold text-gray-500">（选填）</span></label>
            <input
              id="setup-company"
              v-model="form.targetCompany"
              type="text"
              maxlength="64"
              class="w-full rounded-2xl border border-gray-200 bg-white px-4 py-2.5 text-sm font-medium text-gray-800 placeholder:text-gray-500 focus:border-rose-300 focus:outline-none focus:ring-2 focus:ring-rose-100"
              placeholder="例如：某互联网公司；仅用于调整提问视角，不代表该公司真题"
            />
          </div>
        </div>
      </div>

      <!-- 轮次与时长预期 -->
      <div class="flex flex-wrap items-center gap-x-2 gap-y-1 rounded-2xl border border-sky-100 bg-sky-50/80 px-4 py-3 text-xs font-extrabold text-sky-800">
        <span>{{ expectedTurns }}</span>
        <span class="text-sky-300">·</span>
        <span>15–30 分钟</span>
        <span class="text-sky-300">·</span>
        <span>{{ isAlgorithmMode ? '按方向逐层深入' : '基础能力 → 项目经历 → 技术深挖 → 反问与总结' }}</span>
      </div>

      <!-- 开始面试 -->
      <div class="rounded-3xl border border-white bg-white/85 p-5 shadow-raised backdrop-blur-md sm:p-6">
        <button
          type="button"
          class="flex min-h-[52px] w-full items-center justify-center gap-2 rounded-2xl bg-gradient-to-r from-rose-600 to-orange-700 px-6 text-base font-extrabold text-white shadow-[0_8px_20px_rgba(190,18,60,0.28)] transition hover:from-rose-700 hover:to-orange-800 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-rose-600 active:scale-[0.99] disabled:cursor-not-allowed disabled:opacity-60 disabled:shadow-none"
          :disabled="resumeUploading || creatingSession || remainingDailyInterviews === 0"
          @click="onCreateSession"
        >
          <span v-if="creatingSession" class="h-4 w-4 animate-spin rounded-full border-2 border-white/40 border-t-white" aria-hidden="true" />
          {{ creatingSession ? '正在创建面试...' : remainingDailyInterviews === 0 ? '今日面试次数已用完' : '开始面试' }}
          <svg v-if="!creatingSession && remainingDailyInterviews !== 0" class="h-5 w-5" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M14 5l7 7m0 0l-7 7m7-7H3" />
          </svg>
        </button>
        <p v-if="remainingDailyInterviews === 0" class="mt-3 text-center text-sm font-extrabold text-red-700">
          今日面试次数已用完，明天 0 点重置。连续签到 7 天可每天额外获得 1 次面试机会。
        </p>
        <p v-else-if="quotaUnavailable" class="mt-3 text-center text-xs font-bold text-amber-800">
          面试额度暂不可用，请刷新页面重试；创建前会再次校验额度。
        </p>
        <p v-else class="mt-3 text-center text-xs font-semibold text-gray-600">
          系统将按「问一题 → 答一题 → 点评 → 追问」的节奏逐问进行；创建后将先进入资料预检（约 30 秒，可跳过）。
        </p>
        <p class="mt-2 text-center text-xs font-semibold text-gray-500">带 <span class="text-rose-700">*</span> 为必填项</p>
      </div>

      <div class="flex items-center justify-between gap-2 pt-1">
        <button type="button" class="inline-flex min-h-[48px] items-center gap-1.5 rounded-2xl border border-gray-200 bg-white px-5 text-sm font-extrabold text-gray-700 transition hover:bg-gray-50" @click="goStep(2)">
          <svg class="h-4 w-4" fill="none" stroke="currentColor" viewBox="0 0 24 24" aria-hidden="true">
            <path stroke-linecap="round" stroke-linejoin="round" stroke-width="2.5" d="M19 12H5m6-6l-6 6 6 6" />
          </svg>
          上一步
        </button>
        <button type="button" class="inline-flex min-h-[48px] items-center rounded-2xl px-3 text-xs font-extrabold text-gray-600 underline decoration-gray-300 underline-offset-4 hover:text-rose-700" @click="goStep(1)">
          返回第一步修改模式
        </button>
      </div>
    </section>
  </main>
</template>

<style scoped>
/* P-08 同源：卡片内的 radio 用 sr-only 隐藏，但键盘焦点要能看到 */
.choice-card:focus-within {
  outline: 2px solid #f43f5e;
  outline-offset: 2px;
}
</style>
