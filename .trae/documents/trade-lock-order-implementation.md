# 拼团锁单业务实现计划（TradeLockOrderService.lockMarketPayOrder）

## 一、Summary（背景与目标）

用户已自行写了一版 `lockMarketPayOrder`（含 TODO 1~5），存在 10 处问题，需要：
1. **修正并补全**锁单业务逻辑（对照参考源码 `D:\java1\group-buy-market-master` 的 `TradeRepository#lockMarketPayOrder` + 三个 RuleFilter + `MarketTradeController` 锁单链路）；
2. **加事务**（用户已拍板）；
3. **人群校验放在锁单 Service 内**（用户已拍板）；
4. `biz_id` 长度对齐源码改 `varchar(64)`（用户已拍板）；
5. 最终回复中**逐条讲解用户已写代码的错误原因**。

本计划只覆盖「锁单」这一件事，不引入源码的 link 责任链框架（上一轮已决定撤掉），锁单规则在 Service 内顺序编排。

---

## 二、Current State Analysis（现状分析）

### 2.1 现有代码状态

| 文件 | 现状 |
|---|---|
| [TradeLockOrderService.java](file:///d:/java1/ddd-demo/ddd-demo-domain/src/main/java/org/example/domain/trade/service/lock/TradeLockOrderService.java) | `lockMarketPayOrder` 只有日志 + 5 个 TODO 占位，**无法编译**（`#时间` 是伪代码；`BeanUtils.copyProperties(team, vo)` 方向反了且 vo/target 类型不匹配） |
| [ITradeLockOrderService.java](file:///d:/java1/ddd-demo/ddd-demo-domain/src/main/java/org/example/domain/trade/service/ITradeLockOrderService.java) | 接口签名已定：`lockMarketPayOrder(GroupBuyTeamVO team, GroupBuyOrderDetailVO detail) throws Exception` |
| [ITradeRepository.java](file:///d:/java1/ddd-demo/ddd-demo-domain/src/main/java/org/example/domain/trade/repository/ITradeRepository.java) | 锁单所需能力齐全：`insertGroupBuyTeam` / `updateAddLockCount`（带 `lock_count < target_count` 条件，团满返回 0）/ `insertGroupBuyOrderDetail` / `queryOrderCountByActivityId` / `queryGroupBuyProgress` |
| [TradeRepository.java](file:///d:/java1/ddd-demo/ddd-demo-infrastructure/src/main/java/org/example/infrastructure/persistent/repository/TradeRepository.java) | 仓储实现完备，PO↔VO 用 BeanUtils 拷贝，**不含业务逻辑** |
| [Constants.java](file:///d:/java1/ddd-demo/ddd-demo-types/src/main/java/org/example/types/common/Constants.java) | 只有 `SPLIT = ","`，**缺 `UNDERLINE`** |
| [ddd-demo-domain/pom.xml](file:///d:/java1/ddd-demo/ddd-demo-domain/pom.xml) | 依赖 lombok/fastjson/commons-lang3(3.9)/guava/types，**无 spring-tx** → 无法使用 `@Transactional` 与 `DuplicateKeyException` |

### 2.2 关键约束（实库 + 源码核对结论）

- `ddd-demo-trigger` 模块 **无任何 java 源文件** → 没有 Controller，Service 必须**自闭环**（自己查活动配置、自己做规则校验）。
- domain 层现有异常写法：`new AppException(ResponseCode.E0001.getCode(), ResponseCode.E0001.getInfo())`（MarketNode/RootNode），本实现沿用此风格。
- 实库活动 `100123`：`status=1`、start=2026-01-01、end=2026-12-31、`target=3`、`valid_time=15`、`take_limit_count=1`、`tag_scope=0`、`tag_id=tag001`、`discount_id=ZJ00123`。
- 实库 `group_buy_order` 0 行；`group_buy_order_list` 11 行（user001×3 / user002×2 / user003×3 / user004×3，activity_id 均为 100123，out_trade_no 与 biz_id 全为 null）。
- 表约束：`group_buy_order.team_id varchar(8) UNIQUE`；`group_buy_order_list.order_id varchar(16) UNIQUE`、`biz_id varchar(16)`、`out_trade_no varchar(12)`；两张表时间列均 `datetime NOT NULL`。
- `sql_mode` 含 `STRICT_TRANS_TABLES` → `biz_id` 超长直接报错。
- `bizId = activityId_userId_(count+1)` 最长约 26 字符，**超 varchar(16)** → 需 ALTER 为 varchar(64)。
- Redisson `IRedisService` 无 incr/decr，源码的 Redis 库存占用（E0008）**本轮不做**，团满判定依赖 `updateAddLockCount` 的条件更新。
- 参考源码锁单链路（`MarketTradeController#lockMarketPayOrder` L55-175）：幂等查 outTradeNo → 团满拦截(E0006) → 试算 → 人群校验(E0007) → 拼装实体 → `lockMarketPayOrder`。其中**幂等与 E0006 在 Controller 层**，本项目无 Controller，需要在 Service 内补齐等价语义。

### 2.3 领域模型映射（本项目 vs 源码）

| 语义 | 源码 | 本项目 |
|---|---|---|
| 团 | `GroupBuyOrder`（valid_start_time/valid_end_time） | `GroupBuyOrderPO`（start_time/end_time/valid_time 三个 NOT NULL） |
| 明细 | `GroupBuyOrderList`（start_time=下单时刻，end_time=now+validTime） | `GroupBuyOrderListPO`（同名字段） |
| 团开始/结束时间 | 活动的 start_time / end_time | `vo.getStartTime()` / `vo.getEndTime()` |
| 团有效截止 | 无独立列 | `valid_time` = now + validTime 分钟 |
| 团满错误码 | E0008(Redis 库存) / E0005(更新为0) | E0006(预判团满) / E0005(并发兜底) |

---

## 三、Proposed Changes（改动清单）

### 改动 1 — types 模块补 `Constants.UNDERLINE`

**文件**：[Constants.java](file:///d:/java1/ddd-demo/ddd-demo-types/src/main/java/org/example/types/common/Constants.java)

```java
public final static String UNDERLINE = "_";
```

**Why**：bizId 拼接需要下划线分隔符，与源码 `Constants.UNDERLINE` 对齐。

---

### 改动 2 — domain 模块引入 spring-tx

**文件**：[ddd-demo-domain/pom.xml](file:///d:/java1/ddd-demo/ddd-demo-domain/pom.xml)

```xml
<dependency>
    <groupId>org.springframework</groupId>
    <artifactId>spring-tx</artifactId>
</dependency>
```

**Why**：`@Transactional` 与 `org.springframework.dao.DuplicateKeyException`（源码捕获的唯一索引冲突）都在 spring-tx 里。版本由 Boot 3.5.16 BOM 统一管理（Spring Framework 6.2.19），本地 m2 已有该 jar，**离线可构建**。

**依赖方向说明**：spring-tx 是第三方框架库，不是本项目的 infrastructure 模块，不违反 `app → infrastructure → domain → types` 的模块依赖约束。

---

### 改动 3 — 重写 `TradeLockOrderService#lockMarketPayOrder`（核心）

**文件**：[TradeLockOrderService.java](file:///d:/java1/ddd-demo/ddd-demo-domain/src/main/java/org/example/domain/trade/service/lock/TradeLockOrderService.java)

**注解**：`@Transactional(timeout = 500, rollbackFor = Exception.class)`（与源码 `@Transactional(timeout = 500)` 语义对齐；`AppException` 是 RuntimeException，抛异常即回滚）

**内部执行顺序（每一步失败都抛 `AppException` 并带错误码，不再 `return null`）**：

| 步骤 | 逻辑 | 失败错误码 |
|---|---|---|
| ① 取活动配置 | `activityRepository.queryGroupBuyActivityDiscountVO(team.getActivityId())`；为 null → 活动不存在 | **E0002** 无拼团营销配置 |
| ② 活动状态 | `!vo.isStatusEnable()` | **E0101** 拼团活动未生效 |
| ③ 活动时间 | `now.before(vo.getStartTime()) \|\| now.after(vo.getEndTime())` | **E0102** 不在活动有效时间内 |
| ④ 人群 | `!vo.isEnable()`（tag_scope=1）→ `activityRepository.isTagCrowdRange(vo.getTagId(), detail.getUserId())` 不命中 | **E0007** 拼团人群限定不可参与 |
| ⑤ 限次 | `count = repository.queryOrderCountByActivityId(activityId, userId)`；`vo.getTakeLimitCount() != null && count >= takeLimitCount` | **E0103** 参与次数达上限 |
| ⑥ 组队占位 | 见下方「新团 / 老团」 | **E0006** / **E0005** |
| ⑦ 写明细 | 见下方「拼单明细」 | **INDEX_EXCEPTION** |
| ⑧ 返回 | `MarketPayOrderEntity(teamId, orderId, 三价, CREATE)` | — |

**⑥ 组队占位**
- **新团**（`team.getTeamId()` 为空）：
  - `teamId = RandomStringUtils.randomNumeric(8)`（commons-lang3 3.9，domain 已有）
  - 组记录：`activityId`、`source`/`channel`（取 detail）、三价（detail 优先，null 时回落 team）、`targetCount = vo.getTarget()`（**不是 count**）、`completeCount=0`、`lockCount=1`、`status=0`、`startTime=vo.getStartTime()`、`endTime=vo.getEndTime()`、`validTime = now + validTime 分钟`
  - `repository.insertGroupBuyTeam(team)`
- **老团**（teamId 非空）：
  - 先 `repository.queryGroupBuyProgress(teamId)` 预判：`targetCount == lockCount` → 抛 **E0006**（拼团组队完结，锁单量已达成）
  - 再 `repository.updateAddLockCount(teamId)`，返回值 != 1 → 抛 **E0005**（并发下团满兜底）

**⑦ 拼单明细**
- `orderId = RandomStringUtils.randomNumeric(12)`（varchar(16) 足够）
- `bizId = activityId + "_" + userId + "_" + (count + 1)`（用新增的 `Constants.UNDERLINE`）
- `startTime = now`，`endTime = now + vo.getValidTime()` 分钟（支付截止）
- `status = TradeOrderStatusEnumVO.CREATE.getCode()`（=0）
- `outTradeNo` 直接取 `detail.getOutTradeNo()`（varchar(12)，可空）
- `repository.insertGroupBuyOrderDetail(detail)`，捕获 `org.springframework.dao.DuplicateKeyException` → 抛 `AppException(ResponseCode.INDEX_EXCEPTION)`

**价格取值规则**：三价统一以 `detail`（人维度）为准，`detail` 对应字段为 null 时回落 `team` 的同名字段，避免 NOT NULL 列插入 null。

**日志规范**：成功路径 `log.info` 携带 userId/activityId/teamId/orderId/价格；异常分支 `log.error` 打印活动当前支持的状态值与时间窗口。

---

### 改动 4 — `biz_id` 列宽改为 varchar(64) + 归档 SQL 同步

**数据库**：执行 `ALTER TABLE group_buy_order_list MODIFY biz_id varchar(64) DEFAULT NULL COMMENT '业务防重ID';`
（环境无 MySQL CLI，用 `jshell --class-path mysql-connector-j-8.0.33.jar` 直连 JDBC 执行）

**归档文件**：[group_buy_market.sql](file:///d:/java1/ddd-demo/docs/dev-ops/mysql/sql/group_buy_market.sql) L196 → `biz_id varchar(64)`

**Why**：源码是 `varchar(64)`，本项目 `varchar(16)` 装不下 `activityId_userId_(count+1)`；`sql_mode` 含 `STRICT_TRANS_TABLES` 会直接报错。

---

### 改动 5 — 新增 `TradeLockOrderTest`

**文件**：`ddd-demo-app/src/test/java/org/example/test/TradeLockOrderTest.java`（新建）

**用例**（每个用例自带数据清理，finally 块删回）：
1. **新团锁单成功**：`team`（activityId=100123、teamId=null）+ `detail`（新 userId `lockuser01`、goodsId=9890001、s01/c01、三价 100/10/90）→ 断言返回值 orderId 长度 12、teamId 长度 8、状态 CREATE；断言 `group_buy_order` 新增 1 行且 `lock_count=1 / target_count=3 / complete_count=0 / status=0`；`group_buy_order_list` 新增 1 行且 `status=0`、`biz_id` 形如 `100123_lockuser01_1`
2. **老团加入**：复用上一步的 teamId 再锁一次 → `lock_count` 变 2，明细 2 行
3. **团满拦截**：把团 `lock_count` 直接改到 `target_count` → 抛 E0006
4. **限次拦截**：同一 userId 再次锁单（活动 take_limit_count=1）→ 抛 E0103
5. **人群拦截**：临时把活动 `tag_scope=1`（tag_id=tag001，crowd_tags_detail 内有 user001/user002/user003）→ 陌生 userId 抛 E0007；user001 可通过；finally 还原 `tag_scope=0`
6. **活动不可用**：临时把活动 `status=2` → 抛 E0101；`end_time` 改到过去 → 抛 E0102；不存在的 activityId → 抛 E0002

**清理约定**：只删本用例插入的行（按 `team_id` / `order_id` / `biz_id` 精确删），不动既有 11 行测试数据与 `crowd_tags_detail`。

---

## 四、Assumptions & Decisions（已拍板 / 假设）

| # | 决策 | 来源 |
|---|---|---|
| D1 | `biz_id` 改 `varchar(64)`，与源码对齐；`user_id` 保持 varchar(16) | 用户拍板 |
| D2 | 人群（E0007）校验放在锁单 Service 内，用 `vo.getTagId()` + `activityRepository.isTagCrowdRange()` | 用户拍板 |
| D3 | 加事务：`@Transactional(timeout = 500, rollbackFor = Exception.class)`，domain pom 补 spring-tx | 用户拍板 |
| D4 | 不引入源码 link 责任链框架，锁单规则在 Service 内顺序编排 | 上一轮决定 |
| D5 | 不做 Redis 库存占用（E0008），团满用 `updateAddLockCount` 条件更新 + 进度预判 | 本轮约束（IRedisService 无 incr/decr） |
| D6 | 活动不存在用 E0002「无拼团营销配置」 | 现有错误码中最贴切 |
| D7 | 团表时间列映射：`start_time=活动开始`、`end_time=活动结束`、`valid_time=now+validTime分钟`；明细表 `start_time=now`、`end_time=now+validTime分钟` | 本项目表结构有三列，与源码两列的映射折中 |
| D8 | 限次计数沿用 `queryOrderCountByActivityId`（含未支付/已退单，与源码 XML 一致），不改口径 | 现有仓储实现 |
| D9 | 入参 `team`/`detail` 两个 VO 允许被就地补全（与源码对 `PayActivityEntity`/`PayDiscountEntity` 的处理一致） | 参考源码 |

---

## 五、Verification（验证步骤）

1. **DDL 生效**：jshell/JDBC 执行 `ALTER TABLE` 后，`show columns from group_buy_order_list` 确认 `biz_id varchar(64)`
2. **编译**：
   ```powershell
   mvn clean package
   ```
3. **单跑新测试**：
   ```powershell
   mvn -pl ddd-demo-app -am test "-Dtest=TradeLockOrderTest" "-Dsurefire.failIfNoSpecifiedTests=false"
   ```
4. **全量回归**：同上命令去掉 `-Dtest`，确认既有 5 个测试类（DaoTest / TrialTreeTest / TagBatchJobTest / TagRepositoryTest / DiscountCalculateTest / RedisServiceTest）全部通过
5. **数据自检**：测试后 `group_buy_order` 行数回到 0（除刻意保留的团满用例数据外由 finally 清理）、`group_buy_order_list` 回到 11 行、活动 `status/tag_scope` 还原为 `1/0`
6. **最终回复**：逐条讲解用户已写代码的 10 处问题（copyProperties 方向、`#时间` 伪代码、`isStatusEnable()` 取反、`count > limit` 边界、`targetCount` 取错值、teamId 用 "0" 撞唯一索引、缺 lockCount/三个时间列、缺老团分支、缺明细写入、失败返回 null 而非抛错误码）

---

## 六、不在本计划范围内（遗留项，仅记录）

- `IRedisService` 缺 `incr`/`decr`（源码 `occupyTeamStock` 需要）—— 后续做库存占用时再补
- `group_buy_order` 无 `notify_url`/`notify_type` 列 → 回调配置来源待定
- trigger 模块为空 → 何时补 Controller 由用户决定
- `crowd_tags` 缺 `tag_type` 字段（跑批会误伤人工名单标签）
- `isTagCrowdRange` 当前 fail-closed（位图缺失降级查库，查不到即拒绝），与源码 fail-open 语义差异待用户拍板
