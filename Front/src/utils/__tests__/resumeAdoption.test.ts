import { describe, expect, it } from 'vitest'
import {
  adoptionStorageKey,
  buildResumeSections,
  diffNumbers,
  mergeResumeText,
  parseStoredAdoptions,
  pendingTaskStorageKey,
  resolveApplicableSections,
  sectionKey,
} from '@/utils/resumeAdoption'

type Advice = Parameters<typeof buildResumeSections>[1][number]

function sections(source: string, advices: Advice[], drafts: Record<string, string | undefined> = {}) {
  return buildResumeSections(source, advices, drafts)
}

describe('resumeAdoption · 逐段合并', () => {
  const source = ['教育经历', '项目甲', '项目乙'].join('\n')

  it('零采纳时完整保留原稿', () => {
    const models = sections(source, [
      { sectionName: '教育经历', originalText: '教育经历', rewrittenText: '教育经历（优化）' },
      { sectionName: '项目', originalText: '项目甲', rewrittenText: '优化甲' },
    ])
    expect(mergeResumeText(source, models, {})).toBe(source)
  })

  it('未覆盖的段落不会丢失', () => {
    const models = sections(source, [
      { sectionName: '项目', originalText: '项目甲', rewrittenText: '优化甲' },
    ])
    expect(models).toHaveLength(1)
    const key = models[0].key
    expect(mergeResumeText(source, models, { [key]: 'adopted' })).toBe(
      ['教育经历', '优化甲', '项目乙'].join('\n'),
    )
  })

  it('全部采纳只替换可定位改写，suggestion 不覆盖原文', () => {
    const models = sections(source, [
      { sectionName: '教育经历', originalText: '教育经历', rewrittenText: undefined, suggestion: '加粗标题' },
      { sectionName: '项目', originalText: '项目甲', rewrittenText: '优化甲', suggestion: '补充数据' },
      { sectionName: '项目', originalText: '项目乙', rewrittenText: undefined, suggestion: '请补充量化结果' },
    ])
    expect(models[0].rewrittenText).toBe('')
    expect(models[0].replaceable).toBe(false)
    expect(models[2].replaceable).toBe(false)
    const adoptions = Object.fromEntries(models.map((item) => [item.key, 'adopted' as const]))
    expect(mergeResumeText(source, models, adoptions)).toBe(
      ['教育经历', '优化甲', '项目乙'].join('\n'),
    )
  })

  it('同名段落按段键隔离，草稿不会串到另一段', () => {
    const models = sections(source, [
      { sectionName: '项目', originalText: '项目甲', rewrittenText: '优化甲' },
      { sectionName: '项目', originalText: '项目乙', rewrittenText: '优化乙' },
    ])
    expect(models[0].key).not.toBe(models[1].key)
    const merged = mergeResumeText(source, models, {
      [models[0].key]: 'adopted',
      [models[1].key]: 'ignored',
    })
    expect(merged).toBe(['教育经历', '优化甲', '项目乙'].join('\n'))
  })

  it('同名段落使用各自草稿，不按段名共享', () => {
    const models = sections(source, [
      { sectionName: '项目', originalText: '项目甲', rewrittenText: '优化甲' },
      { sectionName: '项目', originalText: '项目乙', rewrittenText: '优化乙' },
    ])
    const drafts = {
      [models[0].key]: '手改甲',
      [models[1].key]: '手改乙',
    }
    const rebuilt = sections(
      source,
      [
        { sectionName: '项目', originalText: '项目甲', rewrittenText: '优化甲' },
        { sectionName: '项目', originalText: '项目乙', rewrittenText: '优化乙' },
      ],
      drafts,
    )
    const adoptions = Object.fromEntries(rebuilt.map((item) => [item.key, 'adopted' as const]))
    expect(mergeResumeText(source, rebuilt, adoptions)).toBe(
      ['教育经历', '手改甲', '手改乙'].join('\n'),
    )
  })

  it('原文重复出现时无法唯一定位，不替换', () => {
    const duplicate = ['项目', '项目', '其他'].join('\n')
    const models = sections(duplicate, [
      { sectionName: '项目', originalText: '项目', rewrittenText: '优化项目' },
    ])
    expect(models[0].locatable).toBe(false)
    expect(models[0].replaceable).toBe(false)
    expect(mergeResumeText(duplicate, models, { [models[0].key]: 'adopted' })).toBe(duplicate)
  })

  it('重叠区间显式标记冲突，最终合并与可应用统计一致', () => {
    const text = '项目甲\n项目乙'
    const models = sections(text, [
      { sectionName: 'A', originalText: '项目甲', rewrittenText: '优化甲' },
      { sectionName: 'B', originalText: '项目甲\n项目乙', rewrittenText: '优化全部' },
    ])
    expect(models[0].conflictKeys).toContain(models[1].key)
    expect(models[1].conflictKeys).toContain(models[0].key)
    const adoptions = Object.fromEntries(models.map((item) => [item.key, 'adopted' as const]))
    const merged = mergeResumeText(text, models, adoptions)
    const applicable = resolveApplicableSections(models, adoptions)
    expect(merged).toBe('优化全部')
    expect(applicable).toHaveLength(1)
    expect(applicable[0].section.key).toBe(models[1].key)
  })

  it('ABC/CDE 重叠采纳只应用一段且冲突可见', () => {
    const text = 'ABCDE'
    const models = sections(text, [
      { sectionName: 'A', originalText: 'ABC', rewrittenText: 'X' },
      { sectionName: 'B', originalText: 'CDE', rewrittenText: 'Y' },
    ])
    expect(models[0].conflictKeys).toEqual([models[1].key])
    expect(models[1].conflictKeys).toEqual([models[0].key])
    const adoptions = Object.fromEntries(models.map((item) => [item.key, 'adopted' as const]))
    expect(resolveApplicableSections(models, adoptions)).toHaveLength(1)
    expect(mergeResumeText(text, models, adoptions)).toBe('XDE')
  })

  it('重叠且起点更靠后的段落不会覆盖已应用区间', () => {
    const text = '前段项目甲后段项目乙'
    const models = sections(text, [
      { sectionName: 'A', originalText: '项目甲', rewrittenText: '优化甲' },
      { sectionName: 'B', originalText: '甲后段项目', rewrittenText: '优化重叠' },
    ])
    expect(models[0].conflictKeys).toContain(models[1].key)
    const adoptions = Object.fromEntries(models.map((item) => [item.key, 'adopted' as const]))
    expect(mergeResumeText(text, models, adoptions)).toBe('前段优化甲后段项目乙')
    expect(resolveApplicableSections(models, adoptions)).toHaveLength(1)
  })

  it('摘要不是原文，不能参与定位和替换', () => {
    const models = sections(source, [
      { sectionName: '项目', originalText: undefined, originalSummary: '项目甲', rewrittenText: '优化甲' },
    ])
    expect(models[0].locatable).toBe(false)
    expect(mergeResumeText(source, models, { [models[0].key]: 'adopted' })).toBe(source)
  })

  it('特殊替换字符按字面写入，不被当成替换模式', () => {
    const text = '负责 $& 项目'
    const models = sections(text, [
      { sectionName: '项目', originalText: '负责 $& 项目', rewrittenText: '负责 $& $1 $$ 项目' },
    ])
    expect(mergeResumeText(text, models, { [models[0].key]: 'adopted' })).toBe('负责 $& $1 $$ 项目')
  })

  it('草稿被清空后即使采纳也不替换', () => {
    const models = sections(source, [
      { sectionName: '项目', originalText: '项目甲', rewrittenText: '优化甲' },
    ])
    const rebuilt = sections(
      source,
      [{ sectionName: '项目', originalText: '项目甲', rewrittenText: '优化甲' }],
      { [models[0].key]: '   ' },
    )
    expect(rebuilt[0].replaceable).toBe(false)
    expect(mergeResumeText(source, rebuilt, { [rebuilt[0].key]: 'adopted' })).toBe(source)
  })

  it('没有原稿时不伪造合并稿', () => {
    const models = sections('', [
      { sectionName: '项目', originalText: '项目甲', rewrittenText: '优化甲' },
    ])
    expect(mergeResumeText('', models, { [models[0].key]: 'adopted' })).toBe('')
  })

  it('数字差异提示只针对实际改写稿', () => {
    expect(diffNumbers('项目甲', '')).toEqual([])
    expect(diffNumbers('项目甲', '优化 30%')).toEqual(['30'])
  })

  it('段键包含索引与原文指纹', () => {
    expect(sectionKey(0, '项目', '项目甲')).toContain('0:项目:')
    expect(sectionKey(0, '项目', '项目甲')).not.toBe(sectionKey(0, '项目', '项目乙'))
    expect(sectionKey(0, '项目', '项目甲')).not.toBe(sectionKey(1, '项目', '项目甲'))
  })
})

describe('resumeAdoption · 本地状态隔离', () => {
  it('缓存键必须同时具备用户与任务标识', () => {
    expect(adoptionStorageKey(null, 't1')).toBeNull()
    expect(adoptionStorageKey(1, '')).toBeNull()
    expect(adoptionStorageKey(1, 't1')).toContain('1')
    expect(adoptionStorageKey(1, 't1')).not.toBe(adoptionStorageKey(2, 't1'))
    expect(adoptionStorageKey(1, 't1')).not.toBe(adoptionStorageKey(1, 't2'))
    expect(pendingTaskStorageKey(1)).not.toBe(pendingTaskStorageKey(2))
    expect(pendingTaskStorageKey(null)).toBeNull()
  })

  it('损坏或非法缓存不导入', () => {
    expect(parseStoredAdoptions(null)).toEqual({ adoptions: {}, rewrites: {} })
    expect(parseStoredAdoptions('not json')).toEqual({ adoptions: {}, rewrites: {} })
    expect(
      parseStoredAdoptions(
        JSON.stringify({
          adoptions: { a: 'adopted', b: 'invalid', c: 1 },
          rewrites: { a: '改写', b: 2 },
        }),
      ),
    ).toEqual({ adoptions: { a: 'adopted' }, rewrites: { a: '改写' } })
  })
})
