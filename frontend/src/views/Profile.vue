<template>
  <div class="page">
    <div class="page-head"><h2 class="page-title">个人设置</h2></div>
    <div class="cols">
      <div class="left">
        <div class="card">
          <div class="ctitle"><el-icon><User /></el-icon>基本资料</div>
          <div class="who">
            <div class="avwrap" title="点击更换头像" @click="pickAvatar">
              <el-avatar :size="64" :src="profile.avatar || undefined" class="av">{{ (profile.nickname || store.user?.username || '').slice(0, 1) }}</el-avatar>
              <div class="avmask"><el-icon v-if="!avatarUploading"><Camera /></el-icon><el-icon v-else class="is-loading"><Loading /></el-icon></div>
            </div>
            <input ref="fileInput" type="file" accept="image/png,image/jpeg,image/gif,image/webp" style="display: none" @change="onAvatarChosen" />
            <div>
              <div class="un">{{ store.user?.username }}</div>
              <div class="sub">{{ store.user?.email }} · {{ store.isAdmin ? '管理员' : '普通用户' }} · 最近登录 {{ fmt(store.user?.lastLoginAt) }}</div>
              <el-button size="small" class="mt6" :icon="Upload" :loading="avatarUploading" @click="pickAvatar">更换头像</el-button>
              <span class="sub" style="margin-left: 8px">jpg / png / gif / webp，不超过 2 MB</span>
            </div>
          </div>
          <el-form label-width="70px" class="mt">
            <el-form-item label="昵称"><el-input v-model="profile.nickname" maxlength="50" /></el-form-item>
            <el-form-item><el-button type="primary" @click="saveProfile">保存资料</el-button></el-form-item>
          </el-form>
        </div>
        <div class="card mt">
          <div class="ctitle"><el-icon><Lock /></el-icon>修改密码</div>
          <el-form ref="pwdRef" :model="pwd" :rules="pwdRules" label-width="70px">
            <el-form-item label="原密码" prop="oldPassword"><el-input v-model="pwd.oldPassword" type="password" show-password autocomplete="current-password" /></el-form-item>
            <el-form-item label="新密码" prop="newPassword"><el-input v-model="pwd.newPassword" type="password" show-password /></el-form-item>
            <el-form-item label="确认" prop="confirm"><el-input v-model="pwd.confirm" type="password" show-password /></el-form-item>
            <el-form-item><el-button type="primary" @click="savePwd">修改密码</el-button><span class="sub" style="margin-left: 10px">修改后需要重新登录</span></el-form-item>
          </el-form>
        </div>
      </div>

      <div id="tour-key" class="card right" v-loading="!ai">
        <div class="ctitle"><el-icon><MagicStick /></el-icon>AI 模型设置 · DeepSeek API Key</div>
        <template v-if="ai">
          <div class="source" :class="ai.source">
            <el-icon size="22"><component :is="ai.source === 'MOCK' ? 'Warning' : 'CircleCheck'" /></el-icon>
            <div>
              <div class="st">{{ sourceText.title }}</div>
              <div class="sd">{{ sourceText.desc }}</div>
            </div>
          </div>

          <el-form label-width="100px" class="mt">
            <el-form-item label="已保存的 Key">
              <span v-if="ai.hasKey" class="masked"><el-icon><Key /></el-icon>{{ ai.maskedKey }}</span>
              <span v-else class="sub">未保存（测试成功后请点“保存并启用”）</span>
            </el-form-item>
            <el-form-item :label="ai.hasKey ? '更换 Key' : 'API Key'">
              <el-input v-model="keyInput" type="password" show-password placeholder="sk-xxxxxxxxxxxxxxxx" clearable autocomplete="new-password" />
              <div class="sub help">在 DeepSeek 开放平台（platform.deepseek.com）的“API keys”页面创建。Key 会用 AES 加密后保存，页面只显示首尾几位。</div>
            </el-form-item>
            <el-form-item label="模型">
              <el-select v-model="model" placeholder="使用系统默认" clearable style="width: 300px">
                <el-option v-for="m in models" :key="m.id" :label="m.name" :value="m.id">
                  <span>{{ m.name }}</span><span class="optdesc">{{ m.desc }}</span>
                </el-option>
              </el-select>
              <span class="sub" style="margin-left: 8px">系统默认：{{ modelName(ai.defaultModel) }}</span>
            </el-form-item>
            <el-form-item>
              <el-button id="tour-test" :icon="Connection" :loading="testing" @click="test">测试连接</el-button>
              <el-button type="primary" :loading="saving" @click="save()">保存并启用</el-button>
              <el-button v-if="ai.hasKey" type="danger" plain @click="clear">清除我的 Key</el-button>
            </el-form-item>
          </el-form>

          <el-alert v-if="testResult" :type="testResult.ok ? 'success' : 'error'" :closable="false" show-icon class="mt">
            <template #title>
              <span v-if="testResult.ok">连接成功：{{ modelName(testResult.model) }} 在 {{ testResult.latencyMs }} ms 内回复了“{{ testResult.reply }}”，本次花费 ¥{{ yuan(testResult.cost, 6) }}</span>
              <span v-else>连接失败：{{ testResult.error }}</span>
            </template>
          </el-alert>

          <el-divider />
          <div class="ctitle"><el-icon><Wallet /></el-icon>我的 AI 花费（按 DeepSeek 官方价格计算）</div>
          <div class="costs">
            <div class="cbox"><div class="sub">今日</div><b>¥{{ yuan(ai.costToday.cost) }}</b><div class="sub">{{ ai.costToday.calls }} 次 · {{ num(ai.costToday.tokens) }} tokens</div></div>
            <div class="cbox"><div class="sub">本月</div><b>¥{{ yuan(ai.costMonth.cost) }}</b><div class="sub">{{ ai.costMonth.calls }} 次 · {{ num(ai.costMonth.tokens) }} tokens</div></div>
            <div class="cbox"><div class="sub">累计</div><b>¥{{ yuan(ai.costTotal.cost) }}</b><div class="sub">{{ ai.costTotal.calls }} 次 · {{ num(ai.costTotal.tokens) }} tokens</div></div>
          </div>
          <el-table v-if="ai.recent.length" :data="ai.recent" size="small" class="mt" max-height="240">
            <el-table-column label="时间" width="110"><template #default="{ row }">{{ fmt(row.createdAt).slice(5) }}</template></el-table-column>
            <el-table-column label="用途" width="86"><template #default="{ row }">{{ bizName[row.bizType] || row.bizType }}</template></el-table-column>
            <el-table-column label="模型" min-width="120" show-overflow-tooltip><template #default="{ row }">{{ modelName(row.model) }}</template></el-table-column>
            <el-table-column label="tokens（输入/输出）" min-width="120"><template #default="{ row }">{{ row.promptTokens }} / {{ row.completionTokens }}</template></el-table-column>
            <el-table-column label="花费" width="90" align="right"><template #default="{ row }"><span :class="{ fail: !row.success }">¥{{ yuan(row.cost, 5) }}</span></template></el-table-column>
          </el-table>
          <div v-else class="sub mt">还没有真实的模型调用。保存 Key 后解析记录、生成成果都会在这里记账；演示数据由本地 Mock 生成，不计费。</div>
          <div class="sub rule">
            <b>计费说明</b>：花费 = 输入 tokens（缓存命中 / 未命中分开计）× 单价 + 输出 tokens × 单价，单价取自 DeepSeek 官方价格表（元 / 百万 tokens）：
            <span v-for="(p, id) in ai.price" :key="id" class="pline">{{ modelName(id) }}：命中 {{ p.hit }}、未命中 {{ p.miss }}、输出 {{ p.out }}</span>
            北京时间工作日 9:00-12:00、14:00-18:00 以外按 {{ Math.round(ai.offpeakFactor * 100) }}% 计价；文件解析（OCR）每页 ¥{{ ai.ocrPricePerPage }}。
            数字为本系统按 token 用量估算，最终以 DeepSeek 账单为准。<br />
            调用优先级：<b>你自己的 Key</b> → 管理员配置的系统 Key → 本地 Mock 模型（演示用，不计费）。今日已调用 {{ ai.usedToday }} / {{ ai.dailyQuota }} 次。
          </div>
        </template>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Connection, Upload } from '@element-plus/icons-vue'
import { userApi } from '../api'
import { useUserStore } from '../stores/user'
import { fmt } from '../utils/format'

const store = useUserStore()
const router = useRouter()
const profile = reactive({ nickname: store.user?.nickname || '', avatar: store.user?.avatar || '' })
const fileInput = ref()
const avatarUploading = ref(false)
const pwdRef = ref()
const pwd = reactive({ oldPassword: '', newPassword: '', confirm: '' })
const pwdRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [{ required: true, message: '请输入新密码', trigger: 'blur' }, { min: 6, max: 32, message: '长度 6-32 位', trigger: 'blur' }],
  confirm: [{ validator: (r, v, cb) => (v === pwd.newPassword ? cb() : cb(new Error('两次输入不一致'))), trigger: 'blur' }]
}
const ai = ref(null)
const keyInput = ref('')
const model = ref('')
const testing = ref(false)
const saving = ref(false)
const testResult = ref(null)
const bizName = { EXTRACT: '信息提取', RELATE: '关联判断', REPORT: '生成成果', TEST: '测试连接', OCR: '文件解析' }
const models = computed(() => (Array.isArray(ai.value?.models) ? ai.value.models : []))
const modelName = (id) => models.value.find((m) => m.id === id)?.name || (id === 'deepseek-ocr' ? 'DeepSeek 文件解析' : id)
const yuan = (v, d = 4) => Number(v || 0).toFixed(d)
const num = (v) => Number(v || 0).toLocaleString()
const sourceText = computed(() => ({
  USER: { title: '正在使用你自己的 DeepSeek Key', desc: `模型 ${modelName(ai.value.model || ai.value.defaultModel)}，调用费用计入你的 DeepSeek 账户` },
  GLOBAL: { title: '正在使用系统配置的 DeepSeek Key', desc: '由管理员统一配置；你也可以填写自己的 Key 优先使用' },
  MOCK: { title: '演示模式：正在使用本地 Mock 模型', desc: '还没有保存可用的 API Key，解析和生成由本地规则模拟。填写 DeepSeek Key 并点“保存并启用”后即可使用真实大模型' }
}[ai.value.source]))

async function loadAi() {
  ai.value = await userApi.getAi()
  model.value = ai.value.model
}
function pickAvatar() {
  if (!avatarUploading.value) fileInput.value.click()
}
async function onAvatarChosen(e) {
  const f = e.target.files[0]
  e.target.value = ''
  if (!f) return
  if (!/^image\/(png|jpeg|gif|webp)$/.test(f.type)) return ElMessage.error('请选择 jpg / png / gif / webp 图片')
  if (f.size > 2 * 1024 * 1024) return ElMessage.error('头像图片不能超过 2 MB')
  avatarUploading.value = true
  try {
    store.user = await userApi.uploadAvatar(f)
    profile.avatar = store.user.avatar
    ElMessage.success('头像已更新')
  } finally { avatarUploading.value = false }
}
async function saveProfile() {
  store.user = await userApi.updateProfile({ nickname: profile.nickname })
  ElMessage.success('资料已保存')
}
async function savePwd() {
  await pwdRef.value.validate()
  await userApi.changePassword({ oldPassword: pwd.oldPassword, newPassword: pwd.newPassword })
  ElMessage.success('密码已修改，请重新登录')
  await store.logout()
  router.push('/login')
}
async function test() {
  if (!keyInput.value && !ai.value.hasKey) return ElMessage.warning('请先输入 API Key')
  testing.value = true
  testResult.value = null
  try { testResult.value = await userApi.testAi({ apiKey: keyInput.value, model: model.value }) } finally { testing.value = false }
  loadUsage()
  // 测试的是新输入、还没保存的 Key：提示保存，避免“测试成功但仍是演示模式”
  if (testResult.value?.ok && keyInput.value) {
    try {
      await ElMessageBox.confirm('连接测试成功，这个 Key 还没有保存。现在保存并启用吗？启用后解析和生成会使用真实的 DeepSeek 模型。', '保存 API Key', {
        confirmButtonText: '保存并启用', cancelButtonText: '暂不', type: 'success'
      })
      await save(true)
    } catch { /* 用户选择暂不 */ }
  }
}
async function loadUsage() {
  const d = await userApi.getAi()
  Object.assign(ai.value, { costToday: d.costToday, costMonth: d.costMonth, costTotal: d.costTotal, recent: d.recent, usedToday: d.usedToday })
}
async function save(silentCheck) {
  if (!keyInput.value && !ai.value.hasKey && !silentCheck) return ElMessage.warning('请先输入 API Key')
  saving.value = true
  try {
    ai.value = await userApi.saveAi({ apiKey: keyInput.value, model: model.value })
    keyInput.value = ''
    ElMessage.success('已保存并启用，之后的解析和生成将使用你的 Key')
  } finally { saving.value = false }
}
async function clear() {
  await ElMessageBox.confirm('清除后将回退到系统 Key 或 Mock 模型，确定吗？', '清除 API Key', { type: 'warning' })
  ai.value = await userApi.clearAi()
  model.value = ''
  testResult.value = null
  ElMessage.success('已清除')
}
onMounted(loadAi)
</script>

<style scoped>
.cols { display: flex; gap: 16px; align-items: flex-start; }
.left { flex: 1; min-width: 0; }
.right { flex: 1.35; min-width: 0; }
.ctitle { font-weight: 600; margin-bottom: 14px; display: flex; align-items: center; gap: 6px; }
.who { display: flex; gap: 16px; align-items: center; }
.avwrap { position: relative; cursor: pointer; border-radius: 50%; flex-shrink: 0; }
.avmask { position: absolute; inset: 0; border-radius: 50%; background: rgba(0, 0, 0, .45); color: #fff; display: flex; align-items: center; justify-content: center; font-size: 20px; opacity: 0; transition: opacity .2s; }
.avwrap:hover .avmask { opacity: 1; }
.av { background: var(--fm-green); font-size: 24px; }
.mt6 { margin-top: 8px; }
.un { font-size: 17px; font-weight: 600; }
.source { display: flex; gap: 12px; align-items: center; padding: 12px 14px; border-radius: 10px; }
.source.USER, .source.GLOBAL { background: #eaf6ee; color: #22603f; }
.source.MOCK { background: #fff7e6; color: #9a6b00; }
.st { font-weight: 600; }
.sd { font-size: 12.5px; opacity: .85; margin-top: 2px; }
.masked { font-family: Menlo, Consolas, monospace; display: flex; align-items: center; gap: 6px; background: #f3f6f4; padding: 2px 10px; border-radius: 6px; }
.help { line-height: 1.5; margin-top: 4px; }
.optdesc { color: #8a9a90; font-size: 12px; margin-left: 10px; }
.costs { display: flex; gap: 12px; }
.cbox { flex: 1; background: #f6f9f7; border-radius: 10px; padding: 10px 14px; }
.cbox b { font-size: 22px; color: #22603f; display: block; margin: 2px 0; }
.fail { color: #c45656; }
.pline { display: inline-block; margin-right: 12px; }
.rule { margin-top: 14px; line-height: 1.8; background: #f6f9f7; padding: 10px 12px; border-radius: 8px; }
</style>
