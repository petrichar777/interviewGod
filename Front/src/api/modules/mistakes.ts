import { apiClient, unwrap } from '@/api/client'
import type { PageData } from '@/api/types'

export type MistakeStudyReasonCode =
  | 'KNOWLEDGE_GAP'
  | 'UNDERSTANDING'
  | 'MEMORY'
  | 'CARELESS'
  | 'OTHER'

export type MistakeMastery = 0 | 1 | 2

export type MistakeItem = {
  questionId: number
  moduleId: number
  moduleName: string
  type: number
  difficulty: number
  stem: string
  lastWrongAt?: string
  /** 12-A 知识点；无关系时为空，回退展示 tags */
  points?: string[]
  /** 12-D 学习档案 */
  reasonCode?: MistakeStudyReasonCode | null
  note?: string | null
  starred?: boolean
  mastery?: MistakeMastery
}

export type MistakeRandomRequest = {
  count?: number
  moduleId?: number
}

export type MistakeRandomResponse = {
  questionIds: number[]
}

export type MistakeStats = {
  todayResolved: number
  consecutiveReviewDays: number
  weeklyResolved: number
  totalMistakes: number
}

export type MistakeModuleStats = {
  moduleId: number
  moduleName: string
  mistakeCount: number
  totalAttempts: number
  correctAttempts: number
  correctRate: number
}

export type MistakeRemoveResponse = {
  removed: boolean
  mistakeCount: number
}

export type MistakeDetailOption = {
  key: string
  text: string
}

export type MistakeDetail = {
  favorited?: boolean
  questionId: number
  moduleId: number
  moduleName: string
  type: number
  difficulty: number
  stem: string
  options: MistakeDetailOption[]
  correctAnswers: string[]
  explanations: string[]
  tags: string[]
  lastWrongAt?: string
  lastWrongAnswers: string[]
  points?: string[]
  reasonCode?: MistakeStudyReasonCode | null
  note?: string | null
  starred?: boolean
  mastery?: MistakeMastery
  studyUpdatedAt?: string | null
}

/** 错题学习档案更新（12-D）：只传需要修改的字段 */
export type MistakeStudyPayload = {
  reasonCode?: MistakeStudyReasonCode | ''
  note?: string
  starred?: 0 | 1
  mastery?: MistakeMastery
}

export type MistakeStudyResponse = {
  questionId: number
  reasonCode?: MistakeStudyReasonCode | null
  reasonText?: string | null
  note?: string | null
  starred: boolean
  mastery: MistakeMastery
  masteryText?: string | null
  updatedAt?: string | null
  reasonOptions?: { code: MistakeStudyReasonCode; name: string }[]
}

export type MistakeListFilter = {
  moduleId?: number
  sortBy?: string
  reasonCode?: string
  starred?: 0 | 1
  mastery?: MistakeMastery
}

export function listMistakes(page: number, size: number, filter: MistakeListFilter = {}) {
  return unwrap<PageData<MistakeItem>>(
    apiClient.get('/api/mistakes', {
      params: {
        page,
        size,
        moduleId: filter.moduleId,
        sortBy: filter.sortBy,
        reasonCode: filter.reasonCode,
        starred: filter.starred,
        mastery: filter.mastery,
      },
    }),
  )
}

export function randomMistakes(body?: MistakeRandomRequest) {
  return unwrap<MistakeRandomResponse>(apiClient.post('/api/mistakes/random', body ?? {}))
}

export function removeMistake(questionId: number) {
  return unwrap<MistakeRemoveResponse>(apiClient.delete(`/api/mistakes/questions/${questionId}`))
}

export function getMistakeStats() {
  return unwrap<MistakeStats>(apiClient.get('/api/mistakes/stats'))
}

export function getMistakeModuleStats(limit?: number) {
  return unwrap<MistakeModuleStats[]>(apiClient.get('/api/mistakes/module-stats', { params: { limit } }))
}

export function getMistakeDetail(questionId: number) {
  return unwrap<MistakeDetail>(apiClient.get(`/api/mistakes/questions/${questionId}`))
}

/** 读取学习档案（12-D / B05）：不要求题目仍在活动错题集合中 */
export function getMistakeStudy(questionId: number) {
  return unwrap<MistakeStudyResponse>(apiClient.get(`/api/mistakes/questions/${questionId}/study`))
}

/** 更新学习档案；不传 payload 等价于读取当前档案 */
export function updateMistakeStudy(questionId: number, payload?: MistakeStudyPayload) {
  return unwrap<MistakeStudyResponse>(
    apiClient.patch(`/api/mistakes/questions/${questionId}/study`, payload ?? {}),
  )
}
