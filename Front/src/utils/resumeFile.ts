/**
 * 简历文件前端校验（11-D / P3-11）。
 *
 * 浏览器端先拦明显非法输入（空文件、超限、后缀不符、内容与后缀不一致）；
 * 服务端仍会独立校验，前端校验不能替代后端。
 */

const MAX_RESUME_SIZE_BYTES = 5 * 1024 * 1024
const ALLOWED_EXTENSIONS = ['pdf', 'doc', 'docx'] as const

type ResumeExtension = (typeof ALLOWED_EXTENSIONS)[number]

/** 文件头魔数：PDF 为 %PDF，DOC 为 OLE 复合文档，DOCX 为 ZIP。 */
const MAGIC_BYTES: Record<ResumeExtension, number[]> = {
  pdf: [0x25, 0x50, 0x44, 0x46],
  doc: [0xd0, 0xcf, 0x11, 0xe0],
  docx: [0x50, 0x4b, 0x03, 0x04],
}

function resolveExtension(name: string): ResumeExtension | null {
  const index = name.lastIndexOf('.')
  if (index < 0 || index === name.length - 1) {
    return null
  }
  const ext = name.slice(index + 1).toLowerCase()
  return (ALLOWED_EXTENSIONS as readonly string[]).includes(ext) ? (ext as ResumeExtension) : null
}

function matchMagic(head: Uint8Array, ext: ResumeExtension): boolean {
  const magic = MAGIC_BYTES[ext]
  if (head.length < magic.length) {
    return false
  }
  return magic.every((byte, index) => head[index] === byte)
}

function containsAscii(bytes: Uint8Array, text: string): boolean {
  const target = Array.from(text, (char) => char.charCodeAt(0))
  if (bytes.length < target.length) {
    return false
  }
  for (let start = 0; start <= bytes.length - target.length; start += 1) {
    let matched = true
    for (let offset = 0; offset < target.length; offset += 1) {
      if (bytes[start + offset] !== target[offset]) {
        matched = false
        break
      }
    }
    if (matched) {
      return true
    }
  }
  return false
}

/**
 * 同步校验：空文件、大小上限、后缀白名单。
 *
 * @returns 空字符串表示通过，否则为可直接展示的错误文案
 */
export function validateResumeFile(file: File | null | undefined): string {
  if (!file) {
    return '文件为空，请选择简历文件后再上传'
  }
  if (file.size <= 0) {
    return '文件为空，请选择有内容的简历文件'
  }
  if (file.size > MAX_RESUME_SIZE_BYTES) {
    return '文件超过 5MB 上限，请压缩或另存后重试'
  }
  if (!resolveExtension(file.name)) {
    return '仅支持上传 PDF、DOC、DOCX 格式的简历'
  }
  return ''
}

/**
 * 内容校验：后缀与文件头必须一致，PDF 还需带结束标记，避免截断文件送进解析。
 *
 * @returns 空字符串表示通过，否则为可直接展示的错误文案
 */
export async function checkResumeContent(file: File): Promise<string> {
  const basicError = validateResumeFile(file)
  if (basicError) {
    return basicError
  }
  const ext = resolveExtension(file.name)
  if (!ext) {
    return '仅支持上传 PDF、DOC、DOCX 格式的简历'
  }
  let head: Uint8Array
  try {
    head = new Uint8Array(await file.slice(0, 8).arrayBuffer())
  } catch {
    return '文件读取失败，请重新选择后上传'
  }
  if (!matchMagic(head, ext)) {
    return '文件已损坏或后缀与内容不符，请另存为标准 PDF/DOC/DOCX 后重试'
  }
  if (ext === 'pdf') {
    try {
      const tail = new Uint8Array(await file.slice(Math.max(0, file.size - 2048)).arrayBuffer())
      if (!containsAscii(tail, '%%EOF')) {
        return 'PDF 内容不完整（可能已损坏或被截断），请重新导出后上传'
      }
    } catch {
      return '文件读取失败，请重新选择后上传'
    }
  }
  return ''
}
