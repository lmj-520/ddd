# 交易域「锁单」service 层骨架搭建

## Context

**背景**：项目已完成活动域的试算责任树（`DefaultActivityStrategyFactory` → RootNode → SwitchRoot → MarketNode → EndNode）与人群标签跑批。现在要推进交易域。

**本轮目标**：按用户要求「帮我把service所需要的方法写好，业务自己实现」，在 domain 模块搭出**锁单**这条链路所需的**模型类 + service 接口 + service 实现骨架**，方法体只留 TODO，业务逻辑由用户自己填。

**本轮不做**（用户明确收窄范围）：
- 责任链框架 —— 上一轮已在 `ddd-demo-types` 建了 6 个 link 框架文件，本轮**全部删除**
- 结算 / 退单 / 回调任务 service 及其模型
- 仓储层新增方法 —— 现有 `ITradeRepository` 16 个方法已足够支撑锁单，无需加接口

**与参考源码的差异**（`D:\java1\group-buy-market-master\group-buy-market-master`）：源码的 `TradeRepository.lockMarketPayOrder()` 把「新建团 vs 老团占位、bizId 组装、teamId/orderId 生成」整套业务放在仓储事务里；本项目遵循既有约定「仓储层只做数据查询与 PO→VO 翻译，不含业务逻辑」，因此锁单的**编排逻辑归 service**，仓储只提供粒度方法。

---

## 一、删除上一轮超范围的文件

| 文件 | 原因 |
|---|---|
| `ddd-demo-types/.../types/design/framework/link/handler/ILogicHandler.java` | 链框架，本轮不引入 |
| `ddd-demo-types/.../types/design/framework/link/chain/ILink.java` | 同上 |
| `ddd-demo-types/.../types/design/framework/link/chain/LinkedList.java` | 同上 |
| `ddd-demo-types/.../types/design/framework/link/chain/BusinessLinkedList.java` | 同上 |
| `ddd-demo-types/.../types/design/framework/link/LinkArmory.java` | 同上 |
| `ddd-demo-types/.../types/enums/NotifyTaskHTTPEnumVO.java` | 属结算/回调阶段，用时再写 |
| `ddd-demo-domain/.../domain/trade/service/ITreadOrderService.java` | 拼写错误的空接口，被 `ITradeLockOrderService` 取代 |

删除后 `types/design/framework/` 只剩自研 tree 框架（`AbstractStrategyRouter` 等），保持活动域试算树可用。

---

## 二、domain 新增模型类（参照源码结构，包路径对齐 activity/tag 域）

新建 `org.example.domain.trade.model.entity` / `.valobj` / `.aggregate` 三个子包。现有平铺在 `model/` 下的 4 个仓储 VO（`GroupBuyTeamVO` 等）**不动**。

### 2.1 `model/entity/`（4 个）

| 类 | 字段 | 用途 |
|---|---|---|
| `UserEntity` | userId | 参与人 |
| `PayActivityEntity` | teamId, activityId, activityName, startTime, endTime, validTime, targetCount | 拼团规则侧 |
| `PayDiscountEntity` | source, channel, goodsId, goodsName, originalPrice, deductionPrice, payPrice, outTradeNo | 商品与钱侧 |
| `MarketPayOrderEntity` | teamId, orderId, originalPrice, deductionPrice, payPrice, tradeOrderStatusEnumVO | 锁单/查单返回给调用方的订单视图 |

### 2.2 `model/valobj/`（1 个）

- `TradeOrderStatusEnumVO`：`CREATE(0初始)` / `COMPLETE(1完成)` / `FAIL(2失败)` / `CLOSE(3退单)`，附 `valueOf(Integer)`。
  **与源码差异**：源码只有 3 个值（CREATE/COMPLETE/CLOSE），本项目 `group_buy_order_list.status` 是 4 值（0初始、1完成、2失败、3退单），按本项目表结构取 4 值。

### 2.3 `model/aggregate/`（1 个）

- `GroupBuyOrderAggregate`：userEntity + payActivityEntity + payDiscountEntity + userTakeOrderCount（已参与拼团量，用于组装 bizId）。

> **不建** `NotifyConfigVO` / `NotifyTypeEnumVO`：本项目 `group_buy_order` 表无 notify_url/notify_type 列，`notify_task.notify_url` 是结算阶段才写入的列。锁单阶段不存在回调配置来源，强行加字段等于凭空造数据源。结算阶段再引入并同时定来源。

---

## 三、domain 新增 service（方法体留空）

### 3.1 `org.example.domain.trade.service.ITradeLockOrderService`

```java
MarketPayOrderEntity queryNoPayMarketPayOrderByOutTradeNo(String userId, String outTradeNo);
GroupBuyProgressVO queryGroupBuyProgress(String teamId);
MarketPayOrderEntity lockMarketPayOrder(UserEntity userEntity,
                                        PayActivityEntity payActivityEntity,
                                        PayDiscountEntity payDiscountEntity) throws Exception;
```

- `GroupBuyProgressVO` 复用现有 `org.example.domain.trade.model.GroupBuyProgressVO`，不新建。
- `queryNoPayMarketPayOrderByOutTradeNo` 底层已有 `ITradeRepository.queryOrderDetailByOutTradeNo(userId, outTradeNo)` 支撑，service 层做 VO→Entity 转换。

### 3.2 `org.example.domain.trade.service.lock.TradeLockOrderService`

`@Service` 实现，注入：

- `ITradeRepository`（org.example.domain.trade.repository）
- `IActivityRepository`（org.example.domain.activity.repository）—— 取活动配置用 `queryGroupBuyActivityDiscountVO(activityId)`，已含 status/startTime/endTime/target/validTime/takeLimitCount，无需仓储加方法

三个方法体**只写日志 + TODO 注释**，不写业务。TODO 注释按源码步骤列出，供用户填空：

- `lockMarketPayOrder`：① 取活动配置校验状态与有效期 → ② 查用户已参与次数比对 takeLimitCount → ③ teamId 为空则新建团（生成 8 位 teamId、insert group_buy_order，complete_count=0、lock_count=1）；teamId 非空则 `updateAddLockCount`（返回 0 = 团满，抛 E0005）→ ④ 生成 12 位 orderId、组装 bizId、insert group_buy_order_list → ⑤ 返回 MarketPayOrderEntity
- `queryNoPayMarketPayOrderByOutTradeNo`：查明细 → VO 转 Entity
- `queryGroupBuyProgress`：直接透传仓储

### 3.3 实现时需注意的表约束（写进 TODO 注释）

- `group_buy_order.team_id` varchar(8) 且唯一 → teamId 生成 8 位
- `group_buy_order_list.order_id` varchar(16) 唯一 → orderId 生成 12 位
- `group_buy_order_list.biz_id` varchar(16) → 源码的 `activityId_userId_(count+1)` 在 userId 较长时可能超 16，需截断或换拼法
- `updateAddLockCount` 已带 `lock_count < target_count` 条件，返回 0 即团满

---

## 四、验证

1. 编译：`mvn clean package`
   —— 确认删除 link 框架后 types 模块仍可编译，活动域试算树不受影响
2. 跑现有测试：`-pl ddd-demo-app -am test "-Dsurefire.failIfNoSpecifiedTests=false"`（TrialTreeTest / TagBatchJobTest / TagRepositoryTest / DiscountCalculateTest / RedisServiceTest 应全绿）
3. 人工检查：service 实现类里除 TODO 注释外无任何业务分支；`ITradeRepository` 与 `TradeRepository` 未被改动

---

## 五、后续（本轮不做，留给用户推进）

- 锁单规则过滤链（活动可用性 / 用户限次 / 组队库存占用）—— 需要时再建链框架与 filter
- 结算 service + `notify_task` 写入 + 回调任务与补偿
- 退单 service
- trigger 层 controller 暴露锁单接口
