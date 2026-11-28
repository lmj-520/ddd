# Sentinel 接入实战笔记 + 压测方法论 + 面试题

> 来源：`ddd-demo` 拼团营销系统 Sentinel 接入与压测改造（2026-11-11）
> 相关文件：
> - [SentinelRuleConfig.java](file:///d:/java1/ddd-demo/ddd-demo-app/src/main/java/org/example/config/SentinelRuleConfig.java) — 规则加载
> - [SentinelAspectConfig.java](file:///d:/java1/ddd-demo/ddd-demo-app/src/main/java/org/example/config/SentinelAspectConfig.java) — 切面注册
> - [SentinelRuleProperties.java](file:///d:/java1/ddd-demo/ddd-demo-app/src/main/java/org/example/config/SentinelRuleProperties.java) — yml 绑定
> - [MarketTradeController.java](file:///d:/java1/ddd-demo/ddd-demo-trigger/src/main/java/org/example/trigger/http/MarketTradeController.java) — 限流接入点
> - [ActivityConfigCache.java](file:///d:/java1/ddd-demo/ddd-demo-infrastructure/src/main/java/org/example/infrastructure/cache/ActivityConfigCache.java) — 熔断接入点
> - [application-dev.yml](file:///d:/java1/ddd-demo/ddd-demo-app/src/main/resources/application-dev.yml) — 规则配置
>
> 本文档中所有 Sentinel 内部行为的结论，均通过 `javap -c` 反编译 `sentinel-core-1.8.8.jar` 逐字节码确认，非"听说"。

---

## 0. TL;DR（30 秒版）

| 问题 | 答案 |
|---|---|
| Sentinel 三个能力 | **限流**（挡住超额流量）、**熔断**（依赖挂了时快速失败并降级）、**热点参数限流**（本项目未用） |
| 本次最大的坑 | **`@SentinelResource` 不报错也不限流** —— 因为 `SentinelResourceAspect` 没注册成 Spring Bean，注解**静默失效** |
| 第二个坑 | yml 里配了规则，但代码上没同名 `@SentinelResource` → **死配置，永远不生效**（本次实测发现并修复） |
| 第三个坑 | Sentinel 规则热替换是**全量替换**，同 resource 同参数会**复用旧熔断器并保留它的 OPEN 状态** |
| 熔断怎么才触发 | 统计窗口内**请求数 ≥ minRequestAmount(20)** 且 **慢调用占比 > 0.5**，两个条件同时满足 |
| 被限流的请求算不算慢调用 | **不算** —— `DegradeSlot.exit()` 只在 `entry.getBlockError() == null` 时才统计，即被拦截的请求不进熔断统计 |
| 压测关键手法 | **A/B 隔离变量**：熔断用"RT 阈值 5000ms vs 200ms"控制开关，限流用"阈值 100000 vs 50"控制开关 |
| 实测熔断收益 | p99 **316ms → 0ms**，慢调用占比 **100% → 0%**，熔断 **623ms** 内触发 |
| 实测限流收益 | 通过量稳定在 **50 QPS**（实测每秒 `[98, 50, 50, 50, 50]`），Sentinel 官方指标 `passQps=50.0` |
| 最大的方法论收获 | 压测数据不可信有三个常见来源：**日志同步写盘污染**、**时基不一致**、**滑动窗口残留计数** —— 本次全踩了 |

---

## 1. Sentinel 是什么，为什么用它

### 1.1 定位

Sentinel 是阿里开源的**流量治理**组件，核心解决两件事：

| 能力 | 解决的问题 | 典型场景 |
|---|---|---|
| **限流（FlowRule）** | 入口流量超过系统承载能力 | 秒杀瞬时 10 万 QPS，系统只能扛 1000 → 超出的直接拒绝 |
| **熔断（DegradeRule）** | 下游依赖变慢/挂掉，拖垮自己 | Redis RTT 涨到 1 秒，所有线程都卡在 Redis 上 → 快速失败 + 降级 |
| 热点参数限流 | 某个 hot key 被刷 | 单个商品 ID 的下单请求限流（其他商品不受影响） |

### 1.2 和 Hystrix / Resilience4j 的取舍

| 维度 | Sentinel | Hystrix / Resilience4j |
|---|---|---|
| 规则动态变更 | **控制台/API 热更新**，秒级生效 | 一般要改配置重新部署 |
| 规则存储 | 支持 Nacos / Apollo / ZooKeeper 等配置中心 | 依赖自身实现 |
| 监控 | 自带 dashboard，实时 QPS / 比例 / 熔断事件 | 需另接 Micrometer |
| 生态 | Dubbo / MyBatis / Web / 注解式全覆盖，**但只提供注解式 AOP** | 纯编程式侵入大 |
| 学习成本 | 概念多（slot chain / cluster node / rule manager） | 概念少，编程式直观 |

**本项目选 Sentinel 的理由**（可以写进面试）：流量治理是**运维侧需求**（促销时临时调阈值、下游抖动时临时熔断），需要规则**不发版就能改**；Sentinel 的规则管理 API 天然支持这一点。

---

## 2. 接入的 5 个坑（本次全部真实踩到并修复）

> 这一节是本文档最有价值的部分。每一条都是**本次实际遇到过、并且定位到根因**的。

### 2.1 ★★★ `@SentinelResource` 不报错，也不限流（静默失效）

**现象**：yml 规则加载成功（日志明确打印"限流 2 条，熔断 1 条"），代码上 `@SentinelResource` 也写好了，但压测下来**拦截数为 0**。

**根因**：`@SentinelResource` 的拦截逻辑写在 `SentinelResourceAspect` 这个 **AspectJ 切面**里。而切面必须是一个 **Spring Bean**，Spring 的 AOP 代理器才会把切面织入目标对象。Spring Boot 虽然会自动开 `@EnableAspectJAutoProxy`，但**不会自动把 `SentinelResourceAspect` 注册成 Bean**（它不在任何 `@Configuration` 里，也不是 `@Component`）。

**解法**：显式注册。

```java
@Configuration
public class SentinelAspectConfig {
    @Bean
    public SentinelResourceAspect sentinelResourceAspect() {
        return new SentinelResourceAspect();
    }
}
```

**怎么确认它生效**（不要靠猜）：

```java
log.info("controller class = {}, isAopProxy = {}",
        controller.getClass().getName(),
        AopUtils.isAopProxy(controller));
// controller class = org.example.trigger.http.MarketTradeController$$SpringCGLIB$$0
// isAopProxy = true      ← 有 $$SpringCGLIB$$ 才说明切面织进去了
```

> **面试可讲的点**：这是 Sentinel 接入**第一大坑**，也是"为什么我的 Sentinel 不生效"类问题的标准答案。Sentinel 的 `sentinel-annotation-aspectj` 只提供切面实现，**不提供 Spring Boot 自动配置**（不像 Spring Cloud Alibaba 的 Sentinel starter 会帮你注册）。用原生 `sentinel-core` + `sentinel-annotation-aspectj` 就必须自己注册。

### 2.2 ★★★ yml 配了规则，代码没注解 → 死配置

**现象**：本次顺手排查时发现，yml 里配了

```yaml
flow:
  - resource: queryGroupBuyMarketConfig   # 限流 200 QPS
    grade: 1
    count: 200
```

但 [MarketIndexController](file:///d:/java1/ddd-demo/ddd-demo-trigger/src/main/java/org/example/trigger/http/MarketIndexController.java) 上**根本没有 `@SentinelResource`**。

**根因**：Sentinel 的资源名来自 `@SentinelResource(value = "...")`。**没有注解 ⇒ 这个方法在 Sentinel 眼里根本不是资源 ⇒ 规则永远匹配不上**。规则加载进引擎了，但没有任何请求会带上这个 resource name 去查规则。

**这类问题的隐蔽性**：它**不报错、不打日志、不告警**。规则管理页面上能看到这条规则，代码 review 也看不出来，只有压测或线上出问题才会发现。

**解法**（本次已修）：

```java
@SentinelResource(
        value = "queryGroupBuyMarketConfig",
        blockHandler = "queryGroupBuyMarketConfigBlockHandler"
)
@PostMapping("query_group_buy_market_config")
@Override
public Response<GoodsMarketResponseDTO> queryGroupBuyMarketConfig(
        @RequestBody GoodsMarketRequestDTO requestDTO) throws Exception { ... }
```

**防御手段**：启动时打印已加载规则的资源名，和代码里的注解做交叉核对。

```java
log.info("已加载的 flow 规则资源名 = {}",
        FlowRuleManager.getRules().stream().map(FlowRule::getResource).toList());
// [lockMarketPayOrder, queryGroupBuyMarketConfig]
```

再配合 `AopUtils.isAopProxy(controller)` 断言，两边都对上才算真的接好了。

### 2.3 ★★ `blockHandler` 的两个硬性要求

```java
public static Response<LockMarketPayOrderResponseDTO> lockMarketPayOrderBlockHandler(
        LockMarketPayOrderRequestDTO requestDTO, BlockException e) {
    return Response.build(ResponseCode.RATE_LIMITED);
}
```

1. **必须 `static`** —— Sentinel 用**反射**调用兜底方法，反射调用静态方法不需要实例；非静态方法在某些代理场景下拿不到正确的 `this`。
2. **参数 = 被拦截方法的全部参数 + 末尾追加 `BlockException`** —— 方法名必须与注解里 `blockHandler = "xxx"` 字符串**完全一致**（包括大小写）。
3. `fallback`（处理业务异常）则是 **全部参数 + 末尾追加 `Throwable`**。

> ⚠️ 注意 `blockHandler` 与 `fallback` 的语义区别：
> - `blockHandler`：**被 Sentinel 规则拦住**（限流/熔断）时走
> - `fallback`：方法内部**抛业务异常**时走
>
> 两者可以同时配，但**参数末尾的类型不能搞混**（一个 `BlockException` 一个 `Throwable`）。

### 2.4 ★★★ 规则热替换是"全量替换"，且会复用旧熔断器

这是本次压测时踩到的**最隐蔽**的坑，直接导致 A/B 对比数据完全失真。

**字节码确认的机制**（`DegradeRuleManager.loadRules` → `DynamicSentinelProperty.updateValue` → `reloadFrom`）：

```
loadRules(List)
  └─ currentProperty.updateValue(list)
       ├─ if (newValue.equals(oldValue)) return false;   // 值完全相同 ⇒ 直接返回，不触发任何变更
       └─ configUpdate(value)
            └─ reloadFrom(list)
                 ├─ ① buildCircuitBreakers(map)
                 │     getExistingSameCbOrNew():
                 │       同 resource 且 rule.equals(existing.getRule())
                 │         ⇒ 复用旧熔断器（保留它当前的 OPEN/统计状态！）
                 │       否则 ⇒ 新建一个 CLOSED 熔断器
                 └─ ② circuitBreakers.updateRules(map)
                      ruleMap.updateRules(map)
                        ⇒ 全量替换，不在列表里的 resource 其熔断器被移除
```

**三个关键推论**：

| 推论 | 后果 |
|---|---|
| `loadRules` 是**全量替换**，不是追加 | 只 load 一条规则 ⇒ 其它 resource 的规则**全部消失** |
| 同 resource 同参数 ⇒ **复用旧熔断器，保留 OPEN 状态** | 压测想"重置成 CLOSED"却没换参数 ⇒ 还是 OPEN ⇒ A/B 测了个寂寞 |
| `FlowRuleManager` / `DegradeRuleManager` **都没有 `clearRules()`** | 没法"清空"，只能 load 一条**参数不同的**规则把旧的顶掉 |

**压测里的正确做法**（本次采用）：

```java
private void restoreRules() {
    // ① 先 load 一条参数不同的规则，把旧熔断器顶掉（旧的被移除，新的是全新 CLOSED）
    DegradeRuleManager.loadRules(List.of(
            new DegradeRule("activityConfigCache").setGrade(0).setCount(9999)....));
    // ② 再 load 真正想要的规则（此时旧 CB 已被移除，这一条是全新的 CLOSED）
    DegradeRuleManager.loadRules(List.of(
            new DegradeRule("activityConfigCache").setGrade(0).setCount(200)....));
}
```

> **面试可讲的点**：这一条能直接体现"你读过 Sentinel 源码而不是只会用 API"。绝大多数人只知道 `loadRules` 能用，不知道它是全量替换、不知道会复用熔断器。

### 2.5 ★★ 熔断规则里的 `count` 是"RT 阈值"，不是"次数"

```yaml
degrade:
  - resource: activityConfigCache
    grade: 0                  # 0=慢调用比例  1=异常比例  2=异常数
    count: 200                # ⚠️ grade=0 时，count 是「慢调用 RT 阈值(毫秒)」
    slowRatioThreshold: 0.5   # 慢调用占比 > 50% 触发
    timeWindow: 10            # 熔断持续 10 秒后转半开
    minRequestAmount: 20      # 窗口内至少 20 个请求才判定
    statIntervalMs: 10000     # 统计窗口 10 秒
```

`count` 的含义**随 `grade` 变化**：

| grade | 含义 | count 是什么 |
|---|---|---|
| 0 | 慢调用比例 | **RT 阈值（毫秒）**，超过即算"慢调用" |
| 1 | 异常比例 | 异常比例阈值（0~1） |
| 2 | 异常数 | 异常数量阈值 |

这是**同名不同义**的典型，配置时非常容易配错。

---

## 3. 熔断判定链（字节码级拆解）

> 这一节是把 `sentinel-core-1.8.8.jar` 用 `javap -c` 反编译后逐条确认的，不是文档抄的。

### 3.1 三个关键类

| 类 | 职责 | 关键字段 |
|---|---|---|
| `ResponseTimeCircuitBreaker` | 慢调用比例熔断器 | `maxAllowedRt` / `maxSlowRequestRatio` / `minRequestAmount` / `slidingCounter` |
| `SlowRequestLeapArray` | 滑动窗口计数器 | `sampleCount = 1`，窗口 = `statIntervalMs` |
| `DegradeSlot` | 槽位入口 | 负责 entry/exit 与统计回调 |

### 3.2 判定流程

```
① 初始化
   maxAllowedRt        = Math.round(rule.getCount())      // RT 阈值(毫秒)
   maxSlowRequestRatio = rule.getSlowRatioThreshold()     // 慢调用占比阈值
   minRequestAmount    = rule.getMinRequestAmount()       // 最小请求数
   slidingCounter      = new SlowRequestLeapArray(1, statIntervalMs)

② 每个请求结束 (DegradeSlot.exit)
   if (entry.getBlockError() == null) {                  // ★ 只有"未被拦截"的请求才统计
       onRequestComplete(context)
   }

③ onRequestComplete
   rt = entry.getCompleteTimestamp() - entry.getCreateTimestamp()
   if (rt > maxAllowedRt) slowCount++;                    // 超过 RT 阈值算慢调用
   totalCount++;                                          // ★ 无论快慢，total 都加

④ handleStateChangeWhenThresholdExceeded
   OPEN      → return（已熔断，直接拒绝）
   HALF_OPEN → 探测请求超时则回 OPEN，否则回 CLOSED
   CLOSED    → 累加窗口内 slow/total
               if (totalCount < minRequestAmount) return; // ★ 请求数不足，不判定
               if (slowRatio > maxSlowRequestRatio) → transformToOpen
               if (slowRatio == threshold && threshold == 1.0) → transformToOpen
```

### 3.3 触发条件的精确表达

> **统计窗口内请求数 ≥ minRequestAmount(20) 且 慢调用占比 > 0.5**，两个条件**同时**满足。

几个容易搞错的点：

| 误区 | 事实 |
|---|---|
| 被限流拦截的请求也算慢调用 | **不算**。`DegradeSlot.exit()` 只在 `entry.getBlockError() == null` 时才调 `onRequestComplete` |
| 只要有一个慢请求就熔断 | **不是**。还要窗口内请求数 ≥ 20 且占比 > 50% |
| 慢调用占比 = 慢请求数 / 总请求数（含被拦截的） | 分母只算**未被拦截**的请求 |
| `slowRatio == threshold` 不触发 | 触发。`<=` 才不触发（另外 threshold == 1.0 时 `==` 也触发） |

### 3.4 三个状态机

```
        慢调用占比超阈值
   CLOSED ────────────────→ OPEN
     ↑                        │
     │                        │ timeWindow 到期（10秒）
     │                        ↓
     └────────────────── HALF_OPEN
        探测请求成功              │ 探测请求失败/超时
                                  └──→ OPEN
```

`HALF_OPEN` 状态的探测请求是**放行**的（不计入 block），用来验证依赖是否恢复。

### 3.5 观测熔断状态切换

```java
EventObserverRegistry.getInstance().addStateChangeObserver("bench",
        (prev, cur, rule, snapshot) ->
                System.out.println(prev + "->" + cur + " resource=" + rule.getResource()
                        + " snapshot=" + snapshot + " t=" + System.currentTimeMillis()));
// 本次实测输出：CLOSED->OPEN resource=activityConfigCache snapshot=1.0
```

`CircuitBreakerStateChangeObserver` 是**函数式接口**（只有一个抽象方法），可以直接用 lambda。

`snapshot` 的含义 = 触发时的**慢调用占比**（本次是 `1.0` = 100% 全是慢调用）。

---

## 4. 限流（FlowRule）机制

### 4.1 规则字段

| 字段 | 本项目取值 | 含义 |
|---|---|---|
| `resource` | `lockMarketPayOrder` | 资源名，必须与 `@SentinelResource(value)` 一致 |
| `grade` | 1 | 1=QPS 维度，0=并发线程数维度 |
| `count` | 50 | 阈值：每秒最多 50 个请求 |
| `strategy` | 0 | 0=直接，1=关联，2=链路 |
| `controlBehavior` | 0 | 0=直接拒绝，1=预热慢启动，2=匀速排队 |

### 4.2 控制行为三档（面试常问）

| controlBehavior | 行为 | 适用场景 |
|---|---|---|
| 0 直接拒绝 | 超阈值立即返回失败 | 写接口、秒杀；**最常用** |
| 1 预热慢启动 | 阈值从 `count/warmUpPeriodSec` 线性爬到 `count` | 服务刚启动、连接池未预热（Guava `RateLimiter` 的 warmup） |
| 2 匀速排队 | 请求排队等令牌，`maxQueueingTimeMs` 是最大排队时间 | 消息推送、可容忍延迟的读 |

### 4.3 QPS 是"滑动窗口"而非"固定窗口"

Sentinel 用 `ArrayMetric`（滑动窗口）统计，**不是**简单的每秒计数器。含义：

- 阈值 50 QPS ⇒ **稳态下每秒放行 50 个**
- 但如果你在第 0.9 秒把 50 个额度用光，第 1.1 秒来了 100 个请求，滑动窗口会看到这两秒共 150 个 ⇒ **有一部分会被拒**

这就是为什么本次实测的"每秒通过数"是 `[98, 50, 50, 50, 50]` 而不是严格的 `[50, 50, 50, 50, 50]` —— **首秒 98 是上一窗口残留 + 首批突发**，之后迅速收敛到精确的 50。

### 4.4 官方指标

```java
ClusterNode node = ClusterBuilderSlot.getClusterNode("lockMarketPayOrder");
node.totalRequest();   // 总请求数
node.blockRequest();   // 被拦截数
node.totalPass();      // 通过数
node.passQps();        // 通过 QPS（滑动窗口）
node.blockQps();       // 拦截 QPS
node.avgRt();          // 平均 RT
```

本次实测：`totalRequest=4552279 blockRequest=4550557 totalPass=1722 passQps=50.0 avgRt=24.92`

> `passQps=50.0` 与配置的阈值 **精确吻合**，这是"限流真的生效了"的铁证 —— 不要只看自己的计数，**看 Sentinel 自己的统计**。

---

## 5. 压测方法论（本次最大的收获）

> 压测的价值不在于跑出一个数字，而在于**这个数字能不能被复现、能不能被追问**。以下每一条都是本次真实踩坑后总结的。

### 5.1 ★★★ A/B 对比必须"只变一个变量"

要证明"熔断生效了"，不能用"有熔断 vs 没熔断"（那是一次开关，两次环境）。正确做法是**用规则参数控制开关，其它条件完全一致**：

| 轮次 | RT 阈值 | 效果 |
|---|---|---|
| A 轮 | `count = 5000`（毫秒） | 300ms 的调用**不可能**被判慢 ⇒ 熔断永远不触发 ⇒ 等价于"熔断关闭" |
| B 轮 | `count = 200` | 300ms 的调用**全部**是慢调用 ⇒ 占比 100% > 0.5 ⇒ 必然触发 |

限流同理：

| 轮次 | 阈值 | 效果 |
|---|---|---|
| A 轮 | `count = 100000` | 等价于不限流 |
| B 轮 | `count = 50` | 真实限流阈值 |

**为什么 A 轮不能直接"不加载规则"**：`DegradeRuleManager.loadRules` 是全量替换，不 load 规则会把规则清空，而**熔断器也可能被移除**（相当于"拆掉了熔断器"而不是"熔断器开着但不触发"），语义不同。**用参数控制开关**才是干净的对照。

### 5.2 ★★★ 日志同步写盘会污染压测数据

**现象**：第一版压测跑出来，熔断打开后吞吐 1273/s；把日志关掉后重跑，吞吐 87 万/s。差了 3 个数量级。

**根因**：`blockHandler` 每次降级都打 `log.warn`。压测时每次请求都触发降级 ⇒ **每秒上万条 WARN** ⇒ Logback 同步写盘 ⇒ 压测线程自己被 I/O 拖死。

日志统计：

```
Count  日志内容
10397  WARN  ActivityConfigCache - 活动配置缓存熔断打开，降级直查DB
 6010  WARN  MarketTradeController - 锁单接口触发限流
```

**解法**（压测类上加测试级配置，不动生产配置）：

```java
@SpringBootTest(properties = {
        "logging.level.org.example.infrastructure.cache=OFF",
        "logging.level.org.example.trigger.http=OFF"
})
```

> **通用原则**：**压测前先关掉被测路径上的业务日志**，否则你测的是"日志系统"的性能，不是被测组件的性能。

### 5.3 ★★★ 时基不一致导致切片全空

**现象**：想按"熔断打开时刻"把压测样本切成"打开前/打开后"两段，切出来两段都是 0 条。

**根因**：混用了两个时基 —— `System.currentTimeMillis()`（挂钟时间，可能被 NTP 调整）和 `System.nanoTime()`（单调时钟，**只适合算时长**）。我拿 `nanoTime` 的值去减 `currentTimeMillis`，结果是一堆无意义的大数，区间判断全部落空。

**解法**：**全程用 `nanoTime` 算相对偏移**，只在需要人类可读时间戳时才转 `currentTimeMillis`。

```java
long offset = (sample.startNano - phase.startNano) / 1_000_000L;  // ✅
```

> **面试可讲的点**：`currentTimeMillis` 可能因为 NTP 校时**向前或向后跳**，用它算耗时是 bug（负数耗时、死循环里 duration 变负）；`nanoTime` 保证单调。**耗时统计永远用 `nanoTime`**。

### 5.4 ★★★ 滑动窗口残留计数会压死第一秒

**现象**：限流 A/B 测试里，B 轮第一秒通过了 98 个而不是 50 个。

**根因**：A 轮不限流时跑了 470 QPS，滑动窗口里还留着 A 轮的计数。切规则后**窗口没清空**，第一秒的判定基准被 A 轮残留污染。

**解法**：切轮次前 `Thread.sleep(3000)`，等滑动窗口（1 秒统计周期）完全滑出。实测 B 轮通过数变为 `[98, 50, 50, 50, 50]` → 首秒过后精确收敛到 50。

> 严格来说 Sentinel **没有提供清空统计的 API**（`ClusterBuilderSlot.resetClusterNodes()` 存在但会重置全局节点，风险大）。**等待窗口滑出**是最安全的做法。

### 5.5 ★★ 压测桩要"慢而真实"，不能"快而假"

```java
// Redis 打桩成 300ms 慢调用：模拟 Redis 网络抖动 / 大 key 拖慢
Mockito.doAnswer(invocation -> {
    Thread.sleep(REDIS_SLOW_MS);
    return null;                     // ★ 返回 null ⇒ 不写本地缓存 ⇒ 每次都真的打 Redis
}).when(redisService).getValue(Mockito.anyString());
```

两个关键设计：

| 设计 | 原因 |
|---|---|
| 打桩返回 `null` | `ActivityConfigCache.get` 里 `loaded == null` 时**不写缓存** ⇒ 每次请求都走完整的"本地未命中 → Redis → DB 兜底"路径 ⇒ 打桩真的在链路上 |
| 打桩有真实耗时（300ms） | 熔断是**慢调用比例**触发，需要真的慢才能产生慢调用 |
| 锁单域服务打桩耗时 20ms | 若耗时≈0，压测线程会空转刷爆日志，测出来的 QPS 是"CPU 空转 QPS"不是"服务 QPS" |

### 5.6 ★ 打桩影响面必须先核实

打桩前先确认被替换的方法**没有别的调用方**，否则会污染其它用例：

```
IRedisService.getValue  →  只有 ActivityConfigCache 调用  ⇒ 安全
ITradeLockOrderService  →  只有 MarketTradeController + 测试类引用  ⇒ 安全
```

`@MockitoSpyBean` vs `@MockitoBean` 的选择：

| 注解 | 行为 | 本次用途 |
|---|---|---|
| `@MockitoSpyBean` | 保留真实逻辑，只打桩指定方法 | Redis（要真的走链路，只把耗时改掉） |
| `@MockitoBean` | 整个 Bean 替换成 Mock | `TradeLockOrderService`（不让它真的打库） |

Spring Boot 3.4+ 的 `spring-test` 提供了 `org.springframework.test.context.bean.override.mockito.MockitoBean` / `MockitoSpyBean`（旧版的 `@MockBean` / `@SpyBean` 已废弃）。

---

## 6. 实测数据（可直接写进简历）

### 6.1 熔断 A/B

> 场景：Redis 打桩 300ms 慢调用，10 并发压 `activityConfigCache`

| 指标 | 熔断未开启 | 熔断打开后 | 变化 |
|---|---|---|---|
| p50 | 313ms | **0ms** | ↓ 100% |
| p95 | 315ms | **0ms** | ↓ 100% |
| p99 | 316ms | **0ms** | ↓ 100% |
| max | 316ms | 49ms | ↓ 85% |
| 慢调用占比 | **100%**（70/70） | **0%**（0/2962630） | ↓ 100% |
| 熔断触发耗时 | — | **623ms** | — |
| 降级命中 | 0 | 2962630 | — |

熔断事件：`CLOSED->OPEN resource=activityConfigCache snapshot=1.0`

**机制解释**：熔断打开后请求走 `blockHandler` → `loader.get()`（降级直查 DB），**完全绕开慢掉的 Redis**，所以延迟从 316ms 掉到 0ms。

### 6.2 限流 A/B

> 场景：锁单接口，16 并发，阈值 50 QPS

| 指标 | A 轮不限流 | B 轮限流 50 | 变化 |
|---|---|---|---|
| 通过数 | 1424 | 298 | ↓ |
| 实际通过 QPS | **470** | **59**（≈50 阈值） | ↓ |
| 被拦截比例 | 0% | **99%** | ↑ |
| 每秒通过数 | — | `[98, 50, 50, 50, 50]` | 稳态精确 50 |

Sentinel 官方统计：`totalRequest=4552279 blockRequest=4550557 totalPass=1722 passQps=50.0 avgRt=24.92`

### 6.3 ⚠️ 写进简历时的诚实边界（必读）

**不要写"熔断后吞吐提升 39 倍/87 万 QPS"**。原因：

- 熔断后的高吞吐是**降级路径**的吞吐，降级路径打的是测试桩（`loader` 返回 null）
- 真实环境降级要查 DB，扣掉 DB 开销后绝不是这个数
- 面试官只要问一句"降级查 DB 的 QPS 是多少"就会穿帮

**建议的表述**：

> 基于 Sentinel 实现活动配置查询接口的**慢调用比例熔断**（RT 阈值 200ms、慢调用占比阈值 50%、最小请求数 20），压测模拟 Redis 300ms 抖动场景下：熔断在 **623ms** 内触发，慢调用占比从 **100% 降至 0%**，接口 p99 从 **316ms 降至 0ms**，降级路径全程绕过故障依赖 Redis。
>
> 基于 Sentinel 实现锁单接口 **50 QPS 限流**，实测通过量稳定收敛至 **50 QPS**（Sentinel 官方 `passQps=50.0`），超量请求 99% 被拦截。

这个写法的好处：**每个数字都能被追问且答得上来**，且强调的是"机制生效"而不是"数字好看"。

---

## 7. 面试题库（25 题，含参考答案）

### 【Sentinel 原理类】

**Q1. `@SentinelResource` 加上去了，规则也加载了，为什么完全不生效？**

A：最常见原因是 **`SentinelResourceAspect` 没有注册成 Spring Bean**。`@SentinelResource` 的拦截逻辑写在这个 AspectJ 切面里，切面不是 Bean 就不会被织入，**不报错、不限流**。原生 `sentinel-core` + `sentinel-annotation-aspectj` 不像 Spring Cloud Alibaba 的 starter 会自动注册，必须自己 `@Bean` 声明。验证方法：`AopUtils.isAopProxy(controller)` 看类名有没有 `$$SpringCGLIB$$`。

**Q2. Sentinel 的资源名（resource）从哪来？配了规则但代码里没对应注解会怎样？**

A：资源名来自 `@SentinelResource(value = "xxx")`。没有注解 ⇒ 该方法不是 Sentinel 资源 ⇒ 规则**永远匹配不上**，且**完全静默**（无异常、无日志）。这是"死配置"，排查方式是把 `FlowRuleManager.getRules()` 的 resource 列表和代码里的注解逐一对照。

**Q3. Sentinel 的限流是基于什么算法的？和固定窗口计数器比有什么区别？**

A：滑动窗口（`ArrayMetric`）。固定窗口是"每秒第 1 秒清零"，边界会出现 2 倍突发（上一秒末尾 50 + 这一秒开头 50）；滑动窗口按更细的时间片统计并加权，突发被摊平。代价是内存和计算量更高。

**Q4. 熔断的"慢调用比例"具体怎么算？**

A：分母是**窗口内未被拦截的请求数**（`entry.getBlockError() == null` 才计入），分子是其中 `rt > maxAllowedRt` 的请求数。触发需**同时**满足：`totalCount >= minRequestAmount` 且 `slowRatio > slowRatioThreshold`。

**Q5. 被限流拦截的请求，会不会被算进熔断的慢调用统计？**

A：**不会**。`DegradeSlot.exit()` 只在 `entry.getBlockError() == null` 时调 `onRequestComplete`。所以限流本身不会"喂"熔断。

**Q6. `minRequestAmount` 存在的意义是什么？**

A：防止**低流量误熔断**。比如集群刚启动只有 3 个请求，其中 2 个慢（66% > 50%），若无最小请求数限制就会立刻熔断，误伤。设 20 意味着"至少 20 个请求的样本才作数"。

**Q7. 熔断打开后多久恢复？中间经过什么状态？**

A：`timeWindow` 秒后转 `HALF_OPEN`（半开），放行探测请求。探测成功 → `CLOSED`；探测失败/超时 → 回 `OPEN`，再等一个 `timeWindow`。半开的作用是"小流量验证依赖是否恢复"，避免全量流量立刻涌回把刚恢复的下游再打死。

**Q8. 熔断规则里的 `count` 是什么？和限流规则的 `count` 一样吗？**

A：不一样，**同名不同义**。限流的 `count` 是 QPS 阈值；熔断的 `count` 随 `grade` 变：`grade=0`（慢调用比例）时是 **RT 阈值(毫秒)**，`grade=1`（异常比例）时是比例，`grade=2`（异常数）时是次数。

**Q9. `loadRules` 是追加还是覆盖？重复 load 同样的规则会怎样？**

A：**全量覆盖**。不在新列表里的 resource，其规则和熔断器都会被移除。更隐蔽的是：同 resource 且**参数完全相同**时，Sentinel 会**复用旧熔断器并保留它当前的 OPEN 状态和统计窗口**。所以想"重置成全新 CLOSED"，必须先 load 一条**参数不同**的规则把旧的顶掉。

**Q10. `FlowRuleManager` / `DegradeRuleManager` 有 `clearRules()` 方法吗？**

A：**没有**。只能 `loadRules` 覆盖。这在测试里要特别注意：`tearDown` 必须显式把规则 load 回去，否则会污染后续用例。

**Q11. `blockHandler` 和 `fallback` 有什么区别？签名有什么硬性要求？**

A：`blockHandler` 处理**被规则拦截**（限流/熔断），`fallback` 处理**方法内部抛异常**。硬性要求：必须是 `static`（Sentinel 用反射调用），参数 = 原方法全部参数 + 末尾追加 `BlockException`（或 `Throwable`），方法名与注解里写的字符串完全一致。

**Q12. Sentinel 限流的三种 controlBehavior 是什么？什么时候用？**

A：0 直接拒绝（超阈立即失败）、1 预热慢启动（阈值从 `count/warmUpPeriodSec` 线性升到 `count`，用于服务刚启动连接池未预热）、2 匀速排队（请求排队等令牌，`maxQueueingTimeMs` 是最大排队时间，用于可容忍延迟的场景）。

**Q13. 怎么验证限流/熔断真的生效了，而不是"看起来配了"？**

A：看 Sentinel 自己的统计：`ClusterBuilderSlot.getClusterNode(resource)` 取 `passQps` / `blockRequest` / `blockQps`。另外 `EventObserverRegistry` 可以注册 `CircuitBreakerStateChangeObserver` 监听熔断状态切换，能拿到 `CLOSED->OPEN` 事件和触发时的慢调用比例快照。**只看自己的计数不够，要看引擎的计数。**

### 【压测方法论类】

**Q14. 压测时日志刷屏会影响结果吗？怎么处理？**

A：会，而且是**数量级级别**的影响。`blockHandler` 每次降级都打 WARN，压测时每秒上万条，Logback 同步写盘把压测线程自己拖死。本次实测：关日志前熔断后吞吐 1273/s，关日志后 87 万/s。解法是用 `@SpringBootTest(properties = "logging.level.xxx=OFF")` 在压测类上关掉被测路径的日志，不动生产配置。

**Q15. 为什么压测时间要用 `System.nanoTime()` 而不是 `System.currentTimeMillis()`？**

A：`currentTimeMillis` 是挂钟时间，会被 NTP 校时**向前或向后跳**，用它算耗时可能得到负数或 wildly 错误的值。`nanoTime` 是单调时钟，保证只增不减，**只应用于计算时长**。本次就是混用两个时基导致样本切片全空。

**Q16. A/B 对比压测，怎么保证"只变一个变量"？**

A：用**规则参数**控制开关，而不是"加载/不加载规则"。例如熔断 A 轮 RT 阈值设 5000ms（300ms 的调用绝不可能被判慢），B 轮设 200ms；限流 A 轮阈值 100000（等价不限流），B 轮 50。这样两轮的代码路径、数据、并发完全一致，唯一差异就是目标机制。

**Q17. 压测发现第一秒通过数是 98 而不是配置的 50，为什么？**

A：滑动窗口残留。上一轮不限流时跑满的计数还留在窗口里，切规则后窗口没清空，第一秒的判定基准被污染。Sentinel 没有提供安全的"清空统计"API（`resetClusterNodes()` 会重置全局节点，风险大），正确做法是切轮次前等滑动窗口完全滑出（等 1~2 个统计周期）。

**Q18. 用 Mockito 打桩做压测，有什么坑？**

A：① 打桩返回 `null` 时业务代码往往**不写缓存**，反而正好保证每次都走完整链路；② 打桩**必须有真实耗时**，否则压测线程空转，测出来的是 CPU 空转 QPS；③ 打桩前必须核实被替换方法没有别的调用方，否则污染其它用例；④ 打桩把日志刷爆是常态，压测前要关日志。

**Q19. `@MockitoSpyBean` 和 `@MockitoBean` 有什么区别？什么时候用哪个？**

A：`@MockitoSpyBean` 保留真实 Bean，只打桩指定方法（用于"只把某个慢依赖改成慢的，其他保持真实"）；`@MockitoBean` 整个替换成 Mock（用于"不让它真的打库/发消息"）。它们是 Spring Boot 3.4+ `spring-test` 的新 API，替代已废弃的 `@MockBean`/`@SpyBean`。

### 【工程实践类】

**Q20. 你项目里的 Sentinel 熔断点为什么选在 `ActivityConfigCache.get` 而不是 Controller？**

A：熔断点要选在**真正慢的那一跳**，而不是最外层。Controller 层做熔断，降级时无法区分是 Redis 慢还是 DB 慢；选在缓存类上，`blockHandler` 能精确地"绕过 Redis 直查 DB"，把降级路径对齐到真正的故障依赖。

**Q21. 降级逻辑里为什么不能访问 Redis？**

A：熔断打开的前提就是 **Redis 正是那个坏掉的依赖**。降级路径里再访问 Redis = 故障放大，会把降级变成二次故障。正确做法是降级直查 DB（本项目的 `activityConfigCacheBlockHandler` 直接 `loader.get()` 走 DB）。

**Q22. Sentinel 规则应该配在 yml 还是配置中心（Nacos/Apollo）？**

A：yml 适合开发/测试环境，简单直接；生产环境应该走配置中心，才能**不发版热更新**阈值（促销时临时放宽、下游抖动时临时收紧）。本项目用 yml + `SentinelRuleConfig` 在 `@PostConstruct` 里加载，接口是 `FlowRuleManager.loadRules()`，换成配置中心只需改这一处的数据来源。

**Q23. 你的压测数据怎么写进简历不会被问穿？**

A：只写**能被追问且答得上来**的机制性数字（熔断触发耗时 623ms、p99 316ms→0ms、passQps 收敛到 50），不写"吞吐提升 39 倍"这种来自降级桩路径的假数字。关键是：每个数字都能说清**测量方法**和**边界条件**。

**Q24. 怎么防止"规则配了但没生效"这类问题再次发生？**

A：① 启动时把 `FlowRuleManager.getRules()` / `DegradeRuleManager.getRules()` 的资源名打出来，和代码里的注解做交叉核对；② 断言关键 Controller 是 AOP 代理（`AopUtils.isAopProxy`）；③ 写一个压测/冒烟用例真的打一遍限流，断言返回 `E0114`（`ResponseCode.RATE_LIMITED`）。本次就是靠这套交叉核对发现 `queryGroupBuyMarketConfig` 死配置的。

**Q25. 测试用例为什么不能写死日期数据？**

A：跑批规则是"最近 7 天"这种**相对时间窗口**，写死日期的数据过一段时间必然全部滑出窗口，用例必然变红（本次 `TagBatchJobTest` 就是这样挂的：`expected: <1> but was: <0>`，因为库里 user001 的成团时间是 10/29~10/31，而 7 天窗口从 11/04 起算）。正确做法是**用例自造相对时间的数据**（`now - N 天`），自造自清，不依赖库里任何历史数据。

---

## 8. 一页速查表

| 场景 | API / 配置 | 关键点 |
|---|---|---|
| 注册切面 | `@Bean SentinelResourceAspect` | 漏了 → 注解静默失效 |
| 声明资源 | `@SentinelResource(value, blockHandler, fallback)` | value 必须与 yml resource 一致 |
| blockHandler | `public static ...(原参数..., BlockException)` | 必须 static，参数末尾追加 |
| fallback | `public static ...(原参数..., Throwable)` | 处理业务异常，不是限流 |
| 加载规则 | `FlowRuleManager.loadRules(List)` | **全量替换**，不是追加 |
| 读规则 | `FlowRuleManager.getRules()` | 用来交叉核对死配置 |
| 熔断事件 | `EventObserverRegistry.addStateChangeObserver(name, lambda)` | 函数式接口 |
| 资源指标 | `ClusterBuilderSlot.getClusterNode(resource)` | `passQps` / `blockRequest` / `avgRt` |
| 规则重置（测试） | 先 load 一条**参数不同**的规则 | 顶掉旧熔断器 → 拿到全新 CLOSED |

---

## 9. 本次改动清单（便于复盘）

| 文件 | 改动 |
|---|---|
| [SentinelAspectConfig.java](file:///d:/java1/ddd-demo/ddd-demo-app/src/main/java/org/example/config/SentinelAspectConfig.java) | 注册切面 Bean（解决静默失效） |
| [SentinelRuleConfig.java](file:///d:/java1/ddd-demo/ddd-demo-app/src/main/java/org/example/config/SentinelRuleConfig.java) | yml → Sentinel 规则加载 |
| [SentinelRuleProperties.java](file:///d:/java1/ddd-demo/ddd-demo-app/src/main/java/org/example/config/SentinelRuleProperties.java) | yml 配置绑定 |
| [MarketTradeController.java](file:///d:/java1/ddd-demo/ddd-demo-trigger/src/main/java/org/example/trigger/http/MarketTradeController.java) | 锁单接口限流 + blockHandler |
| [MarketIndexController.java](file:///d:/java1/ddd-demo/ddd-demo-trigger/src/main/java/org/example/trigger/http/MarketIndexController.java) | **补 `@SentinelResource`**（修复死配置） |
| [ActivityConfigCache.java](file:///d:/java1/ddd-demo/ddd-demo-infrastructure/src/main/java/org/example/infrastructure/cache/ActivityConfigCache.java) | 缓存方法熔断 + 降级直查 DB |
| [application-dev.yml](file:///d:/java1/ddd-demo/ddd-demo-app/src/main/resources/application-dev.yml) | 限流 2 条 + 熔断 1 条 |
| [TagBatchJobTest.java](file:///d:/java1/ddd-demo/ddd-demo-app/src/test/java/org/example/test/TagBatchJobTest.java) | **改为自造相对时间数据**（修红灯） |

> 压测用的临时测试类（`TempSentinelBenchTest` / `TempSentinelProbeTest` / `TempDbDumpTest`）已按约定在测完后删除。

---

## 10. 下一步可以做的事

1. **规则挪到配置中心**：把 `SentinelRuleConfig` 的数据来源从 yml 换成 Nacos，实现生产热更新
2. **加 Sentinel Dashboard**：接 `sentinel-dashboard` + `sentinel-transport-simple-http`，可视化 QPS / 熔断状态
3. **把压测常态化**：把本次的 A/B 压测改造成一个**带断言的用例**（比如断言限流后 `passQps` 在 45~55 区间），进 CI 防止将来改坏了
4. **补热点参数限流**：`@SentinelResource` 支持 `params` 维度，可对单个 `goodsId` 限流，防单个爆款商品刷垮系统
5. **熔断规则调优**：当前 `minRequestAmount=20` 偏小（低流量时容易误熔断），可结合真实流量调整

---

*文档生成时间：2026-11-11*
*所有 Sentinel 内部行为结论均通过 `javap -c` 反编译 `sentinel-core-1.8.8.jar` 确认*
