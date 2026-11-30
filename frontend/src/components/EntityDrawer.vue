<template>
  <el-drawer :model-value="modelValue" title="实体管理" size="560px" @update:model-value="$emit('update:modelValue', $event)" @open="load">
    <div class="merge card">
      <div class="ctitle">合并实体 <span class="sub">把同一事物的不同叫法合成一个</span></div>
      <div class="flex">
        <el-select v-model="from" filterable placeholder="被合并的实体" style="flex: 1">
          <el-option v-for="e in list" :key="e.id" :label="`${e.name}（${e.mentionCount}）`" :value="e.id" />
        </el-select>
        <el-icon><Right /></el-icon>
        <el-select v-model="to" filterable placeholder="保留的实体" style="flex: 1">
          <el-option v-for="e in list" :key="e.id" :label="`${e.name}（${e.mentionCount}）`" :value="e.id" :disabled="e.id === from" />
        </el-select>
        <el-button type="primary" :disabled="!from || !to || readonly" @click="merge">合并</el-button>
      </div>
    </div>
    <el-input v-model="kw" placeholder="筛选实体" clearable class="mt" :prefix-icon="Search" />
    <el-table :data="filtered" class="mt" size="small" max-height="calc(100vh - 300px)" v-loading="loading">
      <el-table-column label="名称" min-width="160">
        <template #default="{ row }">
          <div v-if="row._edit" class="flex">
            <el-input v-model="row._name" size="small" @keyup.enter="rename(row)" />
            <el-button size="small" type="primary" link @click="rename(row)">保存</el-button>
          </div>
          <div v-else class="flex">
            <span class="type-dot" :style="{ background: ENTITY_TYPES[row.entityType]?.color }"></span>{{ row.name }}
            <el-tooltip v-if="aliases(row).length" :content="'别名：' + aliases(row).join('、')"><el-icon class="sub"><InfoFilled /></el-icon></el-tooltip>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="类型" width="70"><template #default="{ row }">{{ ENTITY_TYPES[row.entityType]?.label }}</template></el-table-column>
      <el-table-column label="提及" prop="mentionCount" width="60" sortable />
      <el-table-column label="操作" width="80">
        <template #default="{ row }"><el-button link size="small" type="primary" :disabled="readonly" @click="row._edit = true; row._name = row.name">重命名</el-button></template>
      </el-table-column>
    </el-table>
  </el-drawer>
</template>

<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Search } from '@element-plus/icons-vue'
import { graphApi } from '../api'
import { ENTITY_TYPES } from '../utils/format'

const props = defineProps({ modelValue: Boolean, projectId: Number, readonly: Boolean })
const emit = defineEmits(['update:modelValue', 'changed'])
const list = ref([])
const loading = ref(false)
const kw = ref('')
const from = ref(null)
const to = ref(null)
const filtered = computed(() => list.value.filter((e) => !kw.value || e.name.toLowerCase().includes(kw.value.toLowerCase())))
const aliases = (e) => { try { return JSON.parse(e.aliases || '[]') } catch (x) { return [] } }

async function load() {
  loading.value = true
  try { list.value = (await graphApi.entities(props.projectId)).map((e) => ({ ...e, _edit: false, _name: e.name })) } finally { loading.value = false }
}
async function rename(row) {
  if (!row._name.trim() || row._name === row.name) { row._edit = false; return }
  await graphApi.renameEntity(row.id, row._name.trim())
  ElMessage.success('已重命名，旧名称已加入别名')
  emit('changed'); load()
}
async function merge() {
  await graphApi.mergeEntity(props.projectId, { fromId: from.value, toId: to.value })
  ElMessage.success('已合并')
  from.value = null; to.value = null
  emit('changed'); load()
}
</script>

<style scoped>
.ctitle { font-weight: 600; margin-bottom: 8px; }
.merge { padding: 12px; }
</style>
