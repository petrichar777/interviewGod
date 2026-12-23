import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import type {
  PracticeFavoriteItem,
  PracticeModuleListResponse,
  QuestionDetail,
  SubmitAnswerRequest,
  SubmitAnswerResponse,
} from '@/api/modules/practice'

/**
 * practice store 单测（重写）。
 *
 * 2026-12-14 原文件内容损坏为二进制，已备份至
 * logs/practice.test.ts.corrupted-20261214.bin。
 * 本文件按 stores/practice.ts 的当前实现重写，覆盖：模块列表映射、题目切换、
 * 提交标识复用与过期响应丢弃、错题入口、收藏与切账号清空。
 */

const api = vi.hoisted(() => ({
  listPracticeModules: vi.fn(),
  getNextQuestion: vi.fn(),
  getPrevQuestion: vi.fn(),
  submitAnswer: vi.fn(),
  addQuestionToMistakes: vi.fn(),
  listPracticeFavorites: vi.fn(),
  addPracticeFavorite: vi.fn(),
  removePracticeFavorite: vi.fn(),
}))

vi.mock('@/api/modules/practice', () => api)
vi.mock('@/api/modules/mistakes', () => ({ removeMistake: vi.fn() }))

import { usePracticeStore } from '@/stores/practice'
import { removeMistake } from '@/api/modules/mistakes'

type Deferred<T> = {
  promise: Promise<T>
  resolve: (value: T) => void
  reject: (reason: unknown) => void
}

function defer<T>(): Deferred<T> {
  let resolve!: (value: T) => void
  let reject!: (reason: unknown) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

function moduleListResponse(): PracticeModuleListResponse {
  return {
    directions: [{ id: 1, code: 'backend', name: '后端', active: true }],
    categories: [{ directionId: 1, code: 'java', name: 'Java', active: true }],
    list: [
      {
        id: 7,
        categoryCode: 'java',
        categoryName: 'Java',
        name: 'Java 基础',
        description: '基础语法与集合',
        questionTypes: ['SINGLE'],
        totalQuestionCount: 20,
        doneQuestionCount: 5,
        progressPercent: 25,
        ctaText: '继续练习',
        ctaType: 'CONTINUE',
      },
    ],
    mistakeEntry: { enabled: true, mistakeCount: 3, buttonText: '进入错题重练' },
  }
}

function questionDetail(id: number, favorited = false): QuestionDetail {
  return {
    id,
    moduleId: '7',
    type: 'SINGLE',
    stem: `题目 ${id}`,
    options: [
      { key: 'A', text: '选项 A' },
      { key: 'B', text: '选项 B' },
    ],
    favorited,
  }
}

function submitResponse(attemptId?: string): SubmitAnswerResponse {
  return {
    correct: true,
    correctAnswers: ['A'],
    analysis: '解析',
    tags: [],
    attemptId,
  }
}

function favoriteItem(questionId: number): PracticeFavoriteItem {
  return {
    questionId,
    moduleId: 7,
    type: 1,
    difficulty: 2,
    stem: `题目 ${questionId}`,
    available: true,
  }
}

function favoritePage(questionIds: number[], page = 1) {
  return {
    list: questionIds.map(favoriteItem),
    page,
    size: 10,
    total: questionIds.length,
  }
}

function submittedBody(callIndex: number): SubmitAnswerRequest {
  return api.submitAnswer.mock.calls[callIndex][1] as SubmitAnswerRequest
}

describe('practice store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
  })

  describe('初始状态', () => {
    it('没有题目、收藏与错题入口', () => {
      const store = usePracticeStore()
      expect(store.modules).toEqual([])
      expect(store.currentQuestion).toBeNull()
      expect(store.submitResult).toBeNull()
      expect(store.mistakeEntry).toEqual({ enabled: false, mistakeCount: 0, buttonText: '暂无错题' })
      expect(store.favorites).toEqual([])
      expect(store.favoriteCount).toBe(0)
      expect(store.loading).toBe(false)
      expect(store.error).toBe('')
    })
  })

  describe('fetchModules', () => {
    it('把接口列表映射为页面模块，并保留方向、分类与错题入口', async () => {
      api.listPracticeModules.mockResolvedValue(moduleListResponse())
      const store = usePracticeStore()
      await store.fetchModules('java')

      expect(api.listPracticeModules).toHaveBeenCalledWith('java')
      expect(store.modules).toEqual([
        {
          id: '7',
          name: 'Java 基础',
          total: 20,
          done: 5,
          categoryCode: 'java',
          categoryName: 'Java',
          description: '基础语法与集合',
          questionTypes: ['SINGLE'],
          progressPercent: 25,
          ctaText: '继续练习',
          ctaType: 'CONTINUE',
        },
      ])
      expect(store.directions).toHaveLength(1)
      expect(store.categories).toHaveLength(1)
      expect(store.mistakeEntry.mistakeCount).toBe(3)
      expect(store.loading).toBe(false)
      expect(store.error).toBe('')
    })

    it('失败时写入错误文案并结束加载', async () => {
      api.listPracticeModules.mockRejectedValue(new Error('获取题库失败'))
      const store = usePracticeStore()
      await store.fetchModules()

      expect(store.error).toBe('获取题库失败')
      expect(store.loading).toBe(false)
      expect(store.modules).toEqual([])
    })
  })

  describe('题目切换', () => {
    it('取下一题时清空上一次作答结果并同步收藏状态', async () => {
      const store = usePracticeStore()
      store.submitResult = submitResponse()
      api.getNextQuestion.mockResolvedValue(questionDetail(101, true))

      await store.fetchNextQuestion('7')

      expect(api.getNextQuestion).toHaveBeenCalledWith('7', 'normal')
      expect(store.currentQuestion?.id).toBe(101)
      expect(store.submitResult).toBeNull()
      expect(store.isFavorited(101)).toBe(true)
    })

    it('取上一题按传入模式请求', async () => {
      api.getPrevQuestion.mockResolvedValue(questionDetail(102))
      const store = usePracticeStore()
      await store.fetchPrevQuestion('7', 'mistake')

      expect(api.getPrevQuestion).toHaveBeenCalledWith('7', 'mistake')
      expect(store.currentQuestion?.id).toBe(102)
    })

    it('取题失败时保留错误文案并结束加载', async () => {
      api.getNextQuestion.mockRejectedValue(new Error('获取题目失败'))
      const store = usePracticeStore()
      await store.fetchNextQuestion('7')

      expect(store.error).toBe('获取题目失败')
      expect(store.loading).toBe(false)
    })
  })

  describe('submitCurrentAnswer', () => {
    it('没有当前题目时不发请求', async () => {
      const store = usePracticeStore()
      const result = await store.submitCurrentAnswer(['A'])

      expect(result).toBeNull()
      expect(api.submitAnswer).not.toHaveBeenCalled()
    })

    it('同一题重复提交沿用同一个 attemptId', async () => {
      api.submitAnswer.mockResolvedValue(submitResponse())
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      await store.submitCurrentAnswer(['A'], { timeCostMs: 1200 })
      await store.submitCurrentAnswer(['B'], { timeCostMs: 1500 })

      const first = submittedBody(0)
      const second = submittedBody(1)
      expect(first.attemptId).toBeTruthy()
      expect(second.attemptId).toBe(first.attemptId)
      expect(first.answers).toEqual(['A'])
      expect(first.timeCostMs).toBe(1200)
      expect(second.answers).toEqual(['B'])
    })

    it('换题后生成新的 attemptId', async () => {
      api.submitAnswer.mockResolvedValue(submitResponse())
      const store = usePracticeStore()

      store.setCurrentQuestion(questionDetail(101))
      await store.submitCurrentAnswer(['A'])
      store.setCurrentQuestion(questionDetail(102))
      await store.submitCurrentAnswer(['A'])

      expect(submittedBody(1).attemptId).not.toBe(submittedBody(0).attemptId)
    })

    it('resetAttemptIds 后同一题也生成新标识', async () => {
      api.submitAnswer.mockResolvedValue(submitResponse())
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      await store.submitCurrentAnswer(['A'])
      const before = submittedBody(0).attemptId
      store.resetAttemptIds()
      await store.submitCurrentAnswer(['A'])

      expect(submittedBody(1).attemptId).not.toBe(before)
    })

    it('作答期间切题，丢弃过期响应', async () => {
      const pending = defer<SubmitAnswerResponse>()
      api.submitAnswer.mockReturnValue(pending.promise)
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      const submitting = store.submitCurrentAnswer(['A'])
      store.setCurrentQuestion(questionDetail(102))
      pending.resolve(submitResponse())
      const result = await submitting

      expect(result).toBeNull()
      expect(store.submitResult).toBeNull()
      expect(store.loading).toBe(false)
    })

    it('响应携带的 attemptId 与本轮不一致时丢弃', async () => {
      api.submitAnswer.mockResolvedValue(submitResponse('att-other'))
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      const result = await store.submitCurrentAnswer(['A'])

      expect(result).toBeNull()
      expect(store.submitResult).toBeNull()
    })

    it('提交失败时返回 null 并保留错误文案', async () => {
      api.submitAnswer.mockRejectedValue(new Error('提交答案失败'))
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      const result = await store.submitCurrentAnswer(['A'])

      expect(result).toBeNull()
      expect(store.error).toBe('提交答案失败')
      expect(store.loading).toBe(false)
    })

    it('clearSubmitResult 清空判题结果', async () => {
      api.submitAnswer.mockResolvedValue(submitResponse())
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))
      await store.submitCurrentAnswer(['A'])

      store.clearSubmitResult()

      expect(store.submitResult).toBeNull()
    })
  })

  describe('错题入口', () => {
    it('加入错题本后按返回数量更新入口文案', async () => {
      api.addQuestionToMistakes.mockResolvedValue({ added: true, mistakeCount: 2 })
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      await store.addCurrentQuestionToMistakes()

      expect(api.addQuestionToMistakes).toHaveBeenCalledWith(101)
      expect(store.mistakeEntry).toEqual({ enabled: true, mistakeCount: 2, buttonText: '进入错题重练' })
    })

    it('错题数为 0 时入口显示暂无错题', async () => {
      api.addQuestionToMistakes.mockResolvedValue({ added: true, mistakeCount: 0 })
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      await store.addCurrentQuestionToMistakes()

      expect(store.mistakeEntry).toEqual({ enabled: false, mistakeCount: 0, buttonText: '暂无错题' })
    })

    it('移出错题本走错题接口并更新数量', async () => {
      vi.mocked(removeMistake).mockResolvedValue({ removed: true, mistakeCount: 1 })
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      await store.removeCurrentQuestionFromMistakes()

      expect(removeMistake).toHaveBeenCalledWith(101)
      expect(store.mistakeEntry.mistakeCount).toBe(1)
    })

    it('没有当前题目时不做任何请求', async () => {
      const store = usePracticeStore()

      expect(await store.addCurrentQuestionToMistakes()).toBeNull()
      expect(await store.removeCurrentQuestionFromMistakes()).toBeNull()
      expect(api.addQuestionToMistakes).not.toHaveBeenCalled()
      expect(removeMistake).not.toHaveBeenCalled()
    })

    it('失败时保留错误文案', async () => {
      api.addQuestionToMistakes.mockRejectedValue(new Error('加入错题本失败'))
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      expect(await store.addCurrentQuestionToMistakes()).toBeNull()
      expect(store.error).toBe('加入错题本失败')
    })
  })

  describe('收藏', () => {
    it('setCurrentQuestion 按题目收藏状态同步本地集合', () => {
      const store = usePracticeStore()

      store.setCurrentQuestion(questionDetail(101, true))
      expect(store.isFavorited(101)).toBe(true)

      store.setCurrentQuestion(questionDetail(102, false))
      expect(store.isFavorited(101)).toBe(true)
      expect(store.isFavorited(102)).toBe(false)
    })

    it('未收藏时调用新增接口并更新数量', async () => {
      api.addPracticeFavorite.mockResolvedValue({ questionId: 101, favorited: true, favoriteCount: 4 })
      const store = usePracticeStore()

      const favorited = await store.toggleFavorite(101)

      expect(api.addPracticeFavorite).toHaveBeenCalledWith(101)
      expect(api.removePracticeFavorite).not.toHaveBeenCalled()
      expect(favorited).toBe(true)
      expect(store.isFavorited(101)).toBe(true)
      expect(store.favoriteCount).toBe(4)
    })

    it('已收藏时调用移除接口并从列表中剔除', async () => {
      api.listPracticeFavorites.mockResolvedValue(favoritePage([101, 102]))
      api.removePracticeFavorite.mockResolvedValue({ questionId: 101, favorited: false, favoriteCount: 1 })
      const store = usePracticeStore()
      await store.fetchFavorites()

      const favorited = await store.toggleFavorite(101)

      expect(api.removePracticeFavorite).toHaveBeenCalledWith(101)
      expect(favorited).toBe(false)
      expect(store.isFavorited(101)).toBe(false)
      expect(store.favorites.map((item) => item.questionId)).toEqual([102])
      expect(store.favoriteCount).toBe(1)
    })

    it('拉取收藏列表时合并到本地集合', async () => {
      api.listPracticeFavorites.mockResolvedValue(favoritePage([201, 202]))
      const store = usePracticeStore()

      await store.fetchFavorites(2, 10, 7)

      expect(api.listPracticeFavorites).toHaveBeenCalledWith(2, 10, 7)
      expect(store.favorites).toHaveLength(2)
      expect(store.isFavorited(201)).toBe(true)
      expect(store.isFavorited(202)).toBe(true)
      expect(store.favoritesLoading).toBe(false)
    })

    it('较早的请求晚返回时不覆盖较新的结果', async () => {
      const first = defer<ReturnType<typeof favoritePage>>()
      const second = defer<ReturnType<typeof favoritePage>>()
      api.listPracticeFavorites.mockReturnValueOnce(first.promise).mockReturnValueOnce(second.promise)
      const store = usePracticeStore()

      const firstCall = store.fetchFavorites(1, 10)
      const secondCall = store.fetchFavorites(2, 10)
      second.resolve(favoritePage([202], 2))
      await secondCall
      first.resolve(favoritePage([101], 1))
      await firstCall

      expect(store.favorites.map((item) => item.questionId)).toEqual([202])
      expect(store.isFavorited(101)).toBe(false)
      expect(store.favoritesLoading).toBe(false)
    })

    it('拉取失败时写入错误文案', async () => {
      api.listPracticeFavorites.mockRejectedValue(new Error('获取收藏列表失败'))
      const store = usePracticeStore()

      await store.fetchFavorites()

      expect(store.favoritesError).toBe('获取收藏列表失败')
      expect(store.favoritesLoading).toBe(false)
    })
  })

  describe('题目加载代次与收藏去重（FE-03/04）', () => {
    it('切题后旧的下一题响应不会覆盖当前题目', async () => {
      const pending = defer<QuestionDetail>()
      api.getNextQuestion.mockReturnValue(pending.promise)
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      const loading = store.fetchNextQuestion('7')
      store.setCurrentQuestion(questionDetail(202))
      pending.resolve(questionDetail(303))
      await loading

      expect(store.currentQuestion?.id).toBe(202)
      expect(store.loading).toBe(false)
    })

    it('通过 setCurrentQuestion 切题后，迟到的上一题响应被丢弃', async () => {
      const pending = defer<QuestionDetail>()
      api.getPrevQuestion.mockReturnValue(pending.promise)
      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))

      const loading = store.fetchPrevQuestion('7')
      store.setCurrentQuestion(questionDetail(202))
      pending.resolve(questionDetail(303))
      await loading

      expect(store.currentQuestion?.id).toBe(202)
    })

    it('收藏请求进行中忽略重复点击，只发一次请求', async () => {
      const pending = defer<{ questionId: number; favorited: boolean; favoriteCount: number }>()
      api.addPracticeFavorite.mockReturnValue(pending.promise)
      const store = usePracticeStore()

      const first = store.toggleFavorite(101)
      const second = store.toggleFavorite(101)
      pending.resolve({ questionId: 101, favorited: true, favoriteCount: 1 })
      const [firstResult, secondResult] = await Promise.all([first, second])

      expect(api.addPracticeFavorite).toHaveBeenCalledTimes(1)
      expect(firstResult).toBe(true)
      expect(secondResult).toBe(true)
      expect(store.isFavorited(101)).toBe(true)
    })

    it('收藏失败时状态保持原值，可调用 setFavoriteState 回滚', async () => {
      api.addPracticeFavorite.mockRejectedValue(new Error('收藏失败'))
      const store = usePracticeStore()

      await expect(store.toggleFavorite(101)).rejects.toThrow('收藏失败')
      expect(store.isFavorited(101)).toBe(false)

      store.setFavoriteState(101, true)
      expect(store.isFavorited(101)).toBe(true)
      store.setFavoriteState(101, false)
      expect(store.isFavorited(101)).toBe(false)
    })
  })

  describe('resetUserState', () => {
    it('清空用户态，避免串到下一个账号', async () => {
      api.listPracticeModules.mockResolvedValue(moduleListResponse())
      api.listPracticeFavorites.mockResolvedValue(favoritePage([101]))
      const store = usePracticeStore()
      await store.fetchModules()
      await store.fetchFavorites()
      store.setCurrentQuestion(questionDetail(102, true))
      store.submitResult = submitResponse()

      store.resetUserState()

      expect(store.modules).toEqual([])
      expect(store.directions).toEqual([])
      expect(store.categories).toEqual([])
      expect(store.currentQuestion).toBeNull()
      expect(store.submitResult).toBeNull()
      expect(store.favorites).toEqual([])
      expect(store.favoriteCount).toBe(0)
      expect(store.isFavorited(101)).toBe(false)
      expect(store.isFavorited(102)).toBe(false)
      expect(store.mistakeEntry).toEqual({ enabled: false, mistakeCount: 0, buttonText: '暂无错题' })
      expect(store.error).toBe('')
    })

    it('切账号后仍在途的收藏响应被丢弃', async () => {
      const pending = defer<ReturnType<typeof favoritePage>>()
      api.listPracticeFavorites.mockReturnValue(pending.promise)
      const store = usePracticeStore()

      const loading = store.fetchFavorites()
      store.resetUserState()
      pending.resolve(favoritePage([101]))
      await loading

      expect(store.favorites).toEqual([])
      expect(store.isFavorited(101)).toBe(false)
      expect(store.favoritesLoading).toBe(false)
    })

    it('R06：切账号后在途的下一题/展开模块/提交/收藏/错题请求都不会回填新账号', async () => {
      const pendingQuestion = defer<QuestionDetail>()
      const pendingModules = defer<PracticeModuleListResponse>()
      const pendingSubmit = defer<SubmitAnswerResponse>()
      const pendingFavorite = defer<{ questionId: number; favorited: boolean; favoriteCount: number }>()
      const pendingMistake = defer<{ added: boolean; mistakeCount: number }>()
      api.getNextQuestion.mockReturnValue(pendingQuestion.promise)
      api.listPracticeModules.mockReturnValue(pendingModules.promise)
      api.addPracticeFavorite.mockReturnValue(pendingFavorite.promise)
      api.addQuestionToMistakes.mockReturnValue(pendingMistake.promise)
      api.submitAnswer.mockReturnValue(pendingSubmit.promise)

      const store = usePracticeStore()
      store.setCurrentQuestion(questionDetail(101))
      const questionLoading = store.fetchNextQuestion('7')
      const modulesLoading = store.fetchModules()
      const submitting = store.submitCurrentAnswer(['A'])
      const favoriting = store.toggleFavorite(101)
      const addingMistake = store.addCurrentQuestionToMistakes()

      store.resetUserState()
      pendingQuestion.resolve(questionDetail(102))
      pendingModules.resolve(moduleListResponse())
      pendingSubmit.resolve(submitResponse())
      pendingFavorite.resolve({ questionId: 101, favorited: true, favoriteCount: 9 })
      pendingMistake.resolve({ added: true, mistakeCount: 9 })
      const [questionResult, , favoriteResult, mistakeResult] = await Promise.all([
        questionLoading,
        modulesLoading,
        favoriting,
        addingMistake,
        submitting,
      ])

      expect(questionResult).toBeUndefined()
      expect(favoriteResult).toBe(true)
      expect(mistakeResult).toBeNull()
      expect(store.currentQuestion).toBeNull()
      expect(store.modules).toEqual([])
      expect(store.submitResult).toBeNull()
      expect(store.isFavorited(101)).toBe(false)
      expect(store.favoriteCount).toBe(0)
      expect(store.mistakeEntry).toEqual({ enabled: false, mistakeCount: 0, buttonText: '暂无错题' })
      expect(store.loading).toBe(false)
    })
  })
})
