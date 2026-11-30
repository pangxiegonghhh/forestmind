import { defineStore } from 'pinia'
import { ElNotification } from 'element-plus'

/** WebSocket 解析进度推送（F4.6） */
export const useNotifyStore = defineStore('notify', {
  state: () => ({ ws: null, listeners: new Set(), retry: 0 }),
  actions: {
    connect() {
      const token = localStorage.getItem('fm_token')
      if (!token || this.ws) return
      const proto = location.protocol === 'https:' ? 'wss' : 'ws'
      const ws = new WebSocket(`${proto}://${location.host}/ws/notify?token=${encodeURIComponent(token)}`)
      this.ws = ws
      ws.onopen = () => { this.retry = 0 }
      ws.onmessage = (e) => {
        const msg = JSON.parse(e.data)
        if (msg.type === 'PARSE_STATUS') {
          const d = msg.data
          const name = d.label || `#${d.recordId}`
          if (window.__fmTourActive) { /* 引导进行中不弹通知 */ }
          else if (d.status === 'DONE') {
            ElNotification({
              title: `${name} 解析完成`,
              message: `提取 ${d.entityCount} 个实体，发现 ${d.relationCount} 条关系` + (d.pendingCount ? `，其中 ${d.pendingCount} 条待你确认` : ''),
              type: d.pendingCount ? 'warning' : 'success',
              duration: 4000
            })
          } else if (d.status === 'FAILED') {
            ElNotification({ title: `${name} 解析失败`, message: d.error || '可在记录详情中重新解析', type: 'error' })
          }
        }
        this.listeners.forEach((fn) => fn(msg))
      }
      ws.onclose = () => {
        this.ws = null
        if (localStorage.getItem('fm_token') && this.retry < 10) {
          this.retry++
          setTimeout(() => this.connect(), 2000 * this.retry)
        }
      }
    },
    disconnect() {
      this.retry = 99
      this.ws?.close()
      this.ws = null
    },
    on(fn) {
      this.listeners.add(fn)
      return () => this.listeners.delete(fn)
    }
  }
})
