# 生产级差距清单（Production Readiness Backlog）

> 基线：`f13e2e2`（2026-09-22）
> 原则：每条都标注**可复现的证据**（`文件:行` 或可执行命令），不写凭印象的断言。
> 状态标记：⬜ 待办 ／ ✅ 已修复
> 最近更新：2026-09-22 —— P1 已收口 13/14（仅剩 P1-8 待排期）；另完成 Flyway 数据库版本化与全模块冒烟回归
>
> 注：仓库历史在 2026-09-26 重写过一次（清除早期误提交的密钥），本文档中的提交号已同步为新历史；
> `docs/patches/*.patch` 里 `index ...` 行是补丁内部的 blob 哈希，与提交号无关，未做改动。

---

## P0（已全部收口）

| 编号 | 问题 | 修复方式 | 提交 |
|---|---|---|---|
| P0-1 | 注册接口可自选 `ADMIN` 角色（提权） | 角色白名单，仅允许 `PRODUCER`/`DISPOSER` | `ff45f95` |
| P0-2 | 多接口 IDOR：身份取自请求参数，可越权读写他人数据 | 身份改取自 JWT，服务层补归属校验（403） | `2c98431` |
| P0-3 | 接单 check-then-act 竞态，可重复接单 | 改为条件更新原子抢占（`UPDATE ... WHERE status=PUBLISHED`） | `2c98431` |

**验证依据**：167 个单元测试全绿；E2E 脚本 `docs/scripts/e2e-p0-verification.mjs`；
并发实测「修复前 4 请求 → 4 单重复；修复后 → 恰好 1 成功」。

---

## P1（待办）

### P1-1 ✅ 无方法级授权注解，越权防护全靠手写 —— 已修复

- **证据（修复前）**：`SecurityConfig` 已启用 `@EnableMethodSecurity`，但全项目 `@PreAuthorize` 使用数为 **0**。
- **排查结论（重要）**：逐个核对了全部 **50 个**接口的方法级路径，确认它们都正确拼出了
  `/api/admin/**`、`/api/producer/**`、`/api/disposer/**`、`/api/public/**` 等前缀，
  **当前没有接口落入 `anyRequest().authenticated()` 的「仅需登录、不限角色」区间**。
  即 URL 级规则目前是完整覆盖的。
- **那么为什么仍要加**：`WasteController`、`AiController`、`RouteController`、`StatisticsController`
  的类级前缀都是 `/api`，实际权限**完全依赖方法级路径的字符串拼写**。一旦有人重构路径或新增接口时写错前缀，
  权限会**静默降级**为"只要登录就能访问"，且不会有任何报错 —— 这正是 P0-2 那类问题的温床。
- **修复**：新增 **21 处** `@PreAuthorize`（7 个类级 + 14 个方法级），与 URL 规则形成纵深防御：
  ADMIN → `AdminEnterpriseController`、`WasteController` 的分类管理、`AiController` 的知识库管理；
  PRODUCER → `ProducerController`、`ProducerOrderController`、`WasteController` 的固废管理；
  DISPOSER → `DisposalController`、`DisposerController`、`DisposerProductController`、`RouteController`。
  混合前缀的 Controller（`WasteController`、`AiController`）按方法逐个标注，公开方法保持无注解。
- **验证**：
  1. E2E 实测 PRODUCER 访问 ADMIN / DISPOSER 接口均 **403**，访问本角色接口 **200**，匿名 **401**；
  2. **反证实验（关键）**：临时禁用 `SecurityConfig` 的全部 URL 角色规则后重新打包启动，此时唯一防线只剩
     `@PreAuthorize` —— 越权访问仍被正确拒绝（403），证明注解**独立生效**而非装饰品。
     实验后已 `git checkout` 还原并重新验证。该实验还顺带暴露了 AccessDenied 被兜底成 500 的问题（见 P1-11 追加修复）。

### P1-2 ✅ 登录限流为单机内存实现，且无淘汰上限 —— 已修复

- **证据（修复前）**：`LoginRateLimiter` 使用 `ConcurrentHashMap<String, AttemptRecord>`；
  条目仅在 `isLocked()` / `clearAttempts()` 被调用时才移除。
- **影响**：① 多实例部署时各实例计数独立，轮询实例即可绕过限流；② 用海量随机用户名调用
  `recordFailure` 会让 Map **无限增长且不自动过期**（内存 DoS）。
- **修复**：迁移到 Redis（`StringRedisTemplate`）。计数用 `INCR` + 首次失败设 5 分钟窗口 TTL，
  达到 5 次写入 15 分钟锁定标记；登录成功删除两个 key。计数天然跨实例共享，并由 TTL 自动过期。
  同时给 `solid-waste-auth` 模块补上 `spring-boot-starter-data-redis` 依赖。
- **可用性取舍（fail-open）**：Redis 异常时限流降级为「不限制」并记录 error 日志，
  避免一次 Redis 故障放大成全站无法登录。
- **验证**：E2E 实测连续 5 次错误密码后，第 6 次**即使使用正确密码**仍被拦截
  （提示"登录尝试过于频繁，请在 15 分钟后重试"）；对照账号不受影响（按用户名隔离）；
  Redis 中确认存在 `login:fail:<user>` = 5 与 `login:lock:<user>`（TTL 796s，类型 string 值 `"1"`）。

### P1-3 ✅ 无审计留痕 —— 已修复

- **证据（修复前）**：全项目 `createdBy` / `updatedBy` / `AuditLog` grep **0 命中**；
  业务表只有 create_time / update_time，只能回答"什么时候"，无法回答"谁做的"。
- **影响**：企业审核、固废发布与下架、订单状态流转均无法定责。
- **修复**：
  1. `BaseEntity` 新增 `createdBy` / `updatedBy`（`@TableField(fill = ...)`），由新增的
     `AuditMetaObjectHandler` 从当前 JWT 身份自动填充，业务代码无感知；因**所有实体都继承
     BaseEntity**，10 张表一次性受益；
  2. 表结构变更：10 张表各加两列（执行前已 mysqldump 备份）。当时的独立 SQL 脚本已随
     Flyway 版本化一并清理，等价内容固化在 `V2__add_audit_columns.sql` 中；
  3. 取不到身份时**保持 NULL** —— 注册、定时任务等没有"操作人"概念，不应硬编码成 0/1 污染数据。
- **顺带修复的既有缺陷**：`BaseEntity` 早已声明时间字段的 `@TableField(fill = ...)`，
  但项目**从来没有 MetaObjectHandler 实现**，这两个注解形同虚设、字段从未被填充，
  只能依赖数据库默认值；实测 `t_waste_info` 的 create_time / update_time 长期为 NULL。
  已在同一 handler 中补齐，并留下修复前后对照：
  | 固废 id | created_by | create_time |
  | --- | --- | --- |
  | 14 | 38 | **NULL**（修复前创建） |
  | 16 | 40 | **2026-09-22 22:38:45**（修复后创建） |
- **验证（实测）**：注册用户 → `t_user.created_by` 为 **NULL**（符合设计）；
  发布 + 更新固废 → `t_waste_info.created_by/updated_by` = 该用户 ID，且时间字段已填充。
- **遗留**：只记录"最后一个"更新人，未保留变更前后的值。若需要完整变更历史
  （谁在何时把 X 从 A 改成 B），需独立的操作日志表 + AOP 拦截，属独立工作量。

### P1-4 ✅ 管理端企业列表为内存分页 —— 已修复

- **证据（修复前）**：`AdminEnterpriseController.list` 先分别全量查询两张表 → 内存合并排序 →
  `subList` 切页，`total` 取 `all.size()`。
- **影响**：数据量增长后退化为全表扫描 + 大对象内存排序，OOM / 慢查询风险。
- **修复**：新增 `EnterpriseAdminMapper.selectMergedEnterprisePage`，改为
  **UNION ALL + 数据库分页**（由 MyBatis-Plus `PaginationInnerInterceptor` 自动改写 LIMIT 并生成
  count 查询），应用侧不再持有全量数据；筛选（auditStatus）与排序（`registerTime DESC, id DESC`）
  全部下沉到 SQL，Controller 只负责归一化分页参数与组装响应。
- **附带收益**：两表 id 各自自增，合并结果需以 `(type, id)` 组合才唯一；SQL 排序增加了 id 作为
  次级排序键，保证顺序稳定，避免翻页时出现重复行。
- **验证（实测）**：
  - SQL 层：直接执行 UNION 语句，列别名、NULL 占位（各自补齐对方特有列）、排序均正确；
  - HTTP 层（临时 ADMIN 账号）：
    `page=1 size=3` → 返回 3 条、`total=13`（7 产生 + 6 处置）；
    `page=2 size=3` → 与第 1 页**无重叠**；
    `size=100000` → 截断为 100（P1-5 回归仍生效）；
    `auditStatus=1` → total=13 且全部为已通过（证明筛选已下沉到 SQL 而非应用侧过滤）。
- **遗留**：`total` 仍由 count 查询得出，两表数据量极大时 count 自身仍是全表扫描；
  如需进一步优化可考虑近似计数或游标分页。

### P1-5 ✅ 分页参数无上限 —— 已修复

- **证据（修复前）**：各分页 Controller 的 `page` / `size` 无任何范围校验。
- **影响**：`size=100000` 可直接拖垮 DB 与应用内存。
- **修复**：新增 `PageUtils`（`normalizePage` / `normalizeSize`，上限 `MAX_SIZE = 100`），在全部
  **6 个分页入口**收口：`ProducerOrderController.orderList`、`DisposalController.browseMarket` 与 `orderList`、
  `WasteController.listByProducer` 与 `publicList`、`AdminEnterpriseController.list`。
  采用「截断」而非「报错」，避免前端传较大 size 时把请求打成 400。
- **为什么不在 `PageResult` 里做**：它只是结果封装，执行到那里时 LIMIT 早已下发数据库，为时已晚；
  必须在查询前拦截，所以放在入口处归一化。
- **验证（实测）**：`size=100000` → 返回 `size=100`；`size=-5` → 回落默认 `10`；`PageUtilsTest` 8 个用例覆盖边界。

### P1-6 ✅ 可观测性缺失 —— 已修复

- **证据（修复前）**：pom 中无 `spring-boot-starter-actuator` / `micrometer`（grep 0 命中）；
  `application.yml` 为 `log-impl: org.apache.ibatis.logging.stdout.StdOutImpl`，且无任何 logback 配置。
- **影响**：无健康检查端点，无法接容器探针或监控告警；`StdOutImpl` 把每条 SQL 直接打到控制台，生产环境拖慢并淹没日志。
- **修复**：
  1. 引入 `spring-boot-starter-actuator`，仅暴露 `health` / `info`（其余端点不对外，避免配置泄露），
     开启 `probes` 以支持 liveness / readiness 探针；
  2. 新增 `logback-spring.xml`：控制台 + 全量文件 + 错误单独落盘（按天与大小滚动，保留 30 天，总量上限 1GB）；
     非 prod 环境 `com.solidwaste` 为 DEBUG（可见 SQL），prod 降为 INFO；
  3. SQL 日志改为 `log-impl: ${MYBATIS_LOG_IMPL:...Slf4jImpl}`，交给 logback 统一管级别，生产可关闭。
- **踩坑记录（重要）**：首次只改了 `SecurityConfig` 的 `permitAll`，`/actuator/health` 仍返回 **401**。
  根因是 `JwtAuthenticationFilter.shouldNotFilter()` 维护了**另一份白名单**，过滤器抢在授权判断之前直接返回 401。
  现已抽出 `SecurityWhitelist.PUBLIC_PATHS` 作为唯一事实来源，两处共同引用。
- **验证（实测）**：`/actuator/health` → 200 `{"status":"UP","groups":["liveness","readiness"]}`；
  `/actuator/health/liveness` → 200；`/actuator/info` → 200；未暴露的 `/actuator/env` → 401；
  公开接口与 `/doc.html` 仍可匿名访问，受保护接口仍 401；日志成功落盘至 `logs/`。

### P1-7 ✅ 配置未分环境，且存在敏感默认值 —— 已修复

- **证据（修复前）**：只有单个 `application.yml`，其中 `password: ${DB_PASSWORD:123456}`，
  JDBC URL 硬编码 `localhost:3306`。
- **影响**：生产若漏注入环境变量会**静默使用 123456**；无法区分 dev/prod。
- **修复**：拆为三个文件
  - `application.yml` —— 公共配置，`spring.profiles.active` 默认 `dev`；
  - `application-dev.yml` —— 本机默认值，保证 clone 后**零环境变量即可启动**；
  - `application-prod.yml` —— **不提供任何连接信息默认值**，缺失即启动失败，同时关闭 API 文档。
- **设计原则**：宁可起不来，也绝不能静默连到错误的数据库、或用弱默认密码连上生产库。
- **验证（实测）**：
  - dev：不设任何环境变量即可启动，`/actuator/health` → 200 `UP`；E2E 9/9 通过；
  - prod：零变量启动 **fail-fast**（`Could not resolve placeholder 'JWT_SECRET'`），
    确认不再回退到 123456。
- **顺带修正**：prod 中 `spring.data.redis.port` 原写成无默认的 `${REDIS_PORT}`，
  导致 int 属性绑定失败时报 `NumberFormatException` 而非"缺少环境变量"，掩盖了真实原因；
  已改为 `${REDIS_PORT:6379}` —— 端口写错只会连不上并立即报错，不存在静默连错风险。

### P1-8 ⬜ JWT 无吊销与刷新机制（待单独排期）

- **证据**：`refreshToken` / `revoke` / `blacklist` grep **0 命中**；`jwt.expiration` 为 86400000（24 小时）；
  前端 token 存 localStorage。
- **影响**：注销、改密、管理员禁用账号后，已签发 token 仍可用满 24 小时；localStorage 易受 XSS 窃取。
- **实施建议（建议拆两步，本轮未做）**：
  1. **后端部分（不涉及前端）**：签发短期 access token + refresh token，refresh token 存 Redis 并支持吊销；
     注销 / 改密时删除对应 refresh token。可直接复用本轮已建好的 Redis 基建（P1-2）与
     限流组件（P1-14）。
  2. **前端部分**：access token 改由 HttpOnly + Secure Cookie 承载，同步调整前端请求方式
     （`credentials: include`）与 CORS 配置，彻底消除 XSS 窃取风险。
- **排期说明**：需要前后端联动改造，改动面大于其余 P1 项，故未纳入本轮。
  当前状态为「已知风险、未修复」，正式上线前至少应完成第 1 步。

### P1-9 ✅ 打包产物不可执行（`java -jar` 失败）—— 已修复

- **证据（修复前实测）**：

  | 检查项 | 结果 |
  | --- | --- |
  | `solid-waste-server-1.0.0.jar` | 21,465 字节（瘦 jar） |
  | `MANIFEST.MF` | 仅 4 行基础信息，无 `Main-Class` / `Start-Class` |
  | `BOOT-INF/` | 不存在（fat jar 的标志） |
  | `java -jar` | exit 1：「没有主清单属性」 |

- **根因**：本项目**未继承 `spring-boot-starter-parent`**。`repackage` goal 的默认执行绑定由 parent 的
  `pluginManagement` 提供；本项目 `pom.xml:167-182` 的 `pluginManagement` 只声明了 `version` 与 lombok
  `exclude`，`solid-waste-server/pom.xml` 中虽引用了插件却**未声明 execution** → repackage 从未执行。
- **修复**：在 `solid-waste-server/pom.xml` 中显式声明 `repackage` execution。

### P1-10 ✅ 交付物与工程化缺失 —— 已修复

- **证据（修复前）**：无 `Dockerfile`、无 `mvnw`、无 `.gitattributes`、无 CI 配置。
- **影响**：构建强依赖本机环境（本项目已因 JDK 版本不一致踩过坑）；无自动化门禁；
  行尾跨平台漂移（git 持续告警 LF→CRLF）。
- **修复**：
  1. **Maven Wrapper**（`mvnw` / `mvnw.cmd` / `.mvn/wrapper/`，only-script 类型，固定 Maven 3.9.9）；
  2. **`.gitattributes`** —— `* text=auto eol=lf`，Windows 脚本保持 CRLF，二进制不做转换；
  3. **`Dockerfile`** —— 多阶段构建（依赖层缓存 → repackage fat jar → 非 root 运行 → Actuator
     HEALTHCHECK），默认 `SPRING_PROFILES_ACTIVE=prod`；
  4. **`.dockerignore`** —— 排除 target / node_modules / .env / docs 等；
  5. **GitHub Actions CI** —— JDK 21 + `mvn clean verify` + 上传测试报告，并**校验 fat jar 的
     `Main-Class` 存在**（防止 repackage 再次静默失效）。
- **验证**：
  - `mvnw.cmd -v` 实测可用（自动下载并使用 Maven 3.9.9 + JDK 21）；
  - 已确认 `SolidWasteApplicationTest` 为纯反射断言、不加载 Spring 上下文，全部 187 个测试自包含，
    故 CI 无需 MySQL / Redis 即可跑通。
- **已补充**：数据库变更已引入 Flyway 版本化（见下方「Flyway 数据库版本化」一节）。
- **遗留**：CI 按 GitHub Actions 编写，若使用 GitLab CI / Jenkins 需相应改写。

### P1-11 ✅ 异常分类不精细 —— 已修复

- **证据（修复前）**：`GlobalExceptionHandler` 只覆盖 `BusinessException`、`BindException`、`Exception` 三类。
- **影响**：响应格式**是**统一的（有兜底），但语义错误被归为 500 —— 例如 `MethodArgumentTypeMismatchException`
  （路径变量传非数字 ID）会返回「服务器内部错误，请联系管理员」而不是 400，既误导排查又污染错误率指标。
- **修复**：补充 5 个 4xx 处理器 —— `MethodArgumentTypeMismatchException`、`HttpMessageNotReadableException`、
  `MissingServletRequestParameterException`（400）、`HttpRequestMethodNotSupportedException`（405）、
  `NoResourceFoundException`（404），并补齐单元测试。
- **验证（实测）**：`GET /api/public/waste/abc` → **400** `参数「wasteId」的取值不合法`；
  `GET /api/public/no-such-endpoint` → **404** `请求的接口或资源不存在`。
- **追加修复（在 P1-1 反证实验中发现）**：`@PreAuthorize` 拒绝访问时抛出的 `AccessDeniedException`，
  会被本类的兜底 `@ExceptionHandler(Exception.class)` **抢先截获**，导致越权返回 **500** 而非 403。
  原因是方法级安全抛出的异常发生在 DispatcherServlet 内，走不到 Spring Security 的 ExceptionTranslationFilter。
  已补 `@ExceptionHandler(AccessDeniedException.class)` → 403 并加单测。
  实测：禁用 URL 规则后越权响应由 500 变为 403 `权限不足，无法访问该资源`。
- **遗留（未纳入本轮）**：DTO 字段绑定失败走的仍是 `BindException` 分支，400 正确，但消息直接透出 Spring 原始
  转换错误（含 Java 类型名），如 `...to required type 'java.lang.Integer' for property 'size'...`。
  建议后续统一转为友好文案。

### P1-12 ✅ Spring Security 默认内存用户未排除 —— 已修复

- **证据（修复前）**：以打包产物启动时日志出现
  `Using generated security password: 788a7200-...` 及
  `Global AuthenticationManager configured with UserDetailsService bean with name inMemoryUserDetailsManager`。
- **影响**：`UserDetailsServiceAutoConfiguration` 仍在生效，容器里被注册一个用户名 `user` 的账号，
  且随机密码会打印到日志。本项目鉴权走自定义 JWT 过滤器，但只要某处启用了表单/Basic 认证，
  就等于凭空多出一个可用入口。
- **修复**：`@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)`。
- **验证（实测）**：重新启动后日志中上述两条记录均**消失**。

### P1-13 ✅ 向量库连接硬编码，导致 yml 配置整段失效 —— 已修复

- **证据（修复前）**：`AiConfig.java:70` 为 `new JedisPooled("localhost", 16379)`，
  `:72-74` 硬编码 `indexName("solid-waste-rag")` / `prefix("kb:")` / `initializeSchema(true)`；
  而 `application.yml` 中 `spring.ai.vectorstore.redis.*` 五项配置一应俱全，却**从不被读取**。
- **影响**：典型的「改配置不生效」陷阱 —— 运维改了 yml 却发现行为不变，极易误判为缓存或重启问题；
  切换向量库实例必须改代码重新打包。
- **修复**：`AiConfig#vectorStore` 改为 `@Value` 注入上述五项，让 yml 成为唯一事实来源，默认值与原硬编码一致。
- **验证**：全模块编译打包 SUCCESS + 全量 167 个单元测试通过（0 失败 0 错误）。

### P1-14 ✅ AI 对话接口完全匿名开放，存在 API 额度被刷风险 —— 已修复

- **证据（修复前）**：`AiController` 的 `/api/public/ai/chat` 位于公开白名单内
  （`SecurityWhitelist.PUBLIC_PATHS` 含 `/api/public/**`），任何未登录者均可调用，
  后端会真实请求 DeepSeek API。
- **影响**：这不是数据泄露，而是**成本与滥用风险** —— 匿名脚本可无上限消耗付费 LLM 额度，
  且登录限流（P1-2）对匿名调用完全不适用。
- **修复**：
  1. 新增通用 `RedisRateLimiter`（common）：固定窗口计数，窗口从首次请求起算，
     由 TTL 自动过期；Redis 异常时 fail-open（与登录限流取舍保持一致）；
  2. 新增 `RateLimitExceededException` + 全局异常处理器，映射为 **HTTP 429**；
  3. `AiController.chat` 按客户端 IP 限流 **20 次/分钟**，超限直接 429，**不再调用下游 LLM**。
- **安全前提（重要）**：限流维度取 `X-Forwarded-For` 第一段，这要求应用部署在**可信反向代理
  之后**、且由代理负责剥离客户端自带的同名请求头；若应用直接对外暴露而网关未做处理，
  攻击者可伪造该头绕过限流。该风险已写入代码注释。
- **验证（实测）**：连续匿名调用，**第 21 次返回 429**（阈值 20，前 20 次均已计入
  Redis 的 `rate:ai:chat:<ip>`）。

---

## 全模块冒烟回归（2026-09-22）

**背景**：P1-3 为所有实体共享的 `BaseEntity` 新增了审计字段，影响**每一次 insert / update**，
必须确认没有把既有功能改坏。此前 E2E 只覆盖了部分路径（运输、统计、知识库、完整订单流转均未测）。

**脚本**：`docs/scripts/e2e-full-smoke.mjs`（分 setup / run 两阶段 —— ADMIN 账号需在阶段间用 SQL 提升）

**结果**：24 项，23 PASS + 1 项因环境限制 SKIP

- 统计模块 4 个公开接口 —— 全部 200
- 企业信息完善（产生 / 处置）、固废发布、固废出现在处置市场
- 处置方案提交（接单）→ 产生企业确认 → 处置完成，**固废状态联动为「已处置(3)」**
- 运输路线计算（写入 `t_transport_route`）与 Redis 缓存命中（二次请求 `fromCache=true`）
- 知识库创建 / 列表（删除见 P2 的环境依赖说明）
- 鉴权边界：跨角色 403、匿名 401、管理端分页正常

**审计字段跨模块核对**（本次改动的主要风险点）：

| 模块 | id | created_by | updated_by | create_time |
| --- | --- | --- | --- | --- |
| 固废 | 17 | 42 | 42 | 2026-09-22 23:05:07 |
| 订单 | 31 | 43 | 43 | 2026-09-22 23:05:07 |
| 运输路线 | 24 | 43 | 43 | 2026-09-22 23:05:07 |
| 知识库 | 4 | 44 | 44 | 2026-09-22 23:05:07 |
| （历史行 23 / 3） | — | NULL | NULL | NULL（修复前创建） |

四条不同模块的写入路径均正确记录了操作人，**确认 BaseEntity 改动无遗漏**。

---

## Flyway 数据库版本化（2026-09-22）

**背景**：P1-3 的审计字段 DDL 原本是手工脚本 —— 任何环境漏跑，新代码的**所有写入都会失败**
（`Unknown column 'created_by'`）。这是把「审计留痕」的收益变成部署隐患的地方。

**迁移文件**（`solid-waste-server/src/main/resources/db/migration/`）：

| 版本 | 内容 |
| --- | --- |
| `V1__baseline_schema_and_seed.sql` | 初始表结构（11 张表）+ `t_waste_category` 的 25 条分类字典数据 |
| `V2__add_audit_columns.sql` | 10 张表的 `created_by` / `updated_by` 审计字段 |

**基线策略**：`baseline-on-migrate: true` + `baseline-version: 1`

- 引入 Flyway **之前**就已存在的数据库：首次启动把 V1 标记为「已应用」，只执行 V2 增量迁移；
- **全新**数据库：从 V1 开始完整执行。

**验证（两条路径均实测）**：

1. **已有库**（本地 `solid_waste`）—— 日志依次输出
   `Successfully baselined schema with version: 1` → `Migrating to version "2 - add audit columns"`
   → `Successfully applied 1 migration`；审计列被重建为 **20 列**；
   `flyway_schema_history` 记录为 `1 BASELINE` + `2 SQL`。
2. **全新库**（临时空库 + 8081 端口）—— 11 张业务表与 `flyway_schema_history` 全部建出，
   分类字典 **25** 条、审计列 **20** 列，历史记录为 `1` + `2`（**无 BASELINE 记录**，因为库是空的），
   健康检查 200。验证后已删除该库。
3. 迁移后对主库重跑全模块冒烟：**23/23 通过**。

**附带确认**：Flyway 11.7.2（Spring Boot 3.5.16 管理的版本）**仍支持 MySQL 5.7**，无需降级 ——
考虑到 MySQL 5.7 已 EOL，这一点在本项目上原本是个未知数。

**遗留**：`flyway_schema_history` 建在业务库中属标准做法；生产环境如需分离，
可配置 `spring.flyway.table` 或独立 schema。

---

## 前端构建与联调验证（2026-09-22）

**背景**：整个加固过程中一行前端代码未改，也从未验证前端与当前后端的契约是否一致。
本地 `dist/` 产物时间为 2026-06-26，早于本轮全部后端改动。

**结果**：构建通过、测试全绿，但过程中发现 **4 个真实问题**（均已修复）：

| # | 问题 | 影响 | 处理 |
| --- | --- | --- | --- |
| 1 | `pnpm-lock.yaml` 与 `package.json` 不一致 —— lock 缺 `vitest`、`@vue/test-utils`、`happy-dom` | **CI 上 `pnpm install --frozen-lockfile` 必然失败** | 用 `pnpm install --lockfile-only` 同步 lock（不触碰 node_modules） |
| 2 | `request.js` 错误分支只读 `error.message`，不读后端返回的 `message` | 403 / 429 会显示 axios 的英文技术信息（如 `Request failed with status code 429`），而不是后端给出的「权限不足」「请求过于频繁」 | 改为优先取 `error.response?.data?.message` |
| 3 | `EmptyState.test.js` 直接 `mount` 使用 `el-empty` 的组件，测试中未注册 Element Plus | 2 个用例恒失败（`wrapper.text()` 为空）；又因 vitest 一直未安装，**从未真正运行过** | 对 `el-empty` 做 stub，使测试聚焦组件自身职责 |
| 4 | CI 只跑 Maven，**完全不覆盖前端** | 前端构建 / 测试失败无法被自动发现 | CI 增加 `frontend` job（pnpm install + test + build） |

**验证结果**：
- `pnpm build` → `✓ built in 14.55s`，产物已更新为当前代码；
- `pnpm test` → **5 files / 64 tests 全部通过**（修复前为 2 failed）；
- 后端契约定性核对：分页响应结构、`PageResult` 字段、新增的 429 / 403 语义均与前端调用方式兼容
  （`request.js` 的 baseURL 为 `/api`，开发期由 Vite 代理到 8080，生产需 nginx 做同样转发）。

**遗留**：
- 构建产物存在 chunk > 500 kB 的告警（`index.js` 约 1 MB / gzip 343 kB），
  建议做路由级懒加载或 `manualChunks` 拆分；
- 本次只做了构建 + 单测 + 契约静态核对，**未启动 dev server 与后端实际对跑**。

---

## P2（可选优化）

- ✅ SpringDoc 的 `/v3/api-docs` 与 `swagger-ui` 已在 `application-prod.yml` 中关闭（随 P1-7 完成）。
- ✅ 缺 `.gitattributes` 的问题已随 P1-10 解决。
- ⬜ **「删除知识库」强依赖 embedding API**（冒烟回归中发现）：`KnowledgeServiceImpl.delete()` 会调用
  `vectorStore.delete(filterExpression)`，而 Spring AI 的 Redis 向量删除实现会触发 embedding 调用 ——
  导致一个纯本地语义的删除操作也要依赖外部 AI 服务可用。实测未配置真实 `QWEN_API_KEY` 时必然返回 401
  （错误被兜底为 500）。建议改为直接按 filter 删除向量 key，或对该步骤做异常隔离
  （向量清理失败不应阻断元数据删除）。
- ⬜ `AiConfig` 中 `JedisPooled` 是方法内局部变量，未纳入 Spring 生命周期管理（连接池不随上下文关闭释放）。
- ⬜ 向量库连接不支持密码（`spring.ai.vectorstore.redis.password` 未接入）。
- ⬜ `spring.ai.openai.chat.options.model` 当前为 `deepseek-v4-flash`。**经查证 DeepSeek 官方文档**：
  该旧模型名仍可调用，但对应模型**已下线**，请求由 DeepSeek-V4.1-Flash 提供服务；
  官方推荐使用 `deepseek-flash`。建议更新，以免长期依赖兼容层。
  （来源：<https://api-docs.deepseek.com/zh-cn/>）
- ✅ `solid-waste-web/dist/` **并未入库** —— `.gitignore` 已含 `dist/`，`git ls-files` 确认未被跟踪，
  此前账本记录有误。CI 已增加前端 job 负责构建并上传产物。

---

## 注释补全过程中发现的缺陷（2026-09-23）

为全部 100 个主代码类补充注释时（提交 `f161cee`），逐类阅读代码发现了下列问题。
**均未修改代码**，仅记录在此，按影响排序。

### P0 —— 功能完全不可用

> 编号按**发现顺序**递增，与所在严重度分段无关：例如后续发现的 #20 因影响严重，列在本 P0 段。

| # | 问题 | 证据与说明 |
| --- | --- | --- |
| 1 | ✅ **已修复** —— `AiConfig#qwenEmbeddingApi` 顶掉自动装配的 `OpenAiApi` | 该 Bean 声明类型是 `OpenAiApi`，而 Spring AI 1.1.6 的 `OpenAiChatAutoConfiguration.openAiApi()` 带 `@ConditionalOnMissingBean`（按类型；已核对 sources jar 第 66-67 行）→ 自动装配退让；而 `openAiChatModel(OpenAiApi openAiApi, ...)`（第 88 行）是**按类型注入**的，于是会拿到指向阿里云 + `QWEN_API_KEY` 的客户端，模型名却仍是 `deepseek-v4-flash`。<br>**修复**：去掉该 Bean，改在 `embeddingModel()` 方法内直接构造客户端 —— 容器中不再有同类型 Bean。<br>**验证**：`--debug` 启动后自动配置报告显示 `OpenAiChatAutoConfiguration#openAiApi matched: @ConditionalOnMissingBean (types: ...OpenAiApi; SearchStrategy: all) did not find any beans`，自动装配已恢复。<br>**⚠️ 结论更正**：此前把调用日志中「401 来自 `help.aliyun.com`」作为本缺陷的证据是**错误的** —— 那条 401 来自 RAG 检索阶段的 Embedding 调用（堆栈：`QuestionAnswerAdvisor.before → RedisVectorStore.similaritySearch → OpenAiEmbeddingModel.embeddings`），而向量化走阿里云**本就是设计如此**，失败仅因 `QWEN_API_KEY` 是占位符。真正的问题是请求在检索阶段就中断，**根本没走到 chat 调用**。缺陷本身成立，但依据应是上述源码与自动配置条件，而非那条日志。 |
| 20 | ✅ **已修复** —— 两个「企业信息」页面**完全无法保存**（前端表单字段名与后端 DTO 对不上） | **症状**：所有字段都填好了，点保存却提示「企业名称不能为空」。<br>**根因**：请求体按字段名反序列化，键名不匹配**不会报错**，只会安静地变成 null 或被丢弃。前端用的名字与后端 DTO 完全对不上：`form.name` ↔ DTO `enterpriseName`、`form.wasteTypes` ↔ DTO `disposalTypes`、`form.annualCapacity` ↔ DTO `disposalCapacity`（该字段在 DTO 上还是 `@NotNull`）。<br>**两种表现**：① **库中还没有企业记录**（首次完善资料）→ 表单加载不到数据、用户全手填，payload 里只有 `name`，后端收到 `enterpriseName = null` → **必定 400「企业名称不能为空」**（即用户截图所见）；② **已有记录** → `Object.assign(form, res.data)` 会把 `enterpriseName` 这个键塞进表单对象，payload 里"碰巧"也有该键，保存会成功，但值是**库中旧值**，用户对企业名称的修改被**静默忽略**。第 ② 种更隐蔽。<br>**实测复现**：真实应用上照搬前端字段名 `{name, ...}` 提交 → `HTTP 400 企业名称不能为空`；仅换成 `{enterpriseName, ...}` → `HTTP 200 企业信息更新成功`。<br>**修复**：两个页面统一改用后端字段名（含 `prop`、`v-model`、`reactive` 键、`rules` 键）。<br>**⚠️ 修复时发现的第二个坑**：`disposal_types` 列注释与**存量数据**都是 **JSON 数组**（实测 `["工业固废","粉煤灰","煤矸石"]`），而 `DisposerEnterpriseDTO` 的旧注释却写"逗号分隔"（`1,2,5`），前端照此用 `split(',')` 解析 —— 若只把字段名改对而不处理格式，界面选项标签会变成 `["工业固废"` 与 `"粉煤灰"]` 这类带 JSON 标点的垃圾值，且匹配不上任何 `el-option`，用户一动选择就把脏值写回库里。现已统一为 JSON 数组（读写都按 JSON，解析时兼容逗号分隔的历史写法），并订正了 DTO 上那段误导性的注释。<br>**验证**：新增 `enterpriseFormContract.test.js`（10 个用例）—— **从 Java DTO 源码解析字段名**（不前后端各抄一份），真实挂载表单、点击保存、抓实际 payload 断言：回填生效、必填字段齐全、改了名字后发出去的是新值、表单声明的字段都能在 DTO 里找到。**反事实**：把两个页面改回旧实现后 **5 个用例失败**，包括 `expected '北京建筑集团' to be '北京建筑集团（更名）'`（静默忽略修改）与 `expected [ '["工业固废"', '"粉煤灰"]' ] to deeply equal ArrayContaining [...]`（JSON 被 split 拆坏）。真实环境端到端：修复后的 payload → `200`，库中落得 `["工业固废","危险废物"]` / `888.00`，GET 回读可被 `JSON.parse` 正常解析。<br>**遗留**：`description`（企业简介）与 `disposalMethod`（处置方式）在后端没有对应字段/列，填了不会落库，属待决策项（契约测试中以白名单显式列出，解决后应移除）。另外「企业信息」详情页与管理员审核列表读的是后端**有意做的别名**（`disposal_types AS disposalMethod/wasteTypes`、`disposal_capacity AS annualCapacity`），那两处**本来就是对的**，不要误改。 |
| 22 | ✅ **已修复** —— 「制定方案」页 **100% 整页白屏**（`/disposer/plan/:wasteId`） | **症状**：处置企业端「固废市场」点「制定方案」后整页空白 —— 连侧边栏都不渲染，看起来像路由没匹配上。<br>**排查过程（关键：先证伪了"路由缺失"这一直觉）**：用真实 router 执行 `resolve('/disposer/plan/22')`，`matched` 为 `/disposer` + `/disposer/plan/:wasteId`，**路由匹配正常**；再单独挂载组件，拿到决定性报错：`ElementPlusError: [InputNumber] min should not be greater than max.`<br>**根因**：`PlanSubmit.vue` 的可处置量输入框是 `:min="0.1" :max="maxCapacity"`，而 `maxCapacity = computed(() => wasteInfo.value?.quantity \|\| 0)` —— 在 `onMounted` 拿到固废数据**之前**算出 **0**，于是 min(0.1) > max(0)。el-input-number 对此直接抛错，而它发生在**渲染期**，会把整棵组件树一起打挂 —— 所以白的是整页而不只是内容区，这正好解释了"连侧边栏都没了"这个线索。<br>**为什么是 100% 复现**：只要进入该页面就必然先经历 `wasteInfo === null`，与具体是哪条固废、id 存不存在**完全无关**。`\|\| 0` 这种"兜底成 0"的写法在此致命 —— 它把"未知"硬说成了"0"。<br>**修复**：数据未到达时 `maxCapacity` 返回 `undefined`（el-input-number 退回其默认上限 Infinity，拿到 quantity 后自动收紧）；"不超过固废总量 N 吨"提示加 `v-if`，避免渲染成 `undefined 吨`。<br>**验证（含反事实）**：新增 `PlanSubmit.test.js`（4 个用例），覆盖"请求未返回 / 请求失败 / 正常加载 / 表单预填"四种状态。把 `maxCapacity` 改回 `\|\| 0` 后 **4/4 全部失败**，报错即 `[InputNumber] min should not be greater than max.`。<br>**顺带修复（同一张截图里的 UI 问题）**：固废市场筛选区的三个 `el-select`（固废分类/所在城市/危害等级）未设宽度 —— el-select 默认宽度 100%，而 `:inline` 表单里表单项会收缩到内容宽度，导致下拉框被压成一小截且宽窄不一；已统一为与关键词输入框相同的 180px。 |

| 23 | ✅ **已修复** —— 「提交处置方案」**永远提交不了**（第 3 次出现同一类字段名错配） | **症状**：处置方式、可处置量、报价、方案内容、预计周期**全都填了**，点「提交方案」却一直提示「处置量不能为空」。<br>**根因**：与 #20 完全同一类 —— `PlanSubmit.vue` 的 form 用 `capacity` / `price`，而后端 `DisposalPlanDTO` 要的是 `agreedQuantity` / `quotedPrice`。请求体按字段名反序列化，对不上的字段安静地变成 null，于是 `@NotNull(message="处置量不能为空")` 命中。错误信息是**后端的**（前端 rules 的消息是"请输入可处置量"），这条线索直接指向了后端的字段名。`form.capacity` 还被 `onMounted` 预填成了固废总量 —— 界面上明明显示 `1.00`，服务端收到的却是 null。<br>**修复**：`capacity → agreedQuantity`、`price → quotedPrice`（含 `prop` / `v-model` / `reactive` 键 / `rules` 键）。<br>**遗留**：`estimatedDays`（预计周期）与 `remark`（备注）在后端 DTO 中**没有对应字段**，填了不会落库，与 #20 的 `description` 同类，属待决策项（契约测试中以白名单显式列出）。<br>**验证（含反事实）**：把契约测试从"只覆盖企业信息表单"**升级为通用的「表单 ↔ DTO 契约」测试**（文件名改为 `formDtoContract.test.js`，`parseDtoFields` 改为接收 DTO 路径，新增「提交处置方案」一节）。把 `PlanSubmit.vue` 的字段名改回 `capacity`/`price` 后 **2 个用例失败**：`必填字段 quotedPrice 必须出现在请求体中且非空`、`这些字段后端不认识、会被静默丢弃：capacity, price`。<br>**⚠️ 教训**：这是**同一类缺陷第 3 次出现**（企业信息产生端、企业信息处置端、提交处置方案）。说明"前端手写字段名 ↔ 后端 DTO"之间缺少任何机器校验 —— 只要没有契约测试，它就会反复发生。现已把契约测试做成通用形态，并写明"新增表单时要照最后一节补一个 describe 块"。 |

| 25 | ✅ **已全部收口** —— **「字段名错配」全项目排查**（A/B/C 三类共 11 处）（前端手写字段名 ↔ 后端 DTO/实体之间没有任何机器校验） | 本类缺陷已出现 3 次（#20 ×2、#23）后做了一次系统排查：写脚本把「前端 API 调用 → 后端端点 → 请求体/查询 DTO → 字段」整条链导出，再逐个核对 payload 构造点。**共 11 处错配，全部属于"不报错、只静默丢数据 / 或必填校验必失败"**。<br>**A. 请求体错配 → 功能完全不可用（新发现的 P0）—— ✅ 已修复**<br>· ✅ `PUT /api/producer/waste/{id}`（我的固废 → 编辑）：`editForm` 原本只有 `{id, wasteName, quantity, storageAddress, description}`，而 `WastePublishDTO.categoryId` 是 `@NotNull` → **保存修改必定 400「固废分类不能为空」**。**修复**：`editForm` 补 `categoryId`（从列表行带回，列表返回的本就是固废实体、天然含该字段），并在编辑弹窗新增「固废分类」下拉。<br>· ✅ `POST/PUT /api/disposer/product`（再生产品）：`prodForm` 原本用 `name/category/price/unit/description`，DTO 要 `productName/productDesc/sourceWaste/images` → `@NotBlank(productName)` → **添加/编辑必定 400「产品名称不能为空」**。**修复**：表单与列表列全部改用 DTO 真实字段名；并**移除**「产品类别/参考价格/单位」三个输入与列 —— 已查 information_schema 确认 `t_disposal_product` 没有这三列，它们从上线起就只进不出（若确实需要这三个属性，须先加库列，属待决策项）。<br>· 附带：两个表单的请求体都改为**剔除仅前端使用的 `id`**（id 走路径变量，DTO 里没有该字段），使 wire 上的 payload 与 DTO 字段集完全一致。<br>· 另外抽出 `src/constants/wasteCategories.js`：原先「发布固废」「固废市场」各自硬编码了一份相同的四个一级分类，本次新增编辑弹窗若再抄一份就是第三份；现三处共用，并注明 ID 已对照数据库校验过。<br>**验证（含反事实 + 真实环境）**：契约测试新增 5 个用例（我的固废编辑 2、再生产品 3），把两个文件改回旧实现后 **5/17 失败**，报错包括 `必填字段 categoryId 必须出现在请求体中且非空`、`这些字段后端不认识、会被静默丢弃：id, name, category, price, unit, description`、`expected '' to be '再生骨料'`（编辑弹窗的回填也是坏的）。真实环境端到端（临时实例跑 8081）：用**旧**payload 编辑固废 → `400 固废分类不能为空`；用**新**payload → `200 固废信息修改成功`，回读 `wasteName=TMP Batch1 Waste v2, quantity=6, categoryId=1`。再生产品同理：旧 payload → `400 产品名称不能为空`，新 payload → `200 产品添加成功`，列表回读到 `productName/sourceWaste/productDesc`。临时数据与脚本已删除，未残留任何引用（`orphan_waste=0`、`orphan_product=0`）。<br>**B. 请求体里后端根本不存在的字段（静默丢弃）—— 已全部修复**<br>· ✅ 发布固废的 `city` —— 前端曾把它设成**必填**，而后端 `WastePublishDTO` 没这个字段：用户被迫选一个必然被丢弃的值。**已整项移除**（列表/市场显示的"所在城市"取自企业注册城市，固废自身不必再存；实际位置由 `storageAddress` 表达）<br>· ✅ 分类管理的 `level` —— `t_waste_category` 与实体都没有该列。**已改为由 `parent_id` 推导**（沿父链上溯，将来加第三级也自动算对），弹窗里的层级改为只读展示<br>· ✅ 发布/编辑固废的 `description`（备注说明）→ **V3 迁移补列** `t_waste_info.description`<br>· ✅ 再生产品的 `category/price/unit`（产品类别/参考价格/单位）→ **V3 迁移补列**（第一批曾先移除输入框，现恢复）<br>· ✅ 同批补齐的其他"填了不落库"字段：**企业简介** `description`（产生/处置两张表）、**预计周期** `t_disposal_order.estimated_days`、**方案备注** `t_disposal_order.plan_remark`<br>**⚠️ 方案备注为什么单开一列**：订单表本就有 `remark`，但它被 {@code completeOrder} 当作「评价备注」**整列覆盖**；若方案备注也写进去，订单一完成评价就被静默抹掉。两者概念与作者都不同，故 V3 新增 `plan_remark` 而非复用<br>**⚠️ 迁移后才发现的一处映射遗漏**：`DisposalServiceImpl#submitPlan` 是**逐个 setter 赋值**（不像别处用 `BeanUtil.copyProperties`），所以 DTO 加了字段后必须手工补 setter —— 漏掉不会报错，只表现为"前端填了、DTO 也收到了、库里却没值"。这一点**契约测试抓不到**（它只能保证 payload 与 DTO 一致），是真实环境端到端验证时才发现的。已补上并在代码里加了醒目注释<br>**C. 响应字段名错配 → 列表列恒空（已全部修复）**<br>· ✅ 再生产品列表读 `name/category/price/unit`，实体是 `productName/productDesc/sourceWaste` → **4 列全空**（随 A 类一并修复）<br>· ✅ 处置方案列表**与详情弹窗两处**都读 `capacity/price`，而 `DisposalOrderVO extends DisposalOrder` 提供的是 `agreedQuantity/quotedPrice` → **全空**（第二批修复）<br>· ✅ 分类管理读 `row.level` → 层级列恒显示"三级"、标签样式恒定。**已改为按 `parent_id` 推导**，并去掉列上的 `prop="level"`（后端没有这个键，写着只会误导下一个读代码的人）<br>· ✅ 我的固废读 `categoryName` —— 后端此前返回的是**实体**、不含分类名。**已改为返回 `WasteDetailVO`**：把 `getDetail` 里已有的"实体→VO + 补分类名/企业信息"抽成 `toDetailVO` 供两处共用（避免"详情有分类名、列表没有"再次分叉）<br>· ✅ **处置订单（处置端 `MyOrders.vue`）与订单管理（产生端 `OrderManage.vue`）** —— 两页都读 `quantity` / `price`，而 `DisposalOrderVO` 提供的是 `agreedQuantity` / `quotedPrice`，**「处置量」「报价」两列在两个端都是空的**（用户截图反馈）。<br>&nbsp;&nbsp;另外 `MyOrders.vue` 的「当前进度」列读 `currentProgress` / `progressPercent` —— **这两个字段后端根本不存在**：`updateProgress` 改的就是订单 `status`，没有独立的进度字段。故该列恒为 0% + 「--」。现改为**由 `status` 推导**（映射见 `statusPercent`，并在代码里明确注明"这是阶段换算、不是真实进度"）<br>**⚠️ 为什么前两批漏掉了这两页**：`listFieldContract` 的 `CASES` 是我**手工挑的 4 个页面**，这两页不在其中 —— 说明"逐个登记"这种方法本身会漏。已补上一条**元保险用例**：测试会枚举 `src/` 下所有含 `<el-table-column prop=...>` 的页面，凡是没在 `CASES` 或 `EXEMPT` 里登记的<b>一律失败</b>；`EXEMPT` 必须写明"为什么无法与 Java 字段比对"（当前仅 1 项：企业审核列表来自 UNION 查询的 `Map`，列名是 SQL 别名）。这样新增页面时不可能再悄悄漏检<br>**D. 排查后确认没问题的**：登录/注册、AI 对话（`question/sessionId`）、知识库创建、文件上传（两侧都是 `file`）、订单确认/完成/取消/进度（多传的 `userId`/`producerId` 是被有意忽略的 —— 身份取自 JWT）、固废市场筛选（`page/size` 其实就在 `MarketQueryDTO` 里）、以及本轮已修的企业信息三处<br>**根因**：Spring 对请求体中的**未知字段静默忽略**、对**缺失的必填字段才报错** —— 所以"拼错字段名"只有两种表现：（有 `@NotNull`/`@NotBlank` 时）"明明填了却说为空"，（无校验时）"填了但永远存不上 / 永远显示空"。两种都不产生任何日志。<br>**已落地的防复发措施**：两个契约测试，都**从 Java 源码解析字段名**而不是在前端再抄一份 ——
① `formDtoContract.test.js`（**发出去的** payload）：覆盖企业信息（产生/处置）、提交处置方案、我的固废编辑、再生产品；
② `listFieldContract.test.js`（**读回来的**字段）：覆盖 **10 个含数据表格的页面**，从 VO/实体源码解析字段名（含父类），断言页面 `prop=` 与 `xxx.field` 访问的键都在其中；`allowExtra` 只用于登记**已知待决策**的缺口（现已全部清空），并有断言要求每一项都能在账本里找到；**另有一条元保险用例**要求所有含 `<el-table-column prop=...>` 的页面都被登记，防止再次漏检。
两者的文件头都写明**"新增表单/列表必须照最后一节补一个用例"** |

### P1 —— 数据正确性 / 安全

| # | 问题 | 证据 |
| --- | --- | --- |
| 2 | 固废市场的**数量区间筛选完全未生效** | `grep minQuantity\|maxQuantity` 全项目仅命中 DTO 字段声明与两行注释，无任何过滤逻辑 |
| 3 | ✅ **已修复** —— AI 回答的**引用来源恒为空** | **症状**：完整 RAG 对话返回 200、回答正确引用了知识库内容，但 `sources` 恒为空数组 —— 说明**检索本身成功、只是提取时读错了层级**。<br>**根因**：`ChatServiceImpl#extractSources` 遍历每个 `Generation` 自身的 metadata 去取 `QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS`（值为 `"qa_retrieved_documents"`），而 advisor 实际写在**响应级** metadata 里。源码依据（spring-ai-advisors-vector-store 1.1.6，`QuestionAnswerAdvisor#after` 第 146 行）：`chatResponseBuilder.metadata(RETRIEVED_DOCUMENTS, chatClientResponse.context().get(RETRIEVED_DOCUMENTS))`；而 `ChatResponse.Builder#metadata(String,Object)` 最终写入 `AbstractResponseMetadata#map`。Generation 级与响应级是**两个不同的容器**，因此永远取不到。<br>**修复**：改为 `response.getMetadata().get(RETRIEVED_DOCUMENTS)`；`distance → 1 - distance` 的换算与 100 字截断逻辑均不变。<br>**验证（含反事实）**：新增 `ChatServiceImplSourceExtractionTest` —— 组装**真实** `ChatClient` + **真实** `QuestionAnswerAdvisor`，只对 `VectorStore` / `ChatModel` 打桩（完全离线、零费用）。这样"检索结果写进哪一层元数据"完全由框架代码决定，测试锁定的是**框架的真实行为**而非作者的理解。修复后 **5/5 通过**；把提取逻辑临时改回旧的 Generation 级读法后 **4/5 失败**（3 个断言失败 + 1 个 `IndexOutOfBoundsException`），确认该测试确实能捕获本缺陷。<br>**教训**：原有的 `ChatServiceImplTest` 用 Mockito 伪造整个 `ChatResponse`，mock 出来的响应里根本没有真实元数据，所以这类缺陷**只有真实链路测试才暴露得出来**。此外，本缺陷"回答内容是对的、也不抛异常"，属于**静默降级**，只能靠断言值来发现，不能靠"看起来能用"判断。 |
| 4 | ✅ **已修复** —— 审核处置企业会**误审同 id 的产生企业**（原记为 P1，复核后上调为 P0） | **修复前**：`AdminEnterpriseController.approve/reject` 先查产生企业表、命中即 return，**接口签名里根本没有 `type` 参数**；而前端 `EnterpriseAudit.vue` 拿到的是合并列表行（**含 `type` 与 `id` 两个字段**），却只调用了 `approveEnterprise(row.id)`，把 `type` 丢掉了（`web/src/api/admin.js` 拼的是 `/admin/enterprise/${id}/approve`）。<br>**实测证据**：`t_producer_enterprise` 有 id `1..7`，`t_disposer_enterprise` 有 id `1..6`，**6/6 处置企业全部与产生企业 id 冲突**（SQL：`SELECT COUNT(*) FROM t_disposer_enterprise d WHERE d.deleted=0 AND EXISTS (SELECT 1 FROM t_producer_enterprise p WHERE p.id=d.id AND p.deleted=0)` → 6）。<br>**后果**：管理员在列表里对**处置企业**点「通过」，系统实际把**同 id 的产生企业**置为已通过 —— 一个从未被审核过的产生企业被非法标记为审核通过，而目标处置企业仍停在待审。属于**审错对象**的数据完整性问题。<br>**修复**：①审核路径改为 `PUT /api/admin/enterprise/{type}/{id}/approve|reject`，类型成为路径的一部分，**结构上无法省略**；旧的两段式路径不再映射。②审核逻辑下沉到 `ProducerEnterpriseService#auditEnterprise` / `DisposerEnterpriseService#auditEnterprise`，各自只访问自己那张表，**不再有"先查产生企业"的隐式优先级**。③`type` 只接受 PRODUCER/DISPOSER（大小写与首尾空格归一化），其它取值抛 400，**刻意不做兜底猜测**。④前端 `admin.js` / `EnterpriseAudit.vue` 把 `row.type` 一并传出。<br>**同时修复的相邻缺陷（缓存失效）**：审核原先直接走 mapper 写库、**绕过 Service 层缓存**；`@CacheEvict` 只清 `disposer:userId:` 一个维度，公开详情的 `disposer:id:` 从无清除点，且项目内无任何 `spring.cache.*` 配置（全局 grep 0 命中）。**已实测确认该缓存区域永不过期**：调用企业端 `/api/disposer/enterprise/info` 写入 `enterprise::disposer:userId:52` 后，`PTTL` 返回 **-1（永不过期）** —— 也就是说修复前管理员审核通过后，企业端会**永远**读到旧的"待审核"。现在 `auditEnterprise` 在写库后**编程式清除两个维度**（`userId` 只能从查出的实体上取，无法用 `@CacheEvict` 的 SpEL 表达），并刻意不加事务，让清缓存落在提交之后。<br>**验证一（单元/接口，含反事实）**：后端新增/改造 15 个用例 —— id 冲突回归（审核 `DISPOSER/3` 时**产生企业服务一次都不能被调用**）、两个维度的缓存键都被清除、企业不存在时不写库不清缓存、`userId` 为空不生成 `"null"` 键、缓存区域缺失时降级不抛异常、非法类型 400、旧路径不再进入审核逻辑。把控制器临时改回"按 id 盲探"后 **4/5 核心用例失败**（`shouldApproveDisposer`、`shouldNeverTouchProducerWhenAuditingCollidingDisposerId`、`shouldRejectDisposer`、`shouldRejectUnknownType`）；值得注意的是 `shouldApproveProducer` **仍然通过** —— 正因如此该缺陷此前一直没被发现。前端新增 `admin.test.js`（URL 必须含 type）与 `EnterpriseAudit.test.js`（**组件级**：id 冲突两行并存时各自点「通过」必须带各自的 type），确保"前端丢字段"这一环也被锁死。<br>**验证二（真实环境端到端，2026-09-23）**：构建 fat jar 启动应用（14.8s 启动成功，同时证明了新增 `CacheManager` 依赖的装配可用 —— 注意 `SolidWasteApplicationTest` **并不加载 Spring 上下文**，所以这一步是必要的）。<br>· <b>误审回归</b>：把 `t_producer_enterprise` 与 `t_disposer_enterprise` 的 id=3 都置为待审(0)，调 `PUT /api/admin/enterprise/DISPOSER/3/approve` → 结果 **产生企业仍为 0、处置企业变为 1**（修复前该调用会把产生企业置为 1）。<br>· <b>缓存与可见性</b>：新建临时处置企业(id=17，userId=52) → 企业端 `/info` 读到 0（缓存键存在、PTTL=-1）→ 管理员审核通过 → **两个维度的缓存键均被清除** → 企业端 `/info` 立刻读到 **1**。<br>· <b>防御性</b>：非法类型返回 `code=400`"企业类型不合法"；旧路径返回 **HTTP 404**。临时账号/企业数据与临时脚本均已删除，被临时改动的 id=3 审核状态已还原。<br>**遗留**：`reason`（驳回原因）仍未落库，属于独立问题，见下方 P2 条目。 |
| 5 | 公开接口**未脱敏返回企业联系电话** | `PublicEnterpriseController` 的 `/{type}/{id}` 与 `WasteController#publicDetail` 均返回 `contactPhone` |
| 6 | 已下架固废仍可**通过 URL 枚举查看详情** | `publicDetail` 无鉴权且不校验 `status` |
| 7 | 登录限流可被**大小写变换绕过** | 限流按用户名字符串精确计数，而数据库排序规则不区分大小写（`Admin` / `admin` 各记一份） |
| 21 | ✅ **已修复** —— 产生企业工作台把**平台总量**当成了"我的"数据 | **症状**：一个从未发布过固废的新企业，工作台显示「我的固废 11 条」「处置企业 6 家」，点进「我的固废」列表却是空的。<br>**根因**：`producer/Dashboard.vue` 调用的是 `@/api/public` 的 `getOverview()` —— 即 `GET /api/public/statistics/overview`，**匿名公开接口**，官网首页用的是同一个。它返回的 `totalWastePublished` 是 `t_waste_info` 的**全表计数**（`OverviewVO` 注释自己写明"包含已下架(0)等所有状态"），`totalDisposers` 是 `t_disposer_enterprise` 的全表计数。工作台直接把它们当成"我的固废""处置企业"。<br>**实测证据**：当前账号 `qiyejia`（user 53 → 产生企业 id=18）名下固废 **0 条**，而全表 11 条全部属于 7 家种子企业（3+2+2+1+1+1+1=11）；处置企业全表 6 家。即"我的固废 11 条"实际是**别家企业的**。<br>**为什么长期没被发现**：种子库正好有 11 条固废、6 家处置企业，数字看着合理；换成一个没有任何固废的新账号立刻暴露。<br>**修复**：新增**按企业口径**的接口与 DTO —— `ProducerOverviewVO` + `StatisticsService#getProducerOverview` + `ProducerStatisticsController`（`GET /api/producer/statistics/overview`，需 PRODUCER 身份）。企业ID 由 JWT 推导（`CurrentUserUtil` → 企业服务换算），**不接受客户端传参**。<br>**注意（架构约定）**：新接口<b>没有</b>加进 `StatisticsController` —— 该类的注释明确写了"这四个接口在白名单里、拿不到当前登录用户，切勿在此类中新增依赖登录态的接口，应另建受保护路径"，本修复遵循了该约定，并在原类注释里补了指向。<br>**口径（两处刻意选择）**：「我的固废」= 本企业且 `status != 0`（与「我的固废」列表页同一过滤条件，否则会出现"卡片 11 条、点进去 0 条"）；「合作处置企业」= 本企业订单中 `disposer_id` 去重、**排除已取消订单**（取消意味着并未真正合作）。前端标签同步改为「**合作**处置企业」，避免被读成平台总量。<br>**验证（含反事实）**：新增 10 个用例（服务 4 + 控制器 3 + 前端 6，含改前的反事实）。把 `Dashboard.vue` 临时还原为 HEAD 的旧实现后，前端 **5/6 失败**，失败输出里直接复现了截图现象：`11条我的固废 … 6家处置企业`。<br>**真实环境端到端**（临时实例跑在 8081）：造一个临时企业，塞入 3 条固废（status 1 / 3 / 0 已下架）与 3 条订单（处置企业 1、2，以及一条已取消指向处置企业 3）→ 接口返回 `myWasteCount=2`（已下架不计入）、`partnerDisposers=2`（已取消不计入、同一企业去重）；同一时刻平台接口返回 `totalWastePublished=14`（11 条种子 + 我的 3 条临时数据），**两个口径确实互不相同**；匿名访问新接口返回 **401「请先登录」**；带 `?producerId=1` 伪造也仍按登录身份返回 2。临时数据与脚本已删除，库回到 11 固废 / 25 订单 / 6 处置企业。<br>**遗留**：工作台的「进行中订单」「已完成订单」两张卡在后端**尚无对应口径的指标**，前端保持写死的 `'--'`（填 0 会被误读成"真的没有订单"）。 |

### P2 —— 健壮性与一致性

| # | 问题 |
| --- | --- |
| 8 | `WasteServiceImpl.update/offline` 只校验归属不校验状态，已被接单（status=2/3）的固废仍可修改或下架 |
| 9 | `RedisRateLimiter` 的 INCR 与 EXPIRE 非原子，两步之间失败会留下**永不过期**的 key |
| 10 | `RegionEnum.getProvinceByCity` 双向模糊匹配依赖枚举声明顺序；传入 null 会 NPE |
| 11 | `KnowledgeServiceImpl.uploadDocument` 的失败分支形同虚设（只捕获 `IOException`，且 `@Transactional` 会把「失败」状态一并回滚） |
| 12 | `JacksonConfig` 用 `builder.modules(...)` 会**整体替换**模块列表并关闭自动探测，静默丢弃 Boot 注入的 `ParameterNamesModule`（新增 record / 不可变 DTO 时会反序列化失败） |
| 13 | `CorsConfig` 的 `CorsFilter` 无 `@Order`，而 Security 过滤器链 order = -100 更早执行；跨域预检请求存在被 401 拦截的风险（**未实测**） |
| 14 | `/api/auth/current` 在 token 无效或缺失时返回 **500 而非 401**（该路径整体在白名单内，走不到安全框架的认证失败处理） |
| 15 | `RegisterDTO.enterpriseName` 从未被使用，注册不创建企业记录，返回的 `enterpriseId` 恒为 null |
| 16 | `WasteQueryDTO.producerId` / `region` 为死字段，服务层完全不读取 |
| 17 | 两个实体类的原有注释把父类字段误写为 `isDeleted`（实际是 `deleted`）；注释补全时按事实描述，但未改写原句 |
| 18 | **驳回原因被静默丢弃**：`AdminEnterpriseController#reject` 接收 `reason` 参数，但既不落库也不写日志，接口语义与实际行为不一致；前端若展示"驳回原因"将永远取不到（本可作为独立小项修复：加列 + Flyway 迁移，或至少写入审计日志） |
| 19 | **企业类型的取值风格不统一**：`PublicEnterpriseController#getEnterprise` 的路径变量要求<b>小写</b> `producer`/`disposer` 且大小写敏感（传 `DISPOSER` 会落到"不支持的企业类型"分支报错），而 `AdminEnterpriseController` 的审核路径用<b>大写</b> `PRODUCER`/`DISPOSER`（已做大小写归一化，两种都能收）；`EnterpriseAdminMapper` 的 UNION 别名、前端 `row.type` 也都是大写。同一个概念在三处出现两种拼写，容易踩坑。另：`PublicEnterpriseController` 直接调 Mapper 查询，<b>绕过了 Service 层的 `disposer:id:` 缓存</b>，导致该缓存维度实际只由 `DisposerController#getById` 写入（公开详情页完全没有享受到缓存） |
| 24 | ✅ **已修复** —— 侧边栏**子页面不高亮任何栏目**，且"当前栏目"几乎看不出来 | 两个问题叠加：① 侧边栏高亮用的是 `activeMenu = route.path` 精确匹配菜单 `index`，而 `/disposer/plan/:wasteId`（提交处置方案）与 `/disposer/route/:orderId`（运输路线）**不在菜单里**，于是这两个页面上**一个栏目都不高亮**，用户看不出自己处在哪；② 高亮样式只有 `rgba(255,255,255,0.08)` + 3px 左边框，在深绿侧边栏（`--sidebar-bg: #0D3320`）上几乎不可见。<br>**修复**：① 增加"子页面 → 父栏目"的映射（提交方案归「处置方案」、运输路线归「处置订单」；前缀带结尾斜杠，`/disposer/plans` 不会被 `/disposer/plan/` 误匹配）；② 高亮改为**实心主色块 + 白色加粗文字**，并同时覆盖 `:hover` / `:focus` —— 否则鼠标移到当前项上背景会被 hover 顶掉，看起来像"选中丢失"。产生企业端与管理端布局同步改成同一样式，保持一致。 |

| 26 | ✅ **已修复** —— `el-tag` 的 `type` 传空字符串，触发 Element Plus 校验警告 | Element Plus 2.4+ 起 `el-tag` 的 `type` 只接受 primary/success/info/warning/danger，传 `''` 会打 `[Vue warn] Invalid prop: validation failed for prop "type"`。全项目共 **5 处**用 `''` 表示"默认配色"：`EnterpriseDetail.vue`、`admin/CategoryManage.vue`、`admin/EnterpriseAudit.vue` 的 `? '' :` 三元，以及 `disposer/MyOrders.vue`、`producer/OrderManage.vue` 里 `statusTag()` 的 `map = { 3: '', 4: '' }`（**状态 3/4 即"运输中/处置中"，每次渲染都刷警告**）。<br>**修复**：一律改为显式的 `'primary'`，渲染效果不变但不再有警告；前端测试跑完后已无任何 `[Vue warn]`。<br>**发现途径**：为审核修复新增的组件测试在 stderr 里暴露了第一条，随后按 `: ''` 与 `statusTag` 两个线索全量扫出其余 4 处。<br>**注意**：`CategoryManage.vue` 那处虽然改对了，但**看不出效果** —— 因为它绑定的是 `row.level`，而该字段后端根本没有（见 #25 的 C 类），标签永远走默认分支。 |

| 27 | **种子数据的订单大面积引用了不存在的固废，且全库没有任何外键约束** | 排查「我的数据为什么少了一条」时顺带发现：**25 条订单里有 14 条的 `waste_id` 在 `t_waste_info` 中不存在**（种子订单引用了 waste_id 1..26，而固废表只有 id 1..22）。<br>**根因**：`information_schema` 查询显示全库**外键约束数为 0** —— 引用完整性完全靠应用层自觉，种子脚本本身也没保证引用有效。<br>**影响**：`DisposalOrderVO.wasteName` 由服务层按 waste_id 反查填充，查不到就留空 —— 这 14 条订单在列表/详情里的「固废名称」是**空白**的，容易被当成前端 bug。<br>**建议**：① 补外键或至少给种子数据做一次引用自检；② 短期内可在订单查询里对缺失固废做显式兜底文案（如"固废已删除"），而不是留空。**未修** —— 涉及是否引入外键的架构决策 |

| 28 | ✅ **已修复** —— 「方案备注」读的是**评价备注**字段（第 6 次字段错配，也是唯一一次「字段名合法、语义错位」） | **症状**：处置方案详情弹窗里「备注」恒显示 `--`，即使提交方案时填了备注。<br>**根因比前几次隐蔽**：`MyPlans.vue` 的「备注」读 `currentPlan.remark`，而 `DisposalOrder` **确实有** `remark` 字段 —— 于是 `listFieldContract` 那条「页面读的字段 ⊆ 后端有的字段」必然通过，**这类缺陷它天然查不出来**。真正的问题是语义：`remark` 是**订单评价备注**，由产生企业「确认完成并评价」时写入（`completeOrder` 里 `order.setRemark(...)`，**整列覆盖**）；方案备注是 V3 新增的独立列 `plan_remark` → `planRemark`。<br>**后果比空白更糟**：订单一旦被评价，`remark` 就有值，这个弹窗会把**对方的评价内容**当成「方案备注」显示出来。<br>**同批修掉的"只写不读"**：`submitPlan` 写入的 `estimatedDays`（预计周期，前端**必填**）与 `targetProduct`（再生产品描述）在**两个**方案详情页都从未渲染 —— 处置企业填了，产生企业看不到。<br>**修复**：`MyPlans.vue`（处置端）与 `OrderManage.vue`（产生端）的详情弹窗统一为：方案备注 → `planRemark`；补「预计周期(天)」「再生产品描述」；评价备注单独一行、标签写「产生企业评价 / 我的评价」且仅在非空时显示 —— 让两个概念的区别在界面上直接可见。<br>**验证（含两条反事实）**：`listFieldContract.test.js` 新增从**写入侧**兜底的 `writeFieldsAreVisible` 契约 —— 由 `DisposalServiceImpl#submitPlan` 源码解析出所有 `order.setXxx(...)`（只截该方法，否则会把 `completeOrder` 的 `setRemark` 也算进来），断言这些字段必须在两个方案详情页出现；确实不展示的（`orderNo` / `wasteId` / `producerId` / `disposerId` 四个内部字段）逐条写明原因。<br>· 反事实①：把 `planRemark` 改回 `remark` → 精确报 `MyPlans.vue 没有展示……：planRemark`，而**旧规则的 16 个用例全部通过** —— 正好证明这类缺陷旧规则查不出来。<br>· 反事实②：删掉「预计周期」那一行 → 精确报 `estimatedDays`。<br>前端 **11 文件 / 119 用例全绿**（原 115 + 新增 4）。 |

| 29 | ⬜ **部分修复（待决策）** —— 「运输路线」页**一半的指标是空白**（读的字段后端从未返回） | **发现途径**：排查第 28 条时顺手核对了相邻的「方案/订单」链路页面。<br>**证据**：`TransportRoute.vue` 读 `routeData.*`，而 `routeData` 就是 `GET /api/disposer/route/order/{orderId}` 的返回值 `RouteResultVO`，该类**只有 5 个字段**：`distanceKm` / `estimatedHours` / `estimatedCost` / `routeDetail` / `fromCache`。页面读的却是：<br>· ❌ `distance` → VO 里叫 `distanceKm`（「总距离」恒空白，只剩"公里"两个字）<br>· ❌ `duration` → VO 里叫 `estimatedHours`（「预计耗时」同上）<br>· ✅ `estimatedCost`（唯一对得上的）<br>· ❌ `carbonEmission`（碳排放）—— **后端全项目没有这个概念**，卡片恒显示 `--`<br>· ❌ `startAddress` / `endAddress` / `startLng` / `startLat` / `endLng` / `endLat` —— 「起终点信息」6 行**全部** `--`<br>· ❌ `nodes`（含 `node.address` / `node.description` / `node.distanceFromStart`）—— 「路线节点」卡片因 `v-if` 恒假而**永不渲染**<br>**根因**：起终点地址与坐标在计算时**确实存在**（`RouteServiceImpl#calculateRouteByOrder` 把它们塞进了 `RouteQueryDTO`），但**没有回填进返回的 VO**；而节点/碳排放从未实现过。`RouteResultVO` 的类注释还特别警告「字段结构必须保持稳定：随意改名或删字段会导致存量缓存反序列化后丢值」—— 即这个 VO 同时是 Redis 缓存值的载体。<br>**已修**：`distance → distanceKm`、`duration → estimatedHours`（这两处是纯改名，值本来就有），并同步修掉 catch 分支里兜底对象的键名（原先也是 `distance`/`duration`，失败时同样渲染成空白）。<br>**待决策（二选一）**：① 后端给 VO 补 `originAddr/destAddr/originLng/originLat/destLng/destLat`（约 10 行，从 `query` 回填，属**新增**字段、对存量缓存 JSON 向后兼容），「起终点信息」即可用；② 若不做，则应把「起终点信息」「路线节点」「碳排放」三块从界面上**撤掉** —— 现在它们只会永远显示 `--`，等于对用户撒谎。<br>**未做**：`nodes`（路线节点）与 `carbonEmission`（碳排放）后端完全没有数据来源，属功能缺口而非字段错配。<br>**顺带记录**：`el-timeline-item` 的 `:type` 在非首非尾节点会传空字符串 `''`，与第 26 条 `el-tag` 是同一类校验警告隐患 —— 目前因 `nodes` 恒为空而未触发，若后端补上节点数据就会开始刷警告。 |

| 30 | ✅ **已修复** —— 「运输路线」页对**自建数据**必然 500（坐标恒为空），前端还把它伪装成"正常的空页面" | **症状**（用户截图）：整页指标全是 `--`，顶部一条「服务器内部错误，请联系管理员」。<br>**实测定位**（库 + 代码）：当前登录的处置企业 `id=19 北京处理集团` 与其固废 `id=22 钢渣` 的 `longitude`/`latitude` **全是 NULL**；`calculateRouteByOrder` 在坐标为空时<b>不报错</b>，把 null 一路带到 `GeoUtil.calculateDistance` 才抛 NPE → 被兜底处理器包装成 500「服务器内部错误」。<br>**为什么是必然**：`grep longitude|latitude` 在 `solid-waste-web/src` 下**零命中** —— 全项目**没有任何录入经纬度的输入框**，企业信息表只填「所在城市」，发布固废只填「存放地址」。因此**凡是通过界面自助注册的企业与其发布的固废都没有坐标**，该功能只对种子数据有效。<br>**修复（三个层次）**：<br>① **按城市带出坐标**（用户选定的方案）：新增 `CityGeoEnum`（京津冀 13 个城市的中心点 + 省份简称），在<b>企业保存</b>（产生/处置，新增与修改）与<b>固废保存</b>（发布/修改）时补齐默认值。固废的取值口径取自种子数据本身 —— 实测「首钢集团 116.2157/39.9100」与其固废「转炉钢渣 116.2157/39.9100、粉煤灰 116.2100/39.9050」同城且仅有数百米偏移，因此固废优先继承<b>产生企业</b>的坐标，企业也没有时才退到城市中心点。<br>② **老数据降级链**（读取时）：坐标推导是本次才补进保存流程的，历史行仍为 NULL，所以 `calculateRouteByOrder` 增加了三级降级 —— 固废坐标 → 产生企业坐标 → 城市中心点（处置端同理）。这样用户不必为了算一次路线回去重存资料。<br>③ **错误与前端**：坐标缺失时抛 `BusinessException`(400/404) 并说明缺什么；`Promise.all` → `Promise.allSettled`，路线失败不再牵连已成功的订单详情；失败时用 `el-alert` 显示后端给的原因，不再构造"全是 `--`"的假对象。顺带修掉渲染期崩溃：失败分支下 `routeData` 为 null，`routeData.startAddress` 会抛 TypeError 打掉整张卡（已改 `routeData?.`）。<br>**⚠️ 已知局限（必须知道）**：城市坐标是**一个点**，同城两端会解析到同一坐标 → **距离 0 公里**。订单 38 恰好是北京→北京。页面对 0 公里给出提示文案，测试里也把这个行为固定住了（`shouldFallbackToCityCentroidAndYieldZeroForSameCity`）—— 想要有意义的同城里程必须提供更精确的坐标（表单手填 / 地图选点 / 区级坐标表）。<br>**验证（含反事实）**：后端新增 `CityGeoEnumTest`（13 用例：三级解析 + 数据自检，含"坐标必须落在京津冀范围内"防经纬度抄反）、企业服务 8 个、固废服务 5 个、路线服务 2 个降级用例；前端新增 7 个组件用例。反事实①：坐标校验改为不抛 → 路线用例以 `NullPointerException` 失败；反事实②：`onMounted` 改回 `Promise.all` + 假对象 → 组件用例失败 4 个，输出直接复现截图 `总距离-- 公里预计耗时-- 小…`。<br>**真实环境端到端**（临时实例跑在 8081，用户实测报 500 的那个订单 38）：`GET /api/disposer/route/order/38` → **HTTP 200 + `distanceKm:0.0`**，服务端日志逐行印证了降级链：`固废 22 与其产生企业均无坐标，起点按城市中心点估算: 北京市` / `处置企业 19 无坐标，终点按城市中心点估算: 北京市` / 缓存键 `route:116.4074:39.9042:116.4074:39.9042`。订单 38 的 `estimated_distance`/`estimated_cost`/`transport_route` 由 NULL 变为 `0.00 / 0.00 / {…}`（这正是页面点「运输路线」时会发生的事），`t_transport_route` 新增 1 条计算流水。**副作用已如实告知用户**：那三个字段被填成了 0，是"坐标精度不足"的真实结果，不是被算坏。 |
| 31 | ✅ **已修复** —— 界面注册的企业 `province` 恒为 NULL，导致「地区分布」少算 | **证据**：`grep province` 在 `solid-waste-web/src/views` 下只命中「企业详情」的展示与测试夹具，**两个企业信息表单都没有 province 字段** —— 表单单只有「所在城市」(`city`)，而库表与 DTO 都有 `province`。实测：`t_disposer_enterprise.id=19` 的 `city='北京市'`、`province=NULL`；自建的产生企业 `id=18` 同样为 NULL。<br>**影响**：`StatisticsServiceImpl#getRegionStats` 用 `province` 与硬编码的 {@code {"北京","天津","河北"}} **等值匹配**（第 233/238 行），`province` 为 NULL 的企业在「地区分布」里一条都不计入。<br>**修复**：在补坐标的同一次推导里，按城市反查省份并**无条件写回**（该字段前端根本没有输入框，调用方传入的值不可信）。顺带解决一个隐藏口径问题：省份必须以<b>简称</b>入库，传入 "北京市" 这种带后缀的值会被统计静默漏算 —— 现在一律归一化成 "北京"。<br>**注意**：`RegionEnum` 里北京/天津的"下辖城市"其实是<b>区名</b>（东城区…），库里 `city` 存的却是"北京市"，两者不能直接互查；`CityGeoEnum.resolve` 因此做了三级匹配（完整名 → 去掉"市"后缀 → 交给 `RegionEnum` 回退到所属直辖市），区名也能兜住。 |
| 32 | ⬜ **未修（同 30 的已知局限）** —— 同城运输里程算出来是 0 公里 | 城市中心点只有一个，同城两端解析到同一坐标 → 距离 0。这不是 bug 而是"城市级精度"的固有结果。<br>**⚠️ 后续更正**：用户指出这不是"局限"而是**方法错误** —— 任何"按行政区推一个点"的方案，只要两端共享该行政区就必然算出 0（省/市/区/街道都一样），而系统压根没有可靠的坐标来源。因此第 33 条改用**申报里程**绕开这条路；本条的"可选做法"只在需要**系统自动算**里程时才有意义。<br>**可选做法**（都不解决"两端地址相同"的情形）：① 表单增加**可选的**经纬度输入（可精确到门牌，后端已支持 DTO 传值且**不会**被城市值覆盖）；② 接地图选点；③ 补一份**区级**坐标表 —— 实测两张企业表都已有 {@code district} 列（`t_producer_enterprise.district` / `t_disposer_enterprise.district`，SELECT 语句里能看到），但前端从未写入，企业信息表也没有这个输入框。<br>**注意**：无论选哪种，都不要往 `CityGeoEnum` 里加随机偏移量制造"看起来合理"的假精度。 |
| 33 | ✅ **已修复** —— 里程改为**由处置企业申报**（V4）：把"同城必然 0"从根上绕开 | **决策过程**：第 30 条发现系统按坐标算距离对自建数据必然失败；改用"按城市兜底"后又暴露出结构性问题 —— **任何"按行政区推一个点"的方案，在两端共享该行政区时都必然算出 0**；而系统**没有可靠的坐标来源**（前端全项目没有录入经纬度的输入框）。所以不再让系统猜，改由**最清楚这条路线的人**提供信息：处置企业在提交方案时申报运输里程。<br>**实现**：V4 迁移新增 `t_disposal_order.declared_distance DECIMAL(10,2) NULL`；DTO / 实体 / 提交方案表单（前端必填、后端不强制，与 `estimatedDays` 同一处理）/ 两个方案详情页 / 运输路线页；`submitPlan` 显式 setter（该方法逐个赋值，漏一行就静默丢失）。<br>**为什么不复用 `estimated_distance`**：那一列是 `RouteServiceImpl` 按坐标写回的**系统直线估算**，来源、精度、可信度都不同；混用一列就会出现"这一行到底是算的还是人填的"无法区分 —— 与 `plan_remark` / `remark` 必须分开是同一条理由。<br>**页面表现（关键）**：运输路线页把「运输里程」放在第一位并标注「**处置企业申报**」，另设「系统估算距离 / 预计耗时 / 预估成本」三张卡并标注各自口径；**系统算不出来时这三张显示 `--` 而不是 0**，避免"申报 25 公里 / 预估成本 0 元"的自相矛盾；0 公里的提示文案直接引到申报值（"本次运输以申报的 25.5 公里为准"）。<br>**顺带**：撤掉了恒为 `--` 的「碳排放估算」卡（后端全项目没有这个概念，属第 29 条"补齐还是撤掉"二选一；本次按"不留假指标"处理，需要保留可以加回）。<br>**验证（含反事实）**：`DisposalServiceImplTest#shouldSubmitPlanSuccessfully` 增加三条断言（`estimatedDays` / `planRemark` / `declaredDistance` 都必须落到实体上，钉住"逐个 setter 赋值"这个已知陷阱）；`writeFieldsAreVisible` 契约**自动**强制两个方案详情页展示 `declaredDistance` —— **反事实：删掉 MyPlans.vue 那一行 → 精确报 `declaredDistance`**；前端 12 文件 127 用例通过。<br>**遗留**：历史订单 `declared_distance` 为 NULL，页面显示 `--`（不编造）。若将来要**系统自动算**的精确里程，仍需真实坐标（见第 32 条）。 |

| 34 | ✅ **已修复（P0）** —— 缓存里一条**旧版序列化的对象**让「企业信息」页**永久 500**，而数据完好无损 | **症状**（用户截图）：处置端「企业信息」页整页空白 + 弹「服务器内部错误，请联系管理员」。用户明确说"这块内容我记得是填过的"。<br>**结论**：数据确实在库里 —— 只是**读不出来**。<br>**现场证据**：服务端日志 `SerializationException: Cannot deserialize` → `InvalidClassException: …DisposerEnterprise; local class incompatible: stream classdesc serialVersionUID = 6524205041643599742, local class serialVersionUID = 7394063563297719478`；`redis-cli` 看到 7 个 `enterprise::disposer:userId:*` 键且 **PTTL 全为 -1（永不过期）**；取其中一个原始值，是 JDK 序列化字节（`\xac\xed`）且字段列表里**没有 `description`** —— 即"旧版实体写进去的"。<br>**三层根因（缺一层都不会这么惨）**：<br>① **实体没显式声明 `serialVersionUID`**：`DisposerEnterprise` 是唯一被 `@Cacheable` 的实体，而 Spring 的 RedisCache 默认用 **JDK 序列化**存对象。省略 UID 时 JVM 按"字段+方法结构"自动算 —— V3 给该实体加了 `description` 字段，UID 就变了，**Redis 里的历史缓存值全部反序列化失败**。<br>② **缓存区域没有 TTL**（当时全项目无任何 `spring.cache.*` 配置）：脏缓存**永不失效** → 页面**永久**打不开，必须人工删键。<br>③ **没有 `CacheErrorHandler`**：Spring 默认的 `SimpleCacheErrorHandler` 把缓存异常**原样抛给调用方** → 一次缓存读失败直接把整个请求打成 500。而缓存只是加速层、数据源永远是数据库，正确语义应是"当作未命中，继续查库"。<br>**最扎心的一点**：`BaseEntity` 早就声明了 `serialVersionUID = 1L`，注释里写着"固定为 1L"，`DisposerEnterprise` 的注释里还写着"BaseEntity 的 serialVersionUID 固定为 1L"—— **但 `serialVersionUID` 根本不会被子类继承**。一个"看着已经被保护了"的误解，换来一整页功能不可用。<br>**立即处置**：删掉该缓存区域全部 7 个键（缓存可从库重建，删除是安全的）→ 同一接口**立刻返回 200**，且数据俱全（企业名 / 信用代码 `999876543` / 电话 / 处置能力 2000 / 可处置类型 `["工业固废"]`，创建时间 2026-09-24 08:07:56）—— 证实"数据没丢，只是读不出来"。<br>**修复（三层防护）**：① `spring.cache.redis.time-to-live: 30m`（脏缓存最多存活 30 分钟，自愈）；② **11 个实体全部显式声明 `serialVersionUID = 1L`**（显式 UID 下增删字段对旧缓存是兼容的）；③ 新增 `CacheConfig`，用宽松的 `CacheErrorHandler` 把缓存故障降级为"慢一点"（读失败→按未命中继续查库，并**顺手删掉那条坏缓存**；写/清失败只记日志）。<br>**验证（含反事实）**：新增 `EntitySerialVersionUidTest` —— 扫源码强制每个实体声明 UID，**反事实：临时删掉 `WasteCategory` 的声明 → 精确报 `WasteCategory.java`**；新增 `CacheConfigTest` 3 个用例（读失败不抛且清除坏键、连清除都失败也不抛、写/清/失效同样不抛）。<br>**教训**：「看着已被保护」的注释比没有注释更危险；缓存层出问题必须**降级**而不是**放大**。 |

| 35 | ✅ **已修复** —— 「数据大屏」四个图表全是**写死的假数据**；「订单完成率」读的字段**后端不存在**（恒 0.0%） | **发现途径**：用户看着大屏问"数据大屏的数据不是真实的吧"。逐项核对源码后确认：<br>· **卡片**：前 3 张（产生企业 8 家 / 处置企业 7 家 / 固废 13 条）来自 `GET /public/statistics/overview`，**与库一致，是真的**；第 4 张「订单完成率」读 `res.data.completionRate`，而 `OverviewVO` **没有这个字段** → `undefined \|\| 0` → **恒显示 0.0%**（真实值 8/27 = 29.6%）。这是第 8 次同类"字段错配"，且**我的契约守卫没拦住**：那套守卫只枚举含 `<el-table-column>` / `<el-descriptions-item>` 的页面，而大屏两样都没有；读取又发生在脚本里的 `res.data.xxx`，不在扫描的 `row.` / `currentX.` 前缀里。<br>· **四个图表**：`cityData` / `categoryData` / `orderTrend`+`completeTrend` / `regionCompare` **全是文件里的常量数组**，`onMounted` 只调了 `getOverview()` 一个接口。真实数据其实很朴素：13 条固废分布在 4 个城市（北京 6 / 天津 4 / 石家庄 2 / 唐山 1）、3 个一级分类（工业固废 10 / 危险废物 2 / 建筑垃圾 1）、订单只有两个月（2026-06 共 25、2026-09 共 2）。<br>**修复（全部接真实数据）**：<br>① 后端把 `completionRate` 补进 `OverviewVO`（已完成 ÷ 全表计数 × 100，含已取消，与本模块 `recyclingRate` 的"全量做分母"风格一致；无订单时给 0.0 而不是 NaN）。<br>② 新增 2 个聚合接口：`GET /public/statistics/city`（`CityStatsVO`：固废按<b>产生企业所在城市</b>归属，口径与 `totalWastePublished` 一致，各城市之和恒等于总数；归属不上的进「未知」；数量降序 + 城市名升序保证顺序稳定）与 `GET /public/statistics/order-trend`（`OrderTrendVO`：连续自然月，无数据补 0；两个指标都按"事件发生月"归属，因此某月"完成 > 发布"是正常现象；`months` 夹到 1~24 防全表加载）。<br>③ 前端 `DataDashboard.vue` 重写为 `Promise.allSettled` 并发拉五个接口（一个挂了不牵连其它），**数据为空时显示「暂无数据」而不是回落成示例数字**；另用现成的 `category` / `region` 接口接上分类饼图与三地对比。<br>④ **顺手修掉同一类谎言的另一处**：门户首页 `Portal.vue` 的柱状图也写死为 `[128, 86, 242]`，已改为 `getRegionStats()` 真实数据 + 空状态。<br>**验证（含反事实）**：新增 `DataDashboard.test.js` 6 个用例（指标卡含完成率、城市图用接口的城市与数量、饼图过滤 0 值分类、趋势图月份与两条线、空数据只显示「暂无数据」且**不初始化任何图表**、单接口失败不牵连）；后端补充 `completionRate` 断言（含 0 单时不为 NaN）与 `getCityStats` 4 个 + `getOrderTrend` 4 个新用例。**反事实：把城市图换回写死的 13 城常量 → 2 个用例失败**（`expected [ '北京','天津','石家庄' ] to deeply equal [ '北京市','天津市','石家庄市','唐山市' ]`）。<br>**守卫补洞**：`listFieldContract` 新增一条元保险 —— **凡 import 了 echarts 的页面都必须登记字段契约**（大屏与门户首页现已登记），并放行 `categoryName`（该接口返回无类型 Map，账本此处记录在案；若将来改成强类型 VO 应删掉这条放行）。<br>前端 13 文件 136 用例、后端全量 BUILD SUCCESS。 |

### 已实测证伪的怀疑

| 怀疑 | 实测结果 |
| --- | --- |
| `BaseEntity.deleted` 无默认值会导致 `@TableLogic` 漏行 | **不成立** —— 10 张表的 `deleted` 列全部为 `DEFAULT 0` |
| `statistics` 的地区统计因硬编码简称而失效 | **不成立** —— 库中 `province` 实际存的就是简称（北京/天津/河北），简称匹配 13/13 |
| 未映射的 `/api/**` 路径会返回 500（因 `GlobalExceptionHandler` 未处理 `NoHandlerFoundException`） | **不成立** —— 该现象只在**独立 MockMvc**（`standaloneSetup`）下出现；真实运行的应用中 `PUT /api/admin/enterprise/3/approve`（旧的两段式路径）实测返回 **HTTP 404 + code=404 + "请求的接口或资源不存在"**，说明 `NoResourceFoundException` 已被正确映射。教训：**测试环境与真实环境的行为差异会伪造出"缺陷"**，凡涉及框架错误映射的结论都应以真实运行结果为准 |

---

## 手动验证的前提：后端进程必须是「改完代码之后」启动的（2026-09-26）

排查第 28 条时发现一个会让**全部人工验证失真**的环境问题，单独记下来：

- 本机 8080 上的后端进程 **PID 20804 启动于 2026-09-24 08:04:22**，而它之后才写出来的后端改动
  （`8682e69` 当天 18:55、`217d633` 当天 19:08）**它从来没见过**。该进程至今仍在运行。
- **证据链**：进程启动时间（`Get-Process`）→ 提交时间（`git log`）→ 数据库事实。
  处置方案订单 38（`SW202609241918169294`，提交于 09-24 **19:18**，即代码写完之后）的
  `estimated_days` 与 `plan_remark` **都是 NULL**；而「预计周期」在前端是**必填**项，
  同一时刻编译出的 `DisposalPlanDTO.class` 里也确实有这两个字段（`javap` 已验证）。
  请求体里的这两个字段被旧进程直接忽略（Jackson 对未知字段不报错）——
  这正是"字段错配"类缺陷的又一种表现：这次错的是**进程与代码**，不是前端与后端。
- **后果**：`8682e69` / `217d633` 涉及的后端行为在你界面上**尚未生效**，
  「我的固废」的分类名、V3 新增字段等都会继续表现为"改了没用"。
- **重启是安全的**：V3 迁移已经应用（`flyway_schema_history`：version=3、success=1，
  由 8081 上的验证实例写入），重启不会重复执行、也不会冲突。
- **教训**：「代码已提交」「测试已通过」都**不等于**「用户看到的行为已改变」。
  用 IDEA 直接起服务时，改完必须**重启**——热部署只对方法体有效，新增字段/方法不会生效。
  这与账本里「测试环境与真实环境的行为差异会伪造出缺陷」是同一类风险，只是方向相反：
  那次是"测试里错、真实环境对"，这次是"代码里对、运行中的进程还是旧的"。

---

## 复核记录：对有疑问条目的实测结论

整理本清单时对可疑条目做了实测，以下更正了**此前审计中的错误结论**，避免账本失真：

| 原结论 | 实测结果 |
| --- | --- |
| 缓存无 TTL | ❌ **错误**。`RouteServiceImpl.java:116-117` 写入时显式设置了 24 小时 TTL（`ROUTE_CACHE_TTL_HOURS, TimeUnit.HOURS`）。 |
| 未处理异常返回非统一格式 | ⚠️ **不准确**。`GlobalExceptionHandler` 有 `@ExceptionHandler(Exception.class)` 兜底并返回统一 `Result`；真正的问题是异常**分类**不精细，已改写为 P1-11。 |
| jar 不可执行 | ✅ **成立**。经 `MANIFEST` / `BOOT-INF` / `java -jar` 三重实测确认，根因与修复见 P1-9。 |
| 「配了 `permitAll` 就等于免认证」 | ❌ **错误**。`JwtAuthenticationFilter` 维护了独立白名单，会抢在授权判断前直接返回 401；两处必须一致（见 P1-6）。 |
| 「加了 processor / 注解就等于生效」 | ⚠️ 与 jar 那条同源：声明与生效之间隔着绑定规则，必须实测。 |

> 教训：`spring-boot-maven-plugin`「已声明」≠「已生效」；涉及构建产物必须实际执行 `mvn package` 并检查产物，不能凭 POM 推断。

---

# AI 板块专项修复（2026-09-30）

对 AI 板块做了一次完整审计后发现的问题，按 A–E 五项修复。**先记录修复前的实测现场**，
因为其中几项只有对着真实数据才看得出来。

## 一、修复前的实测现场（全部来自本机真实库，非推断）

| 观测项 | 事实 |
| --- | --- |
| `t_knowledge_document` | **9 篇文档、`chunk_count` 合计 13，且全部 `status=1`（已完成）** |
| Redis Stack 向量库 | `db0:keys=1`、`FT.INFO num_docs=1`、`num_records=18`（17 条已删除记录未回收） |
| 唯一存活的向量 | `{"kb_id":1,"filename":"kb_doc.txt","embedding":[...]}` |
| `t_ai_conversation` | **45 条对话，只有 4 条带 `sources`，且引用文件名全部是 `kb_doc.txt`** |
| 向量库持久化 | `appendonly=no`、`config_file` 为空、`dir=/data`、`uptime_in_seconds=53`、跑在 WSL2 里（Docker 服务当时是 Stopped） |
| 上传上限 | 全项目无 `spring.servlet.multipart.*` 配置 → 实际生效的是 Spring Boot 默认 **1MB**（从 `spring-boot-autoconfigure-3.5.16.jar` 的 `spring-configuration-metadata.json` 读出 `max-file-size=1MB` / `max-request-size=10MB`），而界面提示"不超过 20MB" |
| 模型名 | `application.yml` = `deepseek-flash`，`ChatServiceImpl` 硬编码 `deepseek-v4-flash`，45 条记录**全部**是后者；`ChatServiceImplTest` 还断言了这个旧值 |
| 检索阈值 | `SearchRequest` 未设 `similarityThreshold` → 取 Spring AI 默认的 `SIMILARITY_THRESHOLD_ACCEPT_ALL`（**0.0，全部接受**） |
| 知识库脏数据 | `kb 1` 与 `kb 2` **同名**；`doc 5/6`、`doc 8/9` 同名同内容；`kb 3` 名为 `Redis Stack Test KB`，文档是 `test_cn.txt`/`gangzha.txt` 等测试文件 |
| 前端渲染 | `AiChatWidget.vue` 用 `v-html="formatMsg(msg.content)"`，而 `formatMsg` **只把 `\n` 换成 `<br/>`、不做任何转义** |

> 三条数据的相互印证是本次审计最有力的证据：**"向量库只剩 1 条 `kb_doc.txt`"** 与
> **"45 次问答里只有 4 次带引用来源、且全部指向 `kb_doc.txt`"** 完全吻合 ——
> 说明其余 8 篇文档在界面上显示"已完成"，实际上从来检索不到，而且没有任何地方会提示这件事。

## 二、修复内容与验证

| 项 | 问题 | 修复 | 验证 |
| --- | --- | --- | --- |
| **A1** | 上传上限实际 1MB ≠ 提示 20MB，超限报 500「服务器内部错误」 | `application.yml` 显式配置 `servlet.multipart.max-file-size: 20MB` / `max-request-size: 25MB`；新增 `MaxUploadSizeExceededException` 处理器返回 **413**，提示中的上限取自异常本身（`getMaxUploadSize()`）而非写死文案；`server.tomcat.max-swallow-size: -1` 保证超限时 Tomcat 不中断连接、能把 413 送回客户端 | `GlobalExceptionHandlerTest` 新增 2 例：413 + 提示含真实上限；上限未知（-1）时不出现"0MB"这种误导文案 |
| **A2** | 向量库无可靠持久化，重启即丢数据（实测只剩 1 条） | `docker-compose.yml` 启用 `redis-stack` 服务：显式 `--appendonly yes --appendfsync everysec`、挂具名卷 `solid-waste-redis-stack-data`、加健康检查；并写明"16379 被 WSL 里的实例占用时须先停掉它" | ⚠️ **仅静态核对**：本机 Docker 服务处于 Stopped、且 16379 已被 WSL 里的实例占用，**未实机执行 `docker compose up`** |
| **A3** | 「数据库说成功、向量库其实没有」，且无任何对账或补救手段 | ① 上传/重建后**按 `doc_id` 回读验证**，查不到就记 `status=3`（向量未生效）并抛业务异常；② 新增 `POST /api/admin/knowledge-base/{kbId}/rebuild-vectors`，按文档重放"分段→写入→回读"，**无需重新上传文件**（全文已在 `content` 中），重建前先按 `doc_id+kb_id` 清旧向量以保证幂等；③ 上传流程**去掉 `@Transactional`**，让失败状态能真正落库（原来会被事务回滚，界面上看不到任何失败原因） | `KnowledgeServiceImplTest` 新增 8 例：回读查不到→状态 3、向量化链路异常→状态 3（而不是停在"处理中"）、重建逐篇重放、重建单篇失败不影响其他、无全文文档跳过、知识库不存在无副作用；`AiControllerTest` 新增 2 例覆盖新接口。**反事实**：去掉回读验证后 `shouldMarkVectorMissingWhenProbeReturnsEmpty` 失败 |
| **B** | 落库的模型名是硬编码旧名，与配置漂移（45 条记录全部失真） | `ChatServiceImpl` 注入 `ChatModel`，用 `getDefaultOptions().getModel()` 读取真实配置的模型名；取不到时记 `unknown`（**不伪装成某个具体模型**）；同步订正 `AiConversation.model` 的注释 | `ChatServiceImplTest` 改为断言"配置里那个模型名被原样落库"（测试值刻意取真实环境不可能出现的字符串），并新增"模型名缺失→unknown 且不影响回答返回"。**反事实**：改回硬编码后该用例失败 |
| **C1** | 模型输出经 `v-html` 渲染 = 持久化 XSS 通道（知识库文档可诱导模型复述 HTML，而组件是全站匿名可用的） | 模板改为 `{{ msg.content }}` 纯文本插值，换行交给 CSS `white-space: pre-wrap`；删除 `formatMsg`；顺带修掉 `useChatStore.js` 里那份未使用的重复实现并注明"第二份实现"风险 | 新增 `AiChatWidget.test.js`（5 例）：注入的 `<img onerror>` **不得产生 DOM 节点**、原文仍可见、换行保留、命中/未命中知识库的提示区分、本地兜底文案不得被标成"基于通用知识"。**反事实**：改回 `v-html` 后 `find('img')` 断言失败 |
| **C2** | 检索无相似度下限（默认"全部接受"），无关问题也会被塞 3 个片段，等于鼓励模型拿无关材料作答 | `topK` 与 `similarityThreshold` 改为配置项 `rag.top-k`（默认 3）/ `rag.similarity-threshold`（默认 0.5）；系统提示词增加"检索为空或内容无关时必须先声明知识库没有找到相关内容、不得编造条款/标准编号/数据" | 新增 `AiConfigTest`：不 mock `ChatClient`，走真实 advisor 链路拦截向量库收到的 `SearchRequest`，断言 `topK`/`similarityThreshold`/`query` 三项都来自配置（取值刻意用 4 / 0.42，避免与默认值巧合相等）。**反事实**：删掉 `.similarityThreshold(...)` 后该用例失败 |
| **D** | 服务端不校验上传文件类型；知识库存在同名库/重复文档/测试数据 | ① `KnowledgeServiceImpl` 新增扩展名白名单（pdf/doc/docx/txt）、非空校验、文件名清洗（剥离目录、截断到列宽、空值兜底）——大小上限交由 multipart 层统一拦截，避免同一个数字两处维护；② 前端 `KnowledgeManage.vue` 增加提交前的类型/大小校验 + 上传 loading + 状态码 3 的展示 + "重建向量"按钮；③ **数据清理**：逻辑删除同名库 `kb 2`、测试库 `kb 3` 及其文档、重复文档 `doc 6/9`；并把向量实际已丢失的 `doc 5/8` 状态改为 3 | 测试见 A3 的 `UploadValidation` 3 例（空文件、非法扩展名、带路径的文件名）；数据清理前已用 `mysqldump` 备份到 `db-backup/`（已加入 `.gitignore`），清理为**逻辑删除**（`deleted=1`）可回滚 |
| **E** | AI 只能答知识库，平台明明有 27 条订单、13 条固废、5 个统计接口却答不了"海淀区有多少工业固废" | 新增工具 SPI `AiTool`（空标记接口，AI 模块**不依赖任何业务模块**）+ `StatisticsTools`（放在 `solid-waste-server`，因为只有它同时依赖 ai 与 statistics），暴露 5 个**只读**工具：概览/区域/分类/城市/订单趋势；`AiConfig` 自动收集所有 `AiTool` Bean 并通过 `defaultTools(...)` 注册；系统提示词增加"平台经营数据必须调用工具查询、不得凭记忆估算" | 新增 `StatisticsToolsTest`（9 例）：6 例委托正确性（含 `months=null` 默认 12）、3 例注册契约 —— 用 `MethodToolCallbackProvider` 真实提取回调，把**工具名集合**与"每个工具都有非空描述"钉死（`@Tool` 被误删或改名不会报错，只会让 AI 静默少一个能力）。**设计边界**：只暴露平台级聚合数据、**刻意不暴露企业排名**，因为对话接口是匿名的，任何"我的/某企业"语义都会串号或泄露他人数据 |

## 三、本轮明确遗留 / 未验证

- **无法实机验证的部分（本机没有可用的 API Key）**：`QWEN_API_KEY` 与 `DEEPSEEK_API_KEY` 均未设置，
  因此"上传文档→解析→向量化→回读验证"、"重建向量"、"工具调用"、"AI 回答"这几条链路
  **只经过单元测试（全部打桩、零费用）**，没有跑过真实的端到端。配置真实密钥后建议按顺序实机验证：
  ① 上传一个小 txt → 状态应为 1 且分段数 > 0；② 点"重建向量" → 文档列表里 `doc 5/8` 的状态应从 3 变为 1；
  ③ 问"京津冀有多少工业固废" → 应触发 `getCategoryStats` 并给出真实数字。
- **`redis-stack` 服务未实机启动过**（见 A2），启用前必须先释放 16379。
- **知识库一致性只在"写入时"验证**：没有周期性对账任务，若向量在写入之后丢失（例如持久化卷被删），
  仍然只能靠人工发现。可考虑加一个定时校验（比对 `num_docs` 与 `chunk_count` 之和）。
- **未清理**：`kb 1` 中的 `doc 8`（`test_kb_redis.txt`）仍保留 —— 它是测试文件但不在"同名库/重复文档/测试库"的明确范围内，留给使用者决定。
- **AI 未做**：多轮记忆（"那它呢？"无法理解）、流式输出、LLM 调用无显式超时/重试/降级、token 用量未记录（成本不可观测）。
- **会话记录仍只写不读**：45 条 `t_ai_conversation` 没有任何查询入口，也没有清理策略。
- **工具调用的成本放大**：一次提问若触发工具，会产生多轮 LLM 请求；而限流按"请求数"计数，不按轮次计数。

---

# Embedding 迁回自动配置 + AI 板块 API 体检（2026-10-01）

## 一、结论先行：原来"必须手动建 Bean"的理由，有一半在 1.1.6 已不成立

| 组件 | 原做法 | 1.1.6 里的真实约束（源码依据） | 结论 |
| --- | --- | --- | --- |
| DeepSeek 对话模型 | 自动配置 | —— | 一直没问题，保持不动 |
| 通义千问向量模型 | 手动 `new OpenAiApi(...)` + `new OpenAiEmbeddingModel(...)`，且刻意不让客户端成为 Bean | `OpenAIAutoConfigurationUtil#resolveConnectionProperties` **第 38-41 行优先取 per-model 连接**（`modelProperties.getBaseUrl()/getApiKey()` 非空即用），断言文案亦写明 `spring.ai.openai.<modelType>.base-url` | **不必手动** → 本次迁回自动配置 |
| Redis 向量库 | 手动 `new JedisPooled(...)` + 手工 builder | 类上 `@ConditionalOnBean(JedisConnectionFactory.class)`（第 52 行，本项目用 Lettuce 永不匹配）+ `RedisVectorStoreProperties` 只有 `indexName`/`prefix`、**没有 metadata-fields** | **必须手动** → 保持不变 |

> 那段"不能把向量客户端注册成 Bean"的警告本身没错，但它只是**手动方案的纪律**：
> `OpenAiChatAutoConfiguration#openAiApi()` 带 `@ConditionalOnMissingBean`（第 66 行），
> 而 `openAiChatModel(OpenAiApi openAiApi, ...)` 是**按类型注入**（第 88 行），
> 容器里一旦有任意 `OpenAiApi` Bean，对话就会打到阿里云。
> 框架自己避开这个坑的方式是把 `OpenAiApi` 建成**方法内局部变量**
> （`OpenAiEmbeddingAutoConfiguration` 第 69 行）—— 也就是本项目手工做的事。
> 迁回自动配置后，这条隐性纪律随之消失。

## 二、API 体检（"是否真的都在用 1.1.6 的代码"）

| 检查项 | 方法 | 结果 |
| --- | --- | --- |
| 依赖版本 | `mvn dependency:tree -Dincludes=org.springframework.ai:*` | **全部 1.1.6**；`.m2` 里的 `spring-ai-*:1.0.0-M6` 是历史残留，**不在 classpath 上** |
| 过时 API | `mvn clean test-compile` 捕获 deprecation 警告 | AI 主代码 **0 处**；仅 common 测试 1 处 —— `HttpMessageNotReadableException(String)`（Spring 5.1 起废弃）→ 已换 `(String, HttpInputMessage)` |
| 死配置 | 逐个 jar 搜 `spring.ai.openai.embedding.enabled` | **只存在于 `spring-ai-spring-boot-autoconfigure-1.0.0-M6.jar`**，1.1.6 无此属性（生效开关是 `spring.ai.model.embedding`）→ 已删 |
| 项目自造键 | 与 `RedisVectorStoreProperties` 对照 | `index` 改为框架同名 `index-name`；`host`/`port` 确认框架没有这两个属性（它从 `JedisConnectionFactory` 取）→ 保留但注释标明是项目自定义键 |
| RAG API 是否最新 | BOM + classpath 检查 | `QuestionAnswerAdvisor` **未标记 `@Deprecated`**（可用，但不是最新推荐写法）；1.1.6 的 BOM 已管理 `spring-ai-rag`（模块化 RAG），本项目未引入 —— 见"可选后续" |

## 三、迁移内容

- `application.yml` / `application-prod.yml`：`spring.ai.embedding.qwen.*` → `spring.ai.openai.embedding.{base-url,api-key,options.model,metadata-mode}`；
  删除 `embedding.enabled: false`；显式声明 `spring.ai.model.chat=openai` / `spring.ai.model.embedding=openai`（不再依赖框架的 `matchIfMissing` 默认值）
- `AiConfig`：删除 `embeddingModel()` Bean 与三个 `@Value` 字段；`index` → `index-name`；
  类注释整段重写为「为什么只有向量库必须手动建」并附上 1.1.6 的源码行号

## 四、验证

1. **编译 + 全量测试：288 个用例全绿**（AI 模块 45 个），deprecation 警告归零。
2. 新增 `AiConfigContractTest`（6 例）静态契约：per-model 连接必须存在、`options.model`/`metadata-mode` 必须显式、
   旧前缀 `spring.ai.embedding.qwen` 与 `enabled: false` 不许回来、`AiConfig` 不许再声明 `OpenAiApi`/`EmbeddingModel` Bean、
   向量库手工 Bean 与三个元数据字段一个都不能少。
3. **运行期证据**（8081 上真实启动，16 秒）——自动配置报告：
   - `OpenAiChatAutoConfiguration matched: @ConditionalOnProperty (spring.ai.model.chat=openai) matched`
   - `OpenAiChatAutoConfiguration#openAiApi matched: @ConditionalOnMissingBean (OpenAiApi) did not find any beans`
     ← 历史坑的前提（容器里没有 `OpenAiApi` Bean）成立
   - `OpenAiEmbeddingAutoConfiguration matched: @ConditionalOnProperty (spring.ai.model.embedding=openai) matched`
   - `OpenAiEmbeddingAutoConfiguration#openAiEmbeddingModel matched: @ConditionalOnMissingBean (OpenAiEmbeddingModel) did not find any beans`
     ← 手工 Bean 确实已移除，模型由自动配置提供
   - `RedisVectorStoreAutoConfiguration: Did not match: @ConditionalOnBean (...JedisConnectionFactory...) did not find any beans`
     ← **向量库必须手动的直接证据**（`Matched` 里其它条件都满足，只差这一个）
4. **端到端反证（向量化是否仍走阿里云）**：对已迁移实例 POST `/api/public/ai/chat`，检索阶段返回
   `HTTP 401 - {"error":{"message":"Incorrect API key provided. For details, see: https://help.aliyun.com/zh/model-studio/error-code#apikey-error"...}`，
   堆栈为 `OpenAiEmbeddingModel.dimensions → EmbeddingModel.embed → OpenAiEmbeddingModel.call` ——
   **自动配置产出的 EmbeddingModel 确实在请求阿里云**（401 只是因为本地用的是占位 key）。
5. 迁移的额外收益：自动配置给 `OpenAiEmbeddingModel` 装上了 `SpringAiRetryAutoConfiguration` 的 `RetryTemplate`
   （原手工构造用的是不带重试的 3 参构造器），日志中可见 `Retry error. Retry count: 1`。

## 五、风险评估与残留

- **已有向量仍然有效、无需重建**：`spring.ai.openai.embedding.metadata-mode` 的框架默认值就是 `embed`，
  与迁移前硬编码的 `MetadataMode.EMBED` 一致；模型名也仍显式是 `text-embedding-v3`
  → 送去向量化的文本与请求形状都没变（两项均可从源码核对）。
- ⚠️ **仍未做真机检索验证**：本机没有可用的 `QWEN_API_KEY`。第 4 条证明了"请求确实发往阿里云"，
  但"用真实 key 能检索到内容、引用来源正常"仍未验证 —— 配好 key 后建议点一次「重建向量」再问一句业务问题。
- **可选后续（API 已核实，可直接实施）**：改用 1.1.6 的模块化 RAG。`spring-ai-rag-1.1.6` 的 sources 已取到本地并逐类核对（全模块共 26 个类）：
  `RetrievalAugmentationAdvisor implements BaseAdvisor`（检索结果写在**响应级** metadata，键名 `rag_document_context`）、
  `VectorStoreDocumentRetriever`（builder 支持 `vectorStore`/`similarityThreshold`/`topK`/`filterExpression`；
  请求级过滤键为 `FILTER_EXPRESSION="vector_store_filter_expression"`，**字符串与 `Filter.Expression` 都接受**）、
  `ContextualQueryAugmenter`（`DEFAULT_ALLOW_EMPTY_CONTEXT=false`，空上下文时**仍会调用模型**，只是把用户消息换成内置英文模板 → 中文产品必须自定义）。
  该 artifact 只依赖 `spring-ai-client-chat` 与 `spring-ai-vector-store`（两者均已在 classpath 上），**引入成本为零**。
  `QuestionAnswerAdvisor`（`@since 1.0.0`）**未标记 `@Deprecated`**，故这属于架构升级而非必须修。

# AI 多轮记忆（仅登录用户，进程内存窗口）（2026-10-14）

## 一、修复前现场：AI 其实没有多轮记忆，但界面看起来"像有"

| 现象 | 事实 | 证据 |
| --- | --- | --- |
| 界面上像连续对话 | 只是组件内的气泡列表 | `AiChatWidget.vue` 的 `messages` 是组件内 `ref`，每次只发 `{question, sessionId}` |
| 有 `sessionId` 与会话表 | `sessionId` 只是**落库分组标识** | `t_ai_conversation` 有 `session_id` 与索引、45 条数据，但**没有任何代码读回** |
| 代码注释也这么说 | 「没有多轮记忆：sessionId 只是落库时的分组标识」 | `ChatServiceImpl` 类注释、`AiConversation.java` 第 68 行 |
| advisor 链里没有记忆 | `chatClient` 只挂了 `QuestionAnswerAdvisor` + `defaultTools` | `AiConfig#chatClient`（当时 304-321 行） |

> **安全前提（决定了方案怎么选）**：`POST /api/public/ai/chat` 是**匿名**接口，而 `sessionId`
> 由前端生成、写在请求体里，服务端无法验证归属。**绝不能拿它当记忆键** —— 那等于把"多轮记忆"
> 变成一个越权读接口：填上别人的 sessionId 就能让模型复述别人的对话。

## 二、设计决策（含理由）

| 决策 | 做法 | 理由 |
| --- | --- | --- |
| 谁有记忆 | **只有登录用户**（`userId > 0`）；匿名请求一行都不多挂 | 匿名没有稳定且可信的身份，且匿名可被无限发起 |
| 记忆键 | `"user:" + userId`（服务端拼） | `userId` 来自 JWT 不可伪造；条目数 **天然有界**（≤ 用户数）。`InMemoryChatMemoryRepository` 是纯 `ConcurrentHashMap`，**无 TTL、无整体淘汰**，键必须自己就有界 |
| 挂载方式 | **按请求** `.advisors(chatMemoryAdvisor)`，而非注册成 default advisor | `BaseChatMemoryAdvisor#getConversationId` 对缺失参数是**硬断言**（`Assert.notNull(..., "conversationId cannot be null")`）。全局挂载后匿名请求必抛异常；若给匿名伪造一个 id，则每次请求都新建一条永不回收的记忆 |
| advisor 顺序 | **不显式设置**，用框架默认 | 默认 `DEFAULT_CHAT_MEMORY_PRECEDENCE_ORDER = Integer.MIN_VALUE + 1000`，早于 `QuestionAnswerAdvisor` 的 `order = 0`：先注入历史、并让记忆里留存的是**用户原始问题**；随后检索用的是 `Prompt#getUserMessage()`（**最后一个** user 消息 = 当前问题），历史不会被拿去检索 |
| 存储 | 框架自带 `MessageWindowChatMemory` + `InMemoryChatMemoryRepository` | 零新增依赖；窗口可配（`ai.memory.max-messages`，默认 10 条 ≈ 5 轮）。将来换持久化只需替换 `ChatMemoryRepository` Bean |
| "新建会话"语义 | 前端按钮同时调用后端清空接口 | 记忆按 `userId` 存，只清界面气泡**不等于 AI 忘了**；清理失败要如实提示 |

## 三、改动清单

- `AiConfig`：新增 `chatMemory()`（`MessageWindowChatMemory`，窗口取 `ai.memory.max-messages`）与
  `chatMemoryAdvisor(ChatMemory)` 两个 Bean；注释写明「删掉 `chatMemory()` 不会报错，只会静默退回框架默认窗口」
  （1.1.6 的 `ChatMemoryAutoConfiguration#chatMemory` 带 `@ConditionalOnMissingBean`）
- `ChatServiceImpl`：构造器 4 → 6 参（增 `ChatMemory`、`MessageChatMemoryAdvisor`）；
  `chat()` 中 `userId > 0` 时挂 advisor 并传 `ChatMemory.CONVERSATION_ID`（**挂 advisor 与传参数必须成对**）；
  新增 `clearMemory(Long)` 与私有 `memoryConversationId(Long)`
- `ChatService` 接口：新增 `clearMemory(Long)`，javadoc 写明"匿名/非法身份返回 false"
- `AiController`：新增 `DELETE /api/ai/chat/memory`（**不在 `/public` 白名单内**）
- `application.yml`：新增 `ai.memory.max-messages: 10`（含"条数 ≠ 轮数、内存态重启即失忆"的注释）
- 前端：`api/ai.js` 去掉**无效**的 `userId` query 参数（后端从不读）、新增 `clearChatMemory()`；
  `AiChatWidget.vue` 与 `useChatStore.js` 的「新建会话」在登录态下先清服务端记忆，失败则如实提示

## 四、验证

1. **后端全量 300 个用例全绿**（此前 288；本次 +6 记忆、+3 白名单、+1 `AiConfigTest`、+2 `AiControllerTest`）。
2. **前端 14 文件 / 144 用例全绿**（此前 141）。
3. **新增 `ChatServiceMemoryTest`（6 例，真实 advisor 链路、零外部调用）**：登录用户跨 `sessionId` 仍记得、
   匿名无记忆、不同用户同一 `sessionId` 不串话、清空后失忆、非法身份清空不误伤他人、有历史时检索仍用当前问题。
4. **反事实验证（实测失败条数，非推测）**：
   - 删掉 `chat()` 里挂 advisor 的那段 → 6 条中**失败 2 条**（记不住 / 真实用户记忆压根没存）；
     此时"清空后不记得"反而恒真通过 —— 说明那条断言守不住"advisor 有没有挂上"。
   - 把会话ID改成前端 `sessionId` → 6 条中**失败 4 条**，其中
     `shouldIsolateMemoryBetweenUsers`（同一 `sessionId` 的不同用户互相看到历史）就是**越权读**的直接体现。
5. `SecurityWhitelistTest` 新增断言：`DELETE /api/ai/chat/memory` **不得**出现在匿名白名单里
   （白名单一旦被顺手加宽，这个接口就会变成无需登录的破坏性入口）。

## 五、残留与未验证

- ⚠️ **仍未做真机验证**：本机没有可用的 `DEEPSEEK_API_KEY` / `QWEN_API_KEY`，多轮效果只经打桩单测验证；
  真机要看的是"第二轮提问的提示词里确实带上了第一轮"（配好 key 后问一句相关追问即可）。
- **记忆是进程内存态**：应用重启即清空、多实例之间不共享、无过期时间。
  需要"重启不失忆 / 多实例共享"时替换 `ChatMemoryRepository` Bean 即可
  （BOM 已管理 jdbc/redis/mongo/neo4j/cassandra/cosmos 六种仓储），`AiConfig` 已把该替换点隔离在一个方法里。
- **窗口上限即成本上限**：`max-messages` 调大直接增加每轮对话的 token 费用（历史会被拼进每次请求）。
- 未做：按会话维度（而非按用户）管理记忆、记忆内容脱敏、流式输出。

# AI 企业配额与用量计量（2026-10-16）

## 一、为什么做：B 端定调（用户决定）

本系统面向 **B 端**（处置企业、产废企业）。用户给定调：

> 「一家企业未来会有多个员工账号。记忆应该按人私有、只允许手动『转交』；AI 的 token 费用是企业配额。」

因此本轮只做**企业配额与用量计量**；「记忆按人私有 + 同企业内手动转交」随后作为第 ② 阶段完成
（见文末「企业成员与记忆落库 + 转交（2026-10-16）」一节）。

## 二、设计决策（含理由）

| 决策 | 做法 | 理由 |
| --- | --- | --- |
| 计量主体 | `(企业类型, 企业ID)` 二元组 | 两张企业表的 id 空间**彼此独立**（产生企业 1 ≠ 处置企业 1）。若只用 `enterpriseId`，两家公司会共用一个配额池：一家用光、另一家被拒绝服务，账单也无法归因 |
| 身份怎么来 | 端口定义在 `ai` 模块、实现放在 `server` 模块 | `ai` 模块只依赖 `common`，**看不到企业表**。依赖倒置在本工程已有先例：`AiTool`（接口在 ai）+ `StatisticsTools`（实现在 server） |
| 身份来源 | JWT 里的角色 + userId | **绝不接受客户端传企业ID**。`t_user.enterprise_id` 是弱关联（无外键、运行时从不写入），不能作为归属依据 |
| 累加方式 | 单语句 `INSERT ... ON DUPLICATE KEY UPDATE x = x + ?` | "读-改-写"在并发下会丢计数；MyBatis-Plus 的 API 表达不出这条语句，只能手写 SQL |
| SQL 语法 | 用 `VALUES()`，不用 MySQL 8 的 `AS new` 行别名 | 本工程数据库是 **MySQL 5.7**，行别名语法在 5.7 上直接报语法错误 |
| 拦截时机 | 付费调用**之前**：`resolve` → `assertWithinQuota` → 调模型 → `recordUsage` | 超限了还去调模型，配额就退化成"事后统计"，钱已经花了 |
| 超限返回 | `BusinessException(429)` | 全局处理器把它转成 **HTTP 200 + 业务码 429**（`GlobalExceptionHandler#handleBusinessException` 没有 `@ResponseStatus`），**前端必须按业务码判断**，按 HTTP 状态判断会漏掉 |
| 计量失败 | 实现内部吞异常并记日志 | 用户已经付过费（token 已消耗），不能因为写计量表失败而拿不到回答 —— 与「落库失败不影响回答返回」是同一条约定 |
| 拿不到 usage | token 按 0 记，但 `requests` 仍 +1 | 否则"配额被绕过"会完全静默，事后连"这家企业有请求但零 token"都看不出来 |
| 逻辑删除 | 本表**不做**逻辑删除 | 删一行 = 凭空多出配额 |

## 三、改动清单

- `db/migration/V5__add_ai_usage_monthly.sql` + `db/schema.sql`：新建 `t_ai_usage_monthly`
  （`enterprise_type` / `enterprise_id` / `stat_month CHAR(7)` / `prompt_tokens` / `completion_tokens` / `requests`，
  `UNIQUE KEY uk_ent_month (enterprise_type, enterprise_id, stat_month)`）
- `ai` 模块：`AiUsageMonthly`（不继承 `BaseEntity`，仿 `AiConversation` 先例）、
  `AiUsageMonthlyMapper#accumulate`（手写原子 upsert）、`quota/AiEnterpriseRef`（带类型的企业身份值对象，
  紧凑构造器拒绝残缺身份）、`quota/AiQuotaPort`（`resolve` / `assertWithinQuota` / `recordUsage`）
- `server` 模块：`quota/AiQuotaServiceImpl`（角色 → 企业表 → 配额键，含"不计量"的全部出口）
- `ChatServiceImpl`：构造器 6 → 7 参（增 `AiQuotaPort`）；`chat()` 在付费调用前 `resolve` + `assertWithinQuota`，
  拿到响应后 `recordUsage`（响应元数据里的 usage，处处判空、负数归零）
- `application.yml`：新增 `ai.quota.enabled`（默认 `true`）与 `ai.quota.monthly-tokens`（默认 `1000000`；
  `≤ 0` 表示只计量不拦截）
- 前端 `AiChatWidget.vue`：错误提示改为**优先展示后端的中文提示**（如额度用尽），
  挡掉 axios 的英文技术文案（判据是"含不含中文"，而非错误码白名单）

## 四、验证

1. **后端全量 319 个用例全绿**，10 个模块 `BUILD SUCCESS`（此前 300；本次 +3 `ChatServiceImplTest$Quota`、+16 `AiQuotaServiceImplTest`）。
2. **前端 14 文件 / 146 用例全绿**（此前 144；+2 错误提示用例）。
3. **新增 `AiQuotaServiceImplTest`（16 例，三个 Mapper 全打桩、身份经真实 `SecurityContextHolder` 构造、零外部调用）**：
   产生企业/处置企业各自解析正确（且**只查自己那张表**）、管理员与匿名不计量、未完善企业资料不计量、
   脏数据（一个账号多家企业）不抛异常、已达上限抛 429、未达上限放行、无用量行放行、
   `monthly-tokens ≤ 0` 时连用量都不查、月份键形如 `yyyy-MM`、负数 token 归零、写失败被吞掉。
4. **反事实验证（实测失败条数，非推测）**：
   - 删掉 `chat()` 里的 `assertWithinQuota` 调用 → `ChatServiceImplTest$Quota` 3 条中**失败 1 条**（"超限时抛 429"）。
   - 还原后删掉 `recordUsage` 调用 → 同组 3 条中**失败 2 条**（两条 token 记账断言）。
   - 还原后 `ChatServiceImplTest` 6/6 绿，全仓库无 `CF-TEMP` 残留标记。
5. **修掉一个测试自身的假失败**：`AiConfigContractTest#mustNotKeepLegacyDeadConfig` 原来用
   `doesNotContain("enabled: false")` 断言"1.0.0-M6 的死配置不得残留"，结果被 yml **注释里**写的
   开关用法示例打挂。改为先剥掉整行注释再断言 —— 断言的矛头重新只对准**生效的配置行**。

## 五、残留与未验证

- ✅ **`ON DUPLICATE KEY UPDATE` 已在真机 MySQL 5.7 验证**（2026-10-16，记录见下一节末尾）：
  该 SQL 原句连跑两次仍只有一行、`requests = 2`。注意验证的是 **SQL 语句本身**，
  "连问两轮真实对话"这条端到端路径仍未走过（需要配置真实 key 并启动后端）。
- **~~「记忆按人私有 + 同企业内手动转交」尚未开工~~（2026-10-16 已完成，见文末同名一节）**：
  当时记忆只按**登录用户**隔离，没有企业内的成员/转交概念。
- **~~没有管理端页面~~（2026-10-16 已补只读页面，见下一节）**：当时用量只能查表，额度只能改 `ai.quota.monthly-tokens` 并重启。
- **并发下是软上限**：前置快照检查 + 事后累加，允许略微超出（精确配额需要分布式预留/回滚）。
- **表里不存企业名快照**：企业改名或删除后，历史账单只剩 ID。
- `application-prod.yml` **未覆盖** `ai.quota.*`，生产沿用基础配置的默认值（启用、100 万 token/月）。

# AI 用量管理端只读页（2026-10-16）

## 一、为什么做

配额一旦生效就是一个**看不见的开关**：企业被拦下来时，管理员既不知道是哪家用掉的，
也判断不出限额该调高还是调低。上一节留下的「没有管理端页面」是直接动机。

## 二、设计决策（含理由）

| 决策 | 做法 | 理由 |
| --- | --- | --- |
| 页面只读 | 不提供任何写入接口 | 额度是 `ai.quota.monthly-tokens` 配置项、**改完要重启才生效**；做一个"改完不生效"的写接口比没有更糟。在线额度管理需要企业级配置存储，属于后续阶段 |
| 企业名怎么来 | `AiEnterpriseDirectoryPort#displayNames` 批量反查，端口在 `ai`、实现在 `server` | `ai` 模块看不到企业表，沿用 `AiQuotaPort` 的同一套依赖倒置；实现就放在 `AiQuotaServiceImpl`（同一套身份规则、同两个 Mapper，拆开只会把它们注入两遍） |
| 查不到企业名 | 占位文案「（企业已删除）」 | 报表里编一个假名字会让"企业已删"对管理员不可见；删/改名后历史计量行仍保留（审计需要） |
| 汇总怎么算 | 由明细在内存里累加，不额外查库 | 明细与汇总两处口径对不上，比数字本身更伤信任 |
| 月份校验 | 服务端 `^\d{4}-(0[1-9]\|1[0-2])$`，非法值 `BusinessException(400)`；空白取当前月 | `2026-1` / `2026-13` 这类值若静默返回空结果，"没有用量"与"参数写错"就无法区分 |
| 排序 | 按合计 token 倒序，同分再按类型、ID 稳定排序 | 管理员打开页面第一眼要看到的是"谁在花钱" |
| 鉴权 | `@PreAuthorize("hasRole('ADMIN')")` | 用量是跨企业的经营数据，只应平台管理员可见 |
| 口径写在界面上 | 页面固定一段说明（按企业统计、限额来自配置、匿名与管理员不计量、`requests` 含零 token 调用） | 管理员最容易误以为"这里能改额度"或"这是某个账号的用量" |

## 三、改动清单

- `ai` 模块：`quota/AiEnterpriseDirectoryPort`（企业名批量反查端口）、`quota/AiUsageMonthlyVO`
  （逐企业明细，token 字段全用包装类型 `Long` 以便显式判空）、`quota/AiUsageReportVO`（明细 + 汇总）、
  `quota/AiQuotaUsageService#monthlyReport(String)`（月份归一化 → 脏行跳过 → 汇总 → 排序）
- `AiController`：`GET /api/admin/ai-usage?month=yyyy-MM`（`ADMIN`）
- `server` 模块：`AiQuotaServiceImpl implements AiQuotaPort, AiEnterpriseDirectoryPort`
  （用 `selectBatchIds` 批量反查；逻辑删除条件由 `@TableLogic` 自动追加，已删企业自然缺席）
- `db/migration/V6__add_ai_usage_month_index.sql`：为 `stat_month` 补索引
  （月度报表按它单条件查，命中不了 `uk_ent_month` 的第三列），`db/schema.sql` 同步
- 前端：`api/ai.js`、`views/admin/AiUsage.vue`（月份选择 + 4 张汇总卡 + 明细表 + 空态）、
  `router/index.js`、`AdminLayout.vue` 菜单项

## 四、验证

1. **后端全量 329 个用例全绿**（按 surefire 报告聚合，115 个报告文件），10 个模块 `BUILD SUCCESS`。
2. **前端 15 文件 / 153 用例全绿**。
3. 新增用例：`AiQuotaUsageServiceTest`（13 例，4 组：查询条件 / 明细与汇总 / 月份归一化 / 脏数据容错）、
   `AiControllerTest$AiUsageApi`（3 例）、前端 `views/admin/__tests__/AiUsage.test.js`（6 例）。
4. **新页面被既有的字段契约元保险抓到**：`listFieldContract.test.js` 的"每个含数据表格的页面都必须在
   CASES 或 EXEMPT 里登记"直接把 `views/admin/AiUsage.vue` 打了出来（未登记 → 失败），
   按契约补上 `AiUsageReportVO` / `AiUsageMonthlyVO` 的字段比对后通过（21 例全绿）。
5. **反事实验证（实测失败条数，非推测）**：
   - 把占位企业名回退改成直接 `names.get(ref)`（漏出 null）→ `明细与汇总` 5 条中**失败 2 条**。
   - 让非法月份不再报错、静默回退当前月 → `月份归一化` 4 条中**失败 1 条**（`月份 2026-1 应被拒绝`）。
   - 还原后 13/13 绿，全仓库无 `CF-TEMP` 残留标记。

## 五、残留与未验证

- **页面只读**：改额度仍需改 `ai.quota.monthly-tokens` 并重启；没有按企业下钻 / 导出 / 告警阈值。
- ⚠️ **"仅管理员可访问"没有被单测证伪**：`AiControllerTest` 用 standalone MockMvc 搭建，
  `@PreAuthorize` 在该模式下**不生效**（该文件里早有注释）。这条保证靠 `SecurityWhitelistTest`
  （`/api/admin/**` 不在匿名白名单）与真实过滤器链兜住，本轮没有起真实容器验证。
- ✅ **V5 / V6 已在真机 MySQL 5.7 上验证**（2026-10-16）：建临时库 `solid_waste_migtest` 把 **V1~V6 跑通**
  （跑完即删），`t_ai_usage_monthly` 建表成功，索引为 `uk_ent_month(enterprise_type, enterprise_id, stat_month)`
  + `idx_stat_month(stat_month)`；`AiUsageMonthlyMapper.accumulate` 的原句**连跑两次** → 仍是一行、
  `requests=2`、`prompt_tokens=200`；`EXPLAIN` 显示月度报表查询 `key=idx_stat_month`（命中，`type=ref`）。
  本机开发库 `solid_waste` 的 `flyway_schema_history` 里目前最新是 **V4** —— 下次启动后端时才会真正执行 V5/V6。
- ⚠️ **踩坑记录（工具链，不是代码缺陷）**：用 PowerShell 管道（`Get-Content | mysql`）灌 `.sql` 会让客户端
  按**控制台代码页（GBK）**解码 stdin，中文注释变乱码并抛出假语法错（`near 'deepseek-chat' COMMENT '浣跨敤鐨勬ā鍨?`）；
  迁移文件本身是 **UTF-8 无 BOM**（已按字节核对）。正确做法：`cmd /c "mysql ... < 文件"`（重定向，不经 PowerShell 管道）。
- **报表是"按月取数 + 内存聚合"**：与统计模块同一口径，数据量大了要下推；
  当前是单月、单表、无 JOIN 的小查询，风险远低于统计模块。
- **~~「记忆按人私有 + 同企业内手动转交」仍未开工~~（下一阶段）→ 2026-10-16 已完成，见下节。**

---

# 企业成员与记忆落库 + 转交（2026-10-16）

第 ① 阶段只做完"企业配额"。本节收尾第 ② 阶段：**记忆按人私有 + 同企业内手动转交**。

## 一、做了什么

| 能力 | 落地 |
| --- | --- |
| 一家企业多个员工账号 | 新表 `t_enterprise_member`（`enterprise_type` + `enterprise_id` + `user_id` + `member_role` + `status`，唯一键 `(类型, 企业ID, 用户ID)`）；企业管理员在「企业信息」页自助增删成员 |
| 记忆落库 | 新表 `t_ai_memory_message`（`conversation_id` + `message_type` + `content`）；`MybatisChatMemoryRepository` 实现 Spring AI 的 `ChatMemoryRepository`，替换原来的 `InMemoryChatMemoryRepository` |
| 手动转交 | 新表 `t_ai_memory_handover`（审计）；`POST /api/ai/memory/handover`（仅企业管理员），转交后交出方记忆立即清空 |

## 二、关键设计决策（含理由）

| 决策 | 做法 | 理由 |
| --- | --- | --- |
| 企业身份的"唯一答案" | `resolveEnterprise(userId)`：先 `t_producer_enterprise.user_id`、再 `t_disposer_enterprise.user_id`、最后成员表（`status=1`） | 归属账号是**隐式超级管理员**，成员是附加的；三处都查不到 = 这个人没有企业（不计量、也不能管成员） |
| 企业身份必须带类型 | 一律用 `(企业类型, 企业ID)` 二元组（`AiEnterpriseRef` / `EnterpriseRef`） | 两张企业表 id 空间彼此独立，只带 id 会让"产生企业 1"与"处置企业 1"共用配额、互通成员 |
| 成员管理放企业模块，跨模块查用户用端口 | `UserDirectoryPort`（接口在 enterprise）+ `UserDirectoryPortImpl`（实现在 server，注入 `UserMapper`） | enterprise 模块依赖只有 common，看不到 auth；server 是唯一同时看得见两边的模块（与 `AiQuotaPort` 同一套路） |
| 只有企业管理员能动成员与转交 | `isAdmin(userId)`：归属账号 或 `member_role=ADMIN` 且 `status=1` | 成员增删与记忆转交都会改变"谁能看到谁的对话"，属于管理动作 |
| 转交是**整段移交** | 交出方 `conversation_id` → 接收方，交出方随即清空 | 转交动机是"员工离职、账号要停用"；按条挑会让"记忆完整性"变成需要人工判断的问题 |
| 记忆窗口与保留量分开 | 喂模型的是最近 `ai.memory.max-messages`(10) 条；库里每会话最多 `ai.memory.max-persisted`(50) 条 | 窗口是**成本与效果**取舍，保留量是**可追溯**取舍，两者不该共用一个配置 |
| 记忆键由服务端拼 | `user:<userId>`（`ChatServiceImpl` 内常量） | 前端传 `sessionId` 等于把"读谁的记忆"交给客户端 |

## 三、验证（可复现）

- 后端全量：**396 个用例 / 0 失败**（`mvn -o -B test`；此前 329）。
- 前端全量：**160 个用例 / 16 个文件全绿**（`vitest run`；此前 153）。
- 新增单测：`EnterpriseMemberServiceImplTest`（29 例：归属解析 / 管理员判定 / 成员列表 / 添加 / 停用）、
  `MybatisChatMemoryRepositoryTest`（12 例：倒序反转、未知类型跳过、`saveAll` 整体替换、空键不落库）、
  `AiMemoryTransferServiceImplTest`（9 例）、`AiControllerTest$MemoryHandoverApi`（4 例，含越权与参数校验）、
  `EnterpriseMemberPanel.test.js`（7 例，含员工账号 403 时"收起功能而不报错"）。
- 反事实（把修复回退后测试必须失败，实测失败数 / 该组总数；每条回退后均按 SHA256 校验已还原）：
  1. `MybatisChatMemoryRepository.saveAll` 去掉 `deleteByConversationId` → 「整体替换」组 **2/12 失败**；
  2. `findByConversationId` 去掉反转 → 顺序相关用例 **2/12 失败**；
  3. `EnterpriseMemberServiceImpl.isAdmin` 直接 `return true` → 越权相关用例 **4 失败 + 4 错误 / 29**；
  4. `validateCandidate` 去掉"已属于其它企业"判断 → 跨企业重复归属 **2/29 失败**。

## 四、还没做的（诚实清单）

- **停用成员没有"启用"接口**：停用只是数据状态（`status=0`），界面上要恢复只能重新添加；
  且"移除"**不清空**该账号的私有记忆。
- **转交全量且不可逆**：不支持按时间/条数挑选，也不支持转回（审计表只记录"发生了这件事"）。
- **V7 尚未在真机库执行**：本机开发库 `flyway_schema_history` 最新是 V4，下次启动后端才会跑 V5/V6/V7。
- **前端无真机界面验证**：只有编译级验证 + 单测，浏览器里点一遍看排版仍需人工过一遍。
- **记忆窗口不做摘要压缩**：长对话的早期上下文被直接丢弃，而不是"总结后保留"。
- **`t_user.enterprise_id` 依然是死列**：本次没动它（企业归属改走企业表 + 成员表）——
  要么后续真正用起来，要么应删掉，留着会误导后来人以为它是权威字段。

## 五、踩坑记录（工具链/框架，不是业务缺陷）

- **Element Plus 的 `el-input` 是 `inheritAttrs:false` + `v-bind="$attrs"`**：`data-test` 会落在**内层 `<input>`** 上，
  测试里写 `wrapper.find('[data-test=x] input')` 只会得到空 wrapper（`Cannot call setValue on an empty DOMWrapper`）；
  正确写法是 `wrapper.find('input[data-test=x]')`。
- **MyBatis-Plus 的 `insert` 有重载**（`insert(T)` / `insert(Collection<T>)`）：测试里 `verify(mapper).insert(any())`
  会编译失败（「对 insert 的引用不明确」），必须写 `insert(any(AiMemoryMessage.class))`。
- **Java 字符串里的中文引号**：`@DisplayName("…「…」…")` 不要嵌半角双引号，否则报「需要 ')'」。
- **子代理会话没有提权能力，但 vitest 仍可在沙箱内跑起来**：命令行 `vitest` 必死 —— vite 5 用 esbuild
  打包 `vitest.config.js`（`bundleConfigFile`），而 esbuild 的异步 `build()` 只能 `child_process.spawn`，
  沙箱直接 `EPERM`（v5 没有 `configLoader` 逃生门）。可行配方是**程序化启动并完全绕过配置文件**：
  `startVitest('test', files, { root, config:false, environment:'happy-dom', globals:true,
  include:['src/**/__tests__/**/*.test.js'] }, { configFile:false, plugins:[vue()],
  cacheDir:<TEMP 目录>, resolve:{ preserveSymlinks:true, alias:{'@':src} } })` ——
  `preserveSymlinks` 跳过 realpath 里的 `net use` 子进程、`cacheDir` 避开 `node_modules` 写入，两者缺一不可。
  （本项目里更省事的做法仍是**提权后**直接 `node node_modules/vitest/vitest.mjs run`。）

# AI 流式输出与「停止生成」（2026-10-21）

起因是产品侧的一个真实体验缺陷：**用户输错了内容，只能等模型把整段回答生成完**。
之前的实现是全链路阻塞的 —— 后端 `spec.call()` 一次性返回，前端是普通 axios POST，
生成期间输入框与发送按钮都被 `:disabled` 锁死。于是用户既发不出新问题，也停不下这次生成，
只能看着错误的问题继续消耗企业 token 配额。

## 一、做了什么

| 能力 | 落地 |
| --- | --- |
| 流式下发 | 新接口 `POST /api/public/ai/chat/stream`（`SseEmitter`）；`ChatService#prepareStream` + `#stream` 返回 `Flux<ChatStreamEvent>`（`delta` / `done` / `error` 三种帧） |
| 真正能打断 | 前端 `fetch` + `ReadableStream` + `AbortController`；点「停止」→ 关闭连接 → 服务端 `dispose()` 订阅 → 取消传播到 WebClient → **到模型服务的 HTTP 连接关闭** |
| 中止也要记账 | 流式每帧的 `usage` 是**累计值**，取最后一帧即为中断时刻的真实消耗，照样写进 `t_ai_usage_monthly` |
| 中止不留脏记忆 | `MybatisChatMemoryRepository#rollbackTrailingUserMessage`：删掉这次"只有提问、没有回答"的条目（`before` 订阅时就写入了提问，而写回答的 `after` 只在正常完成时执行） |
| 半截回答不落库 | `t_ai_conversation` 只记"完成的一问一答"；中止/失败只记日志 |
| 前端交互 | 生成中「发送」变「停止」；输入框**保持可用**（可先把正确问题敲好，停止后立刻回车重发）；被中止的气泡保留已生成文字并标注「已停止生成」 |

## 二、关键设计决策（含理由）

| 决策 | 做法 | 理由 |
| --- | --- | --- |
| 必须流式，不能只做"前端 abort" | 换成 SSE，取消沿 Reactor 链路传播 | 只 abort 前端 HTTP 请求时，服务端的同步调用**照常跑完**：token 照烧、记忆照写、记录照落库 —— 那是"看起来停了"，不是停了 |
| 前置检查必须留在 SSE 之外 | `prepareStream` 同步执行配额检查并抛业务异常 | 一旦返回 `SseEmitter`，响应头就是 `text/event-stream`，**再也回不到** `Result{code}`；顺序反了，超配额用户会收到一条空流 |
| 不用 SSE 的 `event:` 名分发类型 | 类型放在 JSON 的 `type` 字段里 | 请求要带 JSON body 与 `Authorization`，用不了 `EventSource`；既然都要手工解析，就只维护一套解析逻辑 |
| 流式用量取"最后一帧"而不是相加 | `captureUsage` 覆盖式写入 | 每帧 `usage` 是累计值（`UsageCalculator.getCumulativeUsage`），相加会成倍虚增配额消耗 |
| 中止时**不删**已花的钱 | 仍调用 `recordUsage` | 否则"问一半就停"= 免费额度，配额形同虚设 |
| 中止时**要删**那条提问 | 定向 `DELETE ... ORDER BY id DESC LIMIT 1`，带 `content` 匹配 | `ChatMemory` 只有 `add/get/clear`，没有"删一条"；不加 `content` 条件会误删并发请求的另一个问题 |
| 失败与中止走同一套收尾 | `doFinally` 同时处理 `CANCEL` 与 `ON_ERROR` | 上游报错时 `after` 同样不执行，留下的也是孤立提问 —— 后果一样，处置就必须一样 |
| 落库失败降级为日志（仅流式） | `completeStream` 内 try/catch | 回答已逐帧发给用户了，此时抛错只能换来"内容收到了、界面却报错"的假失败 |
| 保留非流式接口 | `POST /api/public/ai/chat` 原样保留 | 它是最简单的调用方式（curl / 脚本 / 单测），且可作为代理不支持 SSE 时的退路；两条路径共用 `specOf`，避免检索范围/记忆挂载规则各自漂移 |

## 三、验证（可复现）

- 后端全量：**408 个用例 / 0 失败 / 0 错误**（137 份 surefire 报告；此前 396）。
- 前端全量：**174 个用例 / 17 个文件全绿**（此前 160 / 16）。
- 新增单测：`ChatServiceImplStreamTest`（9 例：增量顺序、累计用量、正常完成写记忆、空流仍下发 done、
  取消时记账+撤销+不落库、取消后记忆只剩提问、匿名不碰记忆、上游报错同样撤销、配额超限不产生模型调用）、
  `AiControllerTest$ChatStreamApi`（3 例：返回 `SseEmitter` 并订阅、配额超限仍返回业务码而非空流、限流优先于预检）、
  `sse.test.js`（8 例：拆包、粘包、CRLF、`data:` 无空格、心跳与非 JSON 容错、多行 data）、
  `AiChatWidget.test.js` 新增 5 例（增量上屏、输入框不被锁、点停止后保留并标注、停止后可立刻重发、新建会话先中止）。
- 反事实（把修复回退后测试必须失败，实测失败数；每条回退后均按 SHA256 校验已逐字节还原）：
  1. 前端 `stopGenerating` 不再 `abort()` → `AiChatWidget` **4/16 失败**；
  2. 后端去掉 `rollbackTrailingUserMessage` 调用 → **2 例失败 + 1 例超时错误**（取消 / 上游报错）；
  3. 用量改成"逐帧相加" → `shouldRecordCumulativeUsageOfLastChunk` **1/9 失败**；
  4. 中止时把半截回答也落库 → 两个"不落库"断言 **2/9 失败**。

## 四、还没做的（诚实清单）

- **真实 key 未端到端验证**：本机没有可用密钥，`stream-usage: true` 是否被网关接受、模型是否真的在
  abort 后停止计费，都还需要一次真机联调（建议：连问两轮后查 `t_ai_usage_monthly`，再问一轮中途停止，
  确认 token 增量小于完整回答）。
- **半截回答只留在浏览器里**：刷新即丢，`t_ai_conversation` 不记录未完成的问答 —— 这是刻意的，
  但也意味着"我刚才停掉的答案"无法回看。
- **中止后无法"续写"**：只能重新提问，不支持"从刚才停的位置继续"。
- **没有流式下的首字超时（TTFT）保护**：模型迟迟不吐第一个字时，用户只能干等或自己点停止；
  服务端没有"超时未产字就自动放弃"的机制（只有 120s 的整体超时）。
- **`useChatStore.js` 仍是非流式**：该 store 目前无人引用，本次只补了警示注释，没有改造它。
- **前端未做真机界面验证**：只有单测 + 编译级验证，停止按钮的样式与滚动跟随仍需在浏览器里过一遍。

## 五、踩坑记录（框架/工具链）

- **Spring AI 的 `ChatClientMessageAggregator` 不会吞 chunk**：`MessageAggregator.aggregate` 只是
  `doOnNext` 累积 + `doOnComplete` 回调，原始 chunk 原样透传。这一点很关键 —— 若它做了缓冲，
  "流式"就会退化成"攒完一次吐出"，而且末尾还会多出一段聚合后的重复全文。
- **`Flux.handle` 的返回类型推断不出来**：`.<T>handle((r, sink) -> ...)` 必须显式写类型见证，
  否则推断成 `Object`，编译报「`Flux<Object>` 无法转换为 `Flux<ChatStreamEvent>`」。
- **`doFinally` 回调里的断言是异步的**：`ON_ERROR` 场景下错误先传给下游、`doFinally` 才执行，
  `StepVerifier.verifyError()` 一返回就断言会偶发失败（第一次跑就红了）；正确姿势是 `Awaitility.await()`。
- **`ChatClient.builder(chatModel).build()` 会读一次 `getDefaultOptions()`**：
  `verifyNoInteractions(chatModel)` 会因此误报；要断言"没有产生付费调用"，应精确验证
  `never().stream(any())` / `never().call(any())`。
- **MockMvc 的 SSE 不好断言响应体**：`SseEmitter` 走 Servlet 异步，测试里更划算的做法是
  "直接调控制器方法验证返回类型 + 已订阅"，把 web 容器行为留给集成测试。
- **`SseEmitter` 的 `send` 在初始化前是缓冲的**：单元测试里不挂容器也不会抛错，
  这也意味着**不能**用"send 没报错"来证明链路通了。
- **PowerShell 里 `Select-Object -Last N` 接在原生命令后会让退出码变成 1**（管道提前收尾），
  判断 Maven/vitest 成败要么看 `BUILD SUCCESS`，要么重定向到文件后读 `$LASTEXITCODE`。
