<template>
  <el-container class="layout">
    <el-aside width="216px" class="aside">
      <div class="brand" @click="$router.push('/projects')">
        <img src="../assets/logo.svg" alt="logo" />
        <div><div class="t">森迹 ForestMind</div><div class="s">个人知识脉络</div></div>
      </div>
      <el-menu :default-active="active" router class="menu" background-color="transparent" text-color="#cfe3d7" active-text-color="#ffffff">
        <el-menu-item index="/projects"><el-icon><Collection /></el-icon><span>我的项目</span></el-menu-item>
        <el-menu-item index="/profile"><el-icon><Setting /></el-icon><span>个人设置</span></el-menu-item>
        <template v-if="store.isAdmin">
          <div class="group">管理后台</div>
          <el-menu-item index="/admin/overview"><el-icon><DataLine /></el-icon><span>系统概览</span></el-menu-item>
          <el-menu-item index="/admin/users"><el-icon><UserFilled /></el-icon><span>用户管理</span></el-menu-item>
          <el-menu-item index="/admin/config"><el-icon><Cpu /></el-icon><span>模型配置</span></el-menu-item>
        </template>
      </el-menu>
      <div class="ai-badge" @click="$router.push('/profile')">
        <el-icon><MagicStick /></el-icon>
        <span>{{ aiLabel }}</span>
      </div>
    </el-aside>
    <el-container>
      <el-header class="header">
        <div class="crumb">{{ $route.meta.title || '' }}</div>
        <el-dropdown @command="onCmd">
          <div class="me">
            <el-avatar :size="30" :src="store.user?.avatar || undefined" class="avatar">{{ store.displayName.slice(0, 1) }}</el-avatar>
            <span>{{ store.displayName }}</span>
            <el-tag v-if="store.isAdmin" size="small" type="warning" effect="plain">管理员</el-tag>
            <el-icon><ArrowDown /></el-icon>
          </div>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="profile"><el-icon><Setting /></el-icon>个人设置</el-dropdown-item>
              <el-dropdown-item command="tour"><el-icon><Guide /></el-icon>重新查看引导</el-dropdown-item>
              <el-dropdown-item command="logout" divided><el-icon><SwitchButton /></el-icon>退出登录</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </el-header>
      <el-main class="main"><router-view /></el-main>
    </el-container>
  </el-container>
</template>

<script setup>
import { startTour, tourDone } from '../tour'
import { computed, onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useUserStore } from '../stores/user'
import { useNotifyStore } from '../stores/notify'
import { userApi } from '../api'

const store = useUserStore()
const notify = useNotifyStore()
const route = useRoute()
const router = useRouter()
const ai = ref(null)
const active = computed(() => {
  if (route.path.startsWith('/admin')) return route.path
  if (route.path.startsWith('/profile')) return '/profile'
  return '/projects'
})
const aiLabel = computed(() => {
  if (!ai.value) return 'AI 模型'
  return { USER: '我的 DeepSeek Key', GLOBAL: 'DeepSeek（系统）', MOCK: '演示模式（Mock）' }[ai.value.source]
})

onMounted(async () => {
  notify.connect()
  loadAi()
  // 新用户第一次进入：自动开始新手引导
  if (store.user?.id && !tourDone(store.user.id) && route.path === '/projects') setTimeout(() => startTour(router, store.user.id), 800)
})
// 在个人设置里保存 / 清除 Key 后，侧边栏状态随页面切换刷新
async function loadAi() { try { ai.value = await userApi.getAi() } catch (e) { /* ignore */ } }
watch(() => route.fullPath, loadAi)
onBeforeUnmount(() => notify.disconnect())

async function onCmd(c) {
  if (c === 'profile') router.push('/profile')
  if (c === 'tour') { await router.push('/projects'); setTimeout(() => startTour(router, store.user?.id), 400) }
  if (c === 'logout') {
    notify.disconnect()
    await store.logout()
    router.push('/login')
  }
}
</script>

<style scoped>
.layout { height: 100vh; min-width: 1280px; }
.aside { height: 100vh; overflow: hidden; background: linear-gradient(180deg, #173d2d 0%, #1f4d3a 100%); display: flex; flex-direction: column; }
.brand { display: flex; align-items: center; gap: 10px; padding: 18px 18px 14px; cursor: pointer; color: #fff; }
.brand img { width: 36px; height: 36px; }
.brand .t { font-weight: 700; font-size: 15.5px; letter-spacing: .5px; }
.brand .s { font-size: 11.5px; opacity: .65; }
.menu { border-right: none; flex: 1; padding: 6px 10px; overflow-y: auto; }
.menu :deep(.el-menu-item) { border-radius: 8px; height: 44px; margin-bottom: 2px; }
.menu :deep(.el-menu-item.is-active) { background: rgba(143, 209, 158, .18); font-weight: 600; }
.menu :deep(.el-menu-item:hover) { background: rgba(255, 255, 255, .07); }
.group { color: #8fb7a0; font-size: 12px; padding: 16px 12px 6px; letter-spacing: 1px; }
.ai-badge {
  margin: 12px; padding: 10px 12px; border-radius: 8px; background: rgba(255, 255, 255, .08);
  color: #d6eadd; font-size: 12.5px; display: flex; align-items: center; gap: 6px; cursor: pointer;
}
.header { background: #fff; border-bottom: 1px solid #e6ebe7; display: flex; align-items: center; justify-content: space-between; height: 56px; }
.crumb { font-size: 15px; color: var(--fm-sub); }
.me { display: flex; align-items: center; gap: 8px; cursor: pointer; outline: none; }
.avatar { background: var(--fm-green); }
.main { padding: 0; background: var(--fm-bg); }
</style>
