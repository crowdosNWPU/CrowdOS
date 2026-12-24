/**
 * Lightweight, XSS-safe Markdown-lite renderer for CrowdBot conversation bubbles.
 * Supports paragraphs, headings (###), bullet & numbered lists, **bold**, and `inline code`.
 */
function escapeHtml(raw: string): string {
  return raw
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;')
}

function formatInline(escapedLine: string): string {
  return escapedLine
    .replace(
      /`([^`]+)`/g,
      '<code class="crowdos-mono px-1.5 py-0.5 rounded bg-sky-500/10 text-sky-600 dark:text-sky-300 text-[11px]">$1</code>'
    )
    .replace(/\*\*([^*]+)\*\*/g, '<strong class="font-semibold text-slate-900 dark:text-white">$1</strong>')
}

export function renderMarkdownLite(raw: string): string {
  if (!raw) return ''
  const lines = raw.replace(/\r\n/g, '\n').split('\n')
  const blocks: string[] = []
  let listType: 'ul' | 'ol' | null = null
  let listItems: string[] = []
  let paragraphLines: string[] = []

  const flushParagraph = (): void => {
    if (paragraphLines.length > 0) {
      blocks.push(`<p class="my-1 leading-relaxed">${paragraphLines.join('<br/>')}</p>`)
      paragraphLines = []
    }
  }

  const flushList = (): void => {
    if (listType && listItems.length > 0) {
      const cls =
        listType === 'ul'
          ? 'list-disc pl-4 my-1.5 space-y-1'
          : 'list-decimal pl-4 my-1.5 space-y-1'
      blocks.push(`<${listType} class="${cls}">${listItems.join('')}</${listType}>`)
    }
    listType = null
    listItems = []
  }

  for (const line of lines) {
    const trimmed = line.trim()
    if (!trimmed) {
      flushParagraph()
      flushList()
      continue
    }

    const headingMatch = trimmed.match(/^#{1,4}\s+(.+)$/)
    if (headingMatch) {
      flushParagraph()
      flushList()
      blocks.push(
        `<div class="font-semibold text-[13px] mt-2 mb-1 text-slate-900 dark:text-slate-100">${formatInline(escapeHtml(headingMatch[1]))}</div>`
      )
      continue
    }

    const ulMatch = trimmed.match(/^[-•*]\s+(.+)$/)
    if (ulMatch) {
      flushParagraph()
      if (listType !== 'ul') {
        flushList()
        listType = 'ul'
      }
      listItems.push(`<li class="leading-relaxed">${formatInline(escapeHtml(ulMatch[1]))}</li>`)
      continue
    }

    const olMatch = trimmed.match(/^\d+[.)、]\s*(.+)$/)
    if (olMatch) {
      flushParagraph()
      if (listType !== 'ol') {
        flushList()
        listType = 'ol'
      }
      listItems.push(`<li class="leading-relaxed">${formatInline(escapeHtml(olMatch[1]))}</li>`)
      continue
    }

    flushList()
    paragraphLines.push(formatInline(escapeHtml(trimmed)))
  }

  flushParagraph()
  flushList()
  return blocks.join('')
}
