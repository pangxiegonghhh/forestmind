<template>
  <div ref="el" :style="{ width: '100%', height }"></div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref, watch, shallowRef } from 'vue'
import * as echarts from 'echarts'

const props = defineProps({ option: Object, height: { type: String, default: '280px' } })
const emit = defineEmits(['ready', 'click'])
const el = ref()
const chart = shallowRef()
let ro

onMounted(() => {
  chart.value = echarts.init(el.value)
  if (props.option) chart.value.setOption(props.option)
  chart.value.on('click', (p) => emit('click', p))
  emit('ready', chart.value)
  ro = new ResizeObserver(() => chart.value?.resize())
  ro.observe(el.value)
})
watch(() => props.option, (o) => o && chart.value?.setOption(o, true), { deep: true })
onBeforeUnmount(() => { ro?.disconnect(); chart.value?.dispose() })
defineExpose({ chart })
</script>
