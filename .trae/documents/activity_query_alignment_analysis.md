# 活动查询链路：课程 2-6 之后的做法与我们的现状对照

> 本文仅为分析记录，**未改动任何代码**。等待决策后再动手。

## Context

课程第 2-6 节「拆分库表关联关系」把活动查询从「按 source + channel 直查 `group_buy_activity`」
改成了「先查关联表 `sc_sku_activity` 拿到 activityId，再按 activityId 查 `group_buy_activity`」。

我们项目目前仍是旧写法。本文的目的是把课程做法讲透、把我们现状逐项对照、列清风险，
供后续决定「保持现状 / 局部对齐 / 完全对齐」。

***

## 一、课程 2-6 之后的完整做法

### 1. 库表层：拆成「活动定义」+「渠道投放」两张表

`group_buy_activity`（活动定义，**不再带渠道字段**）：

```sql
CREATE TABLE `group_buy_activity` (
  `activity_id` bigint NOT NULL COMMENT '活动ID',
  `activity_name` varchar(128) NOT NULL,
  `discount_id` varchar(8) NOT NULL,
  `group_type`, `take_limit_count`, `target`, `valid_time`,
  `status`, `start_time`, `end_time`, `tag_id`, `tag_scope`,
  UNIQUE KEY `uq_activity_id` (`activity_id`)
);
```

`sc_sku_activity`（渠道商品活动配置关联表，**纯关联关系**）：

```sql
CREATE TABLE `sc_sku_activity` (
  `source` varchar(8), `channel` varchar(8),
  `activity_id` bigint NOT NULL,
  `goods_id` varchar(16) NOT NULL,
  UNIQUE KEY `uq_sc_goodsid` (`source`,`channel`,`goods_id`)
);
```

唯一键 `(source, channel, goods_id)` 的含义是：

* **一个渠道商品最多挂一个活动**（防重）

* **一个活动可挂多个渠道商品**（一对多）——这是拆表的核心收益

版本演进证据（官方 SQL 目录）：

* `sql-bak/2-5-group_buy_market.sql`：`group_buy_activity` **还带** `source/channel/goods_id`

* `sql-bak/2-6-group_buy_market.sql`：三列被移除，新增 `sc_sku_activity`

* `mysql/sql/2-29-group_buy_market.sql`（最新版）：形态定型

### 2. 领域接口层：仓储方法拆成两个

官方 `IActivityRepository`（`group-buy-market-domain/.../activity/adapter/repository/`）：

```java
GroupBuyActivityDiscountVO queryGroupBuyActivityDiscountVO(Long activityId);              // 按 id 查活动+折扣，带 status=1
SCSkuActivityVO querySCSkuActivityBySCGoodsId(String source, String channel, String goodsId); // 查关联表换 id
```

对应 SQL（`group_buy_activity_mapper.xml` / `sc_sku_activity_mapper.xml`）：

```xml
<!-- 活动：按 id 且只取生效的 -->
select ... from group_buy_activity where activity_id = #{activityId} and status = 1

<!-- 关联表：渠道+商品 换 activity_id -->
select source, channel, activity_id, goods_id from sc_sku_activity
where goods_id = #{goodsId} and source = #{source} and channel = #{channel}
```

### 3. 责任树层：两段式查询，activityId 可选短路

官方 `QueryGroupBuyActivityDiscountVOThreadTask`：

```java
Long availableActivityId = activityId;
if (null == activityId) {                                  // 传了 id 就跳过第一段
    SCSkuActivityVO vo = repo.querySCSkuActivityBySCGoodsId(source, channel, goodsId);
    if (null == vo) return null;
    availableActivityId = vo.getActivityId();
}
return repo.queryGroupBuyActivityDiscountVO(availableActivityId);  // 按 id 查
```

配套 `MarketProductEntity` 多一个**可选**字段：

```java
public class MarketProductEntity {
    private Long activityId;   // 可选
    private String userId;
    private String goodsId;
    private String source;
    private String channel;
}
```

### 4. 调用方层：两个入口的区别（这是拆表的真正动机）

| 入口                                                          | 传 activityId？                        | 走哪条路                                | 场景                        |
| ----------------------------------------------------------- | ------------------------------------ | ----------------------------------- | ------------------------- |
| `MarketIndexController.queryGroupBuyMarket_config`（首页/商品详情） | **不传**                               | 查 `sc_sku_activity` 换 id → 按 id 查活动 | 用户从渠道链接进来，不知道活动 id        |
| `MarketTradeController.lock_market_pay_order`（锁单）           | **必传**（`null == activityId` 直接报参数错误） | 直接按 id 查活动                          | 交易域从一开始就是 activity\_id 维度 |

### 5. 交易域层：主键统一到 activity\_id

官方 `2-29` 库的订单表都带 `activity_id`：

```sql
group_buy_order       ( team_id, activity_id, source, channel, ... )
group_buy_order_list  ( user_id, team_id, order_id, activity_id, ... )
```

交易域仓储也是按 id 反查活动：`TradeRepository.queryGroupBuyActivityEntityByActivityId(activityId)`
（走 `queryGroupBuyActivityByActivityId`，不过滤 status）。

**关键点**：渠道信息在锁单时冗余落到订单表，**不再依赖活动表反查**。

### 6. 缓存层：key 用 id 维度

官方 `ActivityRepository` 走 `getFromCacheOrDb`：

```java
GroupBuyActivity  r = getFromCacheOrDb(GroupBuyActivity.cacheRedisKey(activityId),  () -> dao.queryValidGroupBuyActivityId(activityId));
GroupBuyDiscount  r = getFromCacheOrDb(GroupBuyDiscount.cacheRedisKey(discountId), () -> dao.queryGroupBuyActivityDiscountByDiscountId(discountId));
```

缓存 key 是 `activityId` / `discountId`，**不是渠道组合** —— 这是拆表的第二个收益。

### 7. 节点职责（2-6 之后的最终版，非 2-6 本节内容）

官方最终版 `SwitchNode` **不做活动闸门**，只做 DCC 降级 / 切量判断：

```java
if (repository.downgradeSwitch()) throw new AppException(E0003);
if (!repository.cutRange(userId))  throw new AppException(E0004);
```

活动查询挪到 `MarketNode.multiThread`，与「查商品」**并行**执行。
→ 课程最终版链路：`RootNode → SwitchNode(DCC) → MarketNode(并行查活动+商品+算折扣) → EndNode`

***

## 二、我们的现状逐项对照

| 维度                    | 我们（现状）                                                                   | 课程 2-6 之后                                                                                    |
| --------------------- | ------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------- |
| 活动表字段                 | 带 `source/channel/goods_id`（`GroupBuyActivityPO` L30-36）                 | 三列已移除                                                                                        |
| 关联表                   | **无** `sc_sku_activity`（infrastructure 下 10 个 PO / 10 个 DAO 均无此类）        | 有，唯一键 `(source,channel,goods_id)`                                                            |
| 仓储接口                  | `queryGroupBuyActivityDiscountVO(String source, String channel)`         | 拆成 `queryGroupBuyActivityDiscountVO(Long activityId)` + `querySCSkuActivityBySCGoodsId(...)` |
| 仓储实现                  | `selectOne(source, channel)` 一次命中                                        | 两段式                                                                                          |
| 线程任务                  | `QueryGroupBuyActivityDiscountVOThreadTask(source, channel, repository)` | `(activityId, source, channel, goodsId, repository)`，两段式                                     |
| `MarketProductEntity` | 无 `activityId`                                                           | 有（可选）                                                                                        |
| `TrialBalanceEntity`  | 无 `groupBuyActivityDiscountVO`                                           | 有（交易域靠它拿 activityId）                                                                         |
| 活动 status 过滤          | 查出来后在 `SwitchRoot` 用 `isEnable()` 判断                                     | SQL 层 `and status = 1`                                                                       |
| 缓存                    | 无                                                                        | `activityId` / `discountId` 双维度 Redis 缓存                                                     |
| `tag_scope` 语义        | `tinyint`：0 所有 / 1 限定人群                                                  | `varchar(4)` 多选：1 可见限制 / 2 参与限制                                                              |
| 节点职责                  | `SwitchRoot` 查活动+折扣并做闸门 → `MarketNode` 查商品+算折扣                           | `SwitchNode` 只做 DCC → `MarketNode` 并行查活动+商品                                                  |

涉及文件（改一个都要联动）：

* `ddd-demo-domain/.../activity/repository/IActivityRepository.java`

* `ddd-demo-domain/.../activity/model/thread/QueryGroupBuyActivityDiscountVOThreadTask.java`

* `ddd-demo-domain/.../activity/model/entity/MarketProductEntity.java`

* `ddd-demo-domain/.../activity/model/entity/TrialBalanceEntity.java`

* `ddd-demo-domain/.../activity/service/trial/node/SwitchRoot.java`（节点职责）

* `ddd-demo-infrastructure/.../persistent/repository/ActivityRepository.java`

* `ddd-demo-infrastructure/.../persistent/po/GroupBuyActivityPO.java`

* `ddd-demo-app/src/test/.../TrialTreeTest.java`（硬编码 `source="s01"` / `channel="01"`）

***

## 三、风险与收益（决策依据）

### 风险 1：`selectOne(source, channel)` 会抛 `TooManyResultsException`

我们表上已有 `idx_source_channel_goods(source, channel, goods_id)` 索引，说明设计本就打算按三元组查，
但 [ActivityRepository.java](file:///d:/java1/ddd-demo/ddd-demo-infrastructure/src/main/java/org/example/infrastructure/persistent/repository/ActivityRepository.java#L48-L50) 只用了两列。
同一 source+channel 下挂两个商品的活动时，MyBatis-Plus `selectOne` 直接抛异常。

课程版唯一键含 `goods_id`，天然精确到商品，无此问题。

### 风险 2：交易域拿不到 activityId

交易域（锁单 / 参团 / 成团回调）全部以 `activity_id` 为主键。
我们 `TrialBalanceEntity` 不承载 `groupBuyActivityDiscountVO`，交易域要么反查、要么加字段。

### 收益 1：活动定义与渠道投放解耦

改活动价格/成团人数不动投放关系；投放新渠道不复制活动。

### 收益 2：缓存 key 稳定

`activityId` 是活动维度的主键，比「渠道组合」更适合做缓存 key。

### 收益 3：营销域与交易域主键统一

避免「营销侧按渠道查、交易侧按 activity\_id 查」的双口径割裂。

***

## 四、可选方案

### 方案 A：暂不改动（当前建议）

不动任何代码。风险：同渠道多商品场景下试算会抛 `TooManyResultsException`；
交易域开工时再回头改，届时改动面比现在更大。

### 方案 B：只修 selectOne 隐患（最小改动）

仓储查询补 `goodsId` 条件（或改 `order by id desc limit 1` 取最新），避开多结果异常。
零表结构变更，不引入 `sc_sku_activity`。交易域开工时再整体拆。

### 方案 C：加可选 activityId 短路（折中）

`MarketProductEntity` 增加可选 `activityId`，仓储加按 id 查询的重载/分支：
有 id 走短路、无 id 走老路径。交易域以后可直接传 id，不必立刻拆表。

### 方案 D：完全对齐课程 2-6

DDL（活动表删三列 + 建 `sc_sku_activity` + 迁数据）+ `SCSkuActivityPO/DAO/VO`

* 仓储签名改造 + 线程任务两段式 + `MarketProductEntity` / `TrialBalanceEntity` 加字段

* 节点职责调整 + `TrialTreeTest` 测试数据同步。
  改动面最大，但一步到位、后续接课程最顺。

***

## 五、若动手，验证方式

```powershell
mvn clean package
# 单测
mvn `
  -pl ddd-demo-app -am test "-Dtest=TrialTreeTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```

库表核对：

```powershell
& "mysql" -h 127.0.0.1 -P 3306 -u root -p"$MYSQL_PASSWORD" -e "
USE group_buy_market;
SHOW TABLES LIKE 'sc_sku_activity';
DESC group_buy_activity;
SELECT * FROM sc_sku_activity;"
```

验证要点：

1. `TrialTreeTest` 全绿（原价 100 / 优惠 10 / 实付 90 / 成团 3）
2. 同渠道多商品场景下不再抛 `TooManyResultsException`（方案 B/C/D 均需覆盖）
3. 传 `activityId` 与不传 `activityId` 两条路径结果一致（方案 C/D）
4. `group_buy_order` / `group_buy_order_list` 落库时 `activity_id` 正确（交易域阶段）

