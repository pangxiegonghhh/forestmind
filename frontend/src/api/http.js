import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '../router'

const http = axios.create({ baseURL: '/api', timeout: 30000 })

http.interceptors.request.use((cfg) => {
  const token = localStorage.getItem('fm_token')
  if (token) cfg.headers.Authorization = `Bearer ${token}`
  return cfg
})

http.interceptors.response.use(
  (resp) => {
    const body = resp.data
    if (body && typeof body === 'object' && 'code' in body) {
      if (body.code === 0) return body.data
      ElMessage.error(body.msg || '请求失败')
      return Promise.reject(body)
    }
    return body
  },
  (err) => {
    const status = err.response?.status
    const msg = err.response?.data?.msg || err.message
    if (status === 401) {
      localStorage.removeItem('fm_token')
      if (router.currentRoute.value.path !== '/login') {
        ElMessage.warning('登录已过期，请重新登录')
        router.push({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
      }
    } else if ([502, 503, 504].includes(status)) {
      ElMessage.error('后端服务还没准备好（可能正在启动），请等 30 秒左右再试')
    } else if (!err.config?.silent) {
      ElMessage.error(msg || '网络错误')
    }
    return Promise.reject(err.response?.data || err)
  }
)

export default http

/** 读取 SSE 流（POST + Authorization 头，EventSource 不支持，所以用 fetch） */
export async function postStream(url, body, handlers) {
  const resp = await fetch('/api' + url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${localStorage.getItem('fm_token')}` },
    body: JSON.stringify(body)
  })
  if (!resp.ok) {
    let msg = '生成失败'
    try { msg = (await resp.json()).msg || msg } catch (e) { /* ignore */ }
    throw new Error(msg)
  }
  const reader = resp.body.getReader()
  const decoder = new TextDecoder()
  let buf = ''
  while (true) {
    const { value, done } = await reader.read()
    if (done) break
    buf += decoder.decode(value, { stream: true })
    let idx
    while ((idx = buf.indexOf('\n\n')) >= 0) {
      const block = buf.slice(0, idx)
      buf = buf.slice(idx + 2)
      let event = 'message'
      const data = []
      for (const line of block.split('\n')) {
        if (line.startsWith('event:')) event = line.slice(6).trim()
        else if (line.startsWith('data:')) data.push(line.slice(5))
      }
      const raw = data.join('\n')
      let parsed = raw
      try { parsed = JSON.parse(raw) } catch (e) { /* 纯文本 */ }
      handlers[event]?.(parsed)
    }
  }
}

export const fileUrl = (id, download = false) =>
  `/api/files/${id}?token=${encodeURIComponent(localStorage.getItem('fm_token') || '')}${download ? '&download=true' : ''}`
