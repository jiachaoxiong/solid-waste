-- ============================================================
-- V6 为 t_ai_usage_monthly 补一个「月份」索引
--
-- 背景
--   管理端「AI 用量」页（GET /api/admin/ai-usage）按 stat_month 单条件查：
--     SELECT ... FROM t_ai_usage_monthly WHERE stat_month = '2026-10'
--   而 V5 建的唯一键是 (enterprise_type, enterprise_id, stat_month) ——
--   stat_month 排在**第三列**，上面这个单列条件命中不了索引前缀，只能全表扫描。
--
-- 为什么不直接调整 uk_ent_month 的列序（把 stat_month 提到最前）
--   唯一键同时承担"并发安全累加"的职责：累加语句
--     INSERT ... ON DUPLICATE KEY UPDATE x = x + ?
--   依赖 (enterprise_type, enterprise_id, stat_month) 判定"是不是同一行"。
--   改成 (stat_month, enterprise_type, enterprise_id) 虽然仍然唯一，
--   但会把企业维度的前缀优势让位给月份维度；而月度报表本来就是跨企业的，
--   单独补一个 INDEX 既能服务它，又不动累加路径的语义。
--
-- 代价与影响
--   表很小（每企业每月一行），全表扫描**当下并不是性能问题**；
--   这属于"随数据增长会缓慢变坏"的隐患，补索引的成本极低，因此提前补上。
--   本迁移只加索引、不改任何列定义，对既有数据零影响。
-- ============================================================

ALTER TABLE `t_ai_usage_monthly`
    ADD INDEX `idx_stat_month` (`stat_month`);
