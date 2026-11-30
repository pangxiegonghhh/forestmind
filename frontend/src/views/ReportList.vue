<template>
  <div class="rl">
    <div id="tour-generate" class="gen card">
      <div class="ctitle"><el-icon><MagicStick /></el-icon>生成成果</div>
      <el-form label-width="74px" size="default">
        <el-form-item label="成果类型">
          <el-radio-group v-model="form.reportType">
            <el-radio-button v-for="(t, k) in REPORT_TYPES" :key="k" :value="k">{{ t.label }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="时间范围">
          <div class="flex" style="flex-wrap: wrap">
            <el-date-picker v-model="form.range" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始" end-placeholder="结束" style="width: 250px" />
            <el-button size="small" text @click="preset(7)">最近 7 天</el-button>
            <el-button size="small" text @click="preset(14)">最近 14 天</el-button>
            <el-button size="small" text @click="presetAll">项目全程</el-button>
          </div>
        </el-form-item>
        <el-form-item label="标题"><el-input v-model="form.title" placeholder="可选，默认自动生成" /></el-form-item>
        <el-form-item>
          <el-button type="primary" :icon="MagicStick" :loading="generating" :disabled="readonly" @click="generate">
            {{ generating ? '生成中…' : '开始生成' }}
          </el-button>
          <span class="sub" style="margin-left: 10px">每条结论都会标注来源记录编号，点击可跳回原文</span>
        </el-form-item>
      </el-form>
    </div>

    <div class="cols mt">
      <div class="card list">
        <div class="ctitle">已生成的成果（{{ list.length }}）</div>
        <div v-if="!list.length" class="empty-tip">还没有成果</div>
        <div v-for="r in list" :key="r.id" class="item" @click="$router.push(`/reports/${r.id}`)">
          <el-tag size="small" :type="REPORT_TYPES[r.reportType].tag">{{ REPORT_TYPES[r.reportType].label }}</el-tag>
          <div class="info">
            <div class="t">{{ r.title }}</div>
            <div class="sub">{{ r.rangeStart }} ~ {{ r.rangeEnd }} · 基于脉络 v{{ r.graphVersionNo }} · {{ fmt(r.createdAt) }}</div>
          </div>
          <el-tag v-if="r.status !== 'DONE'" size="small" :type="r.status === 'FAILED' ? 'danger' : 'warning'">{{ r.status === 'FAILED' ? '失败' : '生成中' }}</el-tag>
          <el-button link type="danger" size="small" @click.stop="remove(r)">删除</el-button>
        </div>
      </div>
      <div v-if="streamText || generating" class="card stream">
        <div class="ctitle">
          <span><el-icon v-if="generating" class="is-loading"><Loading /></el-icon> {{ streamTitle || '正在生成…' }}</span>
          <el-button v-if="!generating && streamId" type="primary" link @click="$router.push(`/reports/${streamId}`)">查看并溯源</el-button>
        </div>
        <div class="md-body" v-html="streamHtml"></div>
        <span v-if="generating" class="caret"></span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, inject, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { MagicStick } from '@element-plus/icons-vue'
import dayjs from 'dayjs'
import { reportApi } from '../api'
import { postStream } from '../api/http'
import { REPORT_TYPES, fmt } from '../utils/format'
import { renderReport } from '../utils/report'

const route = useRoute()
const pid = Number(route.params.id)
const project = inject('project')
const readonly = computed(() => project.value?.status === 'ARCHIVED')
const list = ref([])
const form = reactive({ reportType: 'WEEKLY', range: [dayjs().subtract(6, 'day').format('YYYY-MM-DD'), dayjs().format('YYYY-MM-DD')], title: '' })
const generating = ref(false)
const streamText = ref('')
const streamTitle = ref('')
const streamId = ref(null)
const streamLabels = ref({})
const streamHtml = computed(() => renderReport(streamText.value, streamLabels.value))

function preset(n) { form.range = [dayjs().subtract(n - 1, 'day').format('YYYY-MM-DD'), dayjs().format('YYYY-MM-DD')] }
function presetAll() { form.range = [project.value?.startDate || dayjs().subtract(30, 'day').format('YYYY-MM-DD'), dayjs().format('YYYY-MM-DD')] }
async function load() { list.value = await reportApi.list(pid) }

async function generate() {
  if (!form.range?.length) return ElMessage.warning('请选择时间范围')
  generating.value = true
  streamText.value = ''; streamTitle.value = ''; streamId.value = null
  try {
    await postStream(`/projects/${pid}/reports/generate`, {
      reportType: form.reportType, rangeStart: form.range[0], rangeEnd: form.range[1], title: form.title
    }, {
      meta: (d) => { streamTitle.value = d.title; streamId.value = d.reportId; streamLabels.value = d.labels || {} },
      delta: (d) => { streamText.value += d.t },
      done: (d) => { streamText.value = d.content; ElMessage.success('生成完成，引用已校验') },
      error: (m) => ElMessage.error(typeof m === 'string' ? m : '生成失败')
    })
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    generating.value = false
    load()
  }
}
async function remove(r) {
  await ElMessageBox.confirm(`删除「${r.title}」？`, '删除成果', { type: 'warning' })
  await reportApi.remove(r.id)
  load()
}
onMounted(load)
</script>

<style scoped>
.ctitle { font-weight: 600; margin-bottom: 12px; display: flex; align-items: center; gap: 6px; justify-content: space-between; }
.ctitle > span { display: flex; align-items: center; gap: 6px; }
.gen .ctitle { justify-content: flex-start; }
.cols { display: flex; gap: 16px; align-items: flex-start; }
.list { flex: 1; }
.stream { flex: 1.3; position: relative; max-height: 70vh; overflow: auto; }
.item { display: flex; align-items: center; gap: 10px; padding: 10px 8px; border-bottom: 1px dashed #eef2ef; cursor: pointer; border-radius: 6px; }
.item:hover { background: #f6f9f7; }
.info { flex: 1; min-width: 0; }
.t { font-weight: 500; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.caret { display: inline-block; width: 8px; height: 16px; background: var(--fm-green); animation: blink 1s step-end infinite; }
@keyframes blink { 50% { opacity: 0; } }
</style>
