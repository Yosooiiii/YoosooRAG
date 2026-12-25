import { marked } from 'marked'
import DOMPurify from 'dompurify'

marked.setOptions({ breaks: true, gfm: true })

export function renderSafeMarkdown(text: string): string {
  const rawHtml = String(marked.parse(text || ''))
  return DOMPurify.sanitize(rawHtml)
}
