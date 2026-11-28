-- notify_task 存量库升级脚本（回调抢占 + 索引 + 参数扩容）
-- 用法：仅对已上线的库执行一次（全新库直接执行 group_buy_market.sql 即可，无需本脚本）

ALTER TABLE `notify_task`
  ADD COLUMN `version` int NOT NULL DEFAULT '0' COMMENT '乐观锁版本号（回调抢占用，抢占即+1）' AFTER `notify_status`;

ALTER TABLE `notify_task`
  MODIFY COLUMN `notify_status` tinyint NOT NULL DEFAULT '0' COMMENT '回调状态【0初始、1完成、2重试、3失败、4处理中】';

ALTER TABLE `notify_task`
  MODIFY COLUMN `parameter_json` text NOT NULL COMMENT '参数对象';

ALTER TABLE `notify_task`
  ADD KEY `idx_status_create` (`notify_status`,`create_time`,`id`) USING BTREE;

-- 清理任务用：按 notify_status + update_time 过滤过期终态数据
ALTER TABLE `notify_task`
  ADD KEY `idx_status_update` (`notify_status`,`update_time`) USING BTREE;

-- MQ 迁移（RabbitMQ → RocketMQ）：notify_mq 语义由「routing key」变为「destination(topic:tag)」
-- 存量数据里存的是旧 routing key（topic.team_success），RocketMQ 不认，需要改成新 destination
UPDATE `notify_task`
SET `notify_mq` = 'group_buy_market:team_success'
WHERE `notify_mq` = 'topic.team_success';

UPDATE `notify_task`
SET `notify_mq` = 'group_buy_market:activity_config_changed'
WHERE `notify_mq` = 'topic.activity_config_changed';
