-- ============================================================================
-- V7：企业成员（一家企业多个员工账号）+ AI 记忆落库 + 记忆转交审计
-- ============================================================================
-- 背景：多轮记忆此前按 userId 私有地放在进程内存里（重启即丢、多实例不共享），
--       而企业侧并不存在「一家企业多个员工账号」的模型 ——
--       t_producer_enterprise.user_id / t_disposer_enterprise.user_id 是「一个企业一个账号」
--       的单点绑定，t_user.enterprise_id 从未被运行时代码写入过（只在 seed.sql 里手工 UPDATE 过）。
--       本迁移补上成员表，并把记忆落到数据库，使「同企业内手动转交」成为可能。
--
-- 表中不存企业名：企业名会改，历史计量/记忆行必须保持可审计（显示名在查询时反查）。
-- 所有新表都不做逻辑删除：成员用 status 停用（保留历史以便审计），记忆与转交记录是流水。
-- ============================================================================

-- 企业成员：一家企业可以有多个员工账号 --------------------------------------
-- (enterprise_type, enterprise_id) 是二元组：产生企业与处置企业分属两张表，
-- id 空间彼此独立（产生企业 1 ≠ 处置企业 1），只存 id 会把两家企业的人混在一起。
-- 不把成员关系写回 t_user.enterprise_id：该列是历史遗留的弱关联（无外键、运行时从不写），
-- 一旦启用就会与 k_username 唯一约束下的「一个账号一个企业」假定纠缠不清。
CREATE TABLE IF NOT EXISTS t_enterprise_member
(
    id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    enterprise_type VARCHAR(20)  NOT NULL COMMENT '企业类型：PRODUCER=产生企业 / DISPOSER=处置企业',
    enterprise_id   BIGINT       NOT NULL COMMENT '企业ID（对应类型表主键，不是用户ID）',
    user_id         BIGINT       NOT NULL COMMENT '成员用户ID（t_user.id）',
    member_role     VARCHAR(20)  NOT NULL DEFAULT 'STAFF' COMMENT '成员角色：ADMIN=企业管理员 / STAFF=普通员工',
    status          TINYINT      NOT NULL DEFAULT 1 COMMENT '状态：1=正常 / 0=已停用（停用不删行，保留审计）',
    create_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    created_by      BIGINT       NULL COMMENT '创建人用户ID',
    updated_by      BIGINT       NULL COMMENT '更新人用户ID',
    PRIMARY KEY (id),
    UNIQUE KEY uk_ent_user (enterprise_type, enterprise_id, user_id) COMMENT '同一企业内一个账号只能有一条成员记录',
    KEY idx_user_id (user_id) COMMENT '按用户反查其所属企业'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='企业成员（B 端：一家企业多个员工账号）';

-- AI 多轮记忆消息（替代原进程内存实现） --------------------------------------
-- conversation_id 当前由 ChatServiceImpl 拼成 'user:<userId>'，即记忆按人私有。
-- 转交就是把 conversation_id 从 'user:<甲>' 整体改成 'user:<乙>'（单条 UPDATE 原子完成）。
-- 用自增 id 排序而不是 create_time：同一毫秒内的两条消息用时间排序会不稳定，
-- 而 ask/answer 的顺序错一次，模型看到的上下文就是错的。
-- content 用 MEDIUMTEXT：答案里可能带引用片段，TEXT（64KB）在多轮长答时不够。
CREATE TABLE IF NOT EXISTS t_ai_memory_message
(
    id              BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键（同时是消息顺序）',
    conversation_id VARCHAR(64) NOT NULL COMMENT '会话ID，当前为 user:<userId>',
    message_type    VARCHAR(20) NOT NULL COMMENT '消息类型：USER / ASSISTANT / SYSTEM / TOOL',
    content         MEDIUMTEXT  NOT NULL COMMENT '消息内容',
    create_time     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (id),
    KEY idx_conversation (conversation_id, id) COMMENT '按会话按序取消息；转交时按 conversation_id 批量改'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='AI 多轮记忆消息（原进程内存，现落库）';

-- AI 记忆转交审计 ------------------------------------------------------------
-- 记忆里可能含企业经营数据，转交是「把一个人的上下文交给另一个人」，
-- 必须留下 who/when/from/to/多少条 —— 出问题时要能回答「这条上下文是怎么到他那儿的」。
-- 只记用户ID不记用户名：用户名会改（同上，显示名查询时反查）。
CREATE TABLE IF NOT EXISTS t_ai_memory_handover
(
    id               BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    enterprise_type  VARCHAR(20) NOT NULL COMMENT '企业类型：PRODUCER / DISPOSER',
    enterprise_id    BIGINT      NOT NULL COMMENT '企业ID',
    from_user_id     BIGINT      NOT NULL COMMENT '交出方用户ID（离职员工）',
    to_user_id       BIGINT      NOT NULL COMMENT '接收方用户ID（同企业同事）',
    moved_messages   INT         NOT NULL DEFAULT 0 COMMENT '实际迁移的消息条数（0 表示对方本来就没有记忆）',
    operator_user_id BIGINT      NOT NULL COMMENT '操作人用户ID（必须是该企业的管理员）',
    create_time      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '转交时间',
    PRIMARY KEY (id),
    KEY idx_ent_time (enterprise_type, enterprise_id, create_time) COMMENT '按企业查转交历史',
    KEY idx_from_user (from_user_id) COMMENT '按交出方查（离职员工可能被多次转交）'
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT ='AI 记忆转交审计';
