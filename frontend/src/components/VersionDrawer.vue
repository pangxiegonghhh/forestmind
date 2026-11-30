<template>
  <el-drawer :model-value="modelValue" title="脉络版本历史" size="520px" @update:model-value="$emit('update:modelValue', $event)" @open="load">
    <div class="sub tip">每次 AI 解析、确认或手动修正都会生成一个版本，并保存变更前后的快照。回退会把之后的变更反向应用，回退本身也会记成新版本。</div>
    <el-timeline v-loading="loading" class="mt">
      <el-timeline-item v-for="(v, i) in list" :key="v.id" :type="i === 0 ? 'primary' : ''" :hollow="i !== 0" :timestamp="fmt(v.createdAt, 'YYYY-MM-DD HH:mm:ss')" placement="top">
        <div class="ver">
          <div class="vh">
            <b>v{{ v.versionNo }}</b>
            <el-tag size="small" :type="TRIGGER_TYPES[v.triggerType].tag" effect="light">{{ TRIGGER_TYPES[v.triggerType].label }}</el-tag>
            <el-tag v-if="i === 0" size="small" effect="dark">当前</el-tag>
            <div class="grow"></div>
            <el-button link size="small" @click="toggle(v)">{{ v._open ? '收起' : `${v.changeCount} 项变更` }}</el-button>
            <el-button v-if="i !== 0" link type="danger" size="small" :disabled="readonly" @click="rollback(v)">回退到此版本</el-button>
          </div>
          <div class="desc">{{ v.description }}</div>
          <div v-if="v._open" class="changes">
            <div v-for="c in v._changes" :key="c.id" class="chg">
              <el-tag size="small" :type="{ ADD: 'success', UPDATE: 'warning', DELETE: 'danger' }[c.op]" effect="plain">{{ { ADD: '新增', UPDATE: '修改', DELETE: '删除' }[c.op] }}</el-tag>
              <span>{{ describe(c) }}</span>
            </div>
          </div>
        </div>
      </el-timeline-item>
    </el-timeline>
    <div v-if="!list.length && !loading" class="empty-tip">还没有版本</div>
  </el-drawer>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { graphApi } from '../api'
import { RELATION_TYPES, TRIGGER_TYPES, ENTITY_TYPES, fmt } from '../utils/format'

const props = defineProps({ modelValue: Boolean, projectId: Number, readonly: Boolean })
const emit = defineEmits(['update:modelValue', 'changed'])
const list = ref([])
const loading = ref(false)

async function load() {
  loading.value = true
  try { list.value = (await graphApi.versions(props.projectId)).map((v) => ({ ...v, _open: false, _changes: [] })) } finally { loading.value = false }
}
async function toggle(v) {
  v._open = !v._open
  if (v._open && !v._changes.length) v._changes = await graphApi.changes(props.projectId, v.id)
}
function describe(c) {
  const o = JSON.parse(c.afterJson || c.beforeJson || '{}')
  const b = c.beforeJson ? JSON.parse(c.beforeJson) : null
  if (c.targetType === 'RELATION') {
    let s = `关系 R${o.sourceRecordId} → R${o.targetRecordId}（${RELATION_TYPES[o.relationType]?.label}`
    if (c.op === 'UPDATE' && b) {
      if (b.status !== o.status) s += `，${statusLabel(b.status)} → ${statusLabel(o.status)}`
      if (b.relationType !== o.relationType) s += `，原为${RELATION_TYPES[b.relationType]?.label}`
    } else s += `，${statusLabel(o.status)}`
    return s + '）'
  }
  if (c.targetType === 'ENTITY') {
    if (c.op === 'UPDATE' && b && b.name !== o.name) return `实体「${b.name}」→「${o.name}」`
    return `实体「${o.name}」（${ENTITY_TYPES[o.entityType]?.label || ''}）`
  }
  return `R${o.recordId} 提及实体 #${o.entityId}` + (o.role ? `（${o.role}）` : '')
}
const statusLabel = (s) => ({ ACTIVE: '生效', PENDING: '待确认', REJECTED: '已拒绝' }[s] || s)
async function rollback(v) {
  await ElMessageBox.confirm(`回退到 v${v.versionNo}？v${v.versionNo} 之后的所有脉络变更都会被撤销（记录原文不受影响）。`, '版本回退', { type: 'warning', confirmButtonText: '回退' })
  await graphApi.rollback(props.projectId, v.versionNo)
  ElMessage.success(`已回退到 v${v.versionNo}`)
  emit('changed')
  load()
}
</script>

<style scoped>
.tip { line-height: 1.6; background: #f6f9f7; padding: 10px 12px; border-radius: 8px; }
.ver { background: #fff; border: 1px solid #eef2ef; border-radius: 8px; padding: 8px 10px; }
.vh { display: flex; align-items: center; gap: 6px; }
.desc { font-size: 13px; margin-top: 4px; color: #3a4a42; }
.changes { margin-top: 8px; border-top: 1px dashed #e6ebe7; padding-top: 6px; }
.chg { font-size: 12.5px; display: flex; gap: 6px; align-items: center; padding: 3px 0; }
</style>
