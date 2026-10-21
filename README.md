# 京津冀典型固废综合管理系统

面向京津冀区域的固废 **产生 → 交易 → 运输 → 处置** 全流程管理平台。系统以「固废信息」为核心，
把产废企业、处置企业、运输路线与数据统计串成一条可追踪的业务链路，并接入 AI 知识库问答辅助决策。

- **后端**：Java 21 + Spring Boot 3.5.16，9 个 Maven 模块的单体应用
- **前端**：Vue 3 + Vite + Element Plus + ECharts 单页应用（产废端 / 处置端 / 管理端三套界面）
- **数据**：MySQL 5.7 + Flyway 版本化迁移；Redis 做缓存，Redis Stack 做 AI 向量检索

---

## 一、功能概览

| 角色 | 主要功能 |
| --- | --- |
| **产废企业** | 工作台概览、企业信息维护、发布固废、我的固废（编辑/下架）、固废市场查看、订单管理（确认方案 / 确认完成并评价） |
| **处置企业** | 工作台、企业信息维护、再生产品管理、固废市场接单、提交处置方案（含申报运输里程）、处置订单与进度、运输路线 |
| **平台管理员** | 数据大屏（5 个真实统计接口）、企业入驻审核、固废分类管理、AI 知识库管理 |
| **公开门户** | 平台首页与数据概览、固废列表/详情（无需登录） |
| **AI 能力** | 知识库问答（Redis Stack 向量库 + 引用来源）+ **平台数据问答**（function calling 调用统计接口）+ **流式输出与可中断**（SSE 边生成边显示，用户可点「停止」真正掐断模型生成）+ **登录用户多轮记忆**（按 `userId` 隔离、**落库到 MySQL**、可在界面上一键清空）+ **企业成员与记忆转交**（一家企业多个员工账号，管理员可把离职员工的私有记忆整段转交给同企业另一员工）+ **企业级 token 配额**（按 `(企业类型, 企业ID)` 月度计量，管理端「AI 用量」页可按月查看明细与汇总，只读）；向量写入后回读验证，支持一键「重建向量」 |

## 二、技术栈

| 层次 | 选型 |
| --- | --- |
| 语言 / 构建 | Java 21、Maven（多模块）、Vue 3.5、Vite 5、pnpm |
| 框架 | Spring Boot 3.5.16、Spring Security + JWT（jjwt）、Spring AI 1.1.6 |
| 持久层 | MyBatis-Plus 3.5.17、MySQL 5.7、Flyway 11（版本化迁移）、HikariCP |
| 缓存 / 检索 | Redis 7（业务缓存，端口 **6380**）、Redis Stack（向量库，端口 **16379**） |
| AI | DeepSeek（对话，OpenAI 兼容协议）、通义千问 text-embedding-v3（向量化） |
| 前端 | Element Plus、ECharts、Pinia、Vue Router、Axios |
| 接口文档 | Knife4j 4.4.0 / springdoc（`/doc.html`） |
| 工程化 | 多环境 profile、Docker、GitHub Actions（后端 + 前端两段 CI） |

## 三、项目结构

```
solid-waste/
├── solid-waste-common      公共模块：统一响应体、全局异常处理、基础实体、枚举与工具
├── solid-waste-auth        认证授权：登录注册、JWT 签发校验、过滤链、白名单
├── solid-waste-enterprise  企业管理：产废/处置企业资料、入驻审核、缓存
├── solid-waste-waste       固废管理：固废发布与查询、分类目录
├── solid-waste-disposal    处置业务：处置方案、订单流转、状态机
├── solid-waste-transport   运输路线：距离/耗时/成本估算、路线缓存
├── solid-waste-statistics  数据统计：平台概览、地区/分类/趋势/排行、大屏接口
├── solid-waste-ai          AI 能力：知识库、文档向量化、RAG 问答、AI 工具 SPI（function calling）
├── solid-waste-server      启动模块：配置、Flyway 迁移脚本、可执行 fat jar
└── solid-waste-web         前端 SPA（Vite，开发端口 3000）
```

其他目录：

| 路径 | 说明 |
| --- | --- |
| `docs/production-readiness-backlog.md` | **生产就绪清单 / 缺陷账本**：P0/P1/P2 问题、实测证据、修复与反事实验证记录 |
| `docs/scripts/` | 端到端验证脚本（Node，直接打真实接口） |
| `docs/patches/` | 框架升级（Boot 3.4→3.5、MyBatis-Plus 3.5.5→3.5.17、Java 17→21）的补丁 |
| `docs/sql/` | 引入 Flyway 之前的增量 SQL 存档 |
| `.github/workflows/ci.yml` | CI：后端 `mvn clean verify` + 前端构建与测试 |
| `docker-compose.yml` | 业务 Redis 容器（`solid-waste-redis`，映射 6380） |

## 四、快速开始

### 0. 环境要求

| 依赖 | 版本 | 说明 |
| --- | --- | --- |
| JDK | **21** | `pom.xml` 中 `maven-compiler-plugin` 的 `<release>` 为 21 |
| Maven | 3.8+ | 或直接用仓库自带的 `mvnw` |
| MySQL | 5.7 | 开发环境实测版本 |
| Redis | 7.x | 端口 **6380**（可用 `docker compose up -d` 起） |
| Node.js / pnpm | 18+ / 8+ | 仅前端需要 |
| Redis Stack | **AI 检索必需** | 向量库（端口 16379）；**必须开启持久化**，否则重启丢向量且不报错，见 `docker-compose.yml` |

### 1. 创建数据库

```sql
CREATE DATABASE solid_waste DEFAULT CHARACTER SET utf8mb4;
```

> **表结构与分类字典无需手工导入**：首次启动时 Flyway 会自动执行
> `V1__baseline_schema_and_seed.sql`（全量表结构 + 25 条固废分类）以及后续增量迁移 `V2`~`V7`。
>
> **演示数据需要另外导入（可选）**：`db/seed.sql` 提供企业 / 固废 / 订单的模拟数据。
> ⚠️ 该脚本开头会**清空业务表**（仅保留 `admin` 与 `zhangsan` 账号），请勿在生产库执行：
>
> ```bash
> mysql -uroot -p solid_waste < solid-waste-server/src/main/resources/db/seed.sql
> ```
>
> 基线脚本只建表、不含业务数据，所以**空库启动后系统是可用的，只是没有演示数据**（大屏图表会接近全 0）。

### 2. 配置环境变量

复制 `.env.example` 为 `.env` 并按需填写（`dev` profile 已内置本地默认值，通常**无需改动**即可跑起来）：

```bash
SPRING_PROFILES_ACTIVE=dev     # dev 开箱即用；prod 必须显式指定
DB_USERNAME=root
DB_PASSWORD=your_db_password   # dev 默认 123456，生产必须注入
REDIS_PORT=6380
JWT_SECRET=your-256-bit-random-secret   # 生成：openssl rand -base64 32
DEEPSEEK_API_KEY=...           # 对话模型（DeepSeek）
QWEN_API_KEY=...               # 向量化模型（通义千问 text-embedding-v3）
```

> 两个 AI 厂商共用 OpenAI 兼容协议，靠 `spring.ai.openai.embedding.base-url/api-key`
> 这组 **per-model 连接属性**分开（1.1.6 的 `OpenAIAutoConfigurationUtil` 会优先取它们）——
> 详见 `AiConfig` 的类注释与 `application.yml` 里的注释。
> 未配置 AI 密钥时，**除 AI 问答外的功能全部可正常使用**（AI 相关接口会明确报错，不影响启动）。

### 3. 启动后端

```bash
# 构建（含全部测试）
./mvnw clean package          # Windows: mvnw.cmd clean package
# 仅构建跳过测试
./mvnw -DskipTests package

# 运行
java -jar solid-waste-server/target/solid-waste-server-1.0.0.jar
```

启动后：

- 接口地址：<http://localhost:8080>
- 接口文档：<http://localhost:8080/doc.html>
- 健康检查：<http://localhost:8080/actuator/health>

### 4. 启动前端

```bash
cd solid-waste-web
pnpm install
pnpm dev          # http://localhost:3000，/api 已代理到 8080
```

### 5. 演示账号

| 账号 | 密码 | 角色 | 来源 |
| --- | --- | --- | --- |
| `admin` | `admin123` | 平台管理员 | `db/data.sql` |
| `shougang` / `hegang` 等种子企业账号 | `123456` | 产废 / 处置企业 | `db/seed.sql`（密码统一为 123456） |

也可以直接在登录页**注册**新的企业账号（产废 / 处置），完善「企业信息」后等待管理员审核。

> ⚠️ 上述均为**演示用弱口令**，正式部署前必须修改，并且不要让演示账号存在于生产库。

## 五、测试

```bash
# 后端：408 个用例（JUnit 5 + Mockito + AssertJ）
./mvnw test

# 前端：174 个用例（Vitest + @vue/test-utils）
cd solid-waste-web && pnpm test
```

工程约定：**关键缺陷修复都配有反事实验证**——把修复回退后测试必须失败，否则认为测试无效。
前后端字段契约也有测试兜底（见 `solid-waste-web/src/views/__tests__/`）：
从 Java 源码解析字段名，断言前端**发出去**的 payload 与**读回来**的字段都真实存在，
用来拦住「字段名错配」这类不报错、只静默丢数据的缺陷。

## 六、数据库与迁移

| 脚本 | 内容 |
| --- | --- |
| `V1__baseline_schema_and_seed.sql` | 基线：**全量表结构 + 25 条固废分类字典**（不含业务演示数据） |
| `V2__add_audit_columns.sql` | 审计字段（创建人 / 更新人 / 时间） |
| `V3__add_missing_business_columns.sql` | 补齐「前端有输入框、后端没有列」的字段（企业简介、固废备注、预计周期、方案备注等） |
| `V4__add_declared_distance.sql` | 处置企业**申报运输里程**（`t_disposal_order.declared_distance`） |
| `V5__add_ai_usage_monthly.sql` | **AI 用量月度计量**（`t_ai_usage_monthly`，唯一键 `(企业类型, 企业ID, 月份)`） |
| `V6__add_ai_usage_month_index.sql` | 为 `t_ai_usage_monthly.stat_month` 补索引（管理端月度报表按它单条件查） |
| `V7__add_enterprise_member_and_ai_memory.sql` | **企业成员**（`t_enterprise_member`）+ **记忆落库**（`t_ai_memory_message`，键为 `user:<userId>`）+ **记忆转交审计**（`t_ai_memory_handover`） |

另有两个**非迁移**脚本（需手工执行，不参与 Flyway）：`db/data.sql`（初始化管理员账号与固废分类）、
`db/seed.sql`（完整业务演示数据，执行前会清空业务表）。

约定：**表结构变更只允许新增迁移脚本**，不修改已应用的脚本（`validate-on-migrate: true` 会校验）；
新增列一律允许 NULL 且不给默认值，避免用 `0`/`''` 伪造出「用户填过」的假象。

## 七、安全说明

- **仓库内不含任何真实密钥**：所有敏感配置均为 `${ENV_VAR:placeholder}` 形式，真实值只从环境变量注入。
- `prod` profile **不提供任何连接信息的默认值**，缺少必需变量时应用直接启动失败——宁可起不来，
  也不静默连错库或用弱密码连生产库（见 `application-prod.yml`）。
- `dev` profile 的默认值（`root/123456`、`dev-only-insecure-secret-...`）**仅供本地开发**，
  已在配置与 `.env.example` 中显式标注为不安全。
- ⚠️ **如果你曾把真实密钥提交进本仓库**：Git 历史会保留它，请立即到服务商处**轮换密钥**，
  并用 `git filter-repo` / `git filter-branch` 清理历史后强推（清理不能替代轮换）。
- 公开接口（`/api/public/**`）不需要登录，请勿在其中返回联系方式等敏感字段。

## 八、已知限制

生产就绪清单见 [`docs/production-readiness-backlog.md`](docs/production-readiness-backlog.md)，其中重要的几条：

1. **里程依赖处置企业申报**：系统没有录入经纬度的入口，按坐标估算对同城两端会退化为 0 公里，
   因此运输里程以处置企业提交方案时**申报的值**为准，页面同时标注「系统估算」与「申报」两个口径。
2. **数据库无外键约束**，引用完整性由应用层保证；种子数据中存在少量订单引用了不存在的固废。
3. **统计接口是「整表取数 + 内存聚合」**（无 GROUP BY / SUM 下推），数据量增长后是最先出现的性能瓶颈。
4. **登录限流为单机内存实现**，多实例部署不共享计数。
5. **JWT 无吊销与刷新机制**，签发后只能等过期。
6. **公开接口尚未脱敏**：企业联系电话等字段目前原样返回。
7. 部分图表在大屏上会显得稀疏——这是**真实数据量**的反映，而非渲染问题。
8. **AI 只答"平台级聚合数据"**：`/api/public/ai/chat` 是匿名接口，因此 function calling 只暴露
   概览/区域/分类/城市/趋势这五个只读工具，**刻意不暴露企业排名、更不暴露任何"我的"数据**
   （匿名调用方没有身份，"我的订单"这类语义必然串号）。
9. **向量库必须持久化**：向量丢失不会报错——MySQL 里的文档仍显示"已完成"。
   系统在写入后会**回读验证**（查不到记 `status=3 向量未生效`），并可在管理端一键「重建向量」；
   但仍**没有周期性对账**，重建需要手工触发（见 `docker-compose.yml` 中 redis-stack 的 `--appendonly yes`）。
10. **AI 记忆已落库到 MySQL，但"谁看得见"取决于企业成员关系**：登录用户按 `userId` 记住最近 10 条消息
    （`ai.memory.max-messages`，≈5 轮），窗口之外的历史仍保留在 `t_ai_memory_message` 里
    （每会话最多 `ai.memory.max-persisted`=50 条 —— 语义是"不再喂给模型"，而不是删除），
    记忆键是服务端拼的 `user:<userId>`，**不接受前端传的 `sessionId`**；匿名访客每一轮仍是独立 RAG
    （匿名接口无法验证 `sessionId` 归属，拿它当记忆键就等于开放「读别人的对话」）。
    记忆**重启不丢、多实例可共享**；LLM 调用仍**没有显式超时/重试**；窗口用满后**不做摘要压缩**，
    长对话的早期上下文会被直接丢掉。
11. **AI 用量按「企业」计量，但配额是软上限**：登录用户提问时按 JWT 里的角色定位企业
    （`t_producer_enterprise` / `t_disposer_enterprise`，用 `(类型, 企业ID)` 二元组，因为两张表
    的 id 空间彼此独立），当月 token 用量记在 `t_ai_usage_monthly`；`ai.quota.monthly-tokens`
    （默认 100 万）用满后返回业务码 `429`。管理端「AI 用量」页（`GET /api/admin/ai-usage`，仅 `ADMIN`）可按月查看逐企业明细与汇总。三个已知边界：① 拦截是**付费调用之前的快照检查**，
    高并发下允许略微超出；② 该页面**只读**——调整额度仍只能改配置并重启，页面不提供任何写入；
    ③ **匿名访客与管理员不计量也不拦截**（匿名仍只受 IP 限流保护）。
12. **知识库文档的向量化是同步的**：上传接口会等 Tika 解析 + 多次 Embedding + 回读验证全部完成
    （前端对上传/重建单独放宽了超时），文档较多时建议一次少传几篇。
13. **企业成员与记忆转交的边界**：`t_enterprise_member` 让一家企业可以有多个员工账号
    （产废与处置各自独立，成员角色分 `ADMIN`/`STAFF`，归属账号是隐式的超级管理员、不可被停用），
    由企业管理员在「企业信息」页自助增删；记忆**默认按人私有**，只有管理员能把某位员工的历史记忆
    **整段转交**给同企业另一名员工（`POST /api/ai/memory/handover`，转交后交出方记忆立即清空，
    并向 `t_ai_memory_handover` 写审计）。三个已知边界：① **停用成员没有"启用"接口**
    （停用只是数据状态，界面上只能重新添加）；② 转交是**全量**的，不支持按时间/条数挑选，也不支持转回；
    ③ 跨企业转移只能"先停用再添加"，而停用**不会**清空该账号的私有记忆。
14. **回答是流式下发的，并且可以被用户真正打断**：`POST /api/public/ai/chat/stream` 返回 SSE
    （每帧是一个 JSON：`delta` 增量文本 / `done` 结束并带引用来源 / `error`）。前端「AI客服」点「停止」
    → `AbortController.abort()` → 浏览器关闭连接 → 服务端写帧失败后 `dispose()` 订阅 →
    **到模型服务的 HTTP 连接关闭，模型停止生成**（不是"前端不显示、服务端继续算钱"）。
    中止时按**已产生的 token** 记账（流式每帧的 `usage` 是累计值，取最后一帧即为中断时刻的真实消耗），
    并把这次提问从记忆里撤销（`before` 在订阅时已写入提问，而写回答的 `after` 只在正常完成时执行；
    不撤销就会留下"有提问、没回答"的孤立条目被下一轮当成上下文）。三个已知边界：
    ① 中止/失败时的**半截回答只留在浏览器里**，刷新即丢 —— `t_ai_conversation` 只记"完成的一问一答"；
    ② 流式用量依赖模型回传 `stream_options.include_usage`（yml 里 `spring.ai.openai.chat.options.stream-usage: true`），
    若网关不认识该参数应关掉它，代价是流式回答的 token 会按 0 记账；
    ③ 带工具调用的回答里，用量只取最后一段内部调用的累计值，会比实际消耗**低估**（与非流式路径同一口径限制）。

## 九、免责声明

本项目为学习与演示用途。种子数据中的企业名称、信用代码、联系方式等**均为虚构**，
向量化的知识库文档亦为公开资料整理，不构成任何实际处置建议。生产使用前请完成
第 8 节所列事项，并按实际业务口径重新校准统计与里程算法。
