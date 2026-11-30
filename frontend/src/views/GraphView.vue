<template>
  <div class="gv">
    <div class="toolbar card">
      <el-radio-group v-model="mode">
        <el-radio-button value="graph"><el-icon><Share /></el-icon> 脉络图</el-radio-button>
        <el-radio-button value="timeline"><el-icon><Operation /></el-icon> 时间轴</el-radio-button>
      </el-radio-group>
      <span v-if="mode === 'graph'" id="tour-layout"><el-select v-model="layout" style="width: 104px">
        <el-option label="时间分层" value="flow" />
        <el-option label="自由布局" value="force" />
      </el-select></span>
      <el-select v-model="f.tags" multiple collapse-tags clearable placeholder="标签" style="width: 96px">
        <el-option v-for="t in allTags" :key="t" :label="t" :value="t" />
      </el-select>
      <el-date-picker v-model="f.range" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始" end-placeholder="结束" style="width: 176px" />
      <template v-if="mode === 'graph'">
        <el-checkbox v-model="f.showPending">待确认</el-checkbox>
        <el-checkbox v-model="f.showEntities">实体</el-checkbox>
        <el-checkbox v-if="f.showEntities" v-model="f.hideMinor">仅高频</el-checkbox>
      </template>
      <div class="grow"></div>
      <el-badge :value="pendingCount" :hidden="!pendingCount" type="warning">
        <el-button id="tour-pending" :icon="Bell" @click="pendingVisible = true">审核</el-button>
      </el-badge>
      <el-button :icon="Plus" :disabled="readonly" @click="openAdd()">连线</el-button>
      <el-button :icon="CollectionTag" @click="entityVisible = true">实体管理</el-button>
      <el-button :icon="Clock" @click="versionVisible = true">版本 v{{ graph?.version ?? 0 }}</el-button>
      <el-button v-if="mode === 'graph'" :icon="Download" title="导出关系图 PNG" @click="exportPng" />
    </div>

    <div class="stage mt" v-loading="loading">
      <!-- 关系图 -->
      <div v-show="mode === 'graph'" class="graph-wrap card">
        <div class="legend">
          <span v-for="(t, k) in RELATION_TYPES" :key="k" class="lg" :class="{ off: !f.relTypes.includes(k) }" @click="toggleRel(k)">
            <i :style="{ background: t.color }"></i>{{ t.label }}
          </span>
          <span class="lg static"><i class="dash"></i>待确认</span>
          <span class="sep"></span>
          <span v-for="(t, k) in RECORD_TYPES" :key="k" class="lg static"><b class="dot" :style="{ background: t.color }"></b>{{ t.label }}</span>
          <span v-if="f.showEntities" class="lg static"><b class="dia"></b>实体</span>
          <div class="grow"></div>
          <el-tag v-if="focusId" closable type="success" @close="clearFocus">聚焦 {{ focusLabel }} 及其直接关联 · 点这里退出</el-tag>
        </div>
        <div v-if="!visible.records.length" class="empty-tip">没有符合条件的记录</div>
        <div v-else-if="visible.records.length < 3" class="few-tip sub">现在只有 {{ visible.records.length }} 条记录。记录越多，AI 找到的延续、依据、修正关系越多，脉络就越清楚。</div>
        <EChart ref="chartRef" :option="graphOption" height="calc(100vh - 330px)" @click="onChartClick" @ready="(c) => c.on('datazoom', onDataZoom)" />
        <div class="hint sub">{{ layout === 'flow'
          ? '横向是时间（只排有记录的日期），每一行是一种记录类型 · 滚轮或拖动下方滑块查看更早的记录 · 点击记录只看它的直接关联 · 点击连线修改关系'
          : '拖拽节点调整布局 · 滚轮缩放 · 点击记录只看它的直接关联 · 点击连线修改关系' }}</div>
      </div>

      <!-- 时间轴 -->
      <div v-show="mode === 'timeline'" class="timeline card">
        <div v-if="!timelineGroups.length" class="empty-tip">没有符合条件的记录</div>
        <div v-for="g in timelineGroups" :key="g.day" class="day">
          <div class="dlabel"><b>{{ g.day.slice(5) }}</b><span>{{ weekday(g.day) }}</span></div>
          <div class="dcards">
            <div v-for="n in g.items" :key="n.id" class="tcard" :style="{ borderLeftColor: RECORD_TYPES[n.recordType].color }"
                 :class="{ active: selected?.id === n.id }" @click="$router.push(`/records/${n.dbId}`)">
              <div class="th">
                <span class="rid">#{{ n.seqNo }}</span><b>{{ n.title }}</b>
                <el-tag size="small" :type="RECORD_TYPES[n.recordType].tag">{{ RECORD_TYPES[n.recordType].label }}</el-tag>
                <span class="sub">{{ fmt(n.occurredAt, 'HH:mm') }}</span>
                <div class="grow"></div>
                <el-tag v-for="t in n.tags" :key="t" size="small" round effect="plain" class="tg">{{ t }}</el-tag>
              </div>
              <div class="ts">{{ n.summary }}</div>
              <div v-if="outLinks(n.id).length" class="tl">
                <span v-for="l in outLinks(n.id)" :key="l.id" class="lk" :class="{ pend: l.status === 'PENDING' }"
                      :style="{ color: RELATION_TYPES[l.relationType].color, borderColor: RELATION_TYPES[l.relationType].color }">
                  {{ RELATION_TYPES[l.relationType].label }} {{ nodeLabel(l.target) }}{{ l.status === 'PENDING' ? '（待确认）' : '' }}
                </span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- 详情面板 -->
      <div v-if="mode === 'graph' && selected" class="panel card">
        <div class="ph">
          <b>{{ selected.kind === 'RELATION' ? '关系详情' : selected.kind === 'ENTITY' ? '实体' : '#' + selected.seqNo + ' ' + selected.title }}</b>
          <el-icon class="close" @click="clearFocus"><Close /></el-icon>
        </div>
        <template v-if="selected.kind === 'RECORD'">
          <el-tag size="small" :type="RECORD_TYPES[selected.recordType].tag">{{ RECORD_TYPES[selected.recordType].label }}</el-tag>
          <span class="sub" style="margin-left: 6px">{{ fmt(selected.occurredAt) }}</span>
          <p class="psum">{{ selected.summary }}</p>
          <div class="chips"><el-tag v-for="t in selected.tags" :key="t" size="small" round>{{ t }}</el-tag></div>
          <div class="sub mt">相邻：{{ neighborCount(selected.id) }} 个节点</div>
          <div class="flex mt">
            <el-button type="primary" size="small" @click="$router.push(`/records/${selected.dbId}`)">查看原文</el-button>
            <el-button size="small" :disabled="readonly" @click="openAdd(selected.dbId)">从这里连线</el-button>
          </div>
        </template>
        <template v-else-if="selected.kind === 'ENTITY'">
          <div class="ename"><span class="type-dot" :style="{ background: ENTITY_TYPES[selected.entityType]?.color }"></span>{{ selected.name }}</div>
          <div class="sub">{{ ENTITY_TYPES[selected.entityType]?.label }} · 被 {{ selected.mentionCount }} 条记录提及</div>
          <div class="mt mentions">
            <div v-for="r in mentionRecords(selected.id)" :key="r.id" class="mr" @click="$router.push(`/records/${r.dbId}`)">
              <span class="rid">#{{ r.seqNo }}</span><span class="rs">{{ r.title }} · {{ r.summary }}</span>
            </div>
          </div>
        </template>
        <template v-else>
          <div class="relpair"><span class="rid">{{ nodeLabel(selected.source) }}</span> → <span class="rid">{{ nodeLabel(selected.target) }}</span></div>
          <el-form label-width="60px" size="small" class="mt">
            <el-form-item label="类型">
              <el-select v-model="relEdit.relationType" :disabled="readonly">
                <el-option v-for="(t, k) in RELATION_TYPES" :key="k" :label="t.label" :value="k" />
              </el-select>
            </el-form-item>
            <el-form-item label="理由"><el-input v-model="relEdit.reason" type="textarea" :rows="3" :disabled="readonly" /></el-form-item>
            <el-form-item label="状态">
              <el-tag size="small" :type="selected.status === 'PENDING' ? 'warning' : 'success'">{{ selected.status === 'PENDING' ? '待确认' : '已生效' }}</el-tag>
              <span class="sub" style="margin-left: 6px">{{ selected.from === 'USER' ? '手动添加' : 'AI 置信度 ' + selected.confidence }}</span>
            </el-form-item>
          </el-form>
          <div class="flex">
            <el-button v-if="selected.status === 'PENDING'" type="success" size="small" :disabled="readonly" @click="confirmRel">确认</el-button>
            <el-button type="primary" size="small" :disabled="readonly" @click="saveRel">保存修改</el-button>
            <el-button type="danger" plain size="small" :disabled="readonly" @click="deleteRel">删除关系</el-button>
          </div>
        </template>
      </div>
    </div>

    <el-dialog v-model="addVisible" title="新增关系" width="560px">
      <el-form label-width="80px">
        <el-form-item label="记录 A"><el-select v-model="addForm.sourceRecordId" filterable style="width: 100%"><el-option v-for="n in recordNodes" :key="n.dbId" :label="`#${n.seqNo} ${n.title}`" :value="n.dbId" /></el-select></el-form-item>
        <el-form-item label="关系类型">
          <el-radio-group v-model="addForm.relationType">
            <el-radio-button v-for="(t, k) in RELATION_TYPES" :key="k" :value="k">{{ t.label }}</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="记录 B"><el-select v-model="addForm.targetRecordId" filterable style="width: 100%"><el-option v-for="n in recordNodes" :key="n.dbId" :label="`#${n.seqNo} ${n.title}`" :value="n.dbId" :disabled="n.dbId === addForm.sourceRecordId" /></el-select></el-form-item>
        <el-form-item label="说明"><el-input v-model="addForm.reason" placeholder="可选" /></el-form-item>
        <div class="sub" style="padding-left: 80px">箭头统一从较早的记录指向较晚的记录，A、B 顺序填反也会自动调整。</div>
      </el-form>
      <template #footer>
        <el-button @click="addVisible = false">取消</el-button>
        <el-button type="primary" :disabled="!addForm.sourceRecordId || !addForm.targetRecordId" @click="addRel">添加</el-button>
      </template>
    </el-dialog>

    <PendingDialog v-model="pendingVisible" :project-id="pid" @changed="refresh" />
    <VersionDrawer v-model="versionVisible" :project-id="pid" :readonly="readonly" @changed="refresh" />
    <EntityDrawer v-model="entityVisible" :project-id="pid" :readonly="readonly" @changed="refresh" />
  </div>
</template>

<script setup>
import { computed, inject, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Bell, Plus, CollectionTag, Clock, Download } from '@element-plus/icons-vue'
import dayjs from 'dayjs'
import { graphApi } from '../api'
import { ENTITY_TYPES, RECORD_TYPES, RELATION_TYPES, fmt } from '../utils/format'
import { useNotifyStore } from '../stores/notify'
import EChart from '../components/EChart.vue'
import PendingDialog from '../components/PendingDialog.vue'
import VersionDrawer from '../components/VersionDrawer.vue'
import EntityDrawer from '../components/EntityDrawer.vue'

const route = useRoute()
const pid = Number(route.params.id)
const project = inject('project')
const reloadProject = inject('reloadProject')
const readonly = computed(() => project.value?.status === 'ARCHIVED')
const mode = ref(route.query.mode || 'graph')
const layout = ref(localStorage.getItem('fm_graph_layout') || 'flow')
// 同一页面内 ?focus= 变化（如引导、记录详情跳转）也要聚焦
watch(() => route.query.focus, (f) => { if (f && graph.value) focusOn('R' + f) })
watch(layout, (v) => { localStorage.setItem('fm_graph_layout', v); focusId.value = null })
const focusId = ref(null)
let zoomWin = null // 保留用户拖动后的时间窗口，聚焦等操作不重置
const graph = ref(null)
const loading = ref(false)
const selected = ref(null)
const chartRef = ref()
const pendingVisible = ref(!!route.query.pending)
const versionVisible = ref(false)
const entityVisible = ref(false)
const addVisible = ref(false)
const addForm = reactive({ sourceRecordId: null, targetRecordId: null, relationType: 'CONTINUE', reason: '' })
const relEdit = reactive({ relationType: '', reason: '' })
const f = reactive({ tags: [], range: null, showEntities: false, hideMinor: true, showPending: false, relTypes: Object.keys(RELATION_TYPES) })
const notify = useNotifyStore()

const nodes = computed(() => graph.value?.nodes || [])
const links = computed(() => graph.value?.links || [])
const pendingCount = computed(() => links.value.filter((l) => l.kind === 'RELATION' && l.status === 'PENDING').length)
const allTags = computed(() => [...new Set(nodes.value.flatMap((n) => n.tags || []))])

/** 按标签与时间段过滤后的记录节点 */
const recordNodes = computed(() => nodes.value.filter((n) => n.kind === 'RECORD').filter((n) => {
  if (f.tags.length && !(n.tags || []).some((t) => f.tags.includes(t))) return false
  if (f.range?.length) {
    const d = dayjs(n.occurredAt).format('YYYY-MM-DD')
    if (d < f.range[0] || d > f.range[1]) return false
  }
  return true
}))
const visible = computed(() => {
  const rset = new Set(recordNodes.value.map((n) => n.id))
  const rels = links.value.filter((l) => l.kind === 'RELATION' && rset.has(l.source) && rset.has(l.target) && f.relTypes.includes(l.relationType)
    && (f.showPending || l.status !== 'PENDING'))
  let ents = []
  let mentions = []
  if (f.showEntities) {
    mentions = links.value.filter((l) => l.kind === 'MENTION' && rset.has(l.source))
    const cnt = {}
    mentions.forEach((m) => { cnt[m.target] = (cnt[m.target] || 0) + 1 })
    ents = nodes.value.filter((n) => n.kind === 'ENTITY' && cnt[n.id] && (!f.hideMinor || cnt[n.id] >= 2))
    const eset = new Set(ents.map((e) => e.id))
    mentions = mentions.filter((m) => eset.has(m.target))
  }
  return { records: recordNodes.value, ents, rels, mentions }
})

const nodeById = computed(() => Object.fromEntries(nodes.value.map((n) => [n.id, n])))
const nodeLabel = (id) => { const n = nodeById.value[id]; return n ? (n.kind === 'RECORD' ? `#${n.seqNo} ${n.title}` : n.name) : id }
const focusLabel = computed(() => (focusId.value ? nodeLabel(focusId.value) : ''))
/** 聚焦：只保留选中节点和它的一跳邻居，其余淡化 */
const focusSet = computed(() => {
  if (!focusId.value) return null
  const s = new Set([focusId.value])
  const v = visible.value
  ;[...v.rels, ...v.mentions].forEach((l) => {
    if (l.source === focusId.value) s.add(l.target)
    if (l.target === focusId.value) s.add(l.source)
  })
  return s
})
const dim = (id) => focusSet.value && !focusSet.value.has(id)
const short = (t, n = 8) => (t && t.length > n ? t.slice(0, n - 1) + '…' : t || '')
const LANES = Object.keys(RECORD_TYPES)

function tooltip(p) {
  const r = p.data?.raw
  if (!r) return ''
  if (p.dataType === 'edge') {
    if (r.kind === 'MENTION') return `${nodeLabel(r.source)} 提及（${r.role || ''}）`
    return `<b>${nodeLabel(r.source)} → ${nodeLabel(r.target)}</b><br/>${RELATION_TYPES[r.relationType].label}${r.status === 'PENDING' ? '（待确认）' : ''}<br/><span style="color:#888">${r.reason || ''}</span>`
  }
  if (r.kind === 'RECORD') return `<b>#${r.seqNo} ${r.title}</b><br/>${RECORD_TYPES[r.recordType].label} · ${fmt(r.occurredAt, 'YYYY-MM-DD HH:mm')}<br/><span style="color:#666">${r.summary || ''}</span>`
  return `<b>${r.name}</b>（${ENTITY_TYPES[r.entityType]?.label}）<br/>被 ${r.mentionCount} 条记录提及`
}

function relEdges(v, curveness) {
  return [
    ...v.rels.map((l) => {
      const off = dim(l.source) || dim(l.target)
      return {
        source: l.source, target: l.target, raw: l,
        lineStyle: { color: RELATION_TYPES[l.relationType].color, width: 2, type: l.status === 'PENDING' ? 'dashed' : 'solid', curveness, opacity: off ? 0.06 : 0.85 },
        symbol: ['none', 'arrow'], symbolSize: 8,
        label: { show: false, formatter: RELATION_TYPES[l.relationType].label + (l.status === 'PENDING' ? '（待确认）' : ''), fontSize: 11, color: RELATION_TYPES[l.relationType].color }
      }
    }),
    ...v.mentions.map((l) => ({ source: l.source, target: l.target, raw: l, symbol: ['none', 'none'],
      lineStyle: { color: '#c9d3cd', width: 1, opacity: dim(l.source) || dim(l.target) ? 0.04 : 0.5, curveness: 0 } }))
  ]
}

/** 时间分层：横轴是有记录的日期（不留空白天），纵轴是记录类型泳道；同一天同一泳道的多条记录上下错开 */
const flowOption = computed(() => {
  const v = visible.value
  const days = [...new Set(v.records.map((n) => dayjs(n.occurredAt).format('YYYY-MM-DD')))].sort()
  const dayIdx = Object.fromEntries(days.map((d, i) => [d, i]))
  const showEnt = f.showEntities && v.ents.length
  const lanes = showEnt ? [...LANES, 'ENTITY'] : LANES
  const groups = {}
  v.records.forEach((n) => {
    const k = dayIdx[dayjs(n.occurredAt).format('YYYY-MM-DD')] + '|' + n.recordType
    ;(groups[k] = groups[k] || []).push(n)
  })
  const pos = {}
  Object.values(groups).forEach((g) => {
    g.sort((a, b) => (a.occurredAt < b.occurredAt ? -1 : 1))
    const step = Math.min(0.3, 0.84 / g.length)
    g.forEach((n, i) => {
      pos[n.id] = [dayIdx[dayjs(n.occurredAt).format('YYYY-MM-DD')], LANES.indexOf(n.recordType) + (i - (g.length - 1) / 2) * step]
    })
  })
  const data = v.records.map((n) => ({
    id: n.id, name: n.id, value: pos[n.id], raw: n, symbol: 'roundRect', symbolSize: [112, 34],
    itemStyle: { color: '#fff', borderColor: RECORD_TYPES[n.recordType].color, borderWidth: 2, opacity: dim(n.id) ? 0.15 : 1,
      shadowBlur: focusId.value === n.id ? 12 : 4, shadowColor: 'rgba(31,77,58,.18)' },
    label: { show: true, opacity: dim(n.id) ? 0.2 : 1, formatter: `{n|#${n.seqNo}} {t|${short(n.title)}}`,
      rich: { n: { color: RECORD_TYPES[n.recordType].color, fontWeight: 700, fontSize: 11 }, t: { color: '#2d3b33', fontSize: 11.5 } } }
  }))
  if (showEnt) {
    const xs = {}
    v.mentions.forEach((m) => { if (pos[m.source]) (xs[m.target] = xs[m.target] || []).push(pos[m.source][0]) })
    v.ents.forEach((e, i) => {
      const arr = xs[e.id] || [0]
      data.push({ id: e.id, name: e.name, value: [arr.reduce((a, b) => a + b, 0) / arr.length, lanes.length - 1 + (i % 2 ? 0.22 : -0.22)], raw: e,
        symbol: 'roundRect', symbolSize: [Math.max(44, e.name.length * 12 + 14), 22],
        itemStyle: { color: '#fff', borderColor: ENTITY_TYPES[e.entityType]?.color, borderWidth: 1.5, opacity: dim(e.id) ? 0.15 : 1 },
        label: { show: true, color: ENTITY_TYPES[e.entityType]?.color, fontSize: 11, opacity: dim(e.id) ? 0.2 : 1 } })
    })
  }
  const N = Math.max(1, days.length)
  const win = Math.min(100, (9 / N) * 100)
  const zoom = zoomWin || { start: 100 - win, end: 100 }
  const laneName = (k) => (k === 'ENTITY' ? '实体' : RECORD_TYPES[k].label)
  return {
    tooltip: { confine: true, formatter: tooltip },
    grid: { left: 52, right: 24, top: 34, bottom: 56 },
    xAxis: [
      { type: 'category', data: days, position: 'top', axisTick: { show: false }, axisLine: { show: false },
        axisLabel: { color: '#5a6b62', fontSize: 11.5, formatter: (d) => `${d.slice(5)} 周${'日一二三四五六'[dayjs(d).day()]}` },
        splitLine: { show: true, lineStyle: { color: '#eef2ef' } } },
      { type: 'value', min: -0.5, max: N - 0.5, show: false }
    ],
    yAxis: [
      { type: 'category', data: lanes, inverse: true, axisTick: { show: false }, axisLine: { show: false },
        axisLabel: { formatter: laneName, color: (k) => (k === 'ENTITY' ? '#7c8fb0' : RECORD_TYPES[k]?.color), fontWeight: 600, fontSize: 13 },
        splitArea: { show: true, areaStyle: { color: ['#fbfcfb', '#f3f7f4'] } } },
      { type: 'value', min: -0.5, max: lanes.length - 0.5, inverse: true, show: false }
    ],
    dataZoom: [
      { type: 'inside', xAxisIndex: [0, 1], start: zoom.start, end: zoom.end, zoomOnMouseWheel: 'shift', moveOnMouseWheel: true },
      { type: 'slider', xAxisIndex: [0, 1], start: zoom.start, end: zoom.end, height: 16, bottom: 14, brushSelect: false,
        borderColor: '#e3ece6', fillerColor: 'rgba(47,133,90,.12)', handleStyle: { color: '#2f855a' }, labelFormatter: '' }
    ],
    animationDurationUpdate: 400,
    series: [{
      type: 'graph', coordinateSystem: 'cartesian2d', xAxisIndex: 1, yAxisIndex: 1, data, edges: relEdges(v, 0.28),
      emphasis: { focus: 'adjacency', lineStyle: { width: 3 }, edgeLabel: { show: true } },
      blur: { itemStyle: { opacity: 0.15 }, lineStyle: { opacity: 0.05 }, label: { opacity: 0.2 } },
      edgeLabel: { show: false }
    }]
  }
})

/** 自由布局：力导向，节点只显示编号，排斥力加大避免挤在一起 */
const forceOption = computed(() => {
  const v = visible.value
  const data = [
    ...v.records.map((n) => ({
      id: n.id, name: n.id, raw: n, symbol: 'circle', symbolSize: focusId.value === n.id ? 38 : 30,
      itemStyle: { color: RECORD_TYPES[n.recordType].color, borderColor: '#fff', borderWidth: 2, shadowBlur: 6, shadowColor: 'rgba(0,0,0,.15)', opacity: dim(n.id) ? 0.15 : 1 },
      label: { show: true, formatter: '#' + n.seqNo, color: '#fff', fontSize: 10, fontWeight: 600, opacity: dim(n.id) ? 0.2 : 1 }
    })),
    ...v.ents.map((n) => ({
      id: n.id, name: n.name, raw: n, symbol: 'roundRect', symbolSize: [Math.max(44, n.name.length * 12 + 14), 22],
      itemStyle: { color: '#fff', borderColor: ENTITY_TYPES[n.entityType]?.color, borderWidth: 1.5, opacity: dim(n.id) ? 0.15 : 1 },
      label: { show: true, color: ENTITY_TYPES[n.entityType]?.color, fontSize: 11, opacity: dim(n.id) ? 0.2 : 1 }
    }))
  ]
  return {
    tooltip: { confine: true, formatter: tooltip },
    animationDurationUpdate: 600,
    series: [{
      type: 'graph', layout: 'force', roam: true, draggable: true, data, edges: relEdges(v, 0.12),
      force: { repulsion: 260, edgeLength: [70, 140], gravity: 0.12, friction: 0.2, layoutAnimation: true },
      emphasis: { focus: 'adjacency', lineStyle: { width: 3.5 }, edgeLabel: { show: true } },
      blur: { itemStyle: { opacity: 0.15 }, lineStyle: { opacity: 0.05 }, label: { opacity: 0.2 } },
      edgeLabel: { show: false }, scaleLimit: { min: 0.3, max: 3 }
    }]
  }
})
const graphOption = computed(() => (layout.value === 'flow' ? flowOption.value : forceOption.value))
function onDataZoom() {
  const o = chartRef.value?.chart?.getOption()
  const z = o?.dataZoom?.[0]
  if (z) zoomWin = { start: z.start, end: z.end }
}
function clearFocus() { focusId.value = null; selected.value = null }

const timelineGroups = computed(() => {
  const g = {}
  ;[...recordNodes.value].sort((a, b) => (a.occurredAt < b.occurredAt ? 1 : -1)).forEach((n) => {
    const d = dayjs(n.occurredAt).format('YYYY-MM-DD')
    ;(g[d] = g[d] || []).push(n)
  })
  return Object.entries(g).map(([day, items]) => ({ day, items }))
})
const weekday = (d) => '周' + '日一二三四五六'[dayjs(d).day()]
const outLinks = (id) => links.value.filter((l) => l.kind === 'RELATION' && l.source === id)
const neighborCount = (id) => links.value.filter((l) => l.source === id || l.target === id).length
const mentionRecords = (eid) => {
  const ids = new Set(links.value.filter((l) => l.kind === 'MENTION' && l.target === eid).map((l) => l.source))
  return nodes.value.filter((n) => ids.has(n.id))
}
function toggleRel(k) {
  f.relTypes = f.relTypes.includes(k) ? f.relTypes.filter((x) => x !== k) : [...f.relTypes, k]
}

function onChartClick(p) {
  const r = p.data?.raw
  if (!r) return
  if (p.dataType === 'edge' && r.kind === 'MENTION') return
  selected.value = r
  if (p.dataType === 'node') focusId.value = focusId.value === r.id ? null : r.id
  if (r.kind === 'RELATION') { relEdit.relationType = r.relationType; relEdit.reason = r.reason }
}

async function load() {
  loading.value = true
  try { graph.value = await graphApi.graph(pid) } finally { loading.value = false }
  if (route.query.focus && !focusId.value) focusOn('R' + route.query.focus)
}
/** 从记录详情“在脉络中查看”跳过来：聚焦这条记录，并把时间窗口移到它附近 */
function focusOn(id) {
  const n = nodeById.value[id]
  if (!n) return
  mode.value = 'graph'
  focusId.value = id
  selected.value = n
  const days = [...new Set(recordNodes.value.map((x) => dayjs(x.occurredAt).format('YYYY-MM-DD')))].sort()
  const i = days.indexOf(dayjs(n.occurredAt).format('YYYY-MM-DD'))
  if (i >= 0 && days.length > 9) {
    const N = days.length
    const center = ((i + 0.5) / N) * 100
    const half = (4.5 / N) * 100
    const start = Math.max(0, Math.min(100 - 2 * half, center - half))
    zoomWin = { start, end: start + 2 * half }
  }
}
async function refresh() { selected.value = null; focusId.value = null; await load(); reloadProject() }

function openAdd(src = null) {
  addForm.sourceRecordId = src; addForm.targetRecordId = null; addForm.relationType = 'CONTINUE'; addForm.reason = ''
  addVisible.value = true
}
async function addRel() {
  await graphApi.addRelation(pid, { ...addForm })
  ElMessage.success('已添加关系')
  addVisible.value = false
  refresh()
}
async function saveRel() {
  await graphApi.updateRelation(selected.value.id, { ...relEdit })
  ElMessage.success('已修改')
  refresh()
}
async function confirmRel() {
  await graphApi.confirm(selected.value.id, { action: 'CONFIRM' })
  ElMessage.success('已确认')
  refresh()
}
async function deleteRel() {
  await ElMessageBox.confirm('删除这条关系？可以通过版本回退恢复。', '删除关系', { type: 'warning' })
  await graphApi.removeRelation(selected.value.id)
  ElMessage.success('已删除')
  refresh()
}
function exportPng() {
  const chart = chartRef.value?.chart
  if (!chart) return
  const url = chart.getDataURL({ type: 'png', pixelRatio: 2, backgroundColor: '#fff' })
  const a = document.createElement('a')
  a.href = url
  a.download = `${project.value?.name || '脉络'}-关系图-v${graph.value?.version}.png`
  a.click()
}

let off
onMounted(() => {
  load()
  off = notify.on((m) => { if (m.type === 'PARSE_STATUS' && m.data.projectId === pid && m.data.status === 'DONE') load() })
})
onBeforeUnmount(() => off && off())
</script>

<style scoped>
.toolbar { display: flex; align-items: center; gap: 6px; padding: 10px 12px; flex-wrap: wrap; }
.toolbar :deep(.el-checkbox) { margin-right: 4px; }
.toolbar :deep(.el-button + .el-button) { margin-left: 0; }
.stage { position: relative; }
.graph-wrap { padding: 8px 10px; position: relative; }
.legend { display: flex; gap: 12px; align-items: center; font-size: 12.5px; padding: 4px 6px 8px; flex-wrap: wrap; }
.lg { display: flex; align-items: center; gap: 5px; cursor: pointer; user-select: none; }
.lg.static { cursor: default; color: var(--fm-sub); }
.lg.off { opacity: .35; }
.lg i { width: 18px; height: 3px; border-radius: 2px; display: inline-block; }
.lg i.dash { background: repeating-linear-gradient(90deg, #888 0 4px, transparent 4px 7px); }
.lg .dot { width: 10px; height: 10px; border-radius: 50%; display: inline-block; }
.lg .dia { width: 16px; height: 9px; border: 1.5px solid #7c8fb0; border-radius: 3px; display: inline-block; }
.sep { width: 1px; height: 14px; background: #dde3df; }
.few-tip { padding: 2px 8px 6px; }
.legend .grow { flex: 1; }
.hint { position: absolute; bottom: 10px; left: 16px; font-size: 12px; }
.panel { position: absolute; top: 46px; right: 16px; width: 300px; box-shadow: 0 8px 24px rgba(31, 77, 58, .14); z-index: 5; }
.ph { display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; }
.close { cursor: pointer; color: var(--fm-sub); }
.psum { font-size: 14px; line-height: 1.6; margin: 10px 0; }
.chips { display: flex; gap: 6px; flex-wrap: wrap; }
.ename { font-size: 16px; font-weight: 600; display: flex; align-items: center; margin-bottom: 4px; }
.mentions { max-height: 300px; overflow: auto; }
.mr { display: flex; gap: 6px; padding: 6px 4px; font-size: 13px; cursor: pointer; border-radius: 6px; }
.mr:hover { background: #f6f9f7; }
.rid { font-family: Menlo, Consolas, monospace; font-weight: 700; color: var(--fm-green); }
.rs { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.relpair { font-size: 15px; }
.timeline { padding: 16px 20px; max-height: calc(100vh - 250px); overflow: auto; }
.day { display: flex; gap: 18px; position: relative; padding-bottom: 6px; }
.day::before { content: ''; position: absolute; left: 61px; top: 26px; bottom: 0; width: 2px; background: #e3ece6; }
.dlabel { width: 52px; text-align: right; padding-top: 4px; flex-shrink: 0; }
.dlabel b { display: block; font-size: 16px; color: var(--fm-green-dark); }
.dlabel span { font-size: 12px; color: var(--fm-sub); }
.dcards { flex: 1; display: flex; flex-direction: column; gap: 10px; padding-left: 18px; padding-bottom: 14px; position: relative; }
.dcards::before { content: ''; position: absolute; left: -6px; top: 10px; width: 10px; height: 10px; border-radius: 50%; background: var(--fm-green); border: 2px solid #fff; box-shadow: 0 0 0 2px #cfe3d7; }
.tcard { background: #fbfcfb; border: 1px solid #e6ebe7; border-left: 4px solid; border-radius: 8px; padding: 10px 12px; cursor: pointer; transition: .15s; }
.tcard:hover { background: #fff; box-shadow: 0 3px 12px rgba(31, 77, 58, .08); }
.th { display: flex; align-items: center; gap: 8px; }
.tg { border-color: #cfe3d7; color: var(--fm-green); }
.ts { font-size: 14px; margin: 6px 0 2px; line-height: 1.55; }
.tl { display: flex; gap: 6px; flex-wrap: wrap; margin-top: 6px; }
.lk { font-size: 12px; border: 1px solid; border-radius: 10px; padding: 0 8px; background: #fff; }
.lk.pend { border-style: dashed; }
</style>
