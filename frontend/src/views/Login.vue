<template>
  <div class="login-wrap">
    <div class="brand">
      <div class="brand-inner">
        <div class="logo-row">
          <img src="../assets/logo.svg" class="logo" alt="logo" />
          <div>
            <div class="name">森迹 ForestMind</div>
            <div class="slogan">个人知识脉络 Agent</div>
          </div>
        </div>
        <h1>让零散的记录，<br />自己长成一片有脉络的森林。</h1>
        <ul class="points">
          <li><el-icon><EditPen /></el-icon><div><b>随手记录</b><span>做了、读了、想了、改了，原文永远不被 AI 改写</span></div></li>
          <li><el-icon><Share /></el-icon><div><b>脉络自动生长</b><span>AI 提取实体、判断关系，不确定的交给你确认</span></div></li>
          <li><el-icon><Document /></el-icon><div><b>结论可溯源</b><span>周报、复盘里的每条结论都能一键跳回原始记录</span></div></li>
        </ul>
        <div class="foot">森迹 ForestMind · MIT 开源项目</div>
      </div>
    </div>
    <div class="form-side">
      <div class="form-card">
        <el-tabs v-model="tab" stretch>
          <el-tab-pane label="登录" name="login">
            <el-form ref="loginRef" :model="loginForm" :rules="loginRules" size="large" @keyup.enter="doLogin">
              <el-form-item prop="username">
                <el-input v-model="loginForm.username" placeholder="用户名" :prefix-icon="User" />
              </el-form-item>
              <el-form-item prop="password">
                <el-input v-model="loginForm.password" type="password" show-password placeholder="密码" :prefix-icon="Lock" />
              </el-form-item>
              <el-button type="primary" class="full" :loading="loading" @click="doLogin">登 录</el-button>
            </el-form>
            <div class="demo-tip">
              演示账号：<a @click="fill('demo', 'demo123')">demo / demo123</a>
              <span class="sep">·</span>
              管理员：<a @click="fill('admin', 'admin123')">admin / admin123</a>
            </div>
          </el-tab-pane>
          <el-tab-pane label="注册" name="register">
            <el-form ref="regRef" :model="regForm" :rules="regRules" size="large">
              <el-form-item prop="username"><el-input v-model="regForm.username" placeholder="用户名（字母、数字、下划线）" :prefix-icon="User" /></el-form-item>
              <el-form-item prop="email"><el-input v-model="regForm.email" placeholder="邮箱" :prefix-icon="Message" /></el-form-item>
              <el-form-item prop="nickname"><el-input v-model="regForm.nickname" placeholder="昵称（可选）" :prefix-icon="Avatar" /></el-form-item>
              <el-form-item prop="password"><el-input v-model="regForm.password" type="password" show-password placeholder="密码（6-32 位）" :prefix-icon="Lock" /></el-form-item>
              <el-form-item prop="confirm"><el-input v-model="regForm.confirm" type="password" show-password placeholder="确认密码" :prefix-icon="Lock" /></el-form-item>
              <el-button type="primary" class="full" :loading="loading" @click="doRegister">注 册</el-button>
            </el-form>
          </el-tab-pane>
        </el-tabs>
      </div>
    </div>
  </div>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { User, Lock, Message, Avatar } from '@element-plus/icons-vue'
import { useUserStore } from '../stores/user'
import { authApi } from '../api'

const store = useUserStore()
const router = useRouter()
const route = useRoute()
const tab = ref('login')
const loading = ref(false)
const loginRef = ref()
const regRef = ref()
const loginForm = reactive({ username: '', password: '' })
const regForm = reactive({ username: '', email: '', nickname: '', password: '', confirm: '' })
const loginRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }]
}
const regRules = {
  username: [{ required: true, message: '请输入用户名', trigger: 'blur' }, { pattern: /^[A-Za-z0-9_]{3,20}$/, message: '3-20 位字母、数字或下划线', trigger: 'blur' }],
  email: [{ required: true, message: '请输入邮箱', trigger: 'blur' }, { type: 'email', message: '邮箱格式不正确', trigger: 'blur' }],
  password: [{ required: true, message: '请输入密码', trigger: 'blur' }, { min: 6, max: 32, message: '密码长度 6-32 位', trigger: 'blur' }],
  confirm: [{ validator: (r, v, cb) => (v === regForm.password ? cb() : cb(new Error('两次输入的密码不一致'))), trigger: 'blur' }]
}

const fill = (u, p) => { loginForm.username = u; loginForm.password = p }

async function doLogin() {
  await loginRef.value.validate()
  loading.value = true
  try {
    await store.login(loginForm)
    ElMessage.success(`欢迎回来，${store.displayName}`)
    router.push(route.query.redirect || (store.isAdmin ? '/admin/overview' : '/projects'))
  } finally { loading.value = false }
}

async function doRegister() {
  await regRef.value.validate()
  loading.value = true
  try {
    const { confirm, ...data } = regForm
    await authApi.register(data)
    ElMessage.success('注册成功，请登录')
    loginForm.username = regForm.username
    loginForm.password = ''
    tab.value = 'login'
  } finally { loading.value = false }
}
</script>

<style scoped>
.login-wrap { display: flex; height: 100vh; min-width: 1100px; }
.brand {
  flex: 1.25; color: #eef6f0; display: flex; align-items: center; justify-content: center;
  background:
    radial-gradient(circle at 20% 20%, rgba(143, 209, 158, .25), transparent 40%),
    radial-gradient(circle at 80% 80%, rgba(201, 169, 110, .22), transparent 45%),
    linear-gradient(135deg, #163a2b 0%, #1f4d3a 50%, #2f6f4f 100%);
}
.brand-inner { width: 520px; }
.logo-row { display: flex; align-items: center; gap: 14px; }
.logo { width: 52px; height: 52px; }
.name { font-size: 22px; font-weight: 700; letter-spacing: 1px; }
.slogan { font-size: 13px; opacity: .75; }
h1 { font-size: 34px; line-height: 1.45; margin: 46px 0 34px; font-weight: 600; }
.points { list-style: none; padding: 0; margin: 0; }
.points li { display: flex; gap: 14px; align-items: flex-start; margin-bottom: 22px; }
.points .el-icon { font-size: 22px; margin-top: 2px; color: #8fd19e; }
.points b { display: block; font-size: 16px; margin-bottom: 3px; }
.points span { font-size: 13.5px; opacity: .8; }
.foot { margin-top: 56px; font-size: 12px; opacity: .55; }
.form-side { flex: 1; display: flex; align-items: center; justify-content: center; background: #fff; }
.form-card { width: 380px; }
.full { width: 100%; margin-top: 6px; }
.demo-tip { margin-top: 22px; font-size: 13px; color: var(--fm-sub); text-align: center; }
.demo-tip a { cursor: pointer; }
.sep { margin: 0 6px; }
</style>
