# 森迹 ForestMind · 个人知识脉络管理系统（Web 版）

《软件设计方法与实践》课程设计。系统是一个个人知识 Agent：用户在项目里随手记录“做了 / 读了 / 想了 / 改了”，
AI 自动提取实体、判断记录之间的关系，让知识脉络随记录自动生长；不确定的关系交给用户确认；
最后一键生成周报、复盘、汇报提纲，每条结论都能点回原始记录。

闭环：**项目 → 记录 → AI 解析 → 脉络 → 成果**

## 技术栈

| 层 | 技术 |
| --- | --- |
| 前端 | Vue 3 + Vite + Element Plus + ECharts + Pinia + Vue Router + marked |
| 后端 | Spring Boot 3.3 + MyBatis-Plus 3.5 + Spring Security（JWT）+ WebSocket + SSE |
| 数据 | MySQL 8（16 张表）+ Redis 7 |
| AI | DeepSeek（OpenAI 兼容接口，默认 `deepseek-flash` 即 DeepSeek-V4.1-Flash-1017，可选 `deepseek-v4-pro`）+ DeepSeek 文件解析（OCR），没有 Key 时自动使用本地 Mock 模型 |
| 文件 | 本地磁盘存储，PDFBox 抽取 PDF 文本，POI 抽取 docx 文本 |

## 快速开始

### 方式一：Docker Compose 一键启动（推荐）

需要安装 Docker Desktop。

```bash
cp .env.example .env          # Windows: copy .env.example .env
# 可选：在 .env 里填 DEEPSEEK_API_KEY=sk-xxx
docker compose up -d --build
```

Mac / Linux 在终端执行，Windows 在 PowerShell 执行，命令相同。compose 文件里已固定项目名 `name: forestmind`，所以源码目录叫中文（如“森迹代码”）也不会报 `project name must not be empty`；如果用的是旧版 docker-compose（v1），请加 `-p forestmind` 参数。
Apple 芯片的 Mac 可以直接构建，所用镜像都有 arm64 版本。

启动后打开 <http://localhost:8081>

| 账号 | 密码 | 说明 |
| --- | --- | --- |
| demo | demo123 | 普通用户，已有演示项目“森迹课设开发”（24 条记录、两份成果） |
| admin | admin123 | 管理员，可进入管理后台 |

首次启动需要 1~2 分钟（MySQL 初始化、后端建表并生成演示数据），这期间登录会提示“后端服务还没准备好”，等 `docker compose ps` 里 backend 显示 healthy 后再登录即可。
排查问题：`docker compose logs backend --tail 100`。

首次启动会自动建表并生成演示数据（演示数据固定用 Mock 模型解析，不消耗 token）。
国内拉取镜像慢时，可在 Docker Desktop 设置里配置镜像加速；前端构建可加 `--build-arg NPM_REGISTRY=https://registry.npmmirror.com/`。

### 方式二：本机运行（不装前端服务器，一个 jar 搞定）

需要 JDK 17+、Maven 3.8+、Node 18+，以及 MySQL 8 和 Redis（可以用 `docker compose up -d mysql redis` 只启动这两个）。

```bash
./build-all.sh        # Windows: build-all.bat，把前端打包进后端 jar
./start.sh            # Windows: start.bat，启动 MySQL/Redis 容器并运行 jar
```

打开 <http://localhost:8080>。

### 方式三：开发模式

```bash
# 后端（默认连接 localhost:3306 的 MySQL，用户名 root，密码 root，库 forestmind 会自动创建）
cd backend
mvn spring-boot:run
# 前端（另开终端），Vite 会把 /api 和 /ws 代理到 8080
cd frontend
npm install
npm run dev           # http://localhost:5173
```

后端常用环境变量：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `DB_HOST` / `DB_PORT` / `DB_NAME` / `DB_USER` / `DB_PASSWORD` | localhost / 3306 / forestmind / root / root | MySQL |
| `REDIS_HOST` / `REDIS_PORT` | localhost / 6379 | Redis |
| `DEEPSEEK_API_KEY` | 空 | 系统级 DeepSeek Key，空则使用 Mock |
| `AI_MODEL` | deepseek-flash | 默认模型：`deepseek-flash`（DeepSeek-V4.1-Flash-1017）或 `deepseek-v4-pro`（DeepSeek-V4-Pro-0813） |
| `AI_PROVIDER` | deepseek | 设为 `mock` 可强制使用本地模拟模型 |
| `JWT_SECRET` / `CRYPTO_SECRET` | 空（自动生成） | 登录令牌签名密钥、API Key 加密根密钥。不设置时首次启动自动生成随机密钥，保存在上传目录的 `.keys/` 下（Docker 部署时在数据卷里）；设置后不要再改 |
| `UPLOAD_DIR` | ./uploads | 附件存储目录 |
| `DEMO_DATA` | true | 首次启动是否生成演示项目 |

## 接入 DeepSeek

有三种方式，优先级从高到低：

1. **用户自己的 Key**：登录后进入“个人设置 → AI 模型设置”，填入 Key，点“测试连接”，成功后点“保存并启用”（只测试不保存，系统仍是演示模式）。Key 用 AES-256-GCM 加密后存入数据库，页面只显示首尾几位。
2. **系统 Key**：推荐启动时设置环境变量 `DEEPSEEK_API_KEY`（只在内存中读取，不写入数据库）；管理员也可以在“管理后台 → 模型配置”中另填一个，会加密保存，且优先于环境变量。
3. **Mock 模型**：前两者都没有时自动使用，无需联网，规则模拟提取、关联和成果生成，保证可以离线演示。

Key 不会写进代码，也不要提交 `.env` 文件。

### Key 存储设计（安全设计）

系统里有两类 Key，分开处理：

| | 用户自己的 Key | 系统（平台）Key |
|---|---|---|
| 为什么要存 | 多用户、多设备登录都要能用，必须服务端保存 | 部署方提供，只在服务进程里用 |
| 存在哪 | `sys_user.api_key_enc`，**密文** | **环境变量** `DEEPSEEK_API_KEY`，只在内存中读取，不落库；管理员若在后台另填，则以 `enc:` 前缀的密文存入 `sys_config` |
| 怎么加密 | AES-256-GCM，每次随机 12 字节 IV，带 128 位认证标签（防篡改） | 同左 |
| 页面怎么显示 | 只显示首尾 4 位，如 `sk-a****wxyz`；接口从不返回明文 | 同左 |

**根密钥**（加密上面这些 Key 用的密钥）不在代码和仓库里：优先读环境变量 `CRYPTO_SECRET`；没有设置时，后端首次启动用 `SecureRandom` 生成 32 字节随机密钥，写入数据卷里的 `.keys/crypto.key`（权限 600），之后一直复用。登录令牌的签名密钥 `JWT_SECRET` 同理（`.keys/jwt.key`）。这样即使数据库被导出，没有数据卷里的根密钥也解不开 Key；仓库公开也不泄露任何密钥。

需要注意：`.keys/` 要和数据库一起备份；根密钥丢失或更换后，已保存的 Key 解不开，用户需要在个人设置里重新填写。

**从旧版本迁移**（v1.0.1 起自动完成）：旧版在配置里写了公开的默认根密钥，且系统 Key 明文存在 `sys_config`。启动时 `SchemaMigrator` 和 `ConfigService` 会：用旧默认值解开用户 Key 后，改用新的随机根密钥重新加密（用户不用重填）；`sys_config` 中与环境变量相同的明文 Key 直接清空，其余明文改为密文；检测到 `CRYPTO_SECRET` / `JWT_SECRET` 仍是旧默认值时忽略并改用随机密钥（所有人需要重新登录一次）。

### 附件文件解析

记录可以上传图片、PDF、Word（doc/docx）、PPT（ppt/pptx）、txt、md。解析时：

- 文字型 PDF、docx、txt、md 在本地抽取文字，不收费；
- 图片、扫描版 PDF（本地抽不出文字）、doc、ppt/pptx 交给 DeepSeek 文件解析接口（`POST /v1/tools/ocr`）识别文字，再和正文一起交给模型提取；
- 管理后台“模型配置 → 文件解析”可选 自动 / 全部附件 / 关闭；没有可用 Key 时只做本地抽取。

关于 MCP：本系统的解析是固定流水线（识别附件 → 提取 → 关联 → 写入脉络），后端直接调用 DeepSeek 接口，每一步要做什么是确定的，不需要让模型自己决定去调用工具，所以没有用 MCP 或 Tool Calls。

### AI 花费统计

每次真实调用都会记录输入 tokens（区分缓存命中 / 未命中）、输出 tokens，并按 DeepSeek 官方单价算出花费（元），写入 `ai_call_log.cost`：

| 模型 | 输入（缓存命中） | 输入（未命中） | 输出 |
|---|---|---|---|
| DeepSeek-V4.1-Flash-1017（`deepseek-flash`） | 0.04 | 2 | 8 |
| DeepSeek-V4-Pro-0813（`deepseek-v4-pro`） | 0.30 | 9 | 27 |

单位：元 / 百万 tokens，为高峰时段价；北京时间工作日 9:00-12:00、14:00-18:00 以外按一半计价。文件解析 1.5 元 / 1000 页。价格变化时管理员可在“模型配置”里直接修改。个人设置页显示自己的今日 / 本月 / 累计花费和最近调用明细，系统概览显示全站花费。Mock 调用不计费。本系统按 token 估算，最终以 DeepSeek 账单为准。

### 记录编号、短标题与修改 AI 结果

- 每个项目的记录独立编号 #1、#2…（按创建顺序，删除后编号不复用）；数据库里仍有全局 id，给模型的 Prompt 和成果正文里的引用用的是全局 id，显示时统一换成项目内编号，所以改编号方式不会让旧引用失效。
- 每条记录有一个短标题：AI 解析时自动起（不超过 12 字），记一笔时也可以自己填，自己填的不会被 AI 覆盖。列表、脉络图、成果引用都显示“#编号 短标题”。
- 记录详情的“AI 提取结果”可以点“编辑”修改短标题、摘要、实体和标签，保存后写入编辑历史和脉络版本（可回退）。再点“重新解析”会用新的 AI 结果覆盖。

### 脉络图

- 默认“时间分层”布局：横轴是有记录的日期，每行一种记录类型，默认只显示已生效的关系；待确认关系、实体节点可在工具栏打开。
- 点击一条记录进入聚焦模式，只看它和直接关联的记录；记录详情右上角“在脉络中查看”也会跳到这里。
- 原来的力导向图保留为“自由布局”。

### 从旧版本升级

直接用新代码 `docker compose up -d --build` 即可，后端启动时会自动给旧数据库补上新增的字段（`SchemaMigrator`），并把旧的模型名 `deepseek-chat` 改成 `deepseek-flash`、按发生时间给旧记录生成项目内编号、给信息提取 Prompt 加上短标题字段，已有数据不受影响。

## 功能清单与完成情况

P0 = 闭环必需，P1 = 加分项，P2 = 有余力再做。规划中的功能点除 F7.6 操作日志（P2）外均已实现，见下表。F3.6 附件解析：PDF / docx 本地抽取文字，图片和扫描件通过 DeepSeek 文件解析（OCR）识别文字。

| 模块 | 功能点 |
| --- | --- |
| M1 用户与权限 | F1.1 注册（BCrypt）· F1.2 登录退出（JWT + Redis 会话，可主动失效）· F1.3 USER/ADMIN 鉴权与数据隔离 · F1.4 个人信息（本地上传头像）与改密（登录状态下只需输入新密码）· F1.5 连续 5 次密码错误锁定 10 分钟 |
| M2 项目管理 | F2.1 新建 · F2.2 列表（搜索、状态筛选、统计）· F2.3 编辑 / 归档只读 / 逻辑删除 · F2.4 项目概览（7 天趋势、类型分布、高频实体）· F2.5 从模板新建 |
| M3 记录输入 | F3.1 Markdown 记录与类型 · F3.2 拖拽上传（≤20MB）· F3.3 原文保留与历史版本 · F3.4 记录列表与筛选 · F3.5 记录详情 · F3.6 PDF / DOCX 文本抽取 |
| M4 AI 解析 | F4.1 异步解析（线程池）· F4.2 信息提取 · F4.3 实体归并（名称 + 别名）· F4.4 关联判断 · F4.5 置信度分流 · F4.6 WebSocket 推送 · F4.7 重新解析与自动重试 3 次 · F4.8 调用日志 |
| M5 脉络视图 | F5.1 时间轴 · F5.2 ECharts 力导向关系图 · F5.3 拖拽缩放、邻居高亮、标签/时间过滤 · F5.4 待确认弹窗 · F5.5 手动增删改关系、实体重命名与合并 · F5.6 脉络版本 · F5.7 版本历史与回退 · F5.8 导出 PNG |
| M6 成果生成 | F6.1 周报 / 复盘 · F6.2 [R编号] 引用校验与溯源高亮 · F6.3 成果列表与编辑 · F6.4 SSE 流式输出 · F6.5 导出 Markdown / PDF · F6.6 汇报提纲 |
| M7 管理后台 | F7.1 用户管理 · F7.2 调用统计 · F7.3 系统概览 · F7.4 模型、阈值与 Prompt 在线配置 · F7.5 每日调用配额 |

额外功能：用户自填 DeepSeek API Key（加密存储、脱敏显示、测试连接）。

## 目录结构

```
森迹代码/
├── backend/                      Spring Boot 后端
│   └── src/main/java/com/forestmind/
│       ├── ai/                   LlmClient 接口（策略模式）、DeepSeek 客户端、Mock 客户端、Prompt 模板
│       ├── config/               安全、MyBatis-Plus、线程池、WebSocket、演示数据初始化
│       ├── controller/           REST 接口
│       ├── service/              业务：解析流水线、脉络版本、成果生成、配置等
│       ├── entity/ mapper/ dto/  16 张表的实体与 Mapper
│       ├── security/             JWT、Redis 会话、API Key 加密
│       └── ws/                   WebSocket 推送
├── frontend/                     Vue 3 前端
│   └── src/views/                登录、项目、记录、脉络、成果、个人设置、管理后台
├── sql/forestmind.sql            建表脚本（启动时也会自动执行）
├── docker-compose.yml
├── build-all.sh / build-all.bat 前端打进后端 jar
└── start.sh / start.bat          本机运行
```

## 核心设计（写论文时可直接引用）

- **AI 解析流水线**（`ParseService`）：记录保存并提交事务后异步入队 → 信息提取（项目语境 + 原文 + 附件文本）→ 实体归并（Algorithm 1：小写、去空格后按名称和别名匹配，命中复用，否则新建）→ 取最近 N 条记录与共享实体的历史记录作候选，让模型判断关系 → 置信度分流（Algorithm 2：≥0.8 自动生效，0.5~0.8 待确认，<0.5 丢弃，阈值可在后台改）→ 写入一个脉络版本 → WebSocket 通知前端。失败自动重试 3 次，原始记录不受影响。
- **策略模式**：`LlmClient` 接口有 `OpenAiCompatibleClient`（DeepSeek）和 `MockLlmClient` 两个实现，`AiGateway` 按“用户 Key > 系统 Key > Mock”选择，并统一做配额检查和调用日志。
- **备忘录模式**：每次脉络变更在 `graph_change` 中保存 before/after 快照；`VersionService.rollback` 把目标版本之后的变更倒序反向应用，回退本身也记录为新版本，所以回退也可以再回退。
- **结论溯源**（Algorithm 3）：模型输出中的 `[R编号]` 只保留本次输入范围内真实存在的记录，非法编号从正文删除；合法引用写入 `report_citation`，并为每条引用挑出与该段落最相近的原文句子，前端点击角标跳回记录详情并高亮这句话。
- **安全**：BCrypt 密码、JWT + Redis 会话（退出、改密、禁用后立即失效）、所有业务接口按 user_id 校验归属、管理接口限定 ADMIN、API Key AES-256-GCM 加密入库且根密钥不进仓库（见“Key 存储设计”）。
- **Redis 键**：`login:token:{userId}` 会话；`login:fail:{username}` 登录失败计数；`ai:quota:{userId}:{date}` 每日调用计数；`graph:{projectId}` 关系图缓存（脉络变更时删除）。

## 主要接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | /api/auth/register, /api/auth/login, /api/auth/logout | 注册、登录、退出 |
| GET/PUT | /api/users/me, /api/users/me/password | 个人信息、改密 |
| GET/PUT/DELETE | /api/users/me/ai，POST /api/users/me/ai/test | 个人 API Key |
| GET/POST/PUT/DELETE | /api/projects[/{id}]，PUT /api/projects/{id}/status | 项目 CRUD、归档 |
| GET | /api/projects/{id}/overview | 项目概览 |
| GET/POST | /api/projects/{id}/records | 记录列表、新建 |
| GET/PUT/DELETE | /api/records/{id}，POST /api/records/{id}/reparse | 记录详情、编辑、删除、重新解析 |
| POST/GET/DELETE | /api/files[/{id}] | 附件上传、预览下载、删除 |
| GET | /api/projects/{id}/graph | 关系图数据 |
| GET | /api/projects/{id}/relations/pending | 待确认关系 |
| POST | /api/relations/{id}/confirm，/api/projects/{id}/relations/confirm-all | 确认 / 拒绝 / 改类型、批量确认 |
| POST/PUT/DELETE | /api/projects/{id}/relations，/api/relations/{id} | 手动增删改关系 |
| GET/PUT/POST | /api/projects/{id}/entities，/api/entities/{id}，/api/projects/{id}/entities/merge | 实体列表、重命名、合并 |
| GET/POST | /api/projects/{id}/versions，/versions/{vid}/changes，/versions/rollback | 版本、变更明细、回退 |
| POST | /api/projects/{id}/reports/generate | 生成成果（SSE 流式） |
| GET/PUT/DELETE | /api/projects/{id}/reports，/api/reports/{id} | 成果列表、详情、编辑、删除 |
| GET/PUT/POST | /api/admin/users，/stats，/overview，/configs | 管理后台 |
| WS | /ws/notify?token= | 解析进度推送 |

统一返回结构：`{ "code": 0, "msg": "ok", "data": ... }`，`code` 非 0 表示失败。

## 说明

- 演示项目的记录日期分布在最近三周；为了让“调用统计”图表有历史曲线，演示数据初始化时把这些记录的解析日志时间对齐到了记录发生时间。之后产生的调用日志都是真实时间。
- 页面按 1280px 以上宽度设计，推荐 Chrome / Edge 最新版。
