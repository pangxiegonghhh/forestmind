import { marked } from 'marked'

/**
 * 把正文中的 [R12] 转成可点击的角标。正文里存的是记录内部 id（稳定、不会因改编号失效），
 * 显示时通过 labels（内部 id → 项目内编号 #n）换成用户看到的编号。
 * 段落编号规则与后端 report_citation.paragraph_index 一致（非空行计数）。
 */
export function renderReport(md, labels = {}) {
  let p = 0
  const lines = (md || '').split('\n').map((line) => {
    const out = line.replace(/\[R(\d+)]/g, (_, id) => `<span class="cite" data-rid="${id}" data-p="${p}" title="${labels[id]?.title || ''}">#${labels[id]?.seqNo ?? id}</span>`)
    if (line.trim()) p++
    return out
  })
  return marked.parse(lines.join('\n'))
}

/** 导出 Markdown 时把 [R内部id] 换成 [#编号] */
export function exportMarkdown(md, labels = {}) {
  return (md || '').replace(/\[R(\d+)]/g, (_, id) => `[#${labels[id]?.seqNo ?? id}]`)
}
