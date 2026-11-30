<template>
  <div class="page">
    <div class="page-head">
      <div><h2 class="page-title">用户管理</h2><div class="sub">启用 / 禁用账号、重置密码、调整角色与每日 AI 调用上限</div></div>
      <el-input v-model="keyword" placeholder="搜索用户名、邮箱、昵称" clearable :prefix-icon="Search" style="width: 260px" @change="search" />
    </div>
    <div class="card">
      <el-table :data="rows" v-loading="loading">
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column label="用户" min-width="160">
          <template #default="{ row }">
            <div class="flex"><el-avatar :size="28" class="av">{{ (row.nickname || row.username).slice(0, 1) }}</el-avatar>
              <div><div>{{ row.nickname }}</div><div class="sub">{{ row.username }}</div></div></div>
          </template>
        </el-table-column>
        <el-table-column prop="email" label="邮箱" min-width="200" show-overflow-tooltip />
        <el-table-column label="角色" width="130">
          <template #default="{ row }">
            <el-select v-model="row.role" size="small" @change="(v) => update(row, { role: v })">
              <el-option label="普通用户" value="USER" /><el-option label="管理员" value="ADMIN" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="每日调用上限" width="150">
          <template #default="{ row }">
            <el-input-number v-model="row.dailyQuota" size="small" :min="0" :max="10000" :step="50" controls-position="right" style="width: 120px" @change="(v) => update(row, { dailyQuota: v })" />
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-switch :model-value="row.status === 1" @change="(v) => update(row, { status: v ? 1 : 0 })" />
          </template>
        </el-table-column>
        <el-table-column label="最近登录" width="150"><template #default="{ row }">{{ fmt(row.lastLoginAt) || '从未登录' }}</template></el-table-column>
        <el-table-column label="注册时间" width="150"><template #default="{ row }">{{ fmt(row.createdAt) }}</template></el-table-column>
        <el-table-column label="操作" width="100" fixed="right">
          <template #default="{ row }"><el-button link type="primary" @click="reset(row)">重置密码</el-button></template>
        </el-table-column>
      </el-table>
      <el-pagination class="mt" background layout="total, prev, pager, next" :total="total" :page-size="size" v-model:current-page="page" @current-change="load" />
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { adminApi } from '../../api'
import { fmt } from '../../utils/format'

const rows = ref([])
const total = ref(0)
const page = ref(1)
const size = 10
const keyword = ref('')
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    const res = await adminApi.users({ keyword: keyword.value, page: page.value, size })
    rows.value = res.records; total.value = res.total
  } finally { loading.value = false }
}
function search() { page.value = 1; load() }
async function update(row, d) {
  try {
    await adminApi.updateUser(row.id, d)
    if (d.status !== undefined) row.status = d.status
    ElMessage.success(d.status === 0 ? '已禁用，该用户已被强制下线' : '已更新')
  } catch (e) { load() }
}
async function reset(row) {
  await ElMessageBox.confirm(`为 ${row.username} 重置密码？`, '重置密码', { type: 'warning' })
  const pwd = await adminApi.resetPassword(row.id)
  ElMessageBox.alert(`新密码：${pwd}，请告知用户登录后尽快修改。`, '已重置', { type: 'success' })
}
onMounted(load)
</script>

<style scoped>
.av { background: var(--fm-green); }
</style>
