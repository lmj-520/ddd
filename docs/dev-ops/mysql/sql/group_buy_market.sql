/*
 拼团营销平台 —— 数据库初始化脚本（group_buy_market）

 库表划分：
   运营配置域  crowd_tags / crowd_tags_detail / crowd_tags_task
               group_buy_activity / group_buy_discount
   渠道投放域  sku / sc_sku_activity          ← sc_sku_activity 为 2-6 节拆分新增
   交易域      group_buy_order / group_buy_order_list / group_buy_account / notify_task

 本次改动（对齐课程 2-6「拆分库表关联关系」）：
   1. group_buy_activity 删除 source / channel / goods_id 三列
      → 活动表只保留「活动定义」，不再被渠道维度污染
   2. 新增 sc_sku_activity 关联表
      → 承载「渠道 + 来源 + 商品 → 活动ID」的投放关系
      → 唯一键 (source, channel, goods_id)：一个渠道商品最多挂一个活动，
        一个活动可挂多个渠道商品（1:N），改活动配置不必复制投放关系
*/

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

CREATE database if NOT EXISTS `group_buy_market` default character set utf8mb4 collate utf8mb4_0900_ai_ci;
use `group_buy_market`;

-- ----------------------------
-- Table structure for crowd_tags 人群标签表
-- ----------------------------
DROP TABLE IF EXISTS `crowd_tags`;
CREATE TABLE `crowd_tags` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `tag_id` varchar(8) NOT NULL COMMENT '人群标签ID',
  `tag_name` varchar(64) NOT NULL COMMENT '人群标签名称',
  `tag_desc` varchar(256) NOT NULL COMMENT '人群标签描述',
  `statistics` int NOT NULL DEFAULT '0' COMMENT '人群标签统计数量',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_tag_id` (`tag_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='人群标签表';

-- ----------------------------
-- Table structure for crowd_tags_detail 人群标签明细表
-- ----------------------------
DROP TABLE IF EXISTS `crowd_tags_detail`;
CREATE TABLE `crowd_tags_detail` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `tag_id` varchar(8) NOT NULL COMMENT '人群标签ID',
  `user_id` varchar(16) NOT NULL COMMENT '用户ID',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_tag_user` (`tag_id`,`user_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='人群标签明细表';

-- ----------------------------
-- Table structure for crowd_tags_task 人群标签任务表
-- ----------------------------
DROP TABLE IF EXISTS `crowd_tags_task`;
CREATE TABLE `crowd_tags_task` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `tag_id` varchar(8) NOT NULL COMMENT '人群标签ID',
  `batch_id` varchar(8) NOT NULL COMMENT '批次ID（一次跑批的唯一标识）',
  `task_status` tinyint NOT NULL DEFAULT '0' COMMENT '任务状态（0初始态、1执行完成、2执行失败）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_batch_id` (`batch_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='人群标签任务表';

-- ----------------------------
-- Table structure for group_buy_activity 拼团活动表
-- 注意：已移除 source / channel / goods_id，渠道投放关系移至 sc_sku_activity
-- ----------------------------
DROP TABLE IF EXISTS `group_buy_activity`;
CREATE TABLE `group_buy_activity` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `activity_id` bigint NOT NULL COMMENT '活动ID（业务唯一标识）',
  `activity_name` varchar(64) NOT NULL COMMENT '活动名称',
  `discount_id` varchar(8) NOT NULL COMMENT '折扣ID（关联折扣配置表）',
  `group_type` tinyint NOT NULL DEFAULT '0' COMMENT '拼团方式（0自动成团、1达成目标拼团）',
  `take_limit_count` int NOT NULL DEFAULT '1' COMMENT '个人拼团次数限制',
  `target` int NOT NULL DEFAULT '1' COMMENT '拼团目标人数（成团人数）',
  `valid_time` int NOT NULL DEFAULT '15' COMMENT '拼团有效时长（单位：分钟）',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '活动状态（0创建、1生效、2过期、3废弃）',
  `start_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '活动开始时间',
  `end_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '活动结束时间',
  `tag_id` varchar(8) DEFAULT NULL COMMENT '人群标签规则ID（关联人群标签表）',
  `tag_scope` tinyint DEFAULT '0' COMMENT '人群标签限定范围（0不限人群、1限定人群可参与）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_activity_id` (`activity_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='拼团活动表';

-- ----------------------------
-- Table structure for group_buy_discount 折扣配置表
-- ----------------------------
DROP TABLE IF EXISTS `group_buy_discount`;
CREATE TABLE `group_buy_discount` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `discount_id` varchar(8) NOT NULL COMMENT '折扣ID',
  `discount_name` varchar(64) NOT NULL COMMENT '折扣标题',
  `discount_desc` varchar(256) NOT NULL COMMENT '折扣描述',
  `discount_type` tinyint NOT NULL DEFAULT '0' COMMENT '折扣类型（0:base 基础折扣、1:tag 人群折扣）',
  `market_plan` varchar(10) NOT NULL DEFAULT 'ZJ' COMMENT '优惠计划（ZJ:直减、ZK:折扣、N:N元购）',
  `market_expr` varchar(32) NOT NULL COMMENT '优惠表达式（如：10 表示直减10元 / 0.9 表示9折）',
  `tag_id` varchar(8) DEFAULT NULL COMMENT '人群标签ID（discount_type=1 时生效，命中人群额外优惠）',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  KEY `uq_discount_id` (`discount_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='折扣配置表';

-- ----------------------------
-- Table structure for sku 商品信息表
-- ----------------------------
DROP TABLE IF EXISTS `sku`;
CREATE TABLE `sku` (
  `id` int unsigned NOT NULL AUTO_INCREMENT COMMENT '自增ID',
  `source` varchar(8) NOT NULL COMMENT '渠道',
  `channel` varchar(8) NOT NULL COMMENT '来源',
  `goods_id` varchar(16) NOT NULL COMMENT '商品ID',
  `goods_name` varchar(128) NOT NULL COMMENT '商品名称',
  `original_price` decimal(10,2) NOT NULL COMMENT '商品价格',
  `image_url` varchar(255) DEFAULT NULL COMMENT '商品图片URL',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_goods_id` (`goods_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='商品信息';

-- ----------------------------
-- Table structure for sc_sku_activity 渠道商品活动配置关联表
-- 活动定义与渠道投放解耦后的关联关系表（课程 2-6 新增）
-- ----------------------------
DROP TABLE IF EXISTS `sc_sku_activity`;
CREATE TABLE `sc_sku_activity` (
  `id` int unsigned NOT NULL AUTO_INCREMENT COMMENT '自增ID',
  `source` varchar(8) NOT NULL COMMENT '渠道',
  `channel` varchar(8) NOT NULL COMMENT '来源',
  `activity_id` bigint NOT NULL COMMENT '活动ID（关联拼团活动表 activity_id）',
  `goods_id` varchar(16) NOT NULL COMMENT '商品ID',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_sc_goodsid` (`source`,`channel`,`goods_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='渠道商品活动配置关联表';

-- ----------------------------
-- Table structure for group_buy_order 用户拼单表（团维度）
-- ----------------------------
DROP TABLE IF EXISTS `group_buy_order`;
CREATE TABLE `group_buy_order` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `team_id` varchar(8) NOT NULL COMMENT '拼单组队ID（首次发起拼团时生成）',
  `activity_id` bigint NOT NULL COMMENT '活动ID',
  `source` varchar(8) NOT NULL COMMENT '渠道',
  `channel` varchar(8) NOT NULL COMMENT '来源',
  `original_price` decimal(8,2) NOT NULL COMMENT '原始价格',
  `deduction_price` decimal(8,2) NOT NULL COMMENT '优惠金额',
  `pay_price` decimal(8,2) NOT NULL COMMENT '支付价格（原始价-优惠）',
  `target_count` int NOT NULL DEFAULT '0' COMMENT '拼团目标人数',
  `complete_count` int NOT NULL DEFAULT '0' COMMENT '已支付完成人数',
  `lock_count` int NOT NULL DEFAULT '0' COMMENT '拼团锁定人数（占位）',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '拼团状态（0拼团中、1完成、2失败）',
  `start_time` datetime NOT NULL COMMENT '拼团开始时间',
  `end_time` datetime NOT NULL COMMENT '拼团结束时间',
  `valid_time` datetime NOT NULL COMMENT '拼团有效截止时间',
  `notify_type` varchar(8) NOT NULL DEFAULT 'HTTP' COMMENT '回调类型（HTTP、MQ）',
  `notify_url` varchar(512) DEFAULT NULL COMMENT '回调地址',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_team_id` (`team_id`) USING BTREE,
  KEY `idx_activity_id` (`activity_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户拼单表（团维度）';

-- ----------------------------
-- Table structure for group_buy_order_list 用户拼单明细（人维度）
-- ----------------------------
DROP TABLE IF EXISTS `group_buy_order_list`;
CREATE TABLE `group_buy_order_list` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `user_id` varchar(16) NOT NULL COMMENT '用户ID',
  `team_id` varchar(8) NOT NULL COMMENT '拼单组队ID',
  `order_id` varchar(16) NOT NULL COMMENT '订单ID（业务唯一）',
  `activity_id` bigint NOT NULL COMMENT '活动ID',
  `start_time` datetime NOT NULL COMMENT '拼团开始时间',
  `end_time` datetime NOT NULL COMMENT '拼团结束时间',
  `goods_id` varchar(16) NOT NULL COMMENT '商品ID',
  `source` varchar(8) NOT NULL COMMENT '渠道',
  `channel` varchar(8) NOT NULL COMMENT '来源',
  `original_price` decimal(8,2) NOT NULL COMMENT '原始价格',
  `deduction_price` decimal(8,2) NOT NULL COMMENT '优惠金额',
  `pay_price` decimal(8,2) NOT NULL COMMENT '支付价格',
  `status` tinyint NOT NULL DEFAULT '0' COMMENT '状态（0初始、1完成、2失败、3退单）',
  `out_trade_no` varchar(12) DEFAULT NULL COMMENT '外部交易单号（对接回调方）',
  `out_trade_time` datetime DEFAULT NULL COMMENT '外部交易时间',
  `biz_id` varchar(64) DEFAULT NULL COMMENT '业务防重ID',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_order_id` (`order_id`) USING BTREE,
  KEY `idx_team_id` (`team_id`) USING BTREE,
  KEY `idx_out_trade_no` (`out_trade_no`) USING BTREE,
  -- 参与次数校验高频查询：WHERE activity_id = ? AND user_id = ?
  -- 缺此索引时该语句走全表扫描（type=ALL），表越大越慢，实测 2.675ms -> 0.659ms
  KEY `idx_activity_user` (`activity_id`, `user_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户拼单明细';

-- ----------------------------
-- Table structure for group_buy_account 拼团账户表
-- ----------------------------
DROP TABLE IF EXISTS `group_buy_account`;
CREATE TABLE `group_buy_account` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `user_id` varchar(16) NOT NULL COMMENT '用户ID',
  `activity_id` bigint NOT NULL COMMENT '活动ID',
  `team_id` varchar(8) NOT NULL COMMENT '拼单组队ID',
  `order_id` varchar(16) NOT NULL COMMENT '订单ID',
  `out_trade_no` varchar(12) NOT NULL COMMENT '外部交易单号',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_out_trade_no` (`out_trade_no`) USING BTREE,
  KEY `idx_activity_user` (`activity_id`,`user_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='拼团账户表';

-- ----------------------------
-- Table structure for notify_task 回调任务表
-- ----------------------------
DROP TABLE IF EXISTS `notify_task`;
CREATE TABLE `notify_task` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `activity_id` bigint NOT NULL COMMENT '活动ID',
  `team_id` varchar(8) NOT NULL COMMENT '拼单组队ID',
  `notify_category` varchar(64) DEFAULT NULL COMMENT '回调种类',
  `notify_type` varchar(8) NOT NULL DEFAULT 'HTTP' COMMENT '回调类型（HTTP、MQ）',
  `notify_mq` varchar(32) DEFAULT NULL COMMENT '回调消息',
  `notify_url` varchar(128) DEFAULT NULL COMMENT '回调接口',
  `notify_count` int NOT NULL DEFAULT '0' COMMENT '回调次数',
  `notify_status` tinyint NOT NULL DEFAULT '0' COMMENT '回调状态【0初始、1完成、2重试、3失败、4处理中】',
  `version` int NOT NULL DEFAULT '0' COMMENT '乐观锁版本号（回调抢占用，抢占即+1）',
  `parameter_json` text NOT NULL COMMENT '参数对象',
  `uuid` varchar(128) NOT NULL COMMENT '唯一标识',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_uuid` (`uuid`) USING BTREE,
  KEY `idx_status_create` (`notify_status`,`create_time`,`id`) USING BTREE,
  KEY `idx_status_update` (`notify_status`,`update_time`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='回调任务表';

-- 渠道黑名单表：签约渠道下架后不记账（结算规则链 SC 节点校验）
DROP TABLE IF EXISTS `sc_black_intercept`;
CREATE TABLE `sc_black_intercept` (
  `id` bigint unsigned NOT NULL AUTO_INCREMENT COMMENT '自增主键',
  `source` varchar(32) NOT NULL COMMENT '来源',
  `channel` varchar(32) NOT NULL COMMENT '渠道',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uq_source_channel` (`source`,`channel`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='渠道黑名单表';

SET FOREIGN_KEY_CHECKS = 1;


-- ============================================================
-- 种子数据
-- ============================================================

-- 商品：原价 100，用于试算验证（直减 10 → 支付 90）
INSERT INTO `sku` (`id`, `source`, `channel`, `goods_id`, `goods_name`, `original_price`, `image_url`)
VALUES (1, 's01', 'c01', '9890001', '《手写MyBatis》新书', 100.00, '/img/goods-9890001.jpg');

-- 渠道投放关系：s01/c01 的 9890001 投放到活动 100123
-- 若同一活动要投放到第二个渠道，只需再插一行（如 's02','c02','9890002',100123），不必复制活动配置
INSERT INTO `sc_sku_activity` (`id`, `source`, `channel`, `activity_id`, `goods_id`)
VALUES (1, 's01', 'c01', 100123, '9890001');

-- 拼团活动：状态 1=生效，目标 3 人成团
-- tag_scope=1 限定人群：只有命中 tag_id 所指人群标签的用户可参与该活动
INSERT INTO `group_buy_activity`
  (`id`, `activity_id`, `activity_name`, `discount_id`, `group_type`, `take_limit_count`, `target`, `valid_time`, `status`, `start_time`, `end_time`, `tag_id`, `tag_scope`)
VALUES
  (1, 100123, '《手写MyBatis》新书拼团', 'ZJ00123', 0, 1, 3, 15, 1, '2026-10-01 00:00:00', '2026-12-31 23:59:59', 'tag001', 1);

-- 折扣配置：market_plan 必须与 Spring Bean 名一致（ZJ/MJ/ZK/N）
--   ZJ 直减：market_expr = 扣减金额
--   MJ 满减：market_expr = "阈值,扣减"（逗号分隔，如 '100,10'）
--   ZK 折扣：market_expr = 折扣率（如 0.9）
--   N  元购：market_expr = 支付金额
-- discount_type=1 人群优惠必须同时配 tag_id，否则不命中人群时无优惠
INSERT INTO `group_buy_discount`
  (`id`, `discount_id`, `discount_name`, `discount_desc`, `discount_type`, `market_plan`, `market_expr`, `tag_id`)
VALUES
  (1, 'ZJ00123', '直减10元', '直减10元', 0, 'ZJ', '10', NULL),
  (2, 'MJ00124', '满100减10', '满100减10元', 0, 'MJ', '100,10', NULL),
  (3, 'ZK00125', '九折', '打九折', 0, 'ZK', '0.9', NULL),
  (4, 'N00126', '1元购', '1元购', 0, 'N', '1', NULL),
  (5, 'ZJTAG01', '人群直减5元', '命中人群额外减5元', 1, 'ZJ', '5', 'tag001');

-- 人群标签：tag001 为跑批自动维护标签（statistics 由程序覆盖更新）
INSERT INTO `crowd_tags` (`id`, `tag_id`, `tag_name`, `tag_desc`, `statistics`)
VALUES (1, 'tag001', '近7天成团3次用户', '近7天内成功成团不少于3次的用户', 3);

INSERT INTO `crowd_tags_detail` (`id`, `tag_id`, `user_id`)
VALUES
  (1, 'tag001', 'user001'),
  (2, 'tag001', 'user002'),
  (3, 'tag001', 'user003');
