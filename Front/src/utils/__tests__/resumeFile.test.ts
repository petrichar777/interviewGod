import { describe, expect, it } from 'vitest'
import { checkResumeContent, validateResumeFile } from '@/utils/resumeFile'

function makeFile(name: string, size: number): File {
  // happy-dom 的 File 构造器支持 content 数组，用占位内容撑出指定大小
  const content = size > 0 ? [new Uint8Array(size)] : []
  return new File(content, name, { type: 'application/octet-stream' })
}

describe('validateResumeFile', () => {
  it('F04：0 字节文件必须在前端被拦截', () => {
    expect(validateResumeFile(makeFile('test.pdf', 0))).toContain('文件为空')
  })

  it('超过 5 MiB 时提示大小超限', () => {
    expect(validateResumeFile(makeFile('test.pdf', 5 * 1024 * 1024 + 1))).toContain('5MB')
  })

  it('恰好 5 MiB 的合法文件放行', () => {
    expect(validateResumeFile(makeFile('test.docx', 5 * 1024 * 1024))).toBe('')
  })

  it('不支持的扩展名被拒绝（改写后缀的 txt 也拦得住）', () => {
    expect(validateResumeFile(makeFile('test.txt', 1024))).toContain('仅支持上传')
    expect(validateResumeFile(makeFile('test.pdf.txt', 1024))).toContain('仅支持上传')
  })

  it('pdf/doc/docx 且大小合法时放行', () => {
    for (const name of ['a.pdf', 'b.doc', 'c.docx', 'D.PDF']) {
      expect(validateResumeFile(makeFile(name, 1024))).toBe('')
    }
  })
})

it('拒绝伪装和截断的文件', async () => {
  for (const name of ['a.pdf','a.doc','a.docx']) {
    expect(await checkResumeContent(new File(['%PDF-1.7'], name))).toContain('损坏')
  }
})
it('5 MiB PDF 容器可以交给服务端解析', async () => {
  const file = new File(['%PDF-1.7', new Uint8Array(5242880 - 13), '%%EOF'], 'a.pdf')
  expect(file.size).toBe(5242880)
  expect(await checkResumeContent(file)).toBe('')
})
