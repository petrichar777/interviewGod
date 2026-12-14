import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  addPracticeFavorite,
  addQuestionToMistakes,
  getNextQuestion,
  getPrevQuestion,
  listPracticeFavorites,
  removePracticeFavorite,
  submitAnswer,
  listPracticeModules,
  type PracticeDirectionItem,
  type PracticeCategoryItem,
  type PracticeModule,
  type PracticeMistakeEntry,
  type PracticeFavoriteItem,
  type QuestionDetail,
  type SubmitAnswerResponse,
} from '@/api/modules/practice'
import { removeMistake } from '@/api/modules/mistakes'

/**
 * 生成一次提交的 attemptId（11-B）。
 *
 * 同一次提交重试必须沿用同一个值，服务端据此返回原判题结果；
 * 复练或换题时生成新值。
 */
function createAttemptId(): string {
  const random = Math.random().toString(36).slice(2, 10)
  return `att-${Date.now().toString(36)}-${random}`
}

export const usePracticeStore = defineStore('practice', () => {
  const modules = ref<PracticeModule[]>([])
  const directions = ref<PracticeDirectionItem[]>([])
  const categories = ref<PracticeCategoryItem[]>([])
  const mistakeEntry = ref<PracticeMistakeEntry>({
    enabled: false,
    mistakeCount: 0,
    buttonText: '暂无错题',
  })
  const currentQuestion = ref<QuestionDetail | null>(null)
  const submitResult = ref<SubmitAnswerResponse | null>(null)
  const loading = ref(false)
  const error = ref('')

  // 12-C 收藏：按题目 ID 记录本人收藏状态，切账号时清空
  const favoriteIds = ref<Set<number>>(new Set())
  const favorites = ref<PracticeFavoriteItem[]>([])
  const favoriteTotal = ref(0)
  const favoritesLoading = ref(false)
  const favoritesError = ref('')

  // 11-B 提交标识：同一题目在同一次练习中保持同一个值
  const attemptIds = new Map<number, string>()

  function ensureAttemptId(questionId: number): string {
    const existing = attemptIds.get(questionId)
    if (existing) {
      return existing
    }
    const created = createAttemptId()
    attemptIds.set(questionId, created)
    return created
  }

  function resetAttemptIds() {
    attemptIds.clear()
  }

  /** 切账号或退出登录时清空用户态，避免题解、收藏、错题数串到下一个账号 */
  function resetUserState() {
    favoritesSeq++
    favoritesLoading.value = false
    modules.value = []
    directions.value = []
    categories.value = []
    mistakeEntry.value = { enabled: false, mistakeCount: 0, buttonText: '暂无错题' }
    currentQuestion.value = null
    submitResult.value = null
    favoriteIds.value = new Set()
    favorites.value = []
    favoriteTotal.value = 0
    favoritesError.value = ''
    error.value = ''
    resetAttemptIds()
  }

  async function fetchModules(category: PracticeCategoryItem['code'] = 'all') {
    loading.value = true
    error.value = ''
    try {
      const data = await listPracticeModules(category)
      directions.value = data.directions
      categories.value = data.categories
      mistakeEntry.value = data.mistakeEntry
      modules.value = data.list.map((item) => ({
        id: String(item.id),
        name: item.name,
        total: item.totalQuestionCount,
        done: item.doneQuestionCount,
        categoryCode: item.categoryCode,
        categoryName: item.categoryName,
        description: item.description,
        questionTypes: item.questionTypes,
        progressPercent: item.progressPercent,
        ctaText: item.ctaText,
        ctaType: item.ctaType,
      }))
    } catch (err) {
      error.value = err instanceof Error ? err.message : '获取题库失败'
    } finally {
      loading.value = false
    }
  }

  async function fetchNextQuestion(moduleId: string, mode: 'normal' | 'mistake' = 'normal') {
    loading.value = true
    error.value = ''
    try {
      currentQuestion.value = await getNextQuestion(moduleId, mode)
      submitResult.value = null
      syncFavoriteFromQuestion()
    } catch (err) {
      error.value = err instanceof Error ? err.message : '获取题目失败'
    } finally {
      loading.value = false
    }
  }

  async function fetchPrevQuestion(moduleId: string, mode: 'normal' | 'mistake' = 'normal') {
    loading.value = true
    error.value = ''
    try {
      currentQuestion.value = await getPrevQuestion(moduleId, mode)
      submitResult.value = null
      syncFavoriteFromQuestion()
    } catch (err) {
      error.value = err instanceof Error ? err.message : '获取题目失败'
    } finally {
      loading.value = false
    }
  }

  async function submitCurrentAnswer(
    answers: string[],
    extra?: {
      mode?: 'normal' | 'mistake'
      timeCostMs?: number
    },
  ) {
    if (!currentQuestion.value) {
      return null
    }
    loading.value = true
    error.value = ''
    const questionId = currentQuestion.value.id
    try {
      const submitted = await submitAnswer(questionId, {
        answers,
        mode: extra?.mode,
        timeCostMs: extra?.timeCostMs,
        attemptId: ensureAttemptId(questionId),
      })
      if (questionId !== currentQuestion.value?.id || submitted.attemptId && submitted.attemptId !== attemptIds.get(questionId)) return null
      submitResult.value = submitted
      return submitResult.value
    } catch (err) {
      error.value = err instanceof Error ? err.message : '提交答案失败'
      return null
    } finally {
      loading.value = false
    }
  }

  async function addCurrentQuestionToMistakes() {
    if (!currentQuestion.value) {
      return null
    }
    loading.value = true
    error.value = ''
    try {
      const data = await addQuestionToMistakes(currentQuestion.value.id)
      mistakeEntry.value = {
        enabled: data.mistakeCount > 0,
        mistakeCount: data.mistakeCount,
        buttonText: data.mistakeCount > 0 ? '进入错题重练' : '暂无错题',
      }
      return data
    } catch (err) {
      error.value = err instanceof Error ? err.message : '加入错题本失败'
      return null
    } finally {
      loading.value = false
    }
  }

  async function removeCurrentQuestionFromMistakes() {
    if (!currentQuestion.value) {
      return null
    }
    loading.value = true
    error.value = ''
    try {
      const data = await removeMistake(currentQuestion.value.id)
      mistakeEntry.value = {
        enabled: data.mistakeCount > 0,
        mistakeCount: data.mistakeCount,
        buttonText: data.mistakeCount > 0 ? '进入错题重练' : '暂无错题',
      }
      return data
    } catch (err) {
      error.value = err instanceof Error ? err.message : '移出错题本失败'
      return null
    } finally {
      loading.value = false
    }
  }

  function isFavorited(questionId: number) {
    return favoriteIds.value.has(questionId)
  }

  function syncFavoriteFromQuestion() {
    const question = currentQuestion.value
    if (!question) {
      return
    }
    const next = new Set(favoriteIds.value)
    if (question.favorited) {
      next.add(question.id)
    } else {
      next.delete(question.id)
    }
    favoriteIds.value = next
  }

  async function toggleFavorite(questionId: number) {
    if (favoriteIds.value.has(questionId)) {
      const data = await removePracticeFavorite(questionId)
      const next = new Set(favoriteIds.value)
      next.delete(questionId)
      favoriteIds.value = next
      favorites.value = favorites.value.filter((item) => item.questionId !== questionId)
      favoriteTotal.value = data.favoriteCount
      return false
    }
    const data = await addPracticeFavorite(questionId)
    const next = new Set(favoriteIds.value)
    next.add(questionId)
    favoriteIds.value = next
    favoriteTotal.value = data.favoriteCount
    return true
  }

  let favoritesSeq = 0
  async function fetchFavorites(page = 1, size = 10, moduleId?: number) {
    const seq = ++favoritesSeq
    favoritesLoading.value = true
    favoritesError.value = ''
    try {
      const data = await listPracticeFavorites(page, size, moduleId)
      if (seq !== favoritesSeq) return
      favorites.value = data.list
      favoriteTotal.value = data.total
      const next = new Set(favoriteIds.value)
      for (const item of data.list) {
        next.add(item.questionId)
      }
      favoriteIds.value = next
    } catch (err) {
      if (seq !== favoritesSeq) return
      favoritesError.value = err instanceof Error ? err.message : '获取收藏列表失败'
    } finally {
      if (seq === favoritesSeq) favoritesLoading.value = false
    }
  }

  function setCurrentQuestion(question: QuestionDetail | null) {
    currentQuestion.value = question
    syncFavoriteFromQuestion()
  }

  function clearSubmitResult() {
    submitResult.value = null
  }

  const favoriteCount = computed(() => favoriteTotal.value)

  return {
    modules,
    directions,
    categories,
    mistakeEntry,
    currentQuestion,
    submitResult,
    loading,
    error,
    favorites,
    favoritesLoading,
    favoritesError,
    favoriteCount,
    fetchModules,
    fetchNextQuestion,
    fetchPrevQuestion,
    submitCurrentAnswer,
    addCurrentQuestionToMistakes,
    removeCurrentQuestionFromMistakes,
    isFavorited,
    toggleFavorite,
    fetchFavorites,
    setCurrentQuestion,
    clearSubmitResult,
    ensureAttemptId,
    resetAttemptIds,
    resetUserState,
  }
})
