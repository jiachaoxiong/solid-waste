-- ============================================================
-- V2 审计留痕：为所有继承 BaseEntity 的表补充「创建人 / 更新人」字段
--
-- 背景
--   此前业务表只有 create_time / update_time，只能回答「什么时候」，
--   无法回答「谁做的」—— 企业审核、固废发布与下架、订单状态流转都无法定责。
--
-- 设计说明
--   * 类型 BIGINT，存用户ID（逻辑关联 t_user.id）。存 ID 而非用户名：
--     用户名可被修改，审计记录必须稳定可追溯。
--   * 允许 NULL：注册、定时任务等系统操作没有「操作人」概念，
--     不应硬编码成 0 或 1 污染审计数据。
--   * 值由 AuditMetaObjectHandler 从当前 JWT 身份自动填充，业务代码无需感知。
--
-- 适用范围：全部继承 BaseEntity 的实体对应表（共 10 张）
--   注：t_ai_conversation 不继承 BaseEntity（自带 createTime），故不在列表中。
-- ============================================================

ALTER TABLE t_user
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';

ALTER TABLE t_producer_enterprise
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';

ALTER TABLE t_disposer_enterprise
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';

ALTER TABLE t_waste_info
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';

ALTER TABLE t_waste_category
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';

ALTER TABLE t_disposal_order
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';

ALTER TABLE t_disposal_product
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';

ALTER TABLE t_transport_route
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';

ALTER TABLE t_knowledge_base
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';

ALTER TABLE t_knowledge_document
    ADD COLUMN created_by BIGINT NULL COMMENT '创建人用户ID（审计）',
    ADD COLUMN updated_by BIGINT NULL COMMENT '最后更新人用户ID（审计）';
