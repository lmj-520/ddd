# Sentinel 面试速记卡（背诵版）

> 配套完整版：[sentinel-integration-and-benchmark.md](file:///d:/java1/ddd-demo/.trae/documents/sentinel-integration-and-benchmark.md)
> 用法：先背下面的「一句话答案」，答完面试官追问再翻完整版对应题号。

---

## 一、必须张口就来的 10 个数字

| 数字 | 含义 | 用在哪句 |
|---|---|---|
| **623ms** | 熔断从触发到 OPEN 的耗时 | "熔断在 623ms 内触发" |
| **316ms → 0ms** | 熔断前后 p99 | "p99 从 316ms 降到 0ms" |
| **100% → 0%** | 熔断前后慢调用占比 | "慢调用占比从 100% 降到 0%" |
| **50 QPS** | 限流阈值 | "实测通过量稳定收敛到 50 QPS" |
| **470 → 59 QPS** | 限流前后实际通过 QPS | "不限流 470 QPS，限流后 59 QPS" |
| **99%** | 限流后被拦截比例 | "超量请求 99% 被拦截" |
| **20** | minRequestAmount | "窗口内至少 20 个请求才判定" |
| **0.5** | 慢调用占比阈值 | "慢调用占比超过 50%" |
| **200ms** | RT 阈值 | "RT 阈值 200ms" |
| **1.8.8** | Sentinel 版本 | "sentinel-core 1.8.8" |

---

## 二、Q1–Q5：原理类（必背）

### Q1 `@SentinelResource` 加了、规则也加载了，为什么不生效？

**一句话**：`SentinelResourceAspect` 没注册成 Spring Bean，注解**静默失效**。

展开：切面必须是 Bean 才会被织入。原生 `sentinel-core` + `sentinel-annotation-aspectj` **不像 Spring Cloud Alibaba 的 starter 会自动注册**，必须自己 `@Bean` 声明。

验证：`AopUtils.isAopProxy(controller)` → 类名带 `$$SpringCGLIB$$` 才算生效。

---

### Q2 资源名从哪来？配了规则代码没注解会怎样？

**一句话**：资源名来自 `@SentinelResource(value)`；没注解 ⇒ 方法不是资源 ⇒ 规则**永远匹配不上**，且**完全静默**。

防御：把 `FlowRuleManager.getRules()` 的 resource 列表和代码注解逐一对照。（本次就是靠这个发现 `queryGroupBuyMarketConfig` 死配置）

---

### Q3 限流用什么算法？和固定窗口比差在哪？

**一句话**：**滑动窗口**（`ArrayMetric`），不是每秒计数器。

固定窗口边界会 2 倍突发（上秒末尾 50 + 这秒开头 50）；滑动窗口按细时间片加权，突发被摊平。代价是内存和计算量。

---

### Q4 慢调用比例具体怎么算？

**一句话**：分母 = 窗口内**未被拦截**的请求数，分子 = 其中 `rt > RT阈值` 的数。

触发需**同时**满足：`请求数 >= minRequestAmount` 且 `慢调用占比 > 阈值`。

---

### Q5 被限流拦截的请求，算进熔断统计吗？

**一句话**：**不算**。`DegradeSlot.exit()` 只在 `entry.getBlockError() == null` 时才调 `onRequestComplete`。

---

## 三、Q6–Q10：容易被问倒的细节

### Q6 `minRequestAmount` 有什么用？

**一句话**：防**低流量误熔断**。只有 3 个请求其中 2 个慢（66%>50%）就会熔断，误伤；设 20 意为"至少 20 个样本才作数"。

---

### Q7 熔断打开后怎么恢复？

**一句话**：`timeWindow` 秒后转 `HALF_OPEN` → 放行探测请求 → 成功回 `CLOSED`，失败回 `OPEN`。

半开的作用：小流量验证依赖是否恢复，避免全量涌回把刚恢复的下游再打死。

---

### Q8 熔断的 `count` 和限流的 `count` 一样吗？

**一句话**：**不一样，同名不同义**。

| grade | count 含义 |
|---|---|
| 0 慢调用比例 | **RT 阈值(毫秒)** |
| 1 异常比例 | 异常比例阈值 |
| 2 异常数 | 异常次数 |

---

### Q9 `loadRules` 是追加还是覆盖？重复 load 同样规则会怎样？

**一句话**：**全量覆盖**；且同 resource 同参数会**复用旧熔断器并保留它 OPEN 的状态**。

测试想重置成 CLOSED，必须先 load 一条**参数不同**的规则把旧的顶掉。

---

### Q10 `FlowRuleManager` / `DegradeRuleManager` 有 `clearRules()` 吗？

**一句话**：**没有**，只能 `loadRules` 覆盖 ⇒ 测试 `tearDown` 必须显式把规则 load 回去。

---

## 四、Q11–Q13：API 细节

### Q11 `blockHandler` 和 `fallback` 区别？签名要求？

**一句话**：
- `blockHandler`：被**规则拦截**（限流/熔断）时走
- `fallback`：方法内部**抛业务异常**时走

硬性要求：① **必须 `static`**（Sentinel 反射调用）；② 参数 = 原方法全部参数 + 末尾追加 `BlockException`（fallback 是 `Throwable`）；③ 方法名与注解字符串完全一致。

---

### Q12 三种 controlBehavior？

**一句话**：0 直接拒绝 / 1 预热慢启动（连接池未预热时用）/ 2 匀速排队（可容忍延迟时用）。

---

### Q13 怎么验证限流熔断真的生效？

**一句话**：**看 Sentinel 自己的统计**，别只信自己的计数。

```java
ClusterBuilderSlot.getClusterNode(resource).passQps();      // 本次实测 50.0，与阈值精确吻合
EventObserverRegistry.getInstance().addStateChangeObserver("x", lambda);  // 拿 CLOSED->OPEN 事件
```

---

## 五、Q14–Q19：压测方法论（最能体现工程能力）

### Q14 压测时日志刷屏影响结果吗？

**一句话**：**会，而且是数量级级别**。

本次实测：关日志前熔断后吞吐 1273/s，关日志后 87 万/s。因为 `blockHandler` 每次降级都打 WARN，每秒上万条，Logback 同步写盘把压测线程拖死。

解法：`@SpringBootTest(properties = "logging.level.xxx=OFF")` 关掉被测路径日志，不动生产配置。

---

### Q15 为什么用 `nanoTime` 不用 `currentTimeMillis`？

**一句话**：`currentTimeMillis` 会被 NTP 校时**向前/向后跳**，算耗时可能出负数；`nanoTime` 单调，**只用于算时长**。

本次混用两个时基导致压测样本切片全空。

---

### Q16 A/B 对比怎么保证"只变一个变量"？

**一句话**：用**规则参数**控制开关，不是"加载/不加载规则"。

熔断：A 轮 RT 阈值 5000ms（300ms 调用绝不可能被判慢）vs B 轮 200ms。
限流：A 轮阈值 100000（等价不限流）vs B 轮 50。

---

### Q17 第一秒通过 98 而不是 50，为什么？

**一句话**：**滑动窗口残留**。上一轮不限流的计数还在窗口里，切规则后窗口没清空。

Sentinel 没有安全的清空统计 API（`resetClusterNodes()` 重置全局节点风险大）⇒ 切轮次前等 1~2 个统计周期滑出。

---

### Q18 Mockito 打桩做压测的坑？

**一句话**：
1. 打桩返回 `null` 时业务代码**不写缓存** ⇒ 反而保证每次都走完整链路
2. 打桩**必须有真实耗时**，否则压测线程空转，测的是 CPU 空转 QPS
3. 打桩前核实被替换方法**没有别的调用方**
4. 打桩会把日志刷爆，压测前关日志

---

### Q19 `@MockitoSpyBean` vs `@MockitoBean`？

**一句话**：
- `@MockitoSpyBean` **保留真实逻辑**，只打桩指定方法（把慢依赖改成慢的）
- `@MockitoBean` 整个替换成 Mock（不让它真的打库）

Spring Boot 3.4+ `spring-test` 新 API，替代已废弃的 `@MockBean`/`@SpyBean`。

---

## 六、Q20–Q25：工程决策类

### Q20 熔断点为什么选在 `ActivityConfigCache.get` 而不是 Controller？

**一句话**：要选在**真正慢的那一跳**。Controller 层熔断降级时无法区分是 Redis 慢还是 DB 慢；选在缓存类上，blockHandler 能精确"绕过 Redis 直查 DB"。

---

### Q21 降级逻辑里为什么不能访问 Redis？

**一句话**：熔断打开的前提就是 **Redis 正是那个坏掉的依赖**。降级再访问 Redis = 故障放大，降级变二次故障。

---

### Q22 规则该配 yml 还是配置中心？

**一句话**：yml 适合开发测试；生产应走 Nacos/Apollo，才能**不发版热更新**阈值。

本项目 yml + `@PostConstruct` 里 `loadRules`，换配置中心只改这一处数据来源。

---

### Q23 压测数据怎么写简历不被问穿？

**一句话**：只写**能被追问且答得上来**的机制性数字，不写"吞吐提升 39 倍"这种来自降级桩路径的假数字。

**❌ 别说**：熔断后吞吐 87 万 QPS（那是降级路径打桩的数字，真实环境要扣 DB 开销）
**✅ 说**：熔断 623ms 触发，p99 316ms→0ms，慢调用占比 100%→0%，降级路径全程绕过故障依赖

---

### Q24 怎么防止"规则配了没生效"再次发生？

**一句话**：三重校验
1. 启动时打印 `FlowRuleManager.getRules()` 的资源名，与代码注解交叉核对
2. 断言关键 Controller 是 AOP 代理
3. 写压测/冒烟用例真打一遍，断言返回 `E0114`（`ResponseCode.RATE_LIMITED`）

---

### Q25 测试用例为什么不能写死日期？

**一句话**：跑批规则是"最近 7 天"这种**相对时间窗口**，写死日期必然滑出窗口变红。

本次 `TagBatchJobTest` 挂的原因：库里 user001 成团时间是 10/29~10/31，而 7 天窗口从 11/04 起算 ⇒ 采集到 0 人。

正确做法：**用例自造相对时间数据**（`now - N 天`），自造自清。

---

## 七、应急速答卡（被问懵时看这三条）

1. **"Sentinel 不生效"** → 切面 Bean 没注册 + 资源名对不上，这两个占 90%
2. **"熔断怎么触发的"** → 窗口内请求数 ≥ minRequestAmount **且** 慢调用占比 > 阈值，被拦截的请求不计入统计
3. **"数据怎么来的"** → A/B 对比，只用规则参数控制开关，压测前关日志，耗时用 nanoTime，切轮次等窗口滑出

---

## 八、面试话术模板（30 秒自我介绍版）

> 我在拼团营销系统里接了 Sentinel 做**限流 + 熔断**。
>
> **限流**：锁单接口 50 QPS，熔断判定和资源名注册是重点 —— 我踩过 `SentinelResourceAspect` 没注册成 Bean 导致注解静默失效的坑，也排查出 yml 里一条规则因为代码没同名注解而永远不生效。
>
> **熔断**：选在活动配置缓存这一跳，因为 Redis 抖动是真正的慢源；降级路径直接绕开 Redis 查 DB。
>
> **实测**：Redis 模拟 300ms 抖动，熔断 623ms 内触发，慢调用占比 100% 降到 0%，p99 从 316ms 降到 0ms；限流侧实测通过量稳定收敛到 50 QPS，和 Sentinel 自己的 `passQps` 统计吻合。

---

*配套完整版（含字节码级原理拆解、压测方法论全文）：[sentinel-integration-and-benchmark.md](file:///d:/java1/ddd-demo/.trae/documents/sentinel-integration-and-benchmark.md)*
