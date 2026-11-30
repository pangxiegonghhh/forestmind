<template>
  <div class="pd" v-if="project">
    <div class="head">
      <div class="left">
        <el-button text :icon="ArrowLeft" @click="$router.push('/projects')">项目列表</el-button>
        <div class="title">
          <h2>{{ project.name }}</h2>
          <el-tag v-if="project.status === 'ARCHIVED'" type="info" size="small">已归档 · 只读</el-tag>
          <el-tag v-else type="success" size="small" effect="plain">脉络 v{{ project.currentVersion }}</el-tag>
        </div>
        <div class="goal"><el-icon><Aim /></el-icon>{{ project.goal || '未设置项目目标' }}</div>
      </div>
      <div class="right">
        <el-button :icon="Edit" :disabled="readonly" @click="formVisible = true">编辑项目</el-button>
        <el-button id="tour-add-record" type="primary" :icon="EditPen" :disabled="readonly" @click="editorVisible = true">记一笔</el-button>
      </div>
    </div>
    <div class="tabs">
      <router-link v-for="t in tabs" :key="t.path" :to="`/projects/${id}/${t.path}`" class="tab" active-class="on">
        <el-icon><component :is="t.icon" /></el-icon>{{ t.label }}
        <el-badge v-if="t.path === 'graph' && pending > 0" :value="pending" class="badge" type="warning" />
      </router-link>
    </div>
    <div class="body">
      <router-view :key="refreshKey" />
    </div>
    <RecordEditor v-model="editorVisible" :project-id="id" @saved="onSaved" />
    <ProjectForm v-model="formVisible" :project="project" @saved="load" />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, provide, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, Edit, EditPen } from '@element-plus/icons-vue'
import { projectApi, graphApi } from '../api'
import { useNotifyStore } from '../stores/notify'
import RecordEditor from '../components/RecordEditor.vue'
import ProjectForm from '../components/ProjectForm.vue'

const route = useRoute()
const id = computed(() => Number(route.params.id))
const project = ref(null)
const pending = ref(0)
const editorVisible = ref(false)
const formVisible = ref(false)
const refreshKey = ref(0)
const readonly = computed(() => project.value?.status === 'ARCHIVED')
const tabs = [
  { path: 'overview', label: '概览', icon: 'DataBoard' },
  { path: 'records', label: '记录', icon: 'Notebook' },
  { path: 'graph', label: '脉络', icon: 'Share' },
  { path: 'reports', label: '成果', icon: 'Document' }
]
const notify = useNotifyStore()

async function load() {
  project.value = await projectApi.get(id.value)
  pending.value = (await graphApi.pending(id.value)).length
}
function onSaved() { refreshKey.value++; load() }
provide('project', project)
provide('reloadProject', load)
provide('openEditor', () => { editorVisible.value = true })

let off
onMounted(() => {
  load()
  off = notify.on((m) => { if (m.type === 'PARSE_STATUS' && m.data.projectId === id.value && m.data.status === 'DONE') load() })
})
onBeforeUnmount(() => off && off())
watch(id, load)
</script>

<style scoped>
.pd { min-height: 100%; }
.head { background: #fff; padding: 12px 24px 0; display: flex; justify-content: space-between; align-items: flex-start; }
.left { min-width: 0; }
.title { display: flex; align-items: center; gap: 10px; margin: 2px 0 4px; }
.title h2 { margin: 0; font-size: 21px; }
.goal { color: var(--fm-sub); font-size: 13px; display: flex; gap: 6px; align-items: center; max-width: 900px; }
.right { display: flex; gap: 8px; padding-top: 30px; }
.tabs { background: #fff; padding: 0 24px; display: flex; gap: 4px; border-bottom: 1px solid #e6ebe7; margin-top: 10px; }
.tab { display: flex; align-items: center; gap: 6px; padding: 12px 16px; color: var(--fm-sub); border-bottom: 2px solid transparent; font-size: 14.5px; position: relative; }
.tab.on { color: var(--fm-green); border-color: var(--fm-green); font-weight: 600; }
.badge { margin-left: 2px; }
.badge :deep(.el-badge__content) { position: static; transform: none; }
.body { padding: 18px 24px; }
</style>
