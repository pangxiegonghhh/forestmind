/** 在容器内查找原文片段并高亮（成果溯源跳转用） */
export function highlightText(container, quote) {
  if (!container || !quote) return null
  const q = quote.replace(/[#>*`]/g, '').trim()
  const tries = [q, q.replace(/[。！？.!?]+$/, ''), q.slice(0, 24), q.slice(0, 12)].filter((s) => s.length >= 4)
  const walker = document.createTreeWalker(container, NodeFilter.SHOW_TEXT)
  const nodes = []
  while (walker.nextNode()) nodes.push(walker.currentNode)
  for (const t of tries) {
    for (const node of nodes) {
      const idx = node.nodeValue.indexOf(t)
      if (idx < 0) continue
      const range = document.createRange()
      range.setStart(node, idx)
      range.setEnd(node, idx + t.length)
      const mark = document.createElement('mark')
      mark.className = 'hl'
      range.surroundContents(mark)
      mark.scrollIntoView({ behavior: 'smooth', block: 'center' })
      return mark
    }
  }
  return null
}
