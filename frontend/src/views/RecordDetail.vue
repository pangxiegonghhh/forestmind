<template>
  <div class="page" v-loading="!r">
    <template v-if="r">
      <div class="page-head">
        <div class="flex">
          <el-button text :icon="ArrowLeft" @click="$router.push(`/projects/${r.projectId}/records`)">返回记录列表</el-button>
          <h2 class="page-title"><span class="seq">#{{ r.seqNo }}</span>{{ r.title }}</h2>
          <el-tag :type="RECORD_TYPES[r.recordType].tag">{{ RECORD_TYPES[r.recordType].label }}</el-tag>
          <el-tag :type="PARSE_STATUS[r.parseStatus].tag" effect="plain">
            <el-icon v-if="r.parseStatus === 'PARSING' || r.parseStatus === 'PENDING'" class="is-loading"><Loading /></el-icon>
            {{ PARSE_STATUS[r.parseStatus].label }}
          </el-tag>
          <span class="sub">发生于 {{ fmt(r.occurredAt) }} · 第 {{ r.version }} 版</span>
        </div>
        <div class="flex">
          <el-button :icon="Share" @click="$router.push({ path: `/projects/${r.projectId}/graph`, query: { focus: r.id } })">在脉络中查看</el-button>
          <el-button :icon="Refresh" @click="reparse">重新解析</el-button>
          <el-button :icon="Edit" @click="editorVisible = true">编辑</el-button>
          <el-button :icon="Delete" type="danger" plain @click="remove">删除</el-button>
        </div>
      </div>

      <el-alert v-if="hlQuote" type="success" :closable="false" show-icon class="hl-tip">
        <template #title>来自成果的溯源跳转：下方黄色高亮部分就是结论引用的原文</template>
      </el-alert>
      <el-alert v-if="r.parseStatus === 'FAILED'" type="error" show-icon :closable="false" class="hl-tip"
                :title="`解析失败（已重试 ${r.retryCount} 次）。原始记录已保存，不受影响，可点击“重新解析”。`" />

      <div class="cols">
        <div class="main-col">
          <div class="card">
            <div class="ctitle"><el-icon><Notebook /></el-icon>原始记录 <span class="sub">（原文不会被 AI 改写）</span></div>
            <div ref="contentEl" class="md-body" v-html="html"></div>
          </div>

          <div v-if="r.attachments.length" class="card mt">
            <div class="ctitle"><el-icon><Paperclip /></el-icon>附件（{{ r.attachments.length }}）</div>
            <div class="atts">
              <div v-for="a in r.attachments" :key="a.id" class="att">
                <el-image v-if="a.fileType === 'IMAGE'" :src="fileUrl(a.id)" :preview-src-list="[fileUrl(a.id)]" fit="cover" class="thumb" />
                <div v-else class="ficon"><el-icon><Document /></el-icon><span>{{ a.fileType }}</span></div>
                <div class="ainfo">
                  <div class="aname">{{ a.fileName }}</div>
                  <div class="sub">{{ (a.fileSize / 1024).toFixed(1) }} KB · <a :href="fileUrl(a.id, true)">下载</a>
                    <el-tag v-if="a.extractSource === 'OCR'" size="small" type="success" class="srctag">DeepSeek 文件解析</el-tag>
                    <el-tag v-else-if="a.extractedText" size="small" type="info" class="srctag">本地抽取</el-tag>
                  </div>
                  <el-popover v-if="a.extractedText" placement="bottom" :width="520" trigger="click">
                    <template #reference><el-button link type="primary" size="small">查看识别出的文字</el-button></template>
                    <pre class="ext">{{ a.extractedText }}</pre>
                  </el-popover>
                </div>
              </div>
            </div>
          </div>

          <div class="card mt">
            <div class="ctitle"><el-icon><Connection /></el-icon>关联记录（{{ r.relations.length }}）</div>
            <div v-if="!r.relations.length" class="empty-tip">暂无关联</div>
            <div v-for="rel in r.relations" :key="rel.id" class="rel" @click="go(other(rel).id)">
              <span class="dir" :title="rel.sourceRecord.id === r.id ? '较晚的记录，接在本条之后' : '较早的记录，本条接在它之后'">{{ rel.sourceRecord.id === r.id ? '后续 →' : '← 前序' }}</span>
              <el-tag size="small" :color="RELATION_TYPES[rel.relationType].color" effect="dark" style="border: none">{{ RELATION_TYPES[rel.relationType].label }}</el-tag>
              <span class="rid">#{{ other(rel).seqNo }}</span>
              <span class="rs"><b>{{ other(rel).title }}</b> · {{ other(rel).summary }}</span>
              <el-tag v-if="rel.status === 'PENDING'" size="small" type="warning" effect="plain">待确认</el-tag>
              <span class="sub">{{ rel.source === 'USER' ? '手动' : '置信度 ' + rel.confidence }}</span>
            </div>
          </div>
        </div>

        <div class="side-col">
          <div id="tour-ai-card" class="card ai">
            <div class="ctitle between">
              <span class="flex"><el-icon><MagicStick /></el-icon>AI 提取结果
                <el-tag v-if="r.parseResult?.userEdited" size="small" type="warning" effect="plain">已人工修正</el-tag></span>
              <span v-if="r.parseStatus === 'DONE'">
                <el-button v-if="!editingAi" id="tour-ai-edit" size="small" :icon="Edit" @click="startEditAi">编辑</el-button>
                <template v-else>
                  <el-button size="small" @click="editingAi = false">取消</el-button>
                  <el-button size="small" type="primary" :loading="savingAi" @click="saveAi">保存</el-button>
                </template>
              </span>
            </div>
            <template v-if="r.parseStatus === 'DONE' && editingAi">
              <div class="lbl">短标题（显示在列表和脉络图上）</div>
              <el-input v-model="aiForm.title" maxlength="30" show-word-limit placeholder="不超过 12 个字最合适" />
              <div class="lbl">一句话摘要</div>
              <el-input v-model="aiForm.summary" type="textarea" :autosize="{ minRows: 2, maxRows: 6 }" maxlength="200" show-word-limit />
              <div class="lbl">实体（{{ aiForm.entities.length }}）</div>
              <div v-for="(e, i) in aiForm.entities" :key="i" class="erow">
                <el-input v-model="e.name" size="small" placeholder="名称" class="en" />
                <el-select v-model="e.type" size="small" class="et">
                  <el-option v-for="(t, k) in ENTITY_TYPES" :key="k" :label="t.label" :value="k" />
                </el-select>
                <el-input v-model="e.role" size="small" placeholder="角色，如 主题" class="er" />
                <el-button size="small" text type="danger" :icon="Delete" @click="aiForm.entities.splice(i, 1)" />
              </div>
              <el-button size="small" text type="primary" :icon="Plus" @click="aiForm.entities.push({ name: '', type: 'OBJECT', role: '' })">添加实体</el-button>
              <div class="lbl">标签</div>
              <el-select v-model="aiForm.tags" multiple filterable allow-create default-first-option placeholder="输入后回车添加" style="width: 100%" />
              <div class="sub mt">保存后会写入编辑历史和脉络版本（可回退）；之后点“重新解析”会用 AI 结果覆盖这些修改。</div>
            </template>
            <template v-else-if="r.parseStatus === 'DONE'">
              <div v-if="r.parseInfo" class="pinfo" :class="{ mock: r.parseInfo.mock }">
                <div class="prow1"><el-icon><Cpu /></el-icon><b>{{ r.parseInfo.modelName }}</b></div>
                <div class="sub">
                  解析于 {{ fmt(r.parseInfo.at) }} · {{ r.parseInfo.calls.length }} 次调用 · {{ Number(r.parseInfo.tokens).toLocaleString() }} tokens ·
                  花费 ¥{{ Number(r.parseInfo.cost || 0).toFixed(5) }}
                  <el-popover placement="bottom-end" :width="460" trigger="click">
                    <template #reference><el-button link type="primary" size="small">明细</el-button></template>
                    <el-table :data="r.parseInfo.calls" size="small">
                      <el-table-column label="步骤" width="76"><template #default="{ row }">{{ BIZ[row.bizType] || row.bizType }}</template></el-table-column>
                      <el-table-column label="模型" prop="modelName" min-width="130" show-overflow-tooltip />
                      <el-table-column label="tokens" width="92"><template #default="{ row }">{{ row.promptTokens }}/{{ row.completionTokens }}</template></el-table-column>
                      <el-table-column label="花费" width="80" align="right"><template #default="{ row }">¥{{ Number(row.cost || 0).toFixed(5) }}</template></el-table-column>
                    </el-table>
                  </el-popover>
                </div>
              </div>
              <div class="lbl">一句话摘要</div>
              <div class="summary">{{ r.summary }}</div>
              <div class="lbl">实体（{{ r.entities.length }}）</div>
              <div class="chips">
                <el-tag v-for="e in r.entities" :key="e.id" class="chip" effect="plain" :style="{ borderColor: ENTITY_TYPES[e.entityType]?.color, color: ENTITY_TYPES[e.entityType]?.color }">
                  {{ e.name }}<span class="role"> · {{ e.role || ENTITY_TYPES[e.entityType]?.label }}</span>
                </el-tag>
              </div>
              <div class="lbl">标签</div>
              <div class="chips"><el-tag v-for="t in r.tags" :key="t" round effect="light">{{ t }}</el-tag></div>
              <el-collapse class="mt">
                <el-collapse-item title="模型返回的原始 JSON" name="raw">
                  <pre class="json">{{ JSON.stringify(r.parseResult, null, 2) }}</pre>
                </el-collapse-item>
              </el-collapse>
            </template>
            <div v-else class="empty-tip">{{ r.parseStatus === 'FAILED' ? '解析失败' : 'AI 正在解析这条记录…' }}</div>
          </div>

          <div class="card mt">
            <div class="ctitle"><el-icon><Clock /></el-icon>编辑历史</div>
            <div v-if="!r.history.length" class="sub">没有修改过，当前为第 {{ r.version }} 版</div>
            <el-timeline v-else>
              <el-timeline-item :timestamp="'当前 · 第 ' + r.version + ' 版'" type="primary">最新内容</el-timeline-item>
              <el-timeline-item v-for="h in r.history" :key="h.id" :type="h.changeType === 'AI_EDIT' ? 'warning' : ''"
                                :timestamp="(h.changeType === 'AI_EDIT' ? '修正 AI 提取结果 · ' : '第 ' + h.version + ' 版 · ') + fmt(h.createdAt)">
                <el-popover v-if="h.changeType === 'AI_EDIT'" placement="left" :width="420" trigger="click">
                  <template #reference><el-button link size="small">查看修正后的内容</el-button></template>
                  <pre class="json">{{ h.content }}</pre>
                </el-popover>
                <el-popover v-else placement="left" :width="420" trigger="click">
                  <template #reference><el-button link size="small">查看旧内容</el-button></template>
                  <div class="md-body" v-html="md(h.content)"></div>
                </el-popover>
              </el-timeline-item>
            </el-timeline>
          </div>
        </div>
      </div>
      <RecordEditor v-model="editorVisible" :project-id="r.projectId" :record="r" @saved="load" />
    </template>
  </div>
</template>

<script setup>
const editingAi = ref(false)
const savingAi = ref(false)
const aiForm = reactive({ title: '', summary: '', entities: [], tags: [] })
function startEditAi() {
  aiForm.title = r.value.title || ''
  aiForm.summary = r.value.summary || ''
  aiForm.entities = r.value.entities.map((e) => ({ name: e.name, type: e.entityType, role: e.role }))
  aiForm.tags = [...r.value.tags]
  editingAi.value = true
}
async function saveAi() {
  if (!aiForm.summary.trim()) return ElMessage.warning('摘要不能为空')
  savingAi.value = true
  try {
    r.value = await recordApi.updateExtraction(r.value.id, { ...aiForm, entities: aiForm.entities.filter((e) => e.name.trim()) })
    editingAi.value = false
    ElMessage.success('已保存，脉络图同步更新')
  } finally { savingAi.value = false }
}
const BIZ = { OCR: '文件解析', EXTRACT: '信息提取', RELATE: '关联判断' }
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { marked } from 'marked'
import { ArrowLeft, Refresh, Edit, Delete, Plus, Share } from '@element-plus/icons-vue'
import { recordApi } from '../api'
import { fileUrl } from '../api/http'
import { ENTITY_TYPES, PARSE_STATUS, RECORD_TYPES, RELATION_TYPES, fmt } from '../utils/format'
import { highlightText } from '../utils/highlight'
import { useNotifyStore } from '../stores/notify'
import RecordEditor from '../components/RecordEditor.vue'

const route = useRoute()
const router = useRouter()
const r = ref(null)
const contentEl = ref()
const editorVisible = ref(false)
const hlQuote = computed(() => route.query.hl)
const html = computed(() => (r.value ? marked.parse(r.value.content) : ''))
const md = (s) => marked.parse(s || '')
const other = (rel) => (rel.sourceRecord.id === r.value.id ? rel.targetRecord : rel.sourceRecord)
const notify = useNotifyStore()

async function load() {
  r.value = await recordApi.get(route.params.id)
  await nextTick()
  if (hlQuote.value) highlightText(contentEl.value, hlQuote.value)
}
function go(id) { router.push(`/records/${id}`) }
async function reparse() {
  await recordApi.reparse(r.value.id)
  r.value.parseStatus = 'PENDING'
  ElMessage.success('已加入解析队列')
}
async function remove() {
  await ElMessageBox.confirm(`确定删除 R${r.value.id} 吗？`, '删除记录', { type: 'warning' })
  const pid = r.value.projectId
  await recordApi.remove(r.value.id)
  ElMessage.success('已删除')
  router.push(`/projects/${pid}/records`)
}
let off
onMounted(() => {
  load()
  off = notify.on((m) => { if (m.type === 'PARSE_STATUS' && m.data.recordId === r.value?.id) load() })
})
onBeforeUnmount(() => off && off())
watch(() => route.fullPath, () => route.path.startsWith('/records/') && load())
</script>

<style scoped>
.hl-tip { margin-bottom: 12px; }
.cols { display: flex; gap: 16px; align-items: flex-start; }
.main-col { flex: 1.7; min-width: 0; }
.side-col { flex: 1; min-width: 320px; }
.ctitle { font-weight: 600; margin-bottom: 10px; display: flex; align-items: center; gap: 6px; }
.atts { display: grid; grid-template-columns: repeat(2, 1fr); gap: 10px; }
.att { display: flex; gap: 10px; border: 1px solid #eef2ef; border-radius: 8px; padding: 8px; }
.thumb { width: 64px; height: 64px; border-radius: 6px; }
.ficon { width: 64px; height: 64px; border-radius: 6px; background: var(--fm-green-light); color: var(--fm-green); display: flex; flex-direction: column; align-items: center; justify-content: center; font-size: 12px; }
.ficon .el-icon { font-size: 24px; }
.ainfo { min-width: 0; }
.aname { font-size: 13.5px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.ext { white-space: pre-wrap; max-height: 360px; overflow: auto; font-size: 12.5px; margin: 0; }
.rel { display: flex; align-items: center; gap: 8px; padding: 9px 6px; border-bottom: 1px dashed #eef2ef; cursor: pointer; border-radius: 6px; }
.rel:hover { background: #f6f9f7; }
.dir { font-size: 12px; color: var(--fm-sub); width: 48px; }
.rid { font-family: Menlo, Consolas, monospace; color: var(--fm-green); font-weight: 600; }
.rs { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 13.5px; }
.ai { background: linear-gradient(180deg, #f3faf5, #fff 120px); }
.lbl { font-size: 12px; color: var(--fm-sub); margin: 12px 0 6px; }
.summary { font-size: 14.5px; line-height: 1.6; font-weight: 500; }
.chips { display: flex; flex-wrap: wrap; gap: 6px; }
.chip { background: #fff; }
.role { opacity: .65; font-size: 11.5px; }
.json { font-size: 12px; max-height: 300px; overflow: auto; background: #f6f9f7; padding: 8px; border-radius: 6px; margin: 0; }
.pinfo { background: #eaf6ee; color: #22603f; border-radius: 8px; padding: 8px 12px; margin-bottom: 12px; }
.pinfo.mock { background: #fff7e6; color: #9a6b00; }
.pinfo .prow1 { display: flex; align-items: center; gap: 6px; }
.pinfo .sub { margin-top: 2px; }
.seq { color: var(--fm-green); font-family: Menlo, Consolas, monospace; margin-right: 8px; }
.between { justify-content: space-between; }
.flex { display: flex; align-items: center; gap: 6px; }
.erow { display: flex; gap: 6px; margin-bottom: 6px; align-items: center; }
.erow .en { flex: 1.3; } .erow .et { width: 82px; } .erow .er { flex: 1; }
.srctag { margin-left: 6px; transform: scale(.92); }
</style>
