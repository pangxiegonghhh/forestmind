<template>
  <el-dialog :model-value="modelValue" width="780px" top="6vh" @update:model-value="$emit('update:modelValue', $event)" @open="load">
    <template #header>
      <div class="hd">
        <b>待确认关系</b>
        <span class="sub">AI 对这些关系把握不大（置信度 0.5 ~ 0.8），请你来判断</span>
      </div>
    </template>
    <div v-loading="loading" class="wrap">
      <div v-if="!list.length && !loading" class="empty-tip"><el-icon size="30"><CircleCheck /></el-icon><div>没有待确认的关系，脉络已经很清晰了</div></div>
      <div v-for="it in list" :key="it.id" class="item">
        <div class="pair">
          <div class="rec" @click="open(it.sourceRecord.id)">
            <div class="rid">#{{ it.sourceRecord.seqNo }} <b class="tt">{{ it.sourceRecord.title }}</b> <span class="sub">{{ fmt(it.sourceRecord.occurredAt, 'MM-DD') }}</span></div>
            <div class="rs">{{ it.sourceRecord.summary }}</div>
          </div>
          <div class="mid">
            <el-tag :color="RELATION_TYPES[it.relationType].color" effect="dark" style="border: none">{{ RELATION_TYPES[it.relationType].label }}</el-tag>
            <div class="arrow">→</div>
            <el-progress :percentage="Math.round(it.confidence * 100)" :stroke-width="6" :color="'#d69e2e'" style="width: 96px" />
          </div>
          <div class="rec" @click="open(it.targetRecord.id)">
            <div class="rid">#{{ it.targetRecord.seqNo }} <b class="tt">{{ it.targetRecord.title }}</b> <span class="sub">{{ fmt(it.targetRecord.occurredAt, 'MM-DD') }}</span></div>
            <div class="rs">{{ it.targetRecord.summary }}</div>
          </div>
        </div>
        <div class="reason"><el-icon><ChatDotRound /></el-icon>AI 的理由：{{ it.reason || '无' }}</div>
        <div class="ops">
          <el-button type="success" size="small" :icon="Check" @click="act(it, 'CONFIRM')">确认</el-button>
          <el-button size="small" :icon="Close" @click="act(it, 'REJECT')">拒绝</el-button>
          <el-select v-model="it._type" placeholder="改为其他类型" size="small" style="width: 140px" @change="(v) => act(it, 'CHANGE_TYPE', v)">
            <el-option v-for="(t, k) in RELATION_TYPES" :key="k" :label="t.label" :value="k" :disabled="k === it.relationType" />
          </el-select>
        </div>
      </div>
    </div>
    <template #footer>
      <span class="sub" style="float: left; line-height: 32px">每次确认都会生成一个新的脉络版本，可随时回退</span>
      <el-button @click="$emit('update:modelValue', false)">关闭</el-button>
      <el-button type="primary" :disabled="!list.length" @click="confirmAll">全部确认（{{ list.length }}）</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check, Close } from '@element-plus/icons-vue'
import { graphApi } from '../api'
import { RELATION_TYPES, fmt } from '../utils/format'

const props = defineProps({ modelValue: Boolean, projectId: Number })
const emit = defineEmits(['update:modelValue', 'changed'])
const router = useRouter()
const list = ref([])
const loading = ref(false)

async function load() {
  loading.value = true
  try { list.value = (await graphApi.pending(props.projectId)).map((x) => ({ ...x, _type: null })) } finally { loading.value = false }
}
async function act(it, action, relationType) {
  await graphApi.confirm(it.id, { action, relationType })
  ElMessage.success({ CONFIRM: '已确认', REJECT: '已拒绝', CHANGE_TYPE: '已修改类型并确认' }[action])
  list.value = list.value.filter((x) => x.id !== it.id)
  emit('changed')
}
async function confirmAll() {
  await ElMessageBox.confirm(`确认全部 ${list.value.length} 条关系？`, '批量确认', { type: 'info' })
  const n = await graphApi.confirmAll(props.projectId)
  ElMessage.success(`已确认 ${n} 条关系`)
  list.value = []
  emit('changed')
}
onMounted(() => { if (props.modelValue) load() })
function open(id) { emit('update:modelValue', false); router.push(`/records/${id}`) }
</script>

<style scoped>
.hd { display: flex; align-items: baseline; gap: 10px; }
.wrap { max-height: 62vh; overflow: auto; min-height: 120px; }
.item { border: 1px solid #ecefe9; border-radius: 10px; padding: 12px 14px; margin-bottom: 10px; background: #fffdf7; }
.pair { display: flex; align-items: stretch; gap: 10px; }
.rec { flex: 1; background: #fff; border: 1px solid #eef2ef; border-radius: 8px; padding: 8px 10px; cursor: pointer; min-width: 0; }
.rec:hover { border-color: #b9d3c4; }
.rid { font-family: Menlo, Consolas, monospace; font-weight: 700; color: var(--fm-green); font-size: 13px; }
.rs { font-size: 13px; margin-top: 3px; line-height: 1.5; overflow: hidden; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.mid { width: 110px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 2px; }
.arrow { font-size: 18px; color: var(--fm-sub); line-height: 1; }
.reason { font-size: 13px; color: #7a6a3a; margin: 10px 0 8px; display: flex; gap: 6px; align-items: center; }
.ops { display: flex; gap: 8px; }
.empty-tip { display: flex; flex-direction: column; align-items: center; gap: 8px; color: var(--fm-green); }
.tt { color: #2d3b33; margin-left: 4px; }
</style>
