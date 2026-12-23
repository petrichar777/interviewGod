import type { InterviewMessage } from '@/api/modules/interview'

export function escapeHtml(raw: string) {
  return raw
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;')
}

function renderInlineMarkdown(raw: string) {
  return escapeHtml(raw)
    .replace(/`([^`]+)`/g, '<code>$1</code>')
    .replace(/\*\*([^*]+)\*\*/g, '<strong>$1</strong>')
    .replace(/\*([^*]+)\*/g, '<em>$1</em>')
}

function renderMarkdown(raw: string) {
  const lines = raw.replaceAll('\r\n', '\n').split('\n')
  const html: string[] = []
  let inUl = false
  let inOl = false

  const closeLists = () => {
    if (inUl) {
      html.push('</ul>')
      inUl = false
    }
    if (inOl) {
      html.push('</ol>')
      inOl = false
    }
  }

  for (const line of lines) {
    const trimmed = line.trim()
    if (!trimmed) {
      closeLists()
      continue
    }

    const headingMatch = trimmed.match(/^(#{1,6})\s+(.+)$/)
    if (headingMatch) {
      closeLists()
      const level = Math.min(6, headingMatch[1].length)
      html.push(`<h${level}>${renderInlineMarkdown(headingMatch[2])}</h${level}>`)
      continue
    }

    const ulMatch = trimmed.match(/^[-*]\s+(.+)$/)
    if (ulMatch) {
      if (inOl) {
        html.push('</ol>')
        inOl = false
      }
      if (!inUl) {
        html.push('<ul>')
        inUl = true
      }
      html.push(`<li>${renderInlineMarkdown(ulMatch[1])}</li>`)
      continue
    }

    const olMatch = trimmed.match(/^\d+\.\s+(.+)$/)
    if (olMatch) {
      if (inUl) {
        html.push('</ul>')
        inUl = false
      }
      if (!inOl) {
        html.push('<ol>')
        inOl = true
      }
      html.push(`<li>${renderInlineMarkdown(olMatch[1])}</li>`)
      continue
    }

    closeLists()
    html.push(`<p>${renderInlineMarkdown(trimmed)}</p>`)
  }

  closeLists()
  return html.join('')
}

/** 剥掉内部元数据注释（IM_META），只保留展示正文；兼容被截断的未闭合注释 */
export function stripInterviewMeta(raw: string) {
  if (!raw) {
    return ''
  }
  return raw
    .replace(/<!--\s*IM_META:[\s\S]*?-->/g, '')
    .replace(/<!--\s*IM_META:[\s\S]*$/g, '')
    .trimEnd()
}

export function renderMessageContent(message: InterviewMessage) {
  if (message.role !== 'AI') {
    return escapeHtml(message.content)
  }
  const content = stripInterviewMeta(message.content)
  if (message.contentFormat === 'MARKDOWN') {
    return renderMarkdown(content)
  }
  return escapeHtml(content)
}

/** 渲染任意 markdown 片段（T-08 折叠区、反问卡片等复用） */
export function renderMarkdownText(raw: string) {
  return renderMarkdown(stripInterviewMeta(raw ?? ''))
}

export type AssistantMessageParts = {
  /** 提问/总结部分：折叠区默认展示的主体 */
  question: string
  /** 点评部分；null 表示该消息没有点评（如开场第一问） */
  review: string | null
}

const REVIEW_HEADING = '### 回答点评'
const QUESTION_HEADINGS = ['### 下一问', '### 面试总结']

/**
 * 把助手消息拆成「问题」与「点评」两段（T-08）。
 *
 * 优先使用服务端结构化字段 `reviewContent`；缺失时（历史消息）回退按标题切分，
 * 再不行就整段当作问题展示，保证老会话回放不丢内容。
 */
export function splitAssistantMessage(content: string, reviewContent?: string | null): AssistantMessageParts {
  const cleanContent = stripInterviewMeta(content ?? '')
  const text = cleanContent.replaceAll('\r\n', '\n')
    .replace(/【点评结论】/g, '### 回答点评\n')
    .replace(/【下一问】/g, '### 下一问\n')
    .replace(/【面试总结】/g, '### 面试总结\n')
  if (reviewContent && reviewContent.trim()) {
    const review = stripInterviewMeta(reviewContent.trim())
    // 结构化点评已给定，问题部分从内容里剔除该段
    let question = text
    const start = question.indexOf(REVIEW_HEADING)
    if (start >= 0) {
      let end = question.length
      for (const heading of QUESTION_HEADINGS) {
        const idx = question.indexOf(heading, start + REVIEW_HEADING.length)
        if (idx >= 0 && idx < end) end = idx
      }
      question = question.slice(0, start) + question.slice(end)
    }
    return { question: question.trim() || cleanContent, review }
  }

  const start = text.indexOf(REVIEW_HEADING)
  if (start < 0) {
    return { question: cleanContent, review: null }
  }
  let end = text.length
  let questionHeading = ''
  for (const heading of QUESTION_HEADINGS) {
    const idx = text.indexOf(heading, start + REVIEW_HEADING.length)
    if (idx >= 0 && idx < end) {
      end = idx
      questionHeading = heading
    }
  }
  const review = text.slice(start + REVIEW_HEADING.length, end).trim()
  const before = text.slice(0, start).trim()
  const after = questionHeading ? text.slice(end + questionHeading.length).trim() : ''
  const question = [before, after].filter(Boolean).join('\n\n')
  return {
    question: question || cleanContent,
    review: review || null,
  }
}
