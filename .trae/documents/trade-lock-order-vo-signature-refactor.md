# 锁单 Service 入参改为已有 VO，删除 3 个冗余实体

## Context

上一轮搭建交易域锁单骨架时，按参考源码 `cn.bugstack.domain.trade.service.impl.TradeLockOrderService` 的结构新建了 `UserEntity` / `PayActivityEntity` / `PayDiscountEntity` 三个实体，外加一个聚合根 `GroupBuyOrderAggregate` 承载它们。

但逐字段核对后发现，这三个实体的字段**已被项目里早已存在的 VO 完全覆盖**：

| 被删实体 | 字段 | 已有的替代者 |
|---|---|---|
| `UserEntity` | userId | `GroupBuyOrderDetailVO.userId` |
| `PayActivityEntity` | teamId, activityId, startTime, endTime, validTime, targetCount | `GroupBuyTeamVO`（全部都有）；`activityName` 由 `GroupBuyActivityDiscountVO.activityName` 提供 |
| `PayDiscountEntity` | source, channel, goodsId, originalPrice, deductionPrice, payPrice, outTradeNo | `GroupBuyOrderDetailVO`（source/channel/goodsId/三个价格/outTradeNo 全有）；`goodsName` 由 `SkuVO.goodsName` 提供 |
| `GroupBuyOrderAggregate` | userEntity + payActivityEntity + payDiscountEntity + userTakeOrderCount | 三个字段全部冗余；`userTakeOrderCount` 可由 `ITradeRepository.queryOrderCountByActivityId()` 现场查，无需聚合承载 |

另外「第二张图里的 4 个 VO」的源码对应关系已核实：

- `GroupBuyTeamVO` → 源码 `cn.bugstack.domain.trade.model.entity.GroupBuyTeamEntity`（源码叫 Entity，我们叫 VO，字段更全，含 source/channel/三个价格/validTime）
- `GroupBuyOrderDetailVO` → **源码没有对应类**，最接近的是活动域 `UserGroupBuyOrderDetailEntity`（字段少很多，无价格、无 orderId/status/bizId）——我们这张是 `group_buy_order_list` 表的完整行映射，保留
- `GroupBuyProgressVO` → 源码 `cn.bugstack.domain.trade.model.valobj.GroupBuyProgressVO` **同名同字段**，保留
- `GroupBuyOrderStatisticsVO` → **源码完全没有**，本项目独有（回答"这个活动已成团多少人"），保留

**目标**：消除重复建模，只保留真正新增的 `MarketPayOrderEntity`（对外订单视图，与表行映射 `GroupBuyOrderDetailVO` 语义不同），锁单入参直接用已有的 `GroupBuyTeamVO` + `GroupBuyOrderDetailVO`。

**范围约束**：只改签名与引用，**不写业务逻辑**，方法体仍保留 TODO 骨架由用户自己实现。

## 已完成（本次改动中已执行的删除）

已删除以下 4 个文件（源码中已无任何其它引用，grep 确认剩余引用仅在下面两个待改文件里）：

- `ddd-demo-domain/.../domain/trade/model/entity/UserEntity.java`
- `ddd-demo-domain/.../domain/trade/model/entity/PayActivityEntity.java`
- `ddd-demo-domain/.../domain/trade/model/entity/PayDiscountEntity.java`
- `ddd-demo-domain/.../domain/trade/model/aggregate/GroupBuyOrderAggregate.java`

保留：
- `ddd-demo-domain/.../domain/trade/model/entity/MarketPayOrderEntity.java`
- `ddd-demo-domain/.../domain/trade/model/valobj/TradeOrderStatusEnumVO.java`

## 待修改

### 1. `ddd-demo-domain/src/main/java/org/example/domain/trade/service/ITradeLockOrderService.java`

- import 去掉 `PayActivityEntity` / `PayDiscountEntity` / `UserEntity`，改为 `org.example.domain.trade.model.GroupBuyTeamVO` 与 `org.example.domain.trade.model.GroupBuyOrderDetailVO`
- 方法签名改为：

```java
MarketPayOrderEntity lockMarketPayOrder(GroupBuyTeamVO team,
                                        GroupBuyOrderDetailVO detail) throws Exception;
```

- javadoc 参数说明改为 `@param team 拼团团队信息（团维度）` / `@param detail 拼单明细信息（人维度）`

### 2. `ddd-demo-domain/src/main/java/org/example/domain/trade/service/lock/TradeLockOrderService.java`

- import 同步替换
- 方法签名同步替换
- 日志字段：`userEntity.getUserId()` → `detail.getUserId()`；`payActivityEntity.getActivityId()` → `team.getActivityId()`；`payDiscountEntity.getGoodsId()` → `detail.getGoodsId()`
- TODO 注释中的引用同步替换；注释里的 `insert group_buy_order` 对应 `ITradeRepository.insertGroupBuyTeam(GroupBuyTeamVO)`，`insert group_buy_order_list` 对应 `insertGroupBuyOrderDetail(GroupBuyOrderDetailVO)`，可直接复用现有 VO 结构
- 顺带修正 `IActivityRepository` 的注入注释（当前未实际使用，是为 TODO 预留）

### 不改动

- `ITradeRepository`（16 个方法签名完全够用，无需增删）
- `TradeRepository`（infrastructure 实现）
- 已有 4 个 VO
- `MarketPayOrderEntity` / `TradeOrderStatusEnumVO`
- `.trae/documents/trade-lock-order-service-scaffold.md`（历史方案文档，记录当时的决策过程，保留作追溯）

## 验证

1. 编译：
   ```powershell
   mvn clean package
   ```
   期望 BUILD SUCCESS，无 "找不到符号 UserEntity/PayActivityEntity/PayDiscountEntity/GroupBuyOrderAggregate"。
2. 跑测试：
   ```powershell
   mvn -pl ddd-demo-app -am test "-Dsurefire.failIfNoSpecifiedTests=false"
   ```
   期望 23 个测试全绿（与改动前一致）。
3. grep 复核：全仓 `src` 目录下不再出现 `UserEntity` / `PayActivityEntity` / `PayDiscountEntity` / `GroupBuyOrderAggregate` 引用。
