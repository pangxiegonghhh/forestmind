import http from './http'

export const authApi = {
  login: (d) => http.post('/auth/login', d),
  register: (d) => http.post('/auth/register', d),
  logout: () => http.post('/auth/logout'),
  me: () => http.get('/auth/me')
}

export const userApi = {
  updateProfile: (d) => http.put('/users/me', d),
  changePassword: (d) => http.put('/users/me/password', d),
  getAi: () => http.get('/users/me/ai'),
  saveAi: (d) => http.put('/users/me/ai', d),
  clearAi: () => http.delete('/users/me/ai'),
  testAi: (d) => http.post('/users/me/ai/test', d, { timeout: 60000 }),
  tourSample: () => http.post('/users/me/tour/sample', null, { timeout: 120000 }),
  uploadAvatar: (file) => {
    const fd = new FormData()
    fd.append('file', file)
    return http.post('/users/me/avatar', fd, { timeout: 60000 })
  }
}

export const projectApi = {
  list: (params) => http.get('/projects', { params }),
  create: (d) => http.post('/projects', d),
  get: (id) => http.get(`/projects/${id}`),
  update: (id, d) => http.put(`/projects/${id}`, d),
  setStatus: (id, status) => http.put(`/projects/${id}/status`, { status }),
  remove: (id) => http.delete(`/projects/${id}`),
  overview: (id) => http.get(`/projects/${id}/overview`),
  tags: (id) => http.get(`/projects/${id}/tags`)
}

export const recordApi = {
  list: (pid, params) => http.get(`/projects/${pid}/records`, { params }),
  create: (pid, d) => http.post(`/projects/${pid}/records`, d),
  get: (id) => http.get(`/records/${id}`),
  update: (id, d) => http.put(`/records/${id}`, d),
  remove: (id) => http.delete(`/records/${id}`),
  reparse: (id) => http.post(`/records/${id}/reparse`),
  updateExtraction: (id, d) => http.put(`/records/${id}/extraction`, d),
  upload: (file, onProgress) => {
    const fd = new FormData()
    fd.append('file', file)
    return http.post('/files', fd, { timeout: 120000, onUploadProgress: onProgress })
  },
  removeFile: (id) => http.delete(`/files/${id}`)
}

export const graphApi = {
  graph: (pid) => http.get(`/projects/${pid}/graph`),
  pending: (pid) => http.get(`/projects/${pid}/relations/pending`),
  confirm: (rid, d) => http.post(`/relations/${rid}/confirm`, d),
  confirmAll: (pid) => http.post(`/projects/${pid}/relations/confirm-all`),
  addRelation: (pid, d) => http.post(`/projects/${pid}/relations`, d),
  updateRelation: (id, d) => http.put(`/relations/${id}`, d),
  removeRelation: (id) => http.delete(`/relations/${id}`),
  entities: (pid) => http.get(`/projects/${pid}/entities`),
  renameEntity: (id, name) => http.put(`/entities/${id}`, { name }),
  mergeEntity: (pid, d) => http.post(`/projects/${pid}/entities/merge`, d),
  versions: (pid) => http.get(`/projects/${pid}/versions`),
  changes: (pid, vid) => http.get(`/projects/${pid}/versions/${vid}/changes`),
  rollback: (pid, versionNo) => http.post(`/projects/${pid}/versions/rollback`, { versionNo })
}

export const reportApi = {
  regenerate: (id) => http.post(`/reports/${id}/regenerate`),
  list: (pid) => http.get(`/projects/${pid}/reports`),
  get: (id) => http.get(`/reports/${id}`),
  update: (id, d) => http.put(`/reports/${id}`, d),
  remove: (id) => http.delete(`/reports/${id}`)
}

export const adminApi = {
  users: (params) => http.get('/admin/users', { params }),
  updateUser: (id, d) => http.put(`/admin/users/${id}`, d),
  resetPassword: (id) => http.post(`/admin/users/${id}/reset-password`),
  stats: (days) => http.get('/admin/stats', { params: { days } }),
  overview: () => http.get('/admin/overview'),
  configs: () => http.get('/admin/configs'),
  updateConfig: (d) => http.put('/admin/configs', d),
  testConfig: () => http.post('/admin/configs/test', null, { timeout: 60000 })
}
