<template>
  <div class="page">
    <div class="page-head">
      <div><h2 class="page-title">模型与 Prompt 配置</h2><div class="sub">修改后立即生效，无需重启</div></div>
    </div>
    <div class="cols" v-loading="!loaded">
      <div class="card left">
        <div class="ctitle"><el-icon><Cpu /></el-icon>系统模型（DeepSeek）</div>
        <el-form label-width="110px">
          <el-form-item label="供应商">
            <el-radio-group v-model="cfg['ai.provider']">
              <el-radio-button value="deepseek">DeepSeek</el-radio-button>
              <el-radio-button value="openai">其他兼容接口</el-radio-button>
              <el-radio-button value="mock">Mock 演示</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="接口地址"><el-input v-model="cfg['ai.base-url']" /></el-form-item>
          <el-form-item label="系统 API Key">
            <el-input v-model="cfg['ai.api-key']" placeholder="不填则使用环境变量 DEEPSEEK_API_KEY" clearable />
            <div class="sub help">
              环境变量 DEEPSEEK_API_KEY：<b>{{ cfg['ai.api-key.env'] || '未设置' }}</b>（只在内存中读取，不写入数据库）。<br />
              这里填写的 Key 会用 AES-256-GCM 加密后保存，页面只显示首尾几位；填写后优先于环境变量，清空保存即回到环境变量。
            </div>
          </el-form-item>
          <el-form-item label="默认模型">
            <el-select v-model="cfg['ai.model']" filterable allow-create style="width: 100%">
              <el-option v-for="m in models" :key="m.id" :label="m.name" :value="m.id"><span>{{ m.name }}</span><span class="optdesc">{{ m.id }}</span></el-option>
            </el-select>
          </el-form-item>
          <el-form-item label="文件解析">
            <el-radio-group v-model="cfg['ai.ocr.mode']">
              <el-radio-button value="AUTO">自动</el-radio-button>
              <el-radio-button value="ALWAYS">全部附件</el-radio-button>
              <el-radio-button value="OFF">关闭</el-radio-button>
            </el-radio-group>
            <div class="sub help">自动：图片、扫描版 PDF、PPT、.doc 交给 DeepSeek 文件解析（OCR），文字型 PDF / Word 本地抽取不收费</div>
          </el-form-item>
          <el-form-item label="模型单价">
            <div class="prices">
              <div v-for="(p, id) in price" :key="id" class="prow">
                <span class="pname">{{ modelName(id) }}<small>（元 / 百万 tokens）</small></span>
                命中 <el-input-number v-model="p.hit" :min="0" :step="0.01" :precision="2" size="small" controls-position="right" />
                未命中 <el-input-number v-model="p.miss" :min="0" :step="0.1" :precision="2" size="small" controls-position="right" />
                输出 <el-input-number v-model="p.out" :min="0" :step="0.1" :precision="2" size="small" controls-position="right" />
              </div>
              <div class="prow">
                闲时折扣 <el-input-number v-model="offpeak" :min="0" :max="1" :step="0.1" :precision="2" size="small" controls-position="right" />
                文件解析 每页 <el-input-number v-model="ocrPrice" class="wide" :min="0" :step="0.0005" :precision="4" size="small" controls-position="right" /> 元
              </div>
            </div>
          </el-form-item>
          <el-form-item label="自动生效阈值">
            <el-slider v-model="auto" :min="0.5" :max="1" :step="0.05" show-input :show-input-controls="false" style="width: 100%" />
          </el-form-item>
          <el-form-item label="待确认阈值">
            <el-slider v-model="pend" :min="0" :max="0.9" :step="0.05" show-input :show-input-controls="false" style="width: 100%" />
          </el-form-item>
          <el-form-item label="候选记录数"><el-input-number v-model="cand" :min="1" :max="30" /></el-form-item>
          <el-form-item>
            <el-button type="primary" @click="saveBasic">保存</el-button>
            <el-button :loading="testing" @click="test">测试系统 Key</el-button>
          </el-form-item>
        </el-form>
        <div class="flow">
          <div class="seg drop" :style="{ width: pend * 100 + '%' }">丢弃 &lt; {{ pend }}</div>
          <div class="seg pending" :style="{ width: (auto - pend) * 100 + '%' }">待确认</div>
          <div class="seg active" :style="{ width: (1 - auto) * 100 + '%' }">≥ {{ auto }} 自动生效</div>
        </div>
        <el-alert v-if="testResult" class="mt" :type="testResult.ok ? 'success' : 'error'" :closable="false" show-icon
                  :title="testResult.ok ? `连接成功（${testResult.latencyMs} ms）：${testResult.reply}，花费 ¥${Number(testResult.cost || 0).toFixed(6)}` : '连接失败：' + testResult.error" />
      </div>
      <div class="card right">
        <div class="ctitle"><el-icon><EditPen /></el-icon>Prompt 模板</div>
        <el-tabs v-model="ptab">
          <el-tab-pane v-for="p in prompts" :key="p.key" :label="p.label" :name="p.key">
            <div class="sub vars">可用变量：{{ p.vars }}</div>
            <el-input v-model="cfg[p.key]" type="textarea" :rows="20" class="code" />
            <el-button type="primary" class="mt" @click="savePrompt(p.key)">保存此模板</el-button>
          </el-tab-pane>
        </el-tabs>
      </div>
    </div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { adminApi } from '../../api'

const cfg = reactive({})
const models = ref([])
const price = ref({})
const offpeak = ref(0.5)
const ocrPrice = ref(0.0015)
const parse = (s, d) => { try { return JSON.parse(s) } catch { return d } }
const modelName = (id) => models.value.find((m) => m.id === id)?.name || id
const loaded = ref(false)
const auto = ref(0.8)
const pend = ref(0.5)
const cand = ref(8)
const testing = ref(false)
const testResult = ref(null)
const ptab = ref('prompt.extract')
const prompts = [
  { key: 'prompt.extract', label: '信息提取', vars: '{projectName} {goal} {background} {knownEntities} {recordType} {occurredAt} {content} {attachments}' },
  { key: 'prompt.relate', label: '关联判断', vars: '{goal} {recordId} {occurredAt} {content} {candidates}' },
  { key: 'prompt.report', label: '成果生成', vars: '{projectName} {reportTypeName} {rangeStart} {rangeEnd} {goal} {records} {relations} {typeHint}' }
]

async function load() {
  const list = await adminApi.configs()
  list.forEach((c) => { cfg[c.configKey] = c.configValue })
  auto.value = Number(cfg['ai.confidence.auto'] || 0.8)
  pend.value = Number(cfg['ai.confidence.pending'] || 0.5)
  cand.value = Number(cfg['ai.candidate.limit'] || 8)
  models.value = parse(cfg['ai.models'], [])
  price.value = parse(cfg['ai.price'], {})
  offpeak.value = Number(cfg['ai.price.offpeak'] || 0.5)
  ocrPrice.value = Number(cfg['ai.ocr.price-per-page'] || 0.0015)
  loaded.value = true
}
async function saveBasic() {
  if (pend.value >= auto.value) return ElMessage.warning('待确认阈值必须小于自动生效阈值')
  const pairs = {
    'ai.provider': cfg['ai.provider'], 'ai.base-url': cfg['ai.base-url'], 'ai.api-key': cfg['ai.api-key'], 'ai.model': cfg['ai.model'],
    'ai.ocr.mode': cfg['ai.ocr.mode'] || 'AUTO', 'ai.price': JSON.stringify(price.value),
    'ai.price.offpeak': String(offpeak.value), 'ai.ocr.price-per-page': String(ocrPrice.value),
    'ai.confidence.auto': String(auto.value), 'ai.confidence.pending': String(pend.value), 'ai.candidate.limit': String(cand.value)
  }
  for (const [key, value] of Object.entries(pairs)) await adminApi.updateConfig({ key, value })
  ElMessage.success('配置已保存，立即生效')
  load()
}
async function savePrompt(key) {
  await adminApi.updateConfig({ key, value: cfg[key] })
  ElMessage.success('Prompt 已保存')
}
async function test() {
  testing.value = true
  try { testResult.value = await adminApi.testConfig() } finally { testing.value = false }
}
onMounted(load)
</script>

<style scoped>
.cols { display: flex; gap: 16px; align-items: flex-start; }
.left { flex: 1; }
.right { flex: 1.3; }
.ctitle { font-weight: 600; margin-bottom: 14px; display: flex; align-items: center; gap: 6px; }
.flow { display: flex; height: 26px; border-radius: 6px; overflow: hidden; font-size: 12px; color: #fff; margin-left: 110px; }
.seg { display: flex; align-items: center; justify-content: center; white-space: nowrap; overflow: hidden; }
.drop { background: #a0aec0; }
.pending { background: #d69e2e; }
.active { background: #2f855a; }
.optdesc { color: #8a9a90; font-size: 12px; margin-left: 10px; }
.help { line-height: 1.5; margin-top: 4px; }
.prices { display: flex; flex-direction: column; gap: 6px; font-size: 12.5px; color: #5a6b62; }
.prow { display: flex; align-items: center; gap: 4px; flex-wrap: wrap; }
.prow :deep(.el-input-number) { width: 82px; }
.prow :deep(.el-input-number.wide) { width: 104px; }
.prow :deep(.el-input-number .el-input__inner) { padding: 0 2px; }
.pname small { font-weight: 400; color: #8a9a90; }
.pname { width: 100%; font-weight: 600; color: #2d3b33; }
.vars { margin-bottom: 8px; font-family: Menlo, Consolas, monospace; font-size: 12px; }
.code :deep(textarea) { font-family: Menlo, Consolas, monospace; font-size: 12.5px; line-height: 1.6; }
</style>
