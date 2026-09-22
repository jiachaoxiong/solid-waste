-- ============================================================
-- V1 基线：初始表结构 + 基础字典数据
--
-- 内容来源：对 P1-3 之前的数据库结构执行 mysqldump 导出，
--           并附带 t_waste_category 的 25 条固废分类字典数据
--           （字典数据属于系统运行的基础数据，需随建库一并初始化）。
--
-- 注意：本文件是**基线**。已有数据库在首次启动时会被 Flyway 标记为
--       已应用（spring.flyway.baseline-version=1），不会重复执行；
--       全新数据库则会完整执行 V1 + 后续所有迁移。
--
-- 生成方式（如需重新生成）：
--   mysqldump --no-data --skip-comments --skip-add-drop-table \
--             --default-character-set=utf8mb4 solid_waste > V1_schema.sql
--   mysqldump --no-create-info --skip-comments --skip-add-drop-table \
--             --default-character-set=utf8mb4 solid_waste t_waste_category > V1_data.sql
-- ============================================================

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_ai_conversation` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `user_id` bigint(20) NOT NULL COMMENT '用户ID',
  `session_id` varchar(64) NOT NULL COMMENT '会话ID',
  `question` text NOT NULL COMMENT '用户问题',
  `answer` text COMMENT 'AI回答',
  `sources` json DEFAULT NULL COMMENT '参考来源（JSON格式）',
  `model` varchar(64) DEFAULT 'deepseek-chat' COMMENT '使用的模型',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  PRIMARY KEY (`id`),
  KEY `idx_user_id` (`user_id`),
  KEY `idx_session_id` (`session_id`)
) ENGINE=InnoDB AUTO_INCREMENT=41 DEFAULT CHARSET=utf8mb4 COMMENT='AI对话记录表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_disposal_order` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `order_no` varchar(32) NOT NULL COMMENT '订单编号',
  `waste_id` bigint(20) NOT NULL COMMENT '固废信息ID',
  `producer_id` bigint(20) NOT NULL COMMENT '产生企业ID',
  `disposer_id` bigint(20) NOT NULL COMMENT '处置企业ID',
  `plan_content` text COMMENT '处置方案内容',
  `disposal_method` varchar(100) DEFAULT NULL COMMENT '处置方式(回收/填埋/焚烧/资源化)',
  `target_product` varchar(200) DEFAULT NULL COMMENT '再生产品描述',
  `quoted_price` decimal(12,2) DEFAULT NULL COMMENT '报价(元)',
  `agreed_quantity` decimal(12,2) DEFAULT NULL COMMENT '约定处置量(吨)',
  `transport_route` text COMMENT '运输路线(JSON)',
  `estimated_distance` decimal(8,2) DEFAULT NULL COMMENT '预计距离(公里)',
  `estimated_cost` decimal(10,2) DEFAULT NULL COMMENT '预估运输成本(元)',
  `status` tinyint(4) DEFAULT '1' COMMENT '状态(1:待确认 2:已确认 3:运输中 4:处置中 5:已完成 6:已取消)',
  `complete_time` datetime DEFAULT NULL COMMENT '完成时间',
  `rating` tinyint(4) DEFAULT NULL COMMENT '评价(1-5星)',
  `remark` varchar(500) DEFAULT NULL COMMENT '评价备注',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(4) DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_order_no` (`order_no`),
  KEY `idx_waste` (`waste_id`),
  KEY `idx_producer` (`producer_id`),
  KEY `idx_disposer` (`disposer_id`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=32 DEFAULT CHARSET=utf8mb4 COMMENT='处置订单';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_disposal_product` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `disposer_id` bigint(20) NOT NULL COMMENT '处置企业ID',
  `product_name` varchar(100) NOT NULL COMMENT '产品名称',
  `product_desc` varchar(500) DEFAULT NULL COMMENT '产品描述',
  `source_waste` varchar(200) DEFAULT NULL COMMENT '原料固废描述',
  `images` varchar(1000) DEFAULT NULL COMMENT '产品图片(JSON)',
  `status` tinyint(4) DEFAULT '1' COMMENT '状态(1:上架 0:下架)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(4) DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_disposer` (`disposer_id`)
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COMMENT='再生产品';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_disposer_enterprise` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `user_id` bigint(20) NOT NULL COMMENT '鍏宠仈鐢ㄦ埛ID',
  `enterprise_name` varchar(100) NOT NULL COMMENT '浼佷笟鍚嶇О',
  `credit_code` varchar(50) DEFAULT NULL COMMENT '缁熶竴绀句細淇＄敤浠ｇ爜',
  `address` varchar(255) DEFAULT NULL COMMENT '浼佷笟鍦板潃',
  `province` varchar(20) DEFAULT NULL COMMENT '鐪?浜?触鍐?',
  `city` varchar(30) DEFAULT NULL COMMENT '甯',
  `district` varchar(30) DEFAULT NULL COMMENT '鍖哄幙',
  `longitude` decimal(10,7) DEFAULT NULL COMMENT '缁忓害',
  `latitude` decimal(10,7) DEFAULT NULL COMMENT '绾?害',
  `contact_person` varchar(50) DEFAULT NULL COMMENT '鑱旂郴浜',
  `contact_phone` varchar(20) DEFAULT NULL COMMENT '鑱旂郴鐢佃瘽',
  `disposal_capacity` decimal(10,2) DEFAULT NULL COMMENT '骞村?缃?兘鍔?鍚?',
  `disposal_types` varchar(500) DEFAULT NULL COMMENT '鍙??缃?浐搴熺被鍨?JSON鏁扮粍)',
  `license_url` varchar(255) DEFAULT NULL COMMENT '澶勭疆璁稿彲璇乁RL',
  `status` tinyint(4) DEFAULT '1',
  `audit_status` tinyint(4) DEFAULT '0',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(4) DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_city` (`city`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COMMENT='鍥哄簾澶勭疆浼佷笟';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_knowledge_base` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `name` varchar(128) NOT NULL COMMENT '知识库名称',
  `description` varchar(512) DEFAULT NULL COMMENT '知识库描述',
  `workspace_id` bigint(20) NOT NULL COMMENT '工作空间ID（多租户）',
  `status` tinyint(4) DEFAULT '1' COMMENT '状态：0-禁用，1-启用',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint(4) DEFAULT '0' COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  KEY `idx_workspace_id` (`workspace_id`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COMMENT='知识库表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_knowledge_document` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键ID',
  `kb_id` bigint(20) NOT NULL COMMENT '知识库ID',
  `filename` varchar(255) NOT NULL COMMENT '文件名',
  `content` mediumtext COMMENT '原始内容',
  `chunk_count` int(11) DEFAULT '0' COMMENT '分块数量',
  `status` tinyint(4) DEFAULT '0' COMMENT '状态：0-处理中，1-已就绪，2-失败',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` tinyint(4) DEFAULT '0' COMMENT '逻辑删除',
  PRIMARY KEY (`id`),
  KEY `idx_kb_id` (`kb_id`)
) ENGINE=InnoDB AUTO_INCREMENT=14 DEFAULT CHARSET=utf8mb4 COMMENT='知识库文档表';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_producer_enterprise` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `user_id` bigint(20) NOT NULL COMMENT '鍏宠仈鐢ㄦ埛ID',
  `enterprise_name` varchar(100) NOT NULL COMMENT '浼佷笟鍚嶇О',
  `credit_code` varchar(50) DEFAULT NULL COMMENT '缁熶竴绀句細淇＄敤浠ｇ爜',
  `address` varchar(255) DEFAULT NULL COMMENT '浼佷笟鍦板潃',
  `province` varchar(20) DEFAULT NULL COMMENT '鐪?浜?触鍐?',
  `city` varchar(30) DEFAULT NULL COMMENT '甯',
  `district` varchar(30) DEFAULT NULL COMMENT '鍖哄幙',
  `longitude` decimal(10,7) DEFAULT NULL COMMENT '缁忓害',
  `latitude` decimal(10,7) DEFAULT NULL COMMENT '绾?害',
  `contact_person` varchar(50) DEFAULT NULL COMMENT '鑱旂郴浜',
  `contact_phone` varchar(20) DEFAULT NULL COMMENT '鑱旂郴鐢佃瘽',
  `industry_type` varchar(50) DEFAULT NULL COMMENT '琛屼笟绫诲瀷(閽㈤搧/鐢靛姏/寤虹瓚绛?',
  `license_url` varchar(255) DEFAULT NULL COMMENT '钀ヤ笟鎵х収URL',
  `status` tinyint(4) DEFAULT '1' COMMENT '鐘舵?(1:姝ｅ父 0:绂佺敤)',
  `audit_status` tinyint(4) DEFAULT '0' COMMENT '瀹℃牳鐘舵?(0:寰呭? 1:閫氳繃 2:椹冲洖)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(4) DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_city` (`city`),
  KEY `idx_industry` (`industry_type`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COMMENT='鍥哄簾浜х敓浼佷笟';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_transport_route` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `origin_addr` varchar(255) NOT NULL COMMENT '起点地址',
  `origin_lng` decimal(10,7) NOT NULL COMMENT '起点经度',
  `origin_lat` decimal(10,7) NOT NULL COMMENT '起点纬度',
  `dest_addr` varchar(255) NOT NULL COMMENT '终点地址',
  `dest_lng` decimal(10,7) NOT NULL COMMENT '终点经度',
  `dest_lat` decimal(10,7) NOT NULL COMMENT '终点纬度',
  `distance_km` decimal(8,2) DEFAULT NULL COMMENT '距离(公里)',
  `estimated_hours` decimal(5,2) DEFAULT NULL COMMENT '预估耗时(小时)',
  `route_detail` text COMMENT '路线详情(JSON)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(4) DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_od` (`origin_lng`,`origin_lat`,`dest_lng`,`dest_lat`)
) ENGINE=InnoDB AUTO_INCREMENT=25 DEFAULT CHARSET=utf8mb4 COMMENT='运输路线记录';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_user` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '鐢ㄦ埛ID',
  `username` varchar(50) NOT NULL COMMENT '鐢ㄦ埛鍚',
  `password` varchar(255) NOT NULL COMMENT '瀵嗙爜(BCrypt鍔犲瘑)',
  `phone` varchar(20) DEFAULT NULL COMMENT '鎵嬫満鍙',
  `email` varchar(100) DEFAULT NULL COMMENT '閭??',
  `role` varchar(20) NOT NULL DEFAULT 'PRODUCER' COMMENT '瑙掕壊(PRODUCER:浜х敓浼佷笟/DISPOSER:澶勭疆浼佷笟/ADMIN:绠＄悊鍛?',
  `enterprise_id` bigint(20) DEFAULT NULL COMMENT '鍏宠仈浼佷笟ID',
  `status` tinyint(4) DEFAULT '1' COMMENT '鐘舵?(1:姝ｅ父 0:绂佺敤)',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(4) DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_username` (`username`)
) ENGINE=InnoDB AUTO_INCREMENT=45 DEFAULT CHARSET=utf8mb4 COMMENT='绯荤粺鐢ㄦ埛琛';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_waste_category` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `parent_id` bigint(20) DEFAULT '0' COMMENT '鐖跺垎绫籌D(0涓轰竴绾?',
  `category_name` varchar(50) NOT NULL COMMENT '鍒嗙被鍚嶇О',
  `category_code` varchar(20) NOT NULL COMMENT '鍒嗙被缂栫爜',
  `description` varchar(255) DEFAULT NULL COMMENT '鍒嗙被鎻忚堪',
  `sort_order` int(11) DEFAULT '0' COMMENT '鎺掑簭',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(4) DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_code` (`category_code`),
  KEY `idx_parent` (`parent_id`)
) ENGINE=InnoDB AUTO_INCREMENT=26 DEFAULT CHARSET=utf8mb4 COMMENT='鍥哄簾鍒嗙被鐩?綍';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!40101 SET character_set_client = utf8 */;
CREATE TABLE `t_waste_info` (
  `id` bigint(20) NOT NULL AUTO_INCREMENT,
  `producer_id` bigint(20) NOT NULL COMMENT '产生企业ID',
  `category_id` bigint(20) NOT NULL COMMENT '固废分类ID',
  `waste_name` varchar(100) NOT NULL COMMENT '固废名称',
  `waste_code` varchar(50) DEFAULT NULL COMMENT '固废编码',
  `quantity` decimal(12,2) NOT NULL COMMENT '数量(吨)',
  `unit` varchar(10) DEFAULT '吨' COMMENT '计量单位',
  `generation_cycle` varchar(50) DEFAULT NULL COMMENT '产生周期',
  `storage_address` varchar(255) DEFAULT NULL COMMENT '存放地址',
  `longitude` decimal(10,7) DEFAULT NULL COMMENT '存放地经度',
  `latitude` decimal(10,7) DEFAULT NULL COMMENT '存放地纬度',
  `composition` text COMMENT '主要成分',
  `hazard_level` tinyint(4) DEFAULT '1' COMMENT '危害等级',
  `images` varchar(1000) DEFAULT NULL COMMENT '实物图片',
  `status` tinyint(4) DEFAULT '1' COMMENT '状态',
  `publish_time` datetime DEFAULT NULL COMMENT '发布时间',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted` tinyint(4) DEFAULT '0',
  PRIMARY KEY (`id`),
  KEY `idx_producer` (`producer_id`),
  KEY `idx_category` (`category_id`),
  KEY `idx_status` (`status`),
  KEY `idx_publish_time` (`publish_time`)
) ENGINE=InnoDB AUTO_INCREMENT=18 DEFAULT CHARSET=utf8mb4 COMMENT='固废信息';
/*!40101 SET character_set_client = @saved_cs_client */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;




/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!40101 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

LOCK TABLES `t_waste_category` WRITE;
/*!40000 ALTER TABLE `t_waste_category` DISABLE KEYS */;
INSERT INTO `t_waste_category` VALUES (1,0,'工业固废','GY','工业生产过程中产生的固体废物',1,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(2,1,'钢渣','GY-GZ','钢铁冶炼产生的炉渣',1,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(3,1,'粉煤灰','GY-FMH','燃煤电厂排出的飞灰',2,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(4,1,'脱硫石膏','GY-TLSG','烟气脱硫产生的石膏',3,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(5,1,'煤矸石','GY-MGS','采煤和洗煤过程中产生的固体废物',4,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(6,1,'冶金渣','GY-YJZ','有色金属冶炼废渣',5,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(7,0,'建筑垃圾','JZ','建筑施工和拆除产生的废弃物',2,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(8,7,'废弃混凝土','JZ-HNT','拆除产生的混凝土块',1,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(9,7,'废砖瓦','JZ-FZW','拆除产生的砖瓦碎片',2,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(10,7,'渣土','JZ-ZT','基础施工产生的弃土',3,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(11,0,'生活垃圾','SH','城市居民生活产生的固体废物',3,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(12,11,'餐厨垃圾','SH-CC','餐饮产生的厨余废弃物',1,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(13,11,'废旧塑料','SH-FSL','废弃塑料制品',2,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(14,0,'危险废物','HW','列入国家危险废物名录的固体废物',4,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(15,14,'废酸','HW-FS','工业生产产生的废酸液',1,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(16,14,'废碱','HW-FJ','工业生产产生的废碱液',2,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(17,1,'炉渣','GY-LZ','燃煤锅炉和冶金炉产生的废渣',6,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(18,1,'废催化剂','GY-FCH','化工生产产生的废催化剂',7,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(19,1,'废耐火材料','GY-NHC','高温窑炉拆除的废耐火砖及浇注料',8,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(20,1,'除尘灰','GY-CCH','烟气除尘系统收集的粉尘',9,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(21,14,'废有机溶剂','HW-YJRJ','工业生产过程中产生的废有机溶剂',3,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(22,14,'废活性炭','HW-HXT','废气治理产生的废活性炭',4,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(23,14,'废矿物油','HW-KSY','废变压器油、废润滑油等',5,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(24,14,'废乳化液','HW-RHY','金属加工过程中产生的废乳化液',6,'2026-06-26 16:14:41','2026-06-26 16:14:41',0),(25,7,'废弃沥青混合料','JZ-LQ','道路翻修产生的废旧沥青混合料',4,'2026-06-26 16:14:41','2026-06-26 16:14:41',0);
/*!40000 ALTER TABLE `t_waste_category` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

