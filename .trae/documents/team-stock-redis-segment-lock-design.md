# 拼团库存 Redis 占位设计方案（Lua 合成版）

> 状态：**已落地代码**（2026-11-07 实施完成，编译通过，`TradeLockOrderTest` 6 场景全绿）
> 范围：仅覆盖「锁单」链路上老团参团的库存占位
> 参考源码：`D:\java1\group-buy-market-master`（bugstack group-buy-market）
>
> **修订记录**：初版方案为「Redis 发号 + 分段独占锁 + 4 个 key」。落地后经实测验证发现
> **分段锁拦不下任何请求**（票号单调不复用 → 段锁 key 每次全新 → `setNx` 必然成功），
> 且占用流程需要 4 次 Redis 往返。**最终改为「2 个 key + 单次 Lua 往返」**，详见 §4.8。

---

## 一、Summary（背景与目标）

参考源码在锁单链路上用 **Redis 分段锁 + 无锁化发号** 做老团库存占位。本项目目前**没有**这套机制，老团占位完全依赖 DB 条件更新。

本方案：

1. 先澄清源码这套机制的真实行为（**含源码的一处设计缺陷**）；
2. 给出本项目的落地设计：**Redis 预筛（Lua 原子）+ 失败退号 + DB 条件更新终裁**；
3. 相对源码的差异点：**target 存 Redis、失败退号而非放宽阈值、退单同步退号、Redis 可降级、往返次数压到 1**。

---

## 二、源码机制澄清

### 2.1 加锁位置：锁单规则过滤链的第 3 个节点

源码锁单链：

```
TradeLockOrderService.lockMarketPayOrder
  └─ TradeLockRuleFilterFactory 组装
       ├─ ① ActivityUsabilityRuleFilter   活动可用性   纯 DB
       ├─ ② UserTakeLimitRuleFilter        用户参与次数 纯 DB
       └─ ③ TeamStockOccupyRuleFilter       组队库存占位 ★ 唯一用 Redis 的节点
```

**整条锁单链上只有 ③ 用 Redis**，没有缓存、没有位图、没有分布式锁。

### 2.2 只在「老团」加锁

`TeamStockOccupyRuleFilter`：

```java
String teamId = requestParameter.getTeamId();
// teamId 为空 → 首次开团，不做库存限制，直接 return（Redis 一行都不执行）
if (StringUtils.isBlank(teamId)) {
    return TradeLockRuleFilterBackEntity.builder()
            .userTakeOrderCount(dynamicContext.getUserTakeOrderCount())
            .build();
}
// teamId 非空 → 参团，抢占库存
boolean status = repository.occupyTeamStock(teamStockKey, recoveryTeamStockKey, target, validTime);
if (!status) throw new AppException(ResponseCode.E0008);
```

**理由**：新团没有"库存"概念 —— 用户自己开的团永远差 `target - 1` 人，不存在库存不足；老团是共享稀缺资源，才需要筛选。

`recoveryTeamStock` 开头同样有 `teamId` 为空则跳过的判断，印证新团不参与该机制。

### 2.3 锁的性质：分段独占锁（不是大锁）

```java
public boolean occupyTeamStock(String teamStockKey, String recoveryTeamStockKey,
                                Integer target, Integer validTime) {
    Long recoveryCount = redisService.getAtomicLong(recoveryTeamStockKey);
    recoveryCount = null == recoveryCount ? 0 : recoveryCount;

    // ① 发号：原子计数，+1 是因为团主那个位置已隐含占用
    long occupy = redisService.incr(teamStockKey) + 1;

    // ② 判超限：超了就 decr 退回
    if (occupy > target + recoveryCount) {
        redisService.decr(teamStockKey);
        return false;
    }

    // ③ 段锁：给「这一份库存」加独占锁
    String lockKey = teamStockKey + Constants.UNDERLINE + occupy;
    Boolean lock = redisService.setNx(lockKey, validTime + 60, TimeUnit.MINUTES);
    if (!lock) {
        log.info("组团库存加锁失败 {}", lockKey);
    }
    return lock;
}
```

**锁粒度 = 一份库存（一个段号），不是一个团。**

| 层级 | 对象 | 是否加锁 |
|---|---|---|
| 团 | `teamStockKey`（计数器） | ❌ 只计数 |
| 一份库存 | `teamStockKey_{段号}` | ✅ SETNX 独占锁 |
| 整团一把大锁 | — | **不存在** |

**`incr` 与 `setNx` 的分工**：

- `incr`（`redissonClient.getAtomicLong(key).incrementAndGet()`）是**发号器**，Redis 单命令原子，天然保证不重号 → 这才是"无锁化"的来源；
- `setNx` 是**脏数据兜底**。源码注释明确：生产上遇到过集群运维配置问题与业务运营配置数据问题导致 `incr` 返回重复值，此时两个请求抢同一份库存，`setNx` 让其中一个失败。

> **结论**：源码从头到尾**没有一把真正的互斥锁**。`incr` 解决"名额不重复发"，`setNx` 解决"防脏数据"，**防超卖的最终裁决在 DB**。

### 2.4 `target` 从哪来

`target`（几人成团）、`validTime`（团有效期）是**活动级配置**，由节点 ① `ActivityUsabilityRuleFilter` 查活动后放进 `DynamicContext`，节点 ③ 取出后传给 `occupyTeamStock`。

key 按团隔离，**每个团有独立号段空间**：

| 团 | 计数器 key | 号段 |
|---|---|---|
| team_001 | `..._{act}_001` | 1,2,3 |
| team_002 | `..._{act}_002` | 1,2,3 |

**发号器本身不知道人数上限**，它只负责发号；上限由调用方拿到号后比对。

---

## 三、源码的三个问题（对照结论）

### 3.1 问题一：失败补偿方向反了 ★核心缺陷

源码在 DB 落库失败时：

```java
try {
    return repository.lockMarketPayOrder(groupBuyOrderAggregate);
} catch (Exception e) {
    repository.recoveryTeamStock(tradeLockRuleFilterBackEntity.getRecoveryTeamStockKey(), ...);
    throw e;
}
// → recoveryTeamStock 内部只有一句：redisService.incr(recoveryTeamStockKey)
```

**为什么会出现"Redis 拿到号但 DB 没占位"**：

DB 落库是 `@Transactional`，任何失败都会整体回滚 `lock_count`：

| 失败场景 | DB 侧 | Redis 侧 |
|---|---|---|
| 团已满（`updateAddLockCount` 影响 0 行 → E0005） | `lock_count` **没涨** | 号已被消耗 |
| 订单明细 insert 撞唯一索引（`bizId` 重复）→ 事务回滚 | 涨了又**回滚** | 号已被消耗 |
| 事务内其他异常（超时/死锁） | 整体**回滚** | 号已被消耗 |

**根因**：Redis 的 `incr` 不在 DB 事务里，**DB 能回滚而 Redis 不能**。

源码的补偿是 `incr(recoveryKey)` → 把阈值从 `target` 放宽成 `target + recoveryCount`。但：

- DB 侧名额**一个都没消耗**（失败即回滚）；
- Redis 侧号被白吃；
- 正确做法是**把号还回去**（`decr(teamStockKey)`），而不是放宽阈值。

**源码做法的后果**：`recoveryCount` **只增不减、无 TTL、无配对 decr**，阈值单调放宽。

| 时刻 | recoveryCount | 阈值 | 团实际满没满 | Redis 放行人数 |
|---|---|---|---|---|
| 初始 | 0 | 3 | 满 | 0 |
| 失败 1 次 | 1 | 4 | 满 | 1 |
| 失败 2 次 | 2 | 5 | 满 | 2 |
| 失败 10 次 | 10 | 13 | 满 | 10 |

**团明明满了，Redis 却放行 10 个人进 DB**，这 10 个人全被 DB 拒（影响 0 行 → E0005），每个又触发一次 `recoveryCount++` → **死循环**。Redis 闸门彻底失效，与源码注释"降低数据库操作压力"的初衷**完全相反**。

**修正**：Redis 计数器与 DB `lock_count` 之间保持**严格相等**（团主那个位置在 Redis 侧已预置为 1），退号用 `decr` 即可精确对齐。

### 3.2 问题二：`setNx` 失败时计数不回退

超限分支有 `decr`，但 `setNx` 返回 false 的分支**直接 `return lock`（false），没有 decr** → 计数泄漏 → 少卖（可接受方向，但仍是缺陷）。

### 3.3 问题三：老团路径不校验团有效期

`updateAddLockCount` 只判 `lock_count < target_count`，**不判时间**；`TeamStockOccupyRuleFilter` 也不判团有效期。

段锁 TTL = `validTime + 60` 分钟（多 60 分钟是排障余量）。团过期后段锁 key 尚未到期，新来的人 `incr` 拿到新段号、`setNx` 新 key 成功 → **过期的团照样能参团**。

`valid_end_time > now()` 只出现在列表查询 SQL，下单路径不经过。

> **本项目没有这个问题** —— `updateAddLockCount` 已带 `valid_time > NOW()` 守卫。

### 3.4 源码做对的地方（值得保留）

- 发号器无锁化（`incr` 原子，不互斥不排队）；
- 段锁粒度下沉到"一份库存"（并发度 = target）；
- 超限用 `decr` 退回（注意：源码这里用的是 `decr`，不是绝对值覆盖）；
- DB 条件更新作为最终裁决。

---

## 四、本项目设计

### 4.1 方案总览（已落地，Lua 合成版）

```
【开团】teamId 为空
  Redis: Lua INIT（1 次往返）
         SET cnt   1        ← 团主占位，占用计数初值 1
         SET target target  ← 团的人数上限
         两个 key 同时带 TTL（validTime + 60 分钟）
  DB:    insert 团记录 (lock_count=1)
  ※ Redis 写失败不回滚 DB，后续降级即可

【参团】teamId 非空
  ① Redis: Lua OCCUPY（1 次往返，服务端原子执行）
       GET target → tonumber
         └ 读不到 / 解析失败 / cnt 不存在 → DEGRADED，跳过 Redis 判定，直接走 ③（降级）
       INCR cnt
         └ cnt > target → DECR cnt（当场退回）→ 抛 E0006（团满，本次不进 DB）
       → 返回 OCCUPIED
  ② UPDATE ... SET lock_count = lock_count + 1
           WHERE team_id = ? AND lock_count < target_count AND valid_time > NOW()
     ├ 影响 0 行 → 团满/过期 → catch → 退号 → 抛 E0005 / E0109
     └ 影响 1 行 → 继续
  ③ insert 订单明细（唯一索引兜底重复参与）
     └ 撞索引 → 事务回滚 → catch → 退号 → 抛 INDEX_EXCEPTION
  ④ 成功
```

### 4.2 Redis Key 规范（2 个 key）

| Key | 类型 | 含义 | 初值 | TTL |
|---|---|---|---|---|
| `group_buy:team:cnt:{activityId}:{teamId}` | String（Lua 原生 SET） | 占用计数，与 DB `lock_count` 对齐，失败可退号 | 开团时 = 1 | `validTime + 60` 分钟 |
| `group_buy:team:target:{activityId}:{teamId}` | String（Lua 原生 SET） | 团的人数上限 | 开团时 = `target` | `validTime + 60` 分钟 |

**两个 key 必须落在同一个 slot**（脚本内同时访问），集群模式下需用 hash tag 保证同槽；当前 Redis 为单机版，暂无 CROSSSLOT 风险。

**占用计数初值 = 1（团主已占）的意义**：

| 步骤 | 脚本内 INCR 得 n | 判断 `n > target` | 结果 | cnt | DB lock_count |
|---|---|---|---|---|---|
| 团主开团 | — | — | — | 1 | 1 |
| B 参团 | 2 | 否 | 进 | 2 | 2 |
| C 参团 | 3 | 否 | 进 | 3 | 3 |
| D 参团 | 4 | **是** | DECR 退回 | 3 | 3 |

**`cnt == DB lock_count` 严格相等**，便于对账（见 4.5）。

### 4.3 与源码的差异对照

| 维度 | 源码 | 本方案 |
|---|---|---|
| 上限来源 | 每次从活动配置传 `target` 进来 | 开团时写入 Redis（`targetKey`） |
| 判满位置 | Redis 判 `occupy > target + recoveryCount` | Redis 判 `n > target` |
| 是否查 DB 判满 | 否 | 否（DB 条件更新天然判断） |
| 失败补偿 | `incr(recoveryKey)` **放宽阈值** | **退号（`decr`）** |
| 退单补偿 | `incr(recoveryKey)` | **退号（`decr`）** |
| 阈值漂移 | 单向增长，最终失效 | 无阈值概念 |
| Redis 不可用 | 抛异常，链路中断 | **降级：跳过预筛，DB 兜底** |
| 团有效期校验 | 无 | DB `valid_time > NOW()` 已有 |
| 计数器与 DB 关系 | `cnt = lock_count - 1`，靠 recovery 补 | `cnt == lock_count`，严格相等 |
| 占用流程 Redis 往返 | 4 次（get / incr / incr / setnx） | **1 次（Lua）** |
| Redis key 数量 | 2~3 个 | **2 个** |

### 4.4 Redis 可降级原则 ★

**Redis 是优化层，不是正确性层。任何 Redis 故障都不得阻断正常业务。**

| 异常 | 处理 | 后果 |
|---|---|---|
| `targetKey` 不存在（Redis 重启/写失败/过期） | **跳过 Redis 判定**，直接走 DB 条件更新 | 安全，削峰暂时失效 |
| `cntKey` 不存在 | 同上（脚本内 `EXISTS` 判定后返回 DEGRADED） | 安全，但计数偏小 → 放行过多 → DB 拒 |
| Redis 整体不可用 | catch 后降级走 DB | 安全，DB 压力大 |
| 脚本执行异常 | 脚本原子 → 无半截状态 → 降级走 DB | 安全 |

**绝不能**因为读不到 `target` 就报错拒参 —— 那会导致 Redis 一抖动全场无法参团。

### 4.5 计数器漂移与对账

`cnt` 必须长期等于 DB `lock_count`，否则：

| 漂移方向 | 后果 | 严重性 |
|---|---|---|
| `cnt` 偏小 | Redis 放行过多 → DB 拒 | 安全，但削峰失效、DB 压力大 |
| `cnt` 偏大 | Redis **误拒** → 团还有位置却进不来 | **真 bug** |

**偏大的来源**：退单未退号、异常路径漏退号、decr 执行两次。

**两个防护措施**：

1. **退单必须退号** —— 退单成功时退号，与 DB 的 `updateSubtractionLockCount` 配对。本项目 `updateSubtractionLockCount` 已实现（`lock_count > 0` 守卫），Redis 侧需同步补上。
2. **对账（可选）** —— 发现"Redis 放行但 DB 拒绝"这个明确信号时，用 DB 的 `lock_count` 覆盖 `cntKey` 校正；或读团状态时顺带比对。

> **取舍**：加对账 = 更稳，但多一次 DB 读；不加 = 依赖所有异常路径都正确退号。**建议先不加，靠严格的退号纪律 + 退单退号覆盖主要场景**，观察线上漂移情况后再决定。

### 4.6 退号纪律（硬性要求）

**每一次 INCR 都必须配对一次 DECR**，覆盖全部失败出口：

| 失败点 | 退号动作 |
|---|---|
| Redis 判定团满 | 脚本内当场 DECR（无需外部退号） |
| DB 条件更新影响 0 行 | catch 统一退号 |
| 订单明细 insert 撞唯一索引 | catch 统一退号 |
| 事务内其他异常 | catch 统一退号 |

**新团路径绝不退号** —— 新团没走过 INCR，退号会让计数器变负数。脚本内 `RELEASE` 对 `count <= 0` 不做处理，天然规避。

**实现方式**：占位凭证（`TeamStockOccupyVO`）随上下文传递，异常路径统一在 `catch` 里退号，避免漏退。

### 4.7 终裁不可省

**DB 条件更新永远是最终裁决，Redis 那道只是预筛。**

```
Redis 放行 ≠ 一定能进团
Redis 放行 = "大概率能进团，值得让这次请求去碰一次 DB"
```

原因：Redis 的 `cnt` 可能与 DB 的 `lock_count` 存在漂移，Redis 判断永远只是**尽力而为**。

### 4.8 为什么摘掉分段锁 ★（实施过程中的关键修正）

初版方案照搬源码的「票号发号器 + 分段独占锁」，落地后复核发现**段锁拦不下任何请求**：

| 环节 | 行为 | 结论 |
|---|---|---|
| `incr(noKey)` | 票号单调递增、**永不复用** | 每次都是全新号 |
| `setNx(lockKey(activityId, teamId, no))` | key 含全新票号 | **必然成功** |
| `LOCK_FAILED` 分支 | 除非 Redis 异常，否则走不到 | 形同虚设 |

源码里 `setNx` 的价值是"防 `incr` 撞号"（源码注释：生产遇到过集群配置问题导致 `incr` 返回重复值）。而本项目用 Lua 脚本做 `INCR`，**脚本在服务端原子执行，两个并发请求不可能拿到同一个计数结果** —— 撞号从根上不存在，段锁失去了存在理由。

**真正的并发裁决一直在 DB**：

```sql
UPDATE group_buy_order SET lock_count = lock_count + 1
WHERE team_id = ? AND lock_count < target_count AND valid_time > NOW()
```

InnoDB 行锁 + 条件判断，才是防超卖的那把锁。Redis 段锁既拦不住人，又多花一次往返。

### 4.9 为什么用 Lua 合成 ★

远程 Redis 链路的瓶颈是**往返次数**，不是 Redis 的处理能力。实测（跨网段 Redis，主机地址见 `MIDDLEWARE_HOST` 环境变量）：

| 指标 | 实测值 |
|---|---|
| RTT p50 / p90 / p99 | 55ms / 361ms / **1084ms** |
| ICMP 丢包率 | **20%** |
| 1MB GET 耗时 | 29s（≈ 0.28 Mbps） |
| 32 并发连接吞吐 | 121 QPS |
| Pipeline batch=1 | 121.9 ms/命令 |
| Pipeline batch=100 | **4.1 ms/命令（降 30 倍）** |

丢包 → TCP 重传指数退避（1s/2s/4s）→ 长尾。**Pipeline 能把往返摊薄 30 倍，证明瓶颈在往返次数上。**

占用流程从 4 次往返（GET target / INCR cnt / INCR no / SETNX lock）压成 **1 次 EVAL**：

| 方案 | Redis 往返 | 逻辑正确性保证 |
|---|---|---|
| 初版（4 次命令） | 4 | 需额外段锁兜底 |
| **Lua（1 次）** | **1** | **脚本服务端原子执行，天然无竞态** |

Lua 同时解决了"4 次往返之间的中间态"问题：初版里 `INCR cnt` 成功但 `SETNX` 失败时，计数已被占用需要额外补偿；Lua 里这些动作在服务端连续执行，中间态不存在。

**实测验证结果**（脚本链路，`TempLuaVerifyTest`）：

```
VERIFY cnt=1                          ← 开团初始化：计数 1、上限 3
VERIFY target=3
VERIFY occupy#0 -> OCCUPIED           ← 计数 1→2
VERIFY occupy#1 -> OCCUPIED           ← 计数 2→3
VERIFY occupy#2 -> FULL               ← 计数 4 > 3，当场 DECR 退回
VERIFY occupy#3 -> FULL
VERIFY cnt after=3                    ← 超限不污染计数
VERIFY after release -> OCCUPIED      ← 退号后可再占
VERIFY cnt final=3
VERIFY after clear -> DEGRADED        ← key 不存在 → 降级走 DB
```

### 4.10 Lua 编码约束（踩坑记录）

Redisson 全局 codec 是 `JsonJacksonCodec.INSTANCE`，对脚本参数的编码有坑：

| 位置 | 行为 |
|---|---|
| `KEYS[]` | **原样传入**，可直接在脚本内 `KEYS[1]` 访问，也可在脚本内拼接动态 key |
| `ARGV[]` | **被 codec 编码**：`Long` → `["java.lang.Long",3]`；`String "3"` → `"3"`（带引号）；**`Integer` → `3`（唯一纯数字形态）** |
| 脚本返回值 | 必须能被 `JsonJacksonCodec` 解码：**返回纯数字列表安全**；返回含 `nil` 的 table 会报 `Unable to decode data` |
| `getAtomicLong` | 对不存在的 key 返回 **0**（不是 null） |

**结论**：脚本的数值参数**必须以 `Integer` 形式传入**（`Long` 会被编码成数组，`tonumber` 取不到）。因此 `TeamStockLuaScript` 中 INIT 脚本的 TTL 统一用 `int` 秒。

---

## 五、落地改动清单（已完成）

### 改动 1 — `IRedisService` 补 Lua 执行能力 ✅

**文件**：[IRedisService.java](file:///d:/java1/ddd-demo/ddd-demo-infrastructure/src/main/java/org/example/infrastructure/redis/IRedisService.java)

新增 `eval(String script, List<Object> keys, Object... args)`，实现见 [RedissonService.java](file:///d:/java1/ddd-demo/ddd-demo-infrastructure/src/main/java/org/example/infrastructure/redis/RedissonService.java)（`RScript.Mode.READ_WRITE` + `ReturnType.MULTI`）。

初版补的 `incr` / `decr` / `getAtomicLong` / `setAtomicLong` 在 Lua 方案下已无调用方，**已删除**。

### 改动 2 — Lua 脚本常量类 ✅

新建 [TeamStockLuaScript.java](file:///d:/java1/ddd-demo/ddd-demo-infrastructure/src/main/java/org/example/infrastructure/redis/TeamStockLuaScript.java)，3 个脚本：

| 脚本 | 作用 | 返回码 |
|---|---|---|
| `INIT` | 开团：写 cnt=1 + target，带 TTL | 1 |
| `OCCUPY` | 参团：读上限 → INCR → 判满（超限当场 DECR） | 1=占位成功 / 0=团满 / 2=降级 |
| `RELEASE` | 退号：存在且 >0 时 DECR | 0 或新值 |

### 改动 3 — Redis Key 命名规范常量类 ✅

[TeamStockRedisKey.java](file:///d:/java1/ddd-demo/ddd-demo-infrastructure/src/main/java/org/example/infrastructure/redis/TeamStockRedisKey.java)：**2 个 key**（`cnt` / `target`），已删除 `no` / `lock`。

### 改动 4 — `ITradeRepository` / `TradeRepository` 补 Redis 库存占位能力 ✅

4 个端口方法（domain 接口 + infrastructure 实现，domain 不反向依赖 infrastructure）：

| 方法 | 职责 |
|---|---|
| `initTeamStock(activityId, teamId, targetCount, validTime)` | 开团初始化（1 次 Lua 往返） |
| `occupyTeamStock(activityId, teamId)` | 老团参团预筛（1 次 Lua 往返），返回占位凭证 |
| `releaseTeamStock(activityId, teamId)` | 退号（1 次 Lua 往返） |
| `clearTeamStock(activityId, teamId)` | 开团事务回滚时清理团库存 |

占位凭证与状态枚举：
- [TeamStockOccupyVO.java](file:///d:/java1/ddd-demo/ddd-demo-domain/src/main/java/org/example/domain/trade/model/TeamStockOccupyVO.java)（去掉 `occupancyNo`，退号不再需要票号）
- [TeamStockOccupyStatusEnumVO.java](file:///d:/java1/ddd-demo/ddd-demo-domain/src/main/java/org/example/domain/trade/model/valobj/TeamStockOccupyStatusEnumVO.java)：`OCCUPIED` / `FULL` / `DEGRADED` / `INIT`（**删除 `LOCK_FAILED`**）

### 改动 5 — `TeamStockOccupyRuleFilter` 接入 Lua 预筛 ✅

**文件**：[TeamStockOccupyRuleFilter.java](file:///d:/java1/ddd-demo/ddd-demo-domain/src/main/java/org/example/domain/trade/service/lock/filter/TeamStockOccupyRuleFilter.java)

新团分支：落团记录后 `initTeamStock`，并把 `INIT` 凭证写入上下文（供事务回滚时清理）。
老团分支：DB 预判（E0109 过期 / E0006 已满）**保留在前**给出明确错误码，之后 Redis 预筛（FULL → E0006），再 `updateAddLockCount`，最后把 `OCCUPIED` 凭证写入上下文。

### 改动 6 — `TradeLockOrderService` 异常路径统一退号 ✅

**文件**：[TradeLockOrderService.java](file:///d:/java1/ddd-demo/ddd-demo-domain/src/main/java/org/example/domain/trade/service/lock/TradeLockOrderService.java)

内部重载包 try/catch，异常时按上下文凭证退号：
- `OCCUPIED` → `releaseTeamStock`（退号）
- `INIT` → `clearTeamStock`（团记录随事务回滚消失，Redis 团库存一并清掉）
- `FULL` / `DEGRADED` → 仓储内部已处理或无需退号，不重复退

### 改动 7 — 退单链路补退号 ⏳（本期未接入）

退单成功时，除了 DB 的 `updateSubtractionLockCount`，同步退号。
当前 `TradeTaskService` 的退单/超时未支付补偿任务尚未实现，`updateSubtractionLockCount` 目前无调用方；本期只提供仓储方法，不接入。

---

## 六、风险与验证

### 6.1 风险清单

| 风险 | 影响 | 缓解 |
|---|---|---|
| 漏退号 | `cnt` 偏大 → 误拒 | 统一 catch 退号；监控 `cnt` vs `lock_count` 差值 |
| 重复退号 | `cnt` 偏小 → 放行过多 | 退号与 DB 操作在同一分支；脚本内 `count <= 0` 不减 |
| Redis 不可用 | 业务中断 | 降级走 DB（4.4） |
| 计数器初值写错 | 偏移错位 | 严格用 1（团主占位），`cnt == lock_count` 可自检 |
| 脚本 key 不同槽 | 集群下 CROSSSLOT | 两个 key 用同一 hash tag（当前单机版无此问题） |
| ARGV 编码变化 | `tonumber` 取不到值 → 降级 | 数值参数统一用 `Integer` |

### 6.2 验证要点

1. **并发压测**：N 个请求同时打一个还差 1 人的团 → 恰好 1 个成功，其余失败，DB `lock_count` 不超过 `target_count`；
2. **退号验证**：故意让 DB 落库失败 → 检查 `cnt` 与 `lock_count` 是否仍相等；
3. **退单验证**：退单后 `cnt` 与 `lock_count` 同步下降，后续参团能进；
4. **Redis 降级**：手动删掉 `targetKey` → 参团仍走 DB 正常完成；
5. **过期团**：团过期后参团 → 被 `valid_time > NOW()` 拒绝；
6. **Lua 往返数**：用 `MONITOR` 或链路追踪确认占用流程只有 1 次 Redis 往返。

---

## 七、取舍决策（已确认）

| 事项 | 决策 | 理由 |
|---|---|---|
| 是否保留段锁 `setNx` | **摘掉** | 票号不复用 → 段锁必然成功 → 拦不住任何请求；Lua 原子执行后撞号从根上不存在；还省一次往返（§4.8） |
| 占用流程实现方式 | **Lua 合成 1 次往返** | 实测远程 Redis 瓶颈在往返次数（p99 1084ms），Pipeline 可降 30 倍（§4.9） |
| 是否做对账机制 | **本期先不做** | 依赖严格的退号纪律 + 退单退号覆盖主要场景；观察线上漂移后再决定 |
| 计数器 key 是否设 TTL | **设 TTL**（与 target 同寿命） | 两个 key 同生共死，避免计数器提前消失造成 `cnt` 偏小；Redis 判满失效时降级走 DB，安全 |
| 开团时 Redis 写 target 失败 | **不回滚 DB，降级处理** | Redis 是优化层，不是正确性层 |
| TTL 取值 | `validTime + 60` 分钟 | 沿用源码排障余量惯例 |

## 八、实施后验证结果

| 项 | 结果 |
|---|---|
| `mvn -o install -DskipTests` | ✅ 编译通过 |
| `TradeLockOrderTest`（6 场景） | ✅ 全绿，含场景三「团满拦截」仍返回 E0006 |
| `RedisServiceTest`（9 场景） | ✅ 全绿 |
| Lua 链路验证（临时测试，已删除） | ✅ 初始化 / 占位 / 判满退号 / 退号再占 / 降级 全部符合预期 |
| `TagBatchJobTest` | ❌ 失败，**与本次改动无关** |

**`TagBatchJobTest` 失败根因**（已排查确认）：实库 `group_buy_order_list` 中 `user001` 的 3 条明细 `start_time` 硬编码为 2026-10-29 ~ 10-31，跑批规则是「最近 7 天内成功成团 3 次及以上」，到 2026-11-07 时窗口内只剩 1 条 → `COUNT(*) >= 3` 不成立 → 无命中。属测试数据随时间腐化的既有缺陷，人群标签链路本次未触碰。
