-- ============================================================
-- V5 新增「AI 用量月度计量」—— 支撑按企业配额的成本控制
--
-- 背景
--   AI 对话会真实产生付费调用（deepseek 对话 + 阿里云 embedding）。
--   在此之前**全项目没有任何用量记录**：既不知道哪家企业用了多少，
--   也无法在企业把额度用尽时拦下来 —— 只能等账单出来才发现。
--   本次新增一张按「企业 + 月份」聚合的计量表，作为配额拦截与用量审计的唯一事实来源。
--
-- 设计说明
--   * **为什么是 (enterprise_type, enterprise_id) 二元组**：
--     t_producer_enterprise 与 t_disposer_enterprise 是**两张独立表、两套 id 空间**，
--     产生企业 1 与处置企业 1 是两家完全不同的企业。
--     只存一个 enterprise_id 会把它们混成同一个配额池 —— 这是必须带 type 的唯一原因。
--   * **stat_month 用 CHAR(7) 而不是 DATE**：配额是"自然月"口径，存 'yyyy-MM'
--     比存日期更贴近语义，也避免"同月不同日"被当成不同行。
--     月份由应用按 Asia/Shanghai 计算（与业务时区一致），不使用数据库时区，
--     避免同一套代码在 UTC 容器里跨月错位。
--   * **唯一键 uk_ent_month 是并发安全的前提**：
--     累加靠 `INSERT ... ON DUPLICATE KEY UPDATE x = x + ?` 这条单语句原子完成，
--     不需要先查后写（先查后写在并发下会丢计数）。
--   * **不继承 BaseEntity 的 deleted**：计量是流水性质的统计事实，
--     不提供逻辑删除，避免"删掉一行等于凭空多出配额"。
--   * **不存企业名**：企业名会改，计量行不该跟着变；展示时按 (type, id) 回查。
--     这也意味着企业被删除后计量行仍保留，属于审计上期望的行为。
-- ============================================================

CREATE TABLE IF NOT EXISTS `t_ai_usage_monthly` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `enterprise_type` VARCHAR(20) NOT NULL COMMENT '企业类型(PRODUCER:产生企业/DISPOSER:处置企业)',
    `enterprise_id` BIGINT NOT NULL COMMENT '企业ID(对应类型表的id)',
    `stat_month` CHAR(7) NOT NULL COMMENT '统计月份(Asia/Shanghai, yyyy-MM)',
    `prompt_tokens` BIGINT NOT NULL DEFAULT 0 COMMENT '累计输入token',
    `completion_tokens` BIGINT NOT NULL DEFAULT 0 COMMENT '累计输出token',
    `requests` INT NOT NULL DEFAULT 0 COMMENT '累计请求次数(含未返回usage的调用)',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ent_month` (`enterprise_type`, `enterprise_id`, `stat_month`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI用量月度计量(按企业)';
