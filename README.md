<div align="center">

# 🌲 森迹 ForestMind

**随手记，AI 帮你长成一片有脉络的知识森林。**

[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
![Version](https://img.shields.io/badge/version-1.0.4-2d6a4f)
![Vue 3](https://img.shields.io/badge/Vue-3-42b883?logo=vuedotjs&logoColor=white)
![Spring Boot 3](https://img.shields.io/badge/Spring%20Boot-3.3-6db33f?logo=springboot&logoColor=white)
![MySQL 8](https://img.shields.io/badge/MySQL-8-4479a1?logo=mysql&logoColor=white)
![Redis 7](https://img.shields.io/badge/Redis-7-dc382d?logo=redis&logoColor=white)
![DeepSeek](https://img.shields.io/badge/AI-DeepSeek-4d6bfe)
![Docker](https://img.shields.io/badge/Docker-Compose-2496ed?logo=docker&logoColor=white)

[快速开始](#快速开始) · [使用手册](docs/使用手册.md) · [部署与配置](docs/部署与配置.md) · [设计说明](docs/设计说明.md) · [更新日志](CHANGELOG.md)

![演示](docs/images/demo.gif)

</div>

森迹是一个开源的个人知识脉络工具。你只管在项目里随手记下“做了什么、读了什么、想到什么、改了什么”，
AI 会自动提取要点、找出记录之间的关系，把零散的记录连成一张会自己生长的脉络图；
到了要写周报、做复盘、准备汇报的时候，一键生成，每一句结论都能点回当初的原始记录。

## 为什么做森迹

- **记了很多，回头找不到**：笔记散落在聊天记录、备忘录、文档里，过两周就想不起某个决定是怎么来的。
- **整理太累，干脆不记**：传统笔记要求先想好目录和标签，记录的门槛太高。
- **写总结全靠回忆**：周报、复盘、汇报都要从头翻一遍，AI 写的总结又不知道哪句是真的。

森迹的思路是：**记录不需要整理，整理交给 AI；AI 的结论必须有出处。**

## 核心功能

### ✍️ 随手记录

记一笔只需要选个类型（做了 / 读了 / 想了 / 改了）然后写下来，支持 Markdown。图片、PDF、Word、PPT 等附件直接拖进去，文字型文件在本地抽取，图片和扫描件交给 DeepSeek 识别文字，一起参与解析。原文永远保留，AI 不会改动。

![记一笔](docs/images/add-record.png)

### 🤖 AI 解析

保存后在后台异步解析：自动起短标题、写一句话摘要、提取实体和标签，并显示这次用的是哪个模型、花了多少钱。觉得不准可以直接编辑，所有修改都有历史记录。

![记录详情](docs/images/record.png)

### 🌿 脉络自动生长

每条新记录都会和历史记录比对，判断延续、依据、修正、对比、新分支等关系，箭头从较早的记录指向较晚的记录。把握大的关系直接生效，拿不准的交给你确认。脉络图按时间分层展示，点一条记录即可聚焦它的上下游；每次变更都会生成一个版本，可以随时回退。

![脉络图](docs/images/graph.png)

| 聚焦一条记录 | 确认 AI 拿不准的关系 |
| --- | --- |
| ![聚焦](docs/images/focus.png) | ![待确认](docs/images/pending.png) |

### 📎 可溯源的成果

选一个时间范围，一键生成周报、阶段复盘或汇报提纲，内容流式输出。每条结论后面都标着来源记录编号，点一下就跳回原文，并高亮被引用的那句话。成果可以编辑，也可以导出 Markdown 或 PDF。

| 生成的周报 | 点击引用跳回原文 |
| --- | --- |
| ![周报](docs/images/report.png) | ![溯源](docs/images/trace.png) |

### 🧭 新手引导

第一次登录会自动带你走一遍完整流程，并准备好一个示例项目，不会面对空白页面。之后随时可以在右上角菜单里点“重新查看引导”。

![新手引导](docs/images/tour.gif)

## 快速开始

只需要安装 [Docker Desktop](https://www.docker.com/products/docker-desktop/)。

```bash
git clone https://github.com/pangxiegonghhh/forestmind.git
cd forestmind
cp .env.example .env          # Windows: copy .env.example .env
docker compose up -d --build
```

等 1~2 分钟（首次启动会初始化数据库），打开 <http://localhost:8081>，注册一个账号即可开始使用。也可以用内置账号体验：

| 账号 | 密码 | 说明 |
| --- | --- | --- |
| demo | demo123 | 普通用户，带一个已有 24 条记录的演示项目 |
| admin | admin123 | 管理员，可进入管理后台 |

> 公开部署前请修改或禁用这两个内置账号。

查看日志：`docker compose logs backend --tail 100`。国内拉取镜像慢时，可在 Docker Desktop 里配置镜像加速；前端构建可加 `--build-arg NPM_REGISTRY=https://registry.npmmirror.com/`。

不用 Docker 的运行方式见 [部署与配置](docs/部署与配置.md)。

## 配置 DeepSeek API Key

不配置 Key 也能用：系统会自动切换到本地模拟模型，可以完整体验所有流程，但解析效果有限。接入真实模型有两种方式：

**方式一：每个用户填自己的 Key（推荐）**

1. 在 [DeepSeek 开放平台](https://platform.deepseek.com/) 创建 API Key；
2. 登录森迹，进入右上角“个人设置 → AI 模型设置”；
3. 填入 Key，点“测试连接”，成功后点“保存并启用”。

Key 会用 AES-256-GCM 加密后保存，页面只显示首尾几位。

**方式二：部署者提供系统 Key**

在 `.env` 里填写：

```bash
DEEPSEEK_API_KEY=sk-xxxxxxxx
```

然后 `docker compose up -d` 重启即可，所有没有自填 Key 的用户都会使用它。系统 Key 只从环境变量读取，不会写进数据库。

> 请不要把 `.env` 或任何 Key 提交到仓库。

可选模型：`deepseek-flash`（默认，便宜快速）和 `deepseek-v4-pro`（效果更好）。花费按 DeepSeek 官方价格实时统计，在个人设置页可以看到。更多说明见 [部署与配置](docs/部署与配置.md)。

## 技术栈

| 层 | 技术 |
| --- | --- |
| 前端 | Vue 3 · Vite · Element Plus · ECharts · Pinia · driver.js |
| 后端 | Spring Boot 3.3 · MyBatis-Plus · Spring Security (JWT) · WebSocket · SSE |
| 数据 | MySQL 8 · Redis 7 |
| AI | DeepSeek（OpenAI 兼容接口）+ DeepSeek 文件识别，无 Key 时自动使用本地模拟模型 |

## 文档

- [使用手册](docs/使用手册.md)：从安装 Docker 到每个功能怎么用，附常见问题
- [部署与配置](docs/部署与配置.md)：本机运行、开发模式、环境变量、Key 存储设计、附件解析、花费统计、版本升级
- [设计说明](docs/设计说明.md)：功能模块、AI 解析流水线、脉络版本与回退、结论溯源、目录结构、接口列表
- [更新日志](CHANGELOG.md)

## 许可证

本项目基于 [MIT License](LICENSE) 开源，可以自由使用、修改和分发，请保留版权声明。
