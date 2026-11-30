<template>
  <el-dialog :model-value="modelValue" :title="record ? `编辑记录 #${record.seqNo}` : '记一笔'" width="720px" top="6vh"
             @update:model-value="$emit('update:modelValue', $event)" @open="init">
    <el-form label-width="78px">
      <el-form-item label="记录类型">
        <el-radio-group v-model="form.recordType">
          <el-radio-button v-for="(t, k) in RECORD_TYPES" :key="k" :value="k">
            <span class="type-dot" :style="{ background: t.color }"></span>{{ t.label }}
          </el-radio-button>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="短标题">
        <el-input v-model="form.title" maxlength="30" placeholder="可不填，AI 解析时自动起一个（不超过 12 字）" clearable style="width: 380px" />
      </el-form-item>
      <el-form-item label="发生时间">
        <el-date-picker v-model="form.occurredAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" placeholder="默认现在" />
      </el-form-item>
      <el-form-item label="内容">
        <div class="editor">
          <div class="bar">
            <el-radio-group v-model="mode" size="small">
              <el-radio-button value="edit">编辑</el-radio-button>
              <el-radio-button value="preview">预览</el-radio-button>
            </el-radio-group>
            <span class="sub">支持 Markdown。原文会被完整保留，AI 只做提取，不会改写。</span>
          </div>
          <el-input v-if="mode === 'edit'" v-model="form.content" type="textarea" :rows="9" resize="vertical"
                    :placeholder="placeholder" />
          <div v-else class="md-body preview" v-html="preview"></div>
        </div>
      </el-form-item>
      <el-form-item label="附件">
        <el-upload drag multiple :http-request="upload" :file-list="files" :on-remove="onRemove" :before-upload="beforeUpload"
                   accept=".jpg,.jpeg,.png,.webp,.gif,.bmp,.pdf,.doc,.docx,.ppt,.pptx,.txt,.md" class="up">
          <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
          <div class="el-upload__text">把文件拖到这里，或<em>点击上传</em></div>
          <template #tip><div class="sub">支持图片、PDF、Word、PPT、txt、md，单个文件不超过 20 MB。文字会一并交给 AI 解析；图片和扫描件由 DeepSeek 文件解析识别文字（需配置 API Key）</div></template>
        </el-upload>
      </el-form-item>
      <el-form-item label="标签">
        <el-select v-model="form.tags" multiple filterable allow-create default-first-option placeholder="可选，AI 也会自动打标签" style="width: 100%">
          <el-option v-for="t in tagOptions" :key="t.id" :label="t.name" :value="t.name" />
        </el-select>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" :disabled="uploading > 0" @click="save">
        {{ record ? '保存并重新解析' : '保存，交给 AI 解析' }}
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { marked } from 'marked'
import { recordApi, projectApi } from '../api'
import { RECORD_TYPES } from '../utils/format'

const props = defineProps({ modelValue: Boolean, projectId: [Number, String], record: Object })
const emit = defineEmits(['update:modelValue', 'saved'])
const form = reactive({ recordType: 'DONE', occurredAt: null, content: '', tags: [], title: '' })
const mode = ref('edit')
const files = ref([])
const attachmentIds = ref([])
const uploading = ref(0)
const saving = ref(false)
const tagOptions = ref([])
const preview = computed(() => marked.parse(form.content || '*（空）*'))
const placeholder = computed(() => ({
  DONE: '今天做了什么？例如：完成了登录接口，JWT 存在 Redis 里……',
  READ: '读了什么？有什么收获？例如：读了 DeepSeek API 文档，发现支持 JSON 模式……',
  THOUGHT: '有什么想法？例如：解析应该异步执行，不阻塞用户……',
  CHANGE: '改了什么？为什么改？例如：把实体归并改成按小写匹配，因为……'
}[form.recordType]))

async function init() {
  mode.value = 'edit'
  files.value = []
  attachmentIds.value = []
  const r = props.record
  form.recordType = r?.recordType || 'DONE'
  form.occurredAt = r?.occurredAt || null
  form.content = r?.content || ''
  form.title = r?.title || ''
  form.tags = []
  try { tagOptions.value = await projectApi.tags(props.projectId) } catch (e) { tagOptions.value = [] }
}

function beforeUpload(f) {
  if (f.size > 20 * 1024 * 1024) { ElMessage.error('单个文件不能超过 20 MB'); return false }
  return true
}
async function upload({ file, onProgress, onSuccess, onError }) {
  uploading.value++
  try {
    const a = await recordApi.upload(file, (e) => onProgress({ percent: (e.loaded / e.total) * 100 }))
    attachmentIds.value.push(a.id)
    file.attachmentId = a.id
    onSuccess(a)
  } catch (e) { onError(e) } finally { uploading.value-- }
}
function onRemove(f) {
  const id = f.raw?.attachmentId || f.response?.id
  attachmentIds.value = attachmentIds.value.filter((x) => x !== id)
  if (id) recordApi.removeFile(id).catch(() => {})
}

async function save() {
  if (!form.content.trim()) return ElMessage.warning('请填写记录内容')
  saving.value = true
  try {
    const data = { ...form, attachmentIds: attachmentIds.value }
    const res = props.record ? await recordApi.update(props.record.id, data) : await recordApi.create(props.projectId, data)
    ElMessage.success(props.record ? '已保存，正在重新解析' : `已保存为 #${res.seqNo}，AI 正在后台解析`)
    emit('saved', res)
    emit('update:modelValue', false)
  } finally { saving.value = false }
}
</script>

<style scoped>
.editor { width: 100%; }
.bar { display: flex; align-items: center; gap: 12px; margin-bottom: 6px; }
.preview { min-height: 190px; border: 1px solid #dcdfe6; border-radius: 4px; padding: 8px 12px; background: #fbfcfb; }
.up { width: 100%; }
.up :deep(.el-upload-dragger) { padding: 14px; }
.up :deep(.el-icon--upload) { font-size: 34px; margin-bottom: 4px; }
</style>
