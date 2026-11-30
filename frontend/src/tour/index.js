/**
 * 新手引导（产品导览）：遮罩 + 高亮目标 + 气泡说明，跨页面走一遍完整流程。
 * 基于 driver.js。为了每一步都有内容可看，开始时会为用户准备一个示例项目（Mock 解析，不消耗 token）。
 */
import { driver } from 'driver.js'
import 'driver.js/dist/driver.css'
import { userApi } from '../api'

const DONE_KEY = (uid) => `fm_tour_done_${uid}`
export const tourDone = (uid) => !!localStorage.getItem(DONE_KEY(uid))

/** 等待元素出现（页面跳转、弹窗打开后） */
function waitFor(sel, timeout = 8000) {
  return new Promise((resolve) => {
    const t0 = Date.now()
    const tick = () => {
      const el = document.querySelector(sel)
      if (el && el.getBoundingClientRect().width > 0) return resolve(el)
      if (Date.now() - t0 > timeout) return resolve(null)
      setTimeout(tick, 120)
    }
    tick()
  })
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const click = (sel) => document.querySelector(sel)?.click()
const closeDialogs = () => document.querySelectorAll('.el-overlay-dialog .el-dialog__headerbtn').forEach((b) => b.click())

let active = null

export function startTour(router, uid) {
  if (active) return
  const ctx = {} // 示例项目的 id
  const go = async (path, sel) => { await router.push(path); await waitFor(sel); await sleep(350) }

  const steps = [
    { popover: { title: '欢迎来到森迹 ForestMind 🌲', description: '森迹帮你把零散的记录自动整理成有脉络的知识结构，并生成可溯源的周报。<br/>接下来用 1 分钟带你走一遍完整流程，随时可以点右上角 × 跳过。' } },
    { element: '#tour-new-project', popover: { title: '从一个项目开始', description: '一个项目对应一件持续在做的事：毕业设计、一门课、一个比赛……<br/>为了演示，我们已经为你准备好一个<b>示例项目</b>（用本地模型解析，不消耗任何费用），可以随时删除。',
      onNextClick: async () => {
        const btn = document.querySelector('.driver-popover-next-btn')
        if (btn) { btn.textContent = '正在准备示例数据…'; btn.disabled = true }
        Object.assign(ctx, await userApi.tourSample())
        await go(`/projects/${ctx.projectId}/records`, '#tour-add-record')
        active.moveNext()
      } } },
    { element: '#tour-add-record', popover: { title: '随手记一笔', description: '做了什么、读了什么、想到什么、改了什么，随时记下来，不用整理格式。',
      onNextClick: async () => { click('#tour-add-record'); await waitFor('.el-dialog .up'); await sleep(300); active.moveNext() } } },
    { element: '.el-dialog .up', popover: { title: '附件也能解析', description: '可以拖入图片、PDF、Word、PPT。保存后 AI 在后台解析：文字型文件本地抽取，图片和扫描件交给 DeepSeek 文件解析识别文字。',
      onNextClick: async () => { closeDialogs(); await sleep(300); await go(`/records/${ctx.recordId}`, '#tour-ai-card'); active.moveNext() } } },
    { element: '#tour-ai-card', popover: { title: 'AI 提取结果', description: 'AI 自动生成短标题、一句话摘要，提取出事件、对象和标签。顶部会标明这次用的是哪个模型、花了多少钱。', side: 'left' } },
    { element: '#tour-ai-edit', popover: { title: '觉得不准？直接改', description: '点“编辑”可以修改标题、摘要、实体和标签，保存后脉络图同步更新，并记入编辑历史。',
      onNextClick: async () => { localStorage.setItem('fm_graph_layout', 'flow'); await go(`/projects/${ctx.projectId}/graph`, '.graph-wrap canvas'); await sleep(600); active.moveNext() } } },
    { element: '.graph-wrap', popover: { title: '脉络自动生长', description: '每记一笔，AI 都会判断它和以前记录的关系：<b>延续、依据、修正、对比、新分支</b>。<br/>横轴是时间，每一行是一种记录类型，一眼看出事情是怎么一步步推进的。', side: 'top' } },
    { element: '#tour-layout', popover: { title: '两种布局', description: '这里可以切换脉络图的布局：默认“时间分层”，喜欢网状效果可以换成“自由布局”。<br/>现在不用切换，直接点“下一步”继续。',
      onNextClick: async () => { await go(`/projects/${ctx.projectId}/graph?focus=${ctx.recordId}`, '.panel'); await sleep(600); active.moveNext() } } },
    { element: '.panel', popover: { title: '点一条记录，进入聚焦', description: '只保留它和直接相关的记录，其余淡化，复杂的脉络也能看清。点顶部绿色标签退出聚焦。', side: 'left' } },
    { element: '#tour-pending', popover: { title: 'AI 拿不准的关系交给你', description: '置信度不够高的关系不会直接生效，而是放在这里等你确认。',
      onNextClick: async () => { click('#tour-pending'); await waitFor('.el-dialog .item'); await sleep(300); active.moveNext() } } },
    { element: '.el-dialog .item', popover: { title: '确认、拒绝或改类型', description: '看看两条记录和 AI 给出的理由，觉得对就点“确认”，不对就“拒绝”或换一种关系。',
      onNextClick: async () => { closeDialogs(); await sleep(300); await go(`/projects/${ctx.projectId}/reports`, '#tour-generate'); active.moveNext() } } },
    { element: '#tour-generate', popover: { title: '一键生成周报', description: '选好时间范围，AI 会根据记录和脉络生成周报、阶段复盘或汇报提纲，边生成边显示。',
      onNextClick: async () => { await go(`/reports/${ctx.reportId}`, '.md-body .cite'); active.moveNext() } } },
    { element: '.md-body .cite', popover: { title: '每条结论都能溯源', description: '结论后面的角标就是来源记录的编号。点一下试试：会跳回原始记录，并高亮被引用的那句话。',
      onNextClick: async () => { click('.md-body .cite'); await waitFor('mark.hl'); await sleep(700); active.moveNext() } } },
    { element: 'mark.hl', popover: { title: '原文高亮', description: '这就是周报里那条结论的出处。AI 只做提取和归纳，原文永远不会被改写。' } },
    { element: '#tour-key', popover: { title: '接入 DeepSeek', description: '在这里填入你的 DeepSeek API Key，点“测试连接”，成功后“保存并启用”，之后的解析和生成就会用真实大模型。<br/>不填也可以，系统会用本地模型演示。', side: 'left' } },
    { element: '#tour-test', popover: { title: '先测试，再保存', description: 'Key 会加密保存，页面只显示首尾几位。下方还能看到每次调用花了多少钱。' } },
    { popover: { title: '准备好了 🎉', description: '示例项目会一直保留，可以随便改、随便删。<br/>想再看一遍引导，点右上角头像菜单里的“重新查看引导”。' } }
  ]
  // 进入“接入 DeepSeek”前先跳到个人设置
  steps[13].popover.onNextClick = async () => { await go('/profile', '#tour-key'); await sleep(300); active.moveNext() }

  active = driver({
    steps,
    showProgress: true,
    progressText: '{{current}} / {{total}}',
    nextBtnText: '下一步',
    doneBtnText: '开始使用',
    showButtons: ['next', 'close'],
    allowKeyboardControl: false,
    overlayOpacity: 0.55,
    stagePadding: 6,
    stageRadius: 10,
    popoverClass: 'fm-tour',
    onDestroyed: () => { localStorage.setItem(DONE_KEY(uid), '1'); closeDialogs(); active = null; window.__fmTourActive = false }
  })
  window.__fmTourActive = true
  active.drive()
}
