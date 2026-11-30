import dayjs from 'dayjs'

export const RECORD_TYPES = {
  DONE: { label: '做了', color: '#2f855a', tag: 'success' },
  READ: { label: '读了', color: '#3182ce', tag: 'primary' },
  THOUGHT: { label: '想了', color: '#d69e2e', tag: 'warning' },
  CHANGE: { label: '改了', color: '#c05621', tag: 'danger' }
}

export const PARSE_STATUS = {
  PENDING: { label: '待解析', tag: 'info' },
  PARSING: { label: '解析中', tag: 'warning' },
  DONE: { label: '已完成', tag: 'success' },
  FAILED: { label: '失败', tag: 'danger' }
}

export const RELATION_TYPES = {
  CONTINUE: { label: '延续', color: '#2f855a' },
  BASIS: { label: '依据', color: '#3182ce' },
  REVISE: { label: '修正', color: '#dd6b20' },
  CONTRAST: { label: '对比', color: '#805ad5' },
  BRANCH: { label: '新分支', color: '#d53f8c' }
}

export const ENTITY_TYPES = {
  EVENT: { label: '事件', color: '#e8a33d' },
  OBJECT: { label: '对象', color: '#4a90a4' },
  PERSON: { label: '人物', color: '#c0587e' },
  CONCEPT: { label: '概念', color: '#7c8fb0' }
}

export const REPORT_TYPES = {
  WEEKLY: { label: '周报', tag: 'success' },
  REVIEW: { label: '阶段复盘', tag: 'warning' },
  OUTLINE: { label: '汇报提纲', tag: 'primary' }
}

export const TRIGGER_TYPES = {
  AI_PARSE: { label: 'AI 解析', tag: 'success' },
  USER_CONFIRM: { label: '用户确认', tag: 'primary' },
  USER_EDIT: { label: '手动修正', tag: 'warning' },
  ROLLBACK: { label: '版本回退', tag: 'danger' }
}

export const fmt = (t, f = 'YYYY-MM-DD HH:mm') => (t ? dayjs(t).format(f) : '')
export const fromNow = (t) => {
  if (!t) return ''
  const d = dayjs(t), now = dayjs()
  const m = now.diff(d, 'minute')
  if (m < 1) return '刚刚'
  if (m < 60) return `${m} 分钟前`
  const h = now.diff(d, 'hour')
  if (h < 24) return `${h} 小时前`
  const days = now.diff(d, 'day')
  if (days < 30) return `${days} 天前`
  return d.format('YYYY-MM-DD')
}
