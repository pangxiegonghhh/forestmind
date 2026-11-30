<template>
  <el-dialog :model-value="modelValue" :title="project ? '编辑项目' : '新建项目'" width="600px" @update:model-value="$emit('update:modelValue', $event)" @open="init">
    <div v-if="!project" class="tpl">
      <span class="sub">从模板新建：</span>
      <el-radio-group v-model="tpl" size="small" @change="applyTpl">
        <el-radio-button value="">空白</el-radio-button>
        <el-radio-button v-for="(t, k) in TEMPLATES" :key="k" :value="k">{{ t.label }}</el-radio-button>
      </el-radio-group>
    </div>
    <el-form ref="formRef" :model="form" :rules="rules" label-width="86px">
      <el-form-item label="项目名称" prop="name"><el-input v-model="form.name" maxlength="100" show-word-limit placeholder="例如：毕业论文、课程设计" /></el-form-item>
      <el-form-item label="项目目标" prop="goal">
        <el-input v-model="form.goal" type="textarea" :rows="3" placeholder="这个项目要达成什么？AI 会把它作为解析记录时的语境" />
      </el-form-item>
      <el-form-item label="项目背景" prop="background">
        <el-input v-model="form.background" type="textarea" :rows="3" placeholder="项目的来由、约束条件、技术栈等" />
      </el-form-item>
      <el-form-item label="起止日期">
        <el-date-picker v-model="range" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" style="width: 100%" />
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="$emit('update:modelValue', false)">取消</el-button>
      <el-button type="primary" :loading="saving" @click="save">保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { projectApi } from '../api'

const props = defineProps({ modelValue: Boolean, project: Object })
const emit = defineEmits(['update:modelValue', 'saved'])
const TEMPLATES = {
  research: { label: '科研', name: '科研课题', goal: '围绕研究问题完成文献调研、实验设计与论文写作', background: '记录阅读的文献、实验过程与结果、与导师的讨论' },
  course: { label: '课设', name: '课程设计', goal: '按时完成课程设计的需求、设计、实现、测试与论文', background: '课程要求、评分标准、技术栈与分工' },
  study: { label: '学习', name: '自学计划', goal: '系统掌握一门技术并完成练习项目', background: '学习资料、每日进度与心得' }
}
const formRef = ref()
const saving = ref(false)
const tpl = ref('')
const range = ref([])
const form = reactive({ name: '', goal: '', background: '' })
const rules = { name: [{ required: true, message: '请输入项目名称', trigger: 'blur' }] }

function init() {
  tpl.value = ''
  const p = props.project
  form.name = p?.name || ''
  form.goal = p?.goal || ''
  form.background = p?.background || ''
  range.value = p?.startDate ? [p.startDate, p.endDate || p.startDate] : []
}
function applyTpl(k) {
  const t = TEMPLATES[k]
  if (!t) return
  form.name = t.name; form.goal = t.goal; form.background = t.background
}
async function save() {
  await formRef.value.validate()
  saving.value = true
  try {
    const data = { ...form, startDate: range.value?.[0] || null, endDate: range.value?.[1] || null }
    const res = props.project ? await projectApi.update(props.project.id, data) : await projectApi.create(data)
    ElMessage.success('已保存')
    emit('saved', res)
    emit('update:modelValue', false)
  } finally { saving.value = false }
}
</script>

<style scoped>
.tpl { margin: -6px 0 16px 0; display: flex; align-items: center; gap: 8px; }
</style>
