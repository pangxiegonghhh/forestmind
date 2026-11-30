<template>
  <div class="page">
    <div class="page-head">
      <div>
        <h2 class="page-title">我的项目</h2>
        <div class="sub">每个项目是一片森林，记录是其中生长的树</div>
      </div>
      <div class="flex">
        <el-input v-model="keyword" placeholder="搜索项目名称或目标" clearable :prefix-icon="Search" style="width: 240px" @change="load" />
        <el-select v-model="status" placeholder="全部状态" clearable style="width: 120px" @change="load">
          <el-option label="进行中" value="ACTIVE" />
          <el-option label="已归档" value="ARCHIVED" />
        </el-select>
        <el-button id="tour-new-project" type="primary" :icon="Plus" @click="openForm()">新建项目</el-button>
      </div>
    </div>

    <div v-loading="loading" class="grid">
      <div v-for="p in list" :key="p.id" class="pcard" :class="{ archived: p.status === 'ARCHIVED' }" @click="$router.push(`/projects/${p.id}`)">
        <div class="top">
          <div class="name">{{ p.name }}</div>
          <el-tag v-if="p.status === 'ARCHIVED'" size="small" type="info">已归档</el-tag>
          <el-tag v-else size="small" type="success" effect="plain">进行中</el-tag>
          <el-dropdown trigger="click" @command="(c) => onCmd(c, p)" @click.stop>
            <el-icon class="more" @click.stop><MoreFilled /></el-icon>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="edit" :disabled="p.status === 'ARCHIVED'"><el-icon><Edit /></el-icon>编辑</el-dropdown-item>
                <el-dropdown-item v-if="p.status === 'ACTIVE'" command="archive"><el-icon><Box /></el-icon>归档</el-dropdown-item>
                <el-dropdown-item v-else command="restore"><el-icon><RefreshLeft /></el-icon>恢复</el-dropdown-item>
                <el-dropdown-item command="delete" divided><el-icon><Delete /></el-icon><span style="color:#e53e3e">删除</span></el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
        <div class="goal">{{ p.goal || '还没有填写项目目标' }}</div>
        <div class="nums">
          <div><b>{{ p.recordCount }}</b><span>记录</span></div>
          <div><b>{{ p.entityCount }}</b><span>实体</span></div>
          <div :class="{ warn: p.pendingCount > 0 }"><b>{{ p.pendingCount }}</b><span>待确认</span></div>
          <div><b>v{{ p.currentVersion }}</b><span>脉络版本</span></div>
        </div>
        <div class="foot">
          <span><el-icon><Calendar /></el-icon>{{ p.startDate || '未设置' }} ~ {{ p.endDate || '未设置' }}</span>
          <span>{{ fromNow(p.lastRecordAt) }}更新</span>
        </div>
      </div>
      <div class="pcard add" @click="openForm()">
        <el-icon><Plus /></el-icon>
        <div>新建项目</div>
      </div>
    </div>
    <ProjectForm v-model="formVisible" :project="editing" @saved="load" />
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search, Plus } from '@element-plus/icons-vue'
import { projectApi } from '../api'
import { fromNow } from '../utils/format'
import ProjectForm from '../components/ProjectForm.vue'

const list = ref([])
const loading = ref(false)
const keyword = ref('')
const status = ref('')
const formVisible = ref(false)
const editing = ref(null)

async function load() {
  loading.value = true
  try { list.value = await projectApi.list({ keyword: keyword.value, status: status.value }) } finally { loading.value = false }
}
function openForm(p = null) { editing.value = p; formVisible.value = true }
async function onCmd(c, p) {
  if (c === 'edit') openForm(p)
  if (c === 'archive' || c === 'restore') {
    await projectApi.setStatus(p.id, c === 'archive' ? 'ARCHIVED' : 'ACTIVE')
    ElMessage.success(c === 'archive' ? '已归档，项目变为只读' : '已恢复')
    load()
  }
  if (c === 'delete') {
    await ElMessageBox.confirm(`确定删除项目「${p.name}」吗？`, '删除项目', { type: 'warning', confirmButtonText: '删除' })
    await projectApi.remove(p.id)
    ElMessage.success('已删除')
    load()
  }
}
onMounted(load)
</script>

<style scoped>
.grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(330px, 1fr)); gap: 16px; min-height: 200px; }
.pcard {
  background: #fff; border: 1px solid #e3e9e5; border-radius: 12px; padding: 16px 18px; cursor: pointer;
  transition: all .18s; display: flex; flex-direction: column; gap: 10px; position: relative; overflow: hidden;
}
.pcard::before { content: ''; position: absolute; left: 0; top: 0; bottom: 0; width: 4px; background: var(--fm-green); }
.pcard.archived::before { background: #b8c2bc; }
.pcard:hover { box-shadow: 0 6px 20px rgba(31, 77, 58, .1); transform: translateY(-2px); }
.top { display: flex; align-items: center; gap: 8px; }
.name { font-size: 16.5px; font-weight: 600; flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.more { color: var(--fm-sub); padding: 4px; transform: rotate(90deg); }
.goal { font-size: 13px; color: var(--fm-sub); line-height: 1.6; height: 42px; overflow: hidden; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.nums { display: grid; grid-template-columns: repeat(4, 1fr); background: #f6f9f7; border-radius: 8px; padding: 8px 0; text-align: center; }
.nums b { display: block; font-size: 18px; }
.nums span { font-size: 12px; color: var(--fm-sub); }
.nums .warn b { color: #d97706; }
.foot { display: flex; justify-content: space-between; font-size: 12px; color: var(--fm-sub); }
.foot span { display: flex; align-items: center; gap: 4px; }
.add { align-items: center; justify-content: center; color: var(--fm-sub); border-style: dashed; min-height: 200px; }
.add::before { display: none; }
.add .el-icon { font-size: 28px; }
.archived { opacity: .82; }
</style>
