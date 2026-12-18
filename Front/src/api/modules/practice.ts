import { apiClient, unwrap } from '@/api/client'

export type PracticeModule = {
  id: string
  name: string
  total: number
  done: number
  categoryCode?: string
  categoryName?: string
  description?: string
  questionTypes?: string[]
  progressPercent?: number
  ctaText?: string
  ctaType?: 'START' | 'CONTINUE' | 'RESTART'
}

export type PracticeDirectionItem = {
  id: number
  code: string
  name: string
  active: boolean
}

export type PracticeCategoryItem = {
  directionId: number | null
  code: string
  name: string
  active: boolean
}

export type PracticeModuleListItem = {
  id: number
  categoryCode: string
  categoryName: string
  name: string
  description: string
  questionTypes: string[]
  totalQuestionCount: number
  doneQuestionCount: number
  progressPercent: number
  ctaText: string
  ctaType: 'START' | 'CONTINUE' | 'RESTART'
}

export type PracticeMistakeEntry = {
  enabled: boolean
  mistakeCount: number
  buttonText: string
}

export type PracticeModuleListResponse = {
  directions: PracticeDirectionItem[]
  categories: PracticeCategoryItem[]
  list: PracticeModuleListItem[]
  mistakeEntry: PracticeMistakeEntry
}

export type QuestionOption = {
  key: string
  text: string
}

/** 知识点（12-A）：题目与错题共用结构化知识点 */
export type PracticePoint = {
  id: number
  name: string
}

export type QuestionDetail = {
  id: number
  moduleId: string
  type: 'SINGLE' | 'MULTI' | 'JUDGE'
  mode?: 'normal' | 'mistake'
  moduleName?: string
  typeText?: string
  difficulty?: number
  difficultyText?: string
  stem: string
  options: QuestionOption[]
  progressCurrent?: number
  progressTotal?: number
  progressPercent?: number
  hasPrev?: boolean
  hasNext?: boolean
  favorited?: boolean
  points?: PracticePoint[]
}

export type SubmitAnswerRequest = {
  answers: string[]
  mode?: 'normal' | 'mistake'
  timeCostMs?: number
  /** 11-B 提交标识：同一次提交沿用，复练生成新值 */
  attemptId?: string
}

export type SubmitAnswerResponse = {
  correct: boolean
  correctAnswers: string[]
  analysis?: string
  explanations?: string[]
  tags: string[]
  autoAddedToMistakes?: boolean
  autoRemovedFromMistakes?: boolean
  hasNext?: boolean
  finished?: boolean
  attemptId?: string
  /** 判题快照是否可用：false 表示旧版作答记录，正确答案与解析取自当前题目 */
  snapshotAvailable?: boolean
}

/** 按关键词搜索题目（T-16）：能力项没有标签，只能用关键词落到题库检索 */
export type PracticeQuestionHit = {
  id: number
  moduleId?: number | null
  stem?: string | null
  difficulty?: number | null
  matchedKeyword?: string | null
}

export function searchPracticeQuestions(keyword: string) {
  return unwrap<PracticeQuestionHit[]>(
    apiClient.get('/api/practice/questions/search', { params: { keyword } }),
  )
}

export function listPracticeModules(category: PracticeCategoryItem['code'] = 'all') {
  return unwrap<PracticeModuleListResponse>(apiClient.get('/api/practice/modules', { params: { category } }))
}

type PracticeNextQuestionResponse = {
  questionId: number
  moduleId: number
  moduleName: string
  mode: 'normal' | 'mistake'
  type: number
  typeText: string
  difficulty: number
  difficultyText: string
  stem: string
  options: QuestionOption[]
  progressCurrent: number
  progressTotal: number
  progressPercent: number
  hasPrev: boolean
  hasNext: boolean
  favorited?: boolean
  points?: PracticePoint[]
}

export type AddMistakeResponse = {
  added: boolean
  mistakeCount: number
}

/** 可答题目列表项（12-B）：知识点与收藏状态批量返回 */
export type PracticeQuestionListItem = {
  id: number
  moduleId: number | null
  moduleName?: string | null
  type: number | null
  typeText?: string | null
  difficulty: number | null
  difficultyText?: string | null
  stem: string
  tags: string[]
  points: PracticePoint[]
  favorited: boolean
}

export type PracticeQuestionPage = {
  list: PracticeQuestionListItem[]
  page: number
  size: number
  total: number
}

export type PracticeQuestionQuery = {
  keyword?: string
  moduleId?: number
  difficulty?: number
  pointId?: number
  page?: number
  size?: number
}

/** 收藏列表项（12-C）：题目下架后 available=false，不再提供开练入口 */
export type PracticeFavoriteItem = {
  questionId: number
  moduleId: number | null
  moduleName?: string | null
  type: number | null
  typeText?: string | null
  difficulty: number | null
  difficultyText?: string | null
  stem: string
  available: boolean
  favoritedAt?: string | null
}

export type PracticeFavoritePage = {
  list: PracticeFavoriteItem[]
  page: number
  size: number
  total: number
}

export type PracticeFavoriteResponse = {
  questionId: number
  favorited: boolean
  favoriteCount: number
}

/** 作答历史（12-E）：旧记录没有用时，timeCostMs 为 null */
export type PracticeHistoryItem = {
  recordId: number | null
  answers: string[]
  correct: boolean
  timeCostMs: number | null
  answeredAt?: string | null
}

export type PracticeHistoryPage = {
  questionId: number
  list: PracticeHistoryItem[]
  page: number
  size: number
  total: number
}

function mapQuestionType(type: number): QuestionDetail['type'] {
  if (type === 2) {
    return 'MULTI'
  }
  if (type === 3) {
    return 'JUDGE'
  }
  return 'SINGLE'
}

function mapPracticeQuestionResponse(data: PracticeNextQuestionResponse): QuestionDetail {
  return {
    id: data.questionId,
    moduleId: String(data.moduleId),
    moduleName: data.moduleName,
    mode: data.mode,
    type: mapQuestionType(data.type),
    typeText: data.typeText,
    difficulty: data.difficulty,
    difficultyText: data.difficultyText,
    stem: data.stem,
    options: data.options,
    progressCurrent: data.progressCurrent,
    progressTotal: data.progressTotal,
    progressPercent: data.progressPercent,
    hasPrev: data.hasPrev,
    hasNext: data.hasNext,
    favorited: data.favorited ?? false,
    points: data.points ?? [],
  }
}

export async function getNextQuestion(moduleId: string | number, mode: 'normal' | 'mistake' = 'normal') {
  const data = await unwrap<PracticeNextQuestionResponse>(apiClient.get(`/api/practice/modules/${moduleId}/next`, { params: { mode } }))
  return mapPracticeQuestionResponse(data)
}

export async function getPracticeQuestion(moduleId: string | number, questionId: string | number) {
  const data = await unwrap<PracticeNextQuestionResponse>(apiClient.get(`/api/practice/modules/${moduleId}/questions/${questionId}`))
  return mapPracticeQuestionResponse(data)
}

export async function getPrevQuestion(moduleId: string | number, mode: 'normal' | 'mistake' = 'normal') {
  const data = await unwrap<PracticeNextQuestionResponse>(apiClient.get(`/api/practice/modules/${moduleId}/prev`, { params: { mode } }))
  return mapPracticeQuestionResponse(data)
}

export function submitAnswer(questionId: number, body: SubmitAnswerRequest) {
  return unwrap<SubmitAnswerResponse>(apiClient.post(`/api/practice/questions/${questionId}/submit`, body))
}

export function addQuestionToMistakes(questionId: number) {
  return unwrap<AddMistakeResponse>(apiClient.post(`/api/practice/questions/${questionId}/mistake`))
}

/** 可答题目分页组合查询（12-B） */
export function listPracticeQuestions(query: PracticeQuestionQuery) {
  return unwrap<PracticeQuestionPage>(apiClient.get('/api/practice/questions', { params: query }))
}

/** 知识点筛选字典（12-A） */
export function listPracticeKnowledgePoints(moduleId?: number) {
  return unwrap<PracticePoint[]>(
    apiClient.get('/api/practice/knowledge-points', { params: { moduleId } }),
  )
}

/** 本人收藏分页（12-C） */
export function listPracticeFavorites(page: number, size: number, moduleId?: number) {
  return unwrap<PracticeFavoritePage>(
    apiClient.get('/api/practice/favorites', { params: { page, size, moduleId } }),
  )
}

export function addPracticeFavorite(questionId: number) {
  return unwrap<PracticeFavoriteResponse>(apiClient.put(`/api/practice/favorites/${questionId}`))
}

export function removePracticeFavorite(questionId: number) {
  return unwrap<PracticeFavoriteResponse>(apiClient.delete(`/api/practice/favorites/${questionId}`))
}

/** 本人某题的作答历史（12-E） */
export function getPracticeQuestionHistory(questionId: number, page = 1, size = 10) {
  return unwrap<PracticeHistoryPage>(
    apiClient.get(`/api/practice/questions/${questionId}/history`, { params: { page, size } }),
  )
}
