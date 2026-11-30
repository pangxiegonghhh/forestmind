<template>
  <div class="page" v-loading="!data">
    <template v-if="data">
      <div class="page-head">
        <div class="flex">
          <el-button text :icon="ArrowLeft" @click="$router.push(`/projects/${rep.projectId}/reports`)">返回成果列表</el-button>
          <el-tag :type="REPORT_TYPES[rep.reportType].tag">{{ REPORT_TYPES[rep.reportType].label }}</el-tag>
          <h2 class="page-title">{{ rep.title }}</h2>
        </div>
        <div class="flex">
          <template v-if="!editing">
            <el-button :icon="Edit" @click="startEdit">编辑</el-button>
            <el-dropdown @command="exportAs">
              <el-button :icon="Download">导出<el-icon class="el-icon--right"><ArrowDown /></el-icon></el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="md">Markdown（.md）</el-dropdown-item>
                  <el-dropdown-item command="pdf">PDF（打印另存为）</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </template>
          <template v-else>
            <el-button @click="editing = false">取消</el-button>
            <el-button type="primary" @click="save">保存</el-button>
          </template>
        </div>
      </div>
      <div class="cols">
        <div class="card doc">
          <div class="meta sub">
            时间范围 {{ rep.rangeStart }} ~ {{ rep.rangeEnd }} · 基于脉络 v{{ rep.graphVersionNo }} · 生成于 {{ fmt(rep.createdAt) }}
            · 共引用 {{ citedIds.length }} 条记录
          </div>
          <el-alert v-if="rep.status === 'GENERATING'" type="info" :closable="false" show-icon class="mt">
            <template #title><el-icon class="is-loading"><Loading /></el-icon> 正在生成中，页面会自动刷新…（使用真实模型时一般需要 20~60 秒）</template>
          </el-alert>
          <el-alert v-else-if="rep.status === 'FAILED' || !rep.content" type="error" :closable="false" show-icon class="mt"
                    :title="'这份成果没有生成成功：' + (rep.errorMsg || '模型没有返回内容（可能是生成过程中网络中断）')">
            <el-button type="primary" size="small" class="mt6" :loading="regenerating" @click="regenerate">重新生成</el-button>
          </el-alert>
          <el-input v-if="editing" v-model="draft" type="textarea" :rows="26" class="mt" />
          <div v-else ref="docEl" class="md-body mt" v-html="html" @click="onClick" @mouseover="onHover"></div>
        </div>
        <div class="card side">
          <div class="ctitle"><el-icon><Link /></el-icon>引用来源</div>
          <div class="sub" style="margin-bottom: 8px">点击正文中的角标或下方条目，跳回原始记录并高亮被引用的句子</div>
          <div v-for="id in citedIds" :key="id" class="src" :class="{ on: hoverId === id }" @click="jump(id)">
            <div class="flex">
              <span class="rid">#{{ data.records[id]?.seqNo }}</span><b class="tt">{{ data.records[id]?.title }}</b>
              <el-tag size="small" :type="RECORD_TYPES[data.records[id]?.recordType]?.tag">{{ RECORD_TYPES[data.records[id]?.recordType]?.label }}</el-tag>
              <span class="sub">{{ fmt(data.records[id]?.occurredAt, 'MM-DD') }}</span>
            </div>
            <div class="ss">{{ data.records[id]?.summary }}</div>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowLeft, Edit, Download } from '@element-plus/icons-vue'
import { reportApi } from '../api'
import { RECORD_TYPES, REPORT_TYPES, fmt } from '../utils/format'
import { renderReport, exportMarkdown } from '../utils/report'

const route = useRoute()
const router = useRouter()
const data = ref(null)
const editing = ref(false)
const draft = ref('')
const hoverId = ref(null)
const rep = computed(() => data.value.report)
const labels = computed(() => data.value.records || {})
const html = computed(() => renderReport(rep.value.content, labels.value))
const citedIds = computed(() => [...new Set(data.value.citations.map((c) => c.recordId))])

let timer = null
const regenerating = ref(false)
async function load() {
  data.value = await reportApi.get(route.params.id)
  clearTimeout(timer)
  if (data.value.report.status === 'GENERATING') timer = setTimeout(load, 3000)
}
async function regenerate() {
  regenerating.value = true
  try { await reportApi.regenerate(rep.value.id); await load() } finally { regenerating.value = false }
}
onBeforeUnmount(() => clearTimeout(timer))
function quoteOf(rid, p) {
  const cs = data.value.citations.filter((c) => c.recordId === rid)
  const c = cs.find((x) => x.paragraphIndex === p) || cs[0]
  return c?.quote || ''
}
function jump(rid, p = -1) { router.push({ path: `/records/${rid}`, query: { hl: quoteOf(rid, p) } }) }
function onClick(e) {
  const el = e.target.closest('.cite')
  if (el) jump(Number(el.dataset.rid), Number(el.dataset.p))
}
function onHover(e) {
  const el = e.target.closest('.cite')
  hoverId.value = el ? Number(el.dataset.rid) : null
}
function startEdit() { draft.value = rep.value.content; editing.value = true }
async function save() {
  await reportApi.update(rep.value.id, { content: draft.value })
  ElMessage.success('已保存，引用已重新校验')
  editing.value = false
  load()
}
function exportAs(type) {
  if (type === 'md') {
    const blob = new Blob([exportMarkdown(rep.value.content, labels.value)], { type: 'text/markdown;charset=utf-8' })
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob)
    a.download = `${rep.value.title}.md`
    a.click()
    URL.revokeObjectURL(a.href)
  } else {
    const w = window.open('', '_blank')
    w.document.write(`<html><head><meta charset="utf-8"><title>${rep.value.title}</title><style>body{font-family:"Microsoft YaHei",sans-serif;max-width:780px;margin:30px auto;line-height:1.8}h2{border-left:4px solid #2f6f4f;padding-left:8px}.cite{color:#2f6f4f;font-size:11px;vertical-align:super}blockquote{color:#666;background:#f3f7f4;padding:6px 12px}</style></head><body>${html.value}</body></html>`)
    w.document.close()
    setTimeout(() => w.print(), 300)
  }
}
onMounted(load)
</script>

<style scoped>
.cols { display: flex; gap: 16px; align-items: flex-start; }
.doc { flex: 2; padding: 20px 28px; }
.side { flex: 1; min-width: 300px; position: sticky; top: 10px; max-height: calc(100vh - 140px); overflow: auto; }
.ctitle { font-weight: 600; margin-bottom: 6px; display: flex; align-items: center; gap: 6px; }
.src { padding: 8px 10px; border: 1px solid #eef2ef; border-radius: 8px; margin-bottom: 8px; cursor: pointer; transition: .15s; }
.src:hover, .src.on { border-color: var(--fm-green); background: var(--fm-green-light); }
.rid { font-family: Menlo, Consolas, monospace; font-weight: 700; color: var(--fm-green); }
.tt { font-size: 13px; margin-left: 4px; }
.mt6 { margin-top: 8px; }
.ss { font-size: 13px; margin-top: 4px; line-height: 1.5; }
</style>
