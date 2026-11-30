<template>
  <div>
    <div class="filters card">
      <el-input v-model="q.keyword" placeholder="搜索原文或摘要" clearable :prefix-icon="Search" style="width: 220px" @change="search" />
      <el-select v-model="q.type" placeholder="记录类型" clearable style="width: 120px" @change="search">
        <el-option v-for="(t, k) in RECORD_TYPES" :key="k" :label="t.label" :value="k" />
      </el-select>
      <el-select v-model="q.tag" placeholder="标签" clearable filterable style="width: 140px" @change="search">
        <el-option v-for="t in tags" :key="t.id" :label="t.name" :value="t.name" />
      </el-select>
      <el-select v-model="q.status" placeholder="解析状态" clearable style="width: 120px" @change="search">
        <el-option v-for="(s, k) in PARSE_STATUS" :key="k" :label="s.label" :value="k" />
      </el-select>
      <div class="grow"></div>
      <span class="sub">共 {{ total }} 条记录</span>
      <el-button type="primary" :icon="EditPen" @click="openEditor()">记一笔</el-button>
    </div>

    <div v-loading="loading" class="list mt">
      <div v-if="!rows.length && !loading" class="empty-tip card">没有符合条件的记录</div>
      <div v-for="r in rows" :key="r.id" class="item" @click="$router.push(`/records/${r.id}`)">
        <div class="l">
          <div class="rid">#{{ r.seqNo }}</div>
          <span class="type-dot big" :style="{ background: RECORD_TYPES[r.recordType].color }"></span>
        </div>
        <div class="c">
          <div class="line1">
            <el-tag size="small" :type="RECORD_TYPES[r.recordType].tag">{{ RECORD_TYPES[r.recordType].label }}</el-tag>
            <span class="summary"><b>{{ r.title }}</b><span class="sum2"> · {{ r.summary || r.excerpt }}</span></span>
          </div>
          <div class="excerpt">{{ r.excerpt }}</div>
          <div class="line3">
            <el-tag v-for="t in r.tags" :key="t" size="small" effect="plain" round class="tg">{{ t }}</el-tag>
            <span v-if="r.attachmentCount" class="sub att"><el-icon><Paperclip /></el-icon>{{ r.attachmentCount }} 个附件</span>
          </div>
        </div>
        <div class="r">
          <el-tag :type="PARSE_STATUS[r.parseStatus].tag" size="small" effect="light">
            <el-icon v-if="r.parseStatus === 'PARSING' || r.parseStatus === 'PENDING'" class="is-loading"><Loading /></el-icon>
            {{ PARSE_STATUS[r.parseStatus].label }}
          </el-tag>
          <div class="sub">{{ fmt(r.occurredAt) }}</div>
          <div class="ops" @click.stop>
            <el-button v-if="r.parseStatus === 'FAILED' || r.parseStatus === 'DONE'" link type="primary" size="small" @click="reparse(r)">重新解析</el-button>
            <el-button link type="danger" size="small" @click="remove(r)">删除</el-button>
          </div>
        </div>
      </div>
    </div>
    <el-pagination v-if="total > q.size" class="mt" background layout="prev, pager, next" :total="total" :page-size="q.size"
                   v-model:current-page="q.page" @current-change="load" />
  </div>
</template>

<script setup>
import { inject, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, EditPen } from '@element-plus/icons-vue'
import { recordApi, projectApi } from '../api'
import { PARSE_STATUS, RECORD_TYPES, fmt } from '../utils/format'
import { useNotifyStore } from '../stores/notify'

const route = useRoute()
const pid = Number(route.params.id)
const openEditor = inject('openEditor')
const reloadProject = inject('reloadProject')
const q = reactive({ keyword: '', type: '', tag: route.query.tag || '', status: '', page: 1, size: 15 })
const rows = ref([])
const total = ref(0)
const tags = ref([])
const loading = ref(false)
const notify = useNotifyStore()

async function load() {
  loading.value = true
  try {
    const res = await recordApi.list(pid, q)
    rows.value = res.records
    total.value = res.total
  } finally { loading.value = false }
}
function search() { q.page = 1; load() }
async function reparse(r) {
  await recordApi.reparse(r.id)
  r.parseStatus = 'PENDING'
  ElMessage.success(`R${r.id} 已重新加入解析队列`)
}
async function remove(r) {
  await ElMessageBox.confirm(`删除 R${r.id} 后，它在脉络中的关系也会一并移除（可通过版本回退恢复关系）。确定删除吗？`, '删除记录', { type: 'warning' })
  await recordApi.remove(r.id)
  ElMessage.success('已删除')
  load(); reloadProject()
}

let off
onMounted(async () => {
  load()
  tags.value = await projectApi.tags(pid)
  off = notify.on((m) => {
    if (m.type !== 'PARSE_STATUS' || m.data.projectId !== pid) return
    const row = rows.value.find((r) => r.id === m.data.recordId)
    if (row) row.parseStatus = m.data.status
    if (m.data.status === 'DONE') load()
  })
})
onBeforeUnmount(() => off && off())
</script>

<style scoped>
.filters { display: flex; gap: 10px; align-items: center; padding: 12px 14px; }
.list { display: flex; flex-direction: column; gap: 10px; min-height: 120px; }
.item { display: flex; gap: 14px; background: #fff; border: 1px solid #e6ebe7; border-radius: 10px; padding: 12px 16px; cursor: pointer; transition: .15s; }
.item:hover { border-color: #b9d3c4; box-shadow: 0 3px 12px rgba(31, 77, 58, .07); }
.l { display: flex; flex-direction: column; align-items: center; gap: 8px; width: 40px; }
.rid { font-family: Menlo, Consolas, monospace; font-weight: 700; color: var(--fm-green); }
.type-dot.big { width: 10px; height: 10px; margin: 0; }
.c { flex: 1; min-width: 0; }
.line1 { display: flex; align-items: center; gap: 8px; }
.summary { font-weight: 600; font-size: 14.5px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.excerpt { color: var(--fm-sub); font-size: 13px; margin: 6px 0; line-height: 1.6; overflow: hidden; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.line3 { display: flex; gap: 6px; align-items: center; flex-wrap: wrap; }
.tg { border-color: #cfe3d7; color: var(--fm-green); }
.att { display: flex; align-items: center; gap: 3px; margin-left: 6px; }
.r { width: 150px; display: flex; flex-direction: column; align-items: flex-end; gap: 6px; }
.ops { margin-top: auto; }
.sum2 { color: #5a6b62; font-weight: 400; }
</style>
