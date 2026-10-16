-- ==========================================
-- 京津冀典型固废综合管理系统 — 数据库建表脚本
-- 数据库名: solid_waste
-- ==========================================

CREATE DATABASE IF NOT EXISTS solid_waste DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE solid_waste;

-- 用户表
DROP TABLE IF EXISTS `t_user`;
CREATE TABLE `t_user` (
    `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '用户ID',
    `username` VARCHAR(50) NOT NULL COMMENT '用户名',
    `password` VARCHAR(255) NOT NULL COMMENT '密码(BCrypt加密)',
    `phone` VARCHAR(20) COMMENT '手机号',
    `email` VARCHAR(100) COMMENT '邮箱',
    `role` VARCHAR(20) NOT NULL DEFAULT 'PRODUCER' COMMENT '角色(PRODUCER:产生企业/DISPOSER:处置企业/ADMIN:管理员)',
    `enterprise_id` BIGINT COMMENT '关联企业ID',
    `status` TINYINT DEFAULT 1 COMMENT '状态(1:正常 0:禁用)',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_username` (`username`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='系统用户表';

-- 固废分类目录表
DROP TABLE IF EXISTS `t_waste_category`;
CREATE TABLE `t_waste_category` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `parent_id` BIGINT DEFAULT 0 COMMENT '父分类ID(0为一级)',
    `category_name` VARCHAR(50) NOT NULL COMMENT '分类名称',
    `category_code` VARCHAR(20) NOT NULL COMMENT '分类编码',
    `description` VARCHAR(255) COMMENT '分类描述',
    `sort_order` INT DEFAULT 0 COMMENT '排序',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code` (`category_code`),
    KEY `idx_parent` (`parent_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='固废分类目录';

-- 固废产生企业表
DROP TABLE IF EXISTS `t_producer_enterprise`;
CREATE TABLE `t_producer_enterprise` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `user_id` BIGINT NOT NULL COMMENT '关联用户ID',
    `enterprise_name` VARCHAR(100) NOT NULL COMMENT '企业名称',
    `credit_code` VARCHAR(50) COMMENT '统一社会信用代码',
    `address` VARCHAR(255) COMMENT '企业地址',
    `province` VARCHAR(20) COMMENT '省(京津冀)',
    `city` VARCHAR(30) COMMENT '市',
    `district` VARCHAR(30) COMMENT '区县',
    `longitude` DECIMAL(10,7) COMMENT '经度',
    `latitude` DECIMAL(10,7) COMMENT '纬度',
    `contact_person` VARCHAR(50) COMMENT '联系人',
    `contact_phone` VARCHAR(20) COMMENT '联系电话',
    `industry_type` VARCHAR(50) COMMENT '行业类型(钢铁/电力/建筑等)',
    `license_url` VARCHAR(255) COMMENT '营业执照URL',
    `status` TINYINT DEFAULT 1 COMMENT '状态(1:正常 0:禁用)',
    `audit_status` TINYINT DEFAULT 0 COMMENT '审核状态(0:待审 1:通过 2:驳回)',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_city` (`city`),
    KEY `idx_industry` (`industry_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='固废产生企业';

-- 固废处置企业表
DROP TABLE IF EXISTS `t_disposer_enterprise`;
CREATE TABLE `t_disposer_enterprise` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `user_id` BIGINT NOT NULL COMMENT '关联用户ID',
    `enterprise_name` VARCHAR(100) NOT NULL COMMENT '企业名称',
    `credit_code` VARCHAR(50) COMMENT '统一社会信用代码',
    `address` VARCHAR(255) COMMENT '企业地址',
    `province` VARCHAR(20) COMMENT '省(京津冀)',
    `city` VARCHAR(30) COMMENT '市',
    `district` VARCHAR(30) COMMENT '区县',
    `longitude` DECIMAL(10,7) COMMENT '经度',
    `latitude` DECIMAL(10,7) COMMENT '纬度',
    `contact_person` VARCHAR(50) COMMENT '联系人',
    `contact_phone` VARCHAR(20) COMMENT '联系电话',
    `disposal_capacity` DECIMAL(10,2) COMMENT '年处置能力(吨)',
    `disposal_types` VARCHAR(500) COMMENT '可处置固废类型(JSON数组)',
    `license_url` VARCHAR(255) COMMENT '处置许可证URL',
    `status` TINYINT DEFAULT 1,
    `audit_status` TINYINT DEFAULT 0,
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_city` (`city`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='固废处置企业';

-- 固废信息表
DROP TABLE IF EXISTS `t_waste_info`;
CREATE TABLE `t_waste_info` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `producer_id` BIGINT NOT NULL COMMENT '产生企业ID',
    `category_id` BIGINT NOT NULL COMMENT '固废分类ID',
    `waste_name` VARCHAR(100) NOT NULL COMMENT '固废名称',
    `waste_code` VARCHAR(50) COMMENT '固废编码',
    `quantity` DECIMAL(12,2) NOT NULL COMMENT '数量(吨)',
    `unit` VARCHAR(10) DEFAULT '吨' COMMENT '计量单位',
    `generation_cycle` VARCHAR(50) COMMENT '产生周期(一次性/日/周/月/年)',
    `storage_address` VARCHAR(255) COMMENT '存放地址',
    `longitude` DECIMAL(10,7) COMMENT '存放地经度',
    `latitude` DECIMAL(10,7) COMMENT '存放地纬度',
    `composition` TEXT COMMENT '主要成分',
    `hazard_level` TINYINT DEFAULT 1 COMMENT '危害等级(1:一般 2:关注 3:危险)',
    `images` VARCHAR(1000) COMMENT '实物图片(JSON数组)',
    `status` TINYINT DEFAULT 1 COMMENT '状态(1:待处置 2:处置中 3:已处置 0:已下架)',
    `publish_time` DATETIME COMMENT '发布时间',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_producer` (`producer_id`),
    KEY `idx_category` (`category_id`),
    KEY `idx_status` (`status`),
    KEY `idx_publish_time` (`publish_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='固废信息';

-- 处置订单表
DROP TABLE IF EXISTS `t_disposal_order`;
CREATE TABLE `t_disposal_order` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `order_no` VARCHAR(32) NOT NULL COMMENT '订单编号',
    `waste_id` BIGINT NOT NULL COMMENT '固废信息ID',
    `producer_id` BIGINT NOT NULL COMMENT '产生企业ID',
    `disposer_id` BIGINT NOT NULL COMMENT '处置企业ID',
    `plan_content` TEXT COMMENT '处置方案内容',
    `disposal_method` VARCHAR(100) COMMENT '处置方式(回收/填埋/焚烧/资源化)',
    `target_product` VARCHAR(200) COMMENT '再生产品描述',
    `quoted_price` DECIMAL(12,2) COMMENT '报价(元)',
    `agreed_quantity` DECIMAL(12,2) COMMENT '约定处置量(吨)',
    `transport_route` TEXT COMMENT '运输路线(JSON)',
    `estimated_distance` DECIMAL(8,2) COMMENT '预计距离(公里)',
    `estimated_cost` DECIMAL(10,2) COMMENT '预估运输成本(元)',
    `status` TINYINT DEFAULT 1 COMMENT '状态(1:待确认 2:已确认 3:运输中 4:处置中 5:已完成 6:已取消)',
    `complete_time` DATETIME COMMENT '完成时间',
    `rating` TINYINT COMMENT '评价(1-5星)',
    `remark` VARCHAR(500) COMMENT '评价备注',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_order_no` (`order_no`),
    KEY `idx_waste` (`waste_id`),
    KEY `idx_producer` (`producer_id`),
    KEY `idx_disposer` (`disposer_id`),
    KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='处置订单';

-- 运输路线记录表
DROP TABLE IF EXISTS `t_transport_route`;
CREATE TABLE `t_transport_route` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `origin_addr` VARCHAR(255) NOT NULL COMMENT '起点地址',
    `origin_lng` DECIMAL(10,7) NOT NULL COMMENT '起点经度',
    `origin_lat` DECIMAL(10,7) NOT NULL COMMENT '起点纬度',
    `dest_addr` VARCHAR(255) NOT NULL COMMENT '终点地址',
    `dest_lng` DECIMAL(10,7) NOT NULL COMMENT '终点经度',
    `dest_lat` DECIMAL(10,7) NOT NULL COMMENT '终点纬度',
    `distance_km` DECIMAL(8,2) COMMENT '距离(公里)',
    `estimated_hours` DECIMAL(5,2) COMMENT '预估耗时(小时)',
    `route_detail` TEXT COMMENT '路线详情(JSON)',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_od` (`origin_lng`, `origin_lat`, `dest_lng`, `dest_lat`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='运输路线记录';

-- 再生产品表
DROP TABLE IF EXISTS `t_disposal_product`;
CREATE TABLE `t_disposal_product` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `disposer_id` BIGINT NOT NULL COMMENT '处置企业ID',
    `product_name` VARCHAR(100) NOT NULL COMMENT '产品名称',
    `product_desc` VARCHAR(500) COMMENT '产品描述',
    `source_waste` VARCHAR(200) COMMENT '原料固废描述',
    `images` VARCHAR(1000) COMMENT '产品图片(JSON)',
    `status` TINYINT DEFAULT 1 COMMENT '状态(1:上架 0:下架)',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_disposer` (`disposer_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='再生产品';

-- ==========================================
-- AI 能力层数据表
-- ==========================================

-- 知识库表（多租户隔离：通过 workspace 区分）
DROP TABLE IF EXISTS `t_knowledge_base`;
CREATE TABLE `t_knowledge_base` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `name` VARCHAR(100) NOT NULL COMMENT '知识库名称',
    `description` VARCHAR(500) COMMENT '知识库描述',
    `workspace_id` BIGINT DEFAULT 0 COMMENT '所属工作空间(0为平台级知识库)',
    `status` TINYINT DEFAULT 1 COMMENT '状态(1:正常 0:停用)',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_workspace` (`workspace_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI知识库';

-- 知识文档表
DROP TABLE IF EXISTS `t_knowledge_document`;
CREATE TABLE `t_knowledge_document` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `kb_id` BIGINT NOT NULL COMMENT '关联知识库ID',
    `filename` VARCHAR(200) NOT NULL COMMENT '原始文件名',
    `content` MEDIUMTEXT COMMENT '文档原始文本',
    `chunk_count` INT DEFAULT 0 COMMENT '分段数量',
    `status` TINYINT DEFAULT 0 COMMENT '处理状态(0:处理中 1:已完成 2:失败)',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted` TINYINT DEFAULT 0,
    PRIMARY KEY (`id`),
    KEY `idx_kb` (`kb_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI知识文档';

-- AI 对话记录表
DROP TABLE IF EXISTS `t_ai_conversation`;
CREATE TABLE `t_ai_conversation` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `user_id` BIGINT NOT NULL COMMENT '用户ID',
    `session_id` VARCHAR(64) NOT NULL COMMENT '会话标识(UUID)',
    `question` TEXT COMMENT '用户问题',
    `answer` TEXT COMMENT 'AI回答',
    `sources` JSON COMMENT '引用来源(JSON数组，含doc_id/filename/chunk_text)',
    `model` VARCHAR(50) COMMENT '使用的模型名称',
    `create_time` DATETIME DEFAULT CURRENT_TIMESTAMP,
    KEY `idx_user` (`user_id`),
    KEY `idx_session` (`session_id`),
    PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI对话记录';

-- AI 用量月度计量表（按企业聚合，配额拦截与用量审计的唯一事实来源）
-- 详见 migration/V5__add_ai_usage_monthly.sql 的设计说明：
--   * (enterprise_type, enterprise_id) 是二元组：产生企业与处置企业是两套 id 空间，不可混用；
--   * stat_month 为 'yyyy-MM'（Asia/Shanghai），唯一键 uk_ent_month 让累加可以单语句原子完成；
--   * idx_stat_month 服务管理端月度报表（单条件查 stat_month，命中不了 uk_ent_month 的第三列），
--     见 migration/V6__add_ai_usage_month_index.sql；
--   * 不提供逻辑删除：删掉一行等于凭空多出配额。
DROP TABLE IF EXISTS `t_ai_usage_monthly`;
CREATE TABLE `t_ai_usage_monthly` (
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
    UNIQUE KEY `uk_ent_month` (`enterprise_type`, `enterprise_id`, `stat_month`),
    KEY `idx_stat_month` (`stat_month`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI用量月度计量(按企业)';

-- 企业成员表（B 端：一家企业多个员工账号）
-- 详见 migration/V7__add_enterprise_member_and_ai_memory.sql 的设计说明：
--   * (enterprise_type, enterprise_id) 是二元组，产生企业与处置企业的 id 空间彼此独立；
--   * 不写回 t_user.enterprise_id（历史遗留的弱关联，运行时从不写），归属一律查本表；
--   * 停用用 status=0 而不是删行，保留审计轨迹。
DROP TABLE IF EXISTS `t_enterprise_member`;
CREATE TABLE `t_enterprise_member` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `enterprise_type` VARCHAR(20) NOT NULL COMMENT '企业类型(PRODUCER/DISPOSER)',
    `enterprise_id` BIGINT NOT NULL COMMENT '企业ID(对应类型表的id)',
    `user_id` BIGINT NOT NULL COMMENT '成员用户ID',
    `member_role` VARCHAR(20) NOT NULL DEFAULT 'STAFF' COMMENT '成员角色(ADMIN/STAFF)',
    `status` TINYINT NOT NULL DEFAULT 1 COMMENT '状态(1:正常/0:已停用)',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `created_by` BIGINT NULL COMMENT '创建人用户ID',
    `updated_by` BIGINT NULL COMMENT '更新人用户ID',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ent_user` (`enterprise_type`, `enterprise_id`, `user_id`),
    KEY `idx_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='企业成员(一家企业多个员工账号)';

-- AI 多轮记忆消息表（替代原进程内存实现）
-- 详见 migration/V7__add_enterprise_member_and_ai_memory.sql 的设计说明：
--   * conversation_id 当前为 'user:<userId>'，记忆按人私有；转交即整体改这个前缀；
--   * 用自增 id 排序而非 create_time，避免同毫秒内的顺序不稳定；
--   * 不做逻辑删除：记忆是流水，且删一行会让转交审计对不上账。
DROP TABLE IF EXISTS `t_ai_memory_message`;
CREATE TABLE `t_ai_memory_message` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `conversation_id` VARCHAR(64) NOT NULL COMMENT '会话ID(user:<userId>)',
    `message_type` VARCHAR(20) NOT NULL COMMENT '消息类型(USER/ASSISTANT/SYSTEM/TOOL)',
    `content` MEDIUMTEXT NOT NULL COMMENT '消息内容',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_conversation` (`conversation_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI多轮记忆消息(落库)';

-- AI 记忆转交审计表
-- 记忆里可能含企业经营数据，转交必须可回溯：who/when/from/to/多少条。
DROP TABLE IF EXISTS `t_ai_memory_handover`;
CREATE TABLE `t_ai_memory_handover` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `enterprise_type` VARCHAR(20) NOT NULL COMMENT '企业类型(PRODUCER/DISPOSER)',
    `enterprise_id` BIGINT NOT NULL COMMENT '企业ID',
    `from_user_id` BIGINT NOT NULL COMMENT '交出方用户ID',
    `to_user_id` BIGINT NOT NULL COMMENT '接收方用户ID',
    `moved_messages` INT NOT NULL DEFAULT 0 COMMENT '迁移的消息条数',
    `operator_user_id` BIGINT NOT NULL COMMENT '操作人用户ID(企业管理员)',
    `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_ent_time` (`enterprise_type`, `enterprise_id`, `create_time`),
    KEY `idx_from_user` (`from_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI记忆转交审计';
