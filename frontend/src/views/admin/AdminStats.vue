<template>
  <div class="page">
    <div class="page-head">
      <div><h2 class="page-title">系统概览</h2><div class="sub">用户、项目与 AI 调用情况</div></div>
      <el-radio-group v-model="days" @change="loadStats">
        <el-radio-button :value="7">近 7 天</el-radio-button>
        <el-radio-button :value="14">近 14 天</el-radio-button>
        <el-radio-button :value="30">近 30 天</el-radio-button>
      </el-radio-group>
    </div>
    <div v-if="ov" class="stat-grid six">
      <div class="stat"><div class="label">用户数</div><div class="value">{{ ov.userCount }}</div></div>
      <div class="stat"><div class="label">项目数</div><div class="value">{{ ov.projectCount }}</div></div>
      <div class="stat"><div class="label">记录数</div><div class="value">{{ ov.recordCount }}</div></div>
      <div class="stat"><div class="label">成果数</div><div class="value">{{ ov.reportCount }}</div></div>
      <div class="stat"><div class="label">今日活跃用户</div><div class="value">{{ ov.todayActive }}</div></div>
      <div class="stat"><div class="label">今日 AI 调用</div><div class="value">{{ ov.todayCalls }}</div></div>
    </div>

    <div v-if="st" class="stat-grid mt">
      <div class="stat"><div class="label">调用次数</div><div class="value">{{ st.summary.calls }}<small>次</small></div></div>
      <div class="stat"><div class="label">Token 用量</div><div class="value">{{ (st.summary.tokens / 1000).toFixed(1) }}<small>k</small></div></div>
      <div class="stat"><div class="label">失败率</div><div class="value" :class="{ bad: st.summary.failRate > 5 }">{{ st.summary.failRate }}<small>%</small></div></div>
      <div class="stat"><div class="label">真实花费</div><div class="value">{{ Number(st.summary.cost || 0).toFixed(2) }}<small>元</small></div></div>
      <div class="stat"><div class="label">平均耗时</div><div class="value">{{ st.summary.avgLatency }}<small>ms</small></div></div>
    </div>

    <div v-if="st" class="row mt">
      <div class="card" style="flex: 2">
        <div class="ctitle">每日调用次数与 Token 用量</div>
        <EChart :option="dailyOption" height="300px" />
      </div>
      <div class="card" style="flex: 1">
        <div class="ctitle">调用类型</div>
        <EChart :option="bizOption" height="300px" />
      </div>
    </div>
    <div v-if="st" class="row mt">
      <div class="card" style="flex: 2">
        <div class="ctitle">失败率与平均耗时</div>
        <EChart :option="qualityOption" height="260px" />
      </div>
      <div class="card" style="flex: 1">
        <div class="ctitle">用户调用排行</div>
        <el-table :data="st.rank" size="small">
          <el-table-column type="index" label="#" width="40" />
          <el-table-column label="用户"><template #default="{ row }">{{ row.nickname || row.username }}</template></el-table-column>
          <el-table-column prop="calls" label="次数" width="70" />
          <el-table-column label="Token" width="90"><template #default="{ row }">{{ row.tokens }}</template></el-table-column>
          <el-table-column label="花费" width="80" align="right"><template #default="{ row }">¥{{ Number(row.cost || 0).toFixed(3) }}</template></el-table-column>
        </el-table>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { adminApi } from '../../api'
import EChart from '../../components/EChart.vue'

const days = ref(14)
const ov = ref(null)
const st = ref(null)
const BIZ = { EXTRACT: '信息提取', RELATE: '关联判断', REPORT: '成果生成' }
const axis = computed(() => st.value.daily.map((d) => d.day.slice(5)))

const dailyOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  legend: { top: 0 },
  grid: { left: 46, right: 56, top: 34, bottom: 28 },
  xAxis: { type: 'category', data: axis.value },
  yAxis: [{ type: 'value', name: '次数', minInterval: 1, splitLine: { lineStyle: { color: '#eef2ef' } } }, { type: 'value', name: 'Token', splitLine: { show: false } }],
  series: [
    { name: '调用次数', type: 'bar', data: st.value.daily.map((d) => d.calls), itemStyle: { color: '#2f6f4f', borderRadius: [4, 4, 0, 0] }, barMaxWidth: 22 },
    { name: 'Token 用量', type: 'line', yAxisIndex: 1, smooth: true, data: st.value.daily.map((d) => d.tokens), itemStyle: { color: '#d69e2e' } }
  ]
}))
const qualityOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  legend: { top: 0 },
  grid: { left: 46, right: 56, top: 34, bottom: 28 },
  xAxis: { type: 'category', data: axis.value },
  yAxis: [{ type: 'value', name: '失败率 %', max: (v) => Math.max(10, v.max), splitLine: { lineStyle: { color: '#eef2ef' } } }, { type: 'value', name: '耗时 ms', splitLine: { show: false } }],
  series: [
    { name: '失败率', type: 'line', data: st.value.daily.map((d) => d.failRate), itemStyle: { color: '#e53e3e' }, areaStyle: { color: 'rgba(229,62,62,.08)' } },
    { name: '平均耗时', type: 'line', yAxisIndex: 1, data: st.value.daily.map((d) => d.avgLatency), itemStyle: { color: '#3182ce' } }
  ]
}))
const bizOption = computed(() => ({
  tooltip: { trigger: 'item' },
  legend: { bottom: 0 },
  series: [{
    type: 'pie', radius: ['38%', '62%'], center: ['50%', '44%'], label: { formatter: '{d}%' },
    color: ['#2f6f4f', '#8fd19e', '#d69e2e'],
    data: st.value.biz.map((b) => ({ name: BIZ[b.bizType] || b.bizType, value: b.calls }))
  }]
}))

async function loadStats() { st.value = await adminApi.stats(days.value) }
onMounted(async () => { ov.value = await adminApi.overview(); loadStats() })
</script>

<style scoped>
.six { grid-template-columns: repeat(6, 1fr); }
.row { display: flex; gap: 14px; }
.ctitle { font-weight: 600; margin-bottom: 8px; }
.bad { color: #e53e3e; }
</style>
