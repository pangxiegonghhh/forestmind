<template>
  <div v-loading="!data">
    <template v-if="data">
      <div class="stat-grid">
        <div class="stat"><div class="label">记录数</div><div class="value">{{ data.recordCount }}<small>条</small></div></div>
        <div class="stat"><div class="label">实体数</div><div class="value">{{ data.entityCount }}<small>个</small></div></div>
        <div class="stat"><div class="label">已生效关系</div><div class="value">{{ data.relationCount }}<small>条</small></div></div>
        <div class="stat pending" @click="$router.push(`/projects/${data.id}/graph?pending=1`)">
          <div class="label">待确认关系 <el-icon><Right /></el-icon></div>
          <div class="value" :class="{ warn: data.pendingCount }">{{ data.pendingCount }}<small>条</small></div>
        </div>
      </div>

      <div class="row mt">
        <div class="card" style="flex: 1.6">
          <div class="ctitle">最近 7 天记录趋势</div>
          <EChart :option="trendOption" height="250px" />
        </div>
        <div class="card" style="flex: 1">
          <div class="ctitle">记录类型分布</div>
          <EChart :option="pieOption" height="250px" />
        </div>
      </div>

      <div class="row mt">
        <div class="card" style="flex: 1">
          <div class="ctitle">高频实体</div>
          <div v-if="!data.topEntities.length" class="empty-tip">还没有实体，记一笔试试</div>
          <div v-for="e in data.topEntities" :key="e.id" class="ent">
            <span class="type-dot" :style="{ background: ENTITY_TYPES[e.entityType]?.color }"></span>
            <span class="ename">{{ e.name }}</span>
            <el-tag size="small" effect="plain">{{ ENTITY_TYPES[e.entityType]?.label }}</el-tag>
            <div class="bar"><div :style="{ width: (e.mentionCount / maxMention) * 100 + '%' }"></div></div>
            <span class="sub">{{ e.mentionCount }} 次</span>
          </div>
        </div>
        <div class="card" style="flex: 1.3">
          <div class="ctitle">最近记录 <router-link :to="`/projects/${data.id}/records`" class="more">全部记录</router-link></div>
          <div v-if="!data.recentRecords.length" class="empty-tip">
            暂无记录 <el-button type="primary" link @click="openEditor()">记第一笔</el-button>
          </div>
          <div v-for="r in data.recentRecords" :key="r.id" class="rec" @click="$router.push(`/records/${r.id}`)">
            <span class="rid">#{{ r.seqNo }}</span>
            <el-tag size="small" :type="RECORD_TYPES[r.recordType].tag" effect="light">{{ RECORD_TYPES[r.recordType].label }}</el-tag>
            <span class="rs"><b v-if="r.title">{{ r.title }} · </b>{{ r.summary || '（解析中…）' }}</span>
            <span class="sub">{{ fmt(r.occurredAt, 'MM-DD HH:mm') }}</span>
          </div>
        </div>
      </div>

      <div class="card mt ctx">
        <div><b>项目背景：</b>{{ data.background || '未填写' }}</div>
        <div class="sub mt">起止日期：{{ data.startDate || '未设置' }} ~ {{ data.endDate || '未设置' }} · 创建于 {{ fmt(data.createdAt) }}</div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { projectApi } from '../api'
import { ENTITY_TYPES, RECORD_TYPES, fmt } from '../utils/format'
import EChart from '../components/EChart.vue'

const route = useRoute()
const openEditor = inject('openEditor')
const data = ref(null)
const maxMention = computed(() => Math.max(1, ...(data.value?.topEntities || []).map((e) => e.mentionCount)))
const trendOption = computed(() => ({
  grid: { left: 36, right: 16, top: 20, bottom: 28 },
  tooltip: { trigger: 'axis' },
  xAxis: { type: 'category', data: data.value.trend.map((t) => t.day.slice(5)), axisTick: { show: false } },
  yAxis: { type: 'value', minInterval: 1, splitLine: { lineStyle: { color: '#eef2ef' } } },
  series: [{
    type: 'line', smooth: 0.25, data: data.value.trend.map((t) => t.cnt), symbolSize: 7,
    itemStyle: { color: '#2f6f4f' }, lineStyle: { width: 3 },
    areaStyle: { color: { type: 'linear', x: 0, y: 0, x2: 0, y2: 1, colorStops: [{ offset: 0, color: 'rgba(47,111,79,.28)' }, { offset: 1, color: 'rgba(47,111,79,0)' }] } }
  }]
}))
const pieOption = computed(() => ({
  tooltip: { trigger: 'item' },
  legend: { bottom: 0, icon: 'circle' },
  series: [{
    type: 'pie', radius: ['42%', '68%'], center: ['50%', '44%'], label: { formatter: '{b}\n{c} 条' },
    data: Object.entries(data.value.typeDist).map(([k, v]) => ({ name: RECORD_TYPES[k].label, value: v, itemStyle: { color: RECORD_TYPES[k].color } }))
  }]
}))

onMounted(async () => { data.value = await projectApi.overview(route.params.id) })
</script>

<style scoped>
.row { display: flex; gap: 14px; }
.ctitle { font-weight: 600; margin-bottom: 8px; display: flex; justify-content: space-between; }
.more { font-weight: 400; font-size: 13px; }
.pending { cursor: pointer; }
.warn { color: #d97706; }
.ent { display: flex; align-items: center; gap: 8px; padding: 7px 0; border-bottom: 1px dashed #eef2ef; }
.ent .sub { white-space: nowrap; width: 40px; text-align: right; }
.ename { width: 110px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.bar { flex: 1; height: 6px; background: #eef2ef; border-radius: 3px; overflow: hidden; }
.bar div { height: 100%; background: linear-gradient(90deg, #8fd19e, #2f6f4f); border-radius: 3px; }
.rec { display: flex; align-items: center; gap: 8px; padding: 9px 6px; border-bottom: 1px dashed #eef2ef; cursor: pointer; border-radius: 6px; }
.rec:hover { background: #f6f9f7; }
.rid { font-family: Menlo, Consolas, monospace; color: var(--fm-green); font-weight: 600; font-size: 13px; width: 34px; }
.rs { flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; font-size: 13.5px; }
.ctx { font-size: 13.5px; line-height: 1.7; }
</style>
