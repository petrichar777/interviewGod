import { describe, expect, it } from 'vitest'
import {
  escapeHtml,
  renderMessageContent,
  splitAssistantMessage,
  stripInterviewMeta,
} from '@/utils/markdown'
import type { InterviewMessage } from '@/api/modules/interview'

describe('escapeHtml', () => {
  it('escapes HTML special characters', () => {
    const result = escapeHtml('<script>alert("XSS")</script>')
    expect(result).not.toContain('<script>')
    expect(result).toContain('&lt;script&gt;')
    expect(result).toContain('&quot;XSS&quot;')
  })

  it('escapes ampersands', () => {
    expect(escapeHtml('A & B')).toContain('&amp;')
  })

  it('escapes single quotes', () => {
    expect(escapeHtml("it's")).toContain('&#39;')
  })

  it('returns plain text unchanged', () => {
    expect(escapeHtml('hello world')).toBe('hello world')
  })
})

describe('renderMessageContent', () => {
  it('escapes user messages regardless of format', () => {
    const msg: InterviewMessage = {
      createdAt: '',
      id: '1',
      role: 'USER',
      content: '<b>hello</b>',
      contentFormat: 'MARKDOWN',
      turnNo: 0,
    }
    const result = renderMessageContent(msg)
    expect(result).not.toContain('<b>')
    expect(result).toContain('&lt;b&gt;')
  })

  it('renders AI message with markdown formatting', () => {
    const msg: InterviewMessage = {
      createdAt: '',
      id: '2',
      role: 'AI',
      content: '# Heading\n\nNormal paragraph with **bold** and `code`.',
      contentFormat: 'MARKDOWN',
      turnNo: 1,
    }
    const result = renderMessageContent(msg)
    expect(result).toContain('<h1>Heading</h1>')
    expect(result).toContain('<strong>bold</strong>')
    expect(result).toContain('<code>code</code>')
    expect(result).toContain('<p>')
  })

  it('renders unordered lists in AI markdown messages', () => {
    const msg: InterviewMessage = {
      createdAt: '',
      id: '3',
      role: 'AI',
      content: '- Item one\n- Item two',
      contentFormat: 'MARKDOWN',
      turnNo: 2,
    }
    const result = renderMessageContent(msg)
    expect(result).toContain('<ul>')
    expect(result).toContain('<li>Item one</li>')
    expect(result).toContain('<li>Item two</li>')
    expect(result).toContain('</ul>')
  })

  it('renders ordered lists in AI markdown messages', () => {
    const msg: InterviewMessage = {
      createdAt: '',
      id: '4',
      role: 'AI',
      content: '1. First\n2. Second',
      contentFormat: 'MARKDOWN',
      turnNo: 3,
    }
    const result = renderMessageContent(msg)
    expect(result).toContain('<ol>')
    expect(result).toContain('<li>First</li>')
    expect(result).toContain('<li>Second</li>')
    expect(result).toContain('</ol>')
  })

  it('escapes AI messages without MARKDOWN format', () => {
    const msg: InterviewMessage = {
      createdAt: '',
      id: '5',
      role: 'AI',
      content: '<script>bad</script>',
      contentFormat: 'PLAIN',
      turnNo: 4,
    }
    const result = renderMessageContent(msg)
    expect(result).toContain('&lt;script&gt;')
  })

  it('handles mixed list types by closing previous list', () => {
    const msg: InterviewMessage = {
      createdAt: '',
      id: '6',
      role: 'AI',
      content: '- ul item\n1. ol item',
      contentFormat: 'MARKDOWN',
      turnNo: 5,
    }
    const result = renderMessageContent(msg)
    expect(result).toContain('<ul>')
    expect(result).toContain('</ul>')
    expect(result).toContain('<ol>')
    expect(result).toContain('</ol>')
  })

  it('handles empty content', () => {
    const msg: InterviewMessage = {
      createdAt: '',
      id: '7',
      role: 'AI',
      content: '',
      contentFormat: 'MARKDOWN',
      turnNo: 6,
    }
    const result = renderMessageContent(msg)
    expect(result).toBe('')
  })

  it('handles inline markdown combinations', () => {
    const msg: InterviewMessage = {
      createdAt: '',
      id: '8',
      role: 'AI',
      content: 'Text with **bold** and *italic* and `code`.',
      contentFormat: 'MARKDOWN',
      turnNo: 7,
    }
    const result = renderMessageContent(msg)
    expect(result).toContain('<strong>bold</strong>')
    expect(result).toContain('<em>italic</em>')
    expect(result).toContain('<code>code</code>')
  })
})

describe('splitAssistantMessage（T-08 点评与问题拆分）', () => {
  it('拆分真实流式协议的中文括号标题', () => {
    const result = splitAssistantMessage('【点评结论】原理清楚。\n【参考答案】补充边界。\n【改进建议】给出指标。\n【下一问】如何避免缓存击穿？')
    expect(result.review).toContain('原理清楚')
    expect(result.review).toContain('给出指标')
    expect(result.question).toBe('如何避免缓存击穿？')
  })
  const full = '### 回答点评\n分片键合理，但没提数据倾斜。\n\n### 下一问\n如果某个分片成为热点你怎么处理？'

  it('优先使用结构化 reviewContent', () => {
    const parts = splitAssistantMessage(full, '分片键合理，但没提数据倾斜。')
    expect(parts.review).toBe('分片键合理，但没提数据倾斜。')
    expect(parts.question).toContain('如果某个分片成为热点你怎么处理？')
    expect(parts.question).not.toContain('分片键合理')
    expect(parts.question).not.toContain('### 回答点评')
  })

  it('历史消息无结构化字段时按标题切分', () => {
    const parts = splitAssistantMessage(full)
    expect(parts.review).toBe('分片键合理，但没提数据倾斜。')
    expect(parts.question).toBe('如果某个分片成为热点你怎么处理？')
  })

  it('结束轮次按「面试总结」切分', () => {
    const parts = splitAssistantMessage('### 回答点评\n整体清晰。\n\n### 面试总结\n本场已结束。')
    expect(parts.review).toBe('整体清晰。')
    expect(parts.question).toContain('本场已结束。')
  })

  it('开场第一问没有点评时整段作为问题', () => {
    const parts = splitAssistantMessage('请先做一个自我介绍。')
    expect(parts.review).toBeNull()
    expect(parts.question).toBe('请先做一个自我介绍。')
  })

  it('空点评段落不产生折叠区', () => {
    const parts = splitAssistantMessage('### 回答点评\n\n### 下一问\n继续说说。')
    expect(parts.review).toBeNull()
    expect(parts.question).toContain('继续说说')
  })
})

describe('IM_META 内部元数据隔离（FE-07）', () => {
  it('剥掉完整与截断的 IM_META 注释，不残留正文中', () => {
    expect(stripInterviewMeta('回答正文<!-- IM_META:{"reviewType":"IMPROVE"} -->')).toBe('回答正文')
    expect(stripInterviewMeta('前文<!-- IM_META:{"reviewType":"IMPROVE","next')).toBe('前文')
    expect(stripInterviewMeta('没有元数据')).toBe('没有元数据')
  })

  it('渲染与拆分助手消息时都不展示 IM_META', () => {
    const content =
      '### 回答点评\n清晰。\n\n### 下一问\n说说项目。\n<!-- IM_META:{"reviewType":"POSITIVE","coverage":"PARTIAL"} -->'
    const parts = splitAssistantMessage(content)
    expect(parts.question).not.toContain('IM_META')
    expect(parts.review).not.toContain('IM_META')
    expect(parts.question).toContain('说说项目')

    const message: InterviewMessage = {
      id: '1',
      role: 'AI',
      content: '正常内容<!-- IM_META:{"x":1} -->',
      createdAt: '',
      contentFormat: 'MARKDOWN',
    }
    expect(renderMessageContent(message)).not.toContain('IM_META')
    expect(renderMessageContent(message)).toContain('正常内容')
  })
})
