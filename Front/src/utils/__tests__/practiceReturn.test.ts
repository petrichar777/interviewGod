import { describe, expect, it } from 'vitest'
import { practiceReturn } from '@/utils/practiceReturn'

describe('practiceReturn（FE-06）', () => {
  it('保留筛选、分页与收藏页参数，丢弃题目定位与其他临时参数', () => {
    expect(
      practiceReturn({
        keyword: 'java',
        moduleId: '2',
        difficulty: '1',
        pointId: '3',
        page: '4',
        favoritePage: '2',
        questionId: '99',
        mode: 'normal',
      }),
    ).toEqual({
      path: '/app/practice',
      query: {
        keyword: 'java',
        moduleId: '2',
        difficulty: '1',
        pointId: '3',
        page: '4',
        favoritePage: '2',
      },
    })
  })

  it('丢弃非法页码与空关键词，返回干净的题库入口', () => {
    expect(practiceReturn({ keyword: '', page: '0', moduleId: 'abc', questionId: '1' })).toEqual({
      path: '/app/practice',
      query: {},
    })
  })
})
