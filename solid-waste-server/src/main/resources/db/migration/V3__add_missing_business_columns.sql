-- ============================================================
-- V3 补齐「前端有输入框、后端没有列」的字段
--
-- 背景
--   全项目排查「字段名错配」时（见 docs/production-readiness-backlog.md 第 25 条）
--   发现 B 类缺陷：部分表单字段后端既无 DTO 字段、也无库列，用户填了会被**静默丢弃**。
--   本迁移为其中「确实是真实业务信息」的那些补上库列。
--
-- 设计说明
--   * 全部允许 NULL、不给默认值：历史数据没有这些信息，
--     用 '' 或 0 填充会伪造出"用户填过"的假象，也让"未填写"与"填了空"无法区分。
--   * 不加索引：这些字段目前只用于展示，不参与筛选与排序。
--   * 长度按业务实际：企业简介/备注 500，产品类别 50，单位 10。
--
-- 未纳入本迁移（属数据模型决策，另行处理）
--   * t_disposer_enterprise.disposal_method（处置方式）：
--     现有 disposal_types 一列在设计上同时充当「处置方式」与「可处置固废类型」
--     （公开详情接口正是把它按两个字段名返回的）。要拆成一列一义需同时调整该别名
--     与存量数据语义，因此本次改为**移除前端那个多余的输入框**，不动表结构。
-- ============================================================

-- 企业简介
ALTER TABLE t_producer_enterprise
    ADD COLUMN description VARCHAR(500) NULL COMMENT '企业简介';

ALTER TABLE t_disposer_enterprise
    ADD COLUMN description VARCHAR(500) NULL COMMENT '企业简介';

-- 固废备注说明（与 composition「主要成分」是两个字段，不要混用）
ALTER TABLE t_waste_info
    ADD COLUMN description VARCHAR(500) NULL COMMENT '备注说明';

-- 处置方案的预计周期（订单属性，单位：天）
-- 以及方案自身的备注 plan_remark：
--   刻意**不**复用已有的 remark 列 —— 那一列是「订单评价备注」，
--   completeOrder() 会用评价内容把它整个覆盖掉（DisposalServiceImpl 第 476 行），
--   若方案备注也写进去，订单一旦完成评价，方案备注就被静默抹掉了。
--   两者概念不同（事前说明 vs 事后评价）、作者也不同，必须分开存。
ALTER TABLE t_disposal_order
    ADD COLUMN estimated_days INT NULL COMMENT '预计处置周期(天)',
    ADD COLUMN plan_remark VARCHAR(500) NULL COMMENT '方案备注(提交方案时填写)';

-- 再生产品的类别/参考价格/单位
ALTER TABLE t_disposal_product
    ADD COLUMN category VARCHAR(50) NULL COMMENT '产品类别(如 再生骨料/再生砖)',
    ADD COLUMN price DECIMAL(12,2) NULL COMMENT '参考价格(元)',
    ADD COLUMN unit VARCHAR(10) NULL COMMENT '计量单位';
