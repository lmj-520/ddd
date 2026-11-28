# Redis Lua 脚本实战笔记

> 来源：`ddd-demo` 拼团库存 Redis 占位改造（2026-11-07）
> 配套设计文档：[team-stock-redis-segment-lock-design.md](file:///d:/java1/ddd-demo/.trae/documents/team-stock-redis-segment-lock-design.md)
> 代码位置：[TeamStockLuaScript.java](file:///d:/java1/ddd-demo/ddd-demo-infrastructure/src/main/java/org/example/infrastructure/redis/TeamStockLuaScript.java)

---

## 0. TL;DR（30 秒版）

| 问题 | 答案 |
|---|---|
| Lua 脚本到底怎么做到的？ | 客户端只发 **1 条 EVAL 命令**，Redis 单线程把整个脚本跑完才处理下一个请求 → **1 次网络往返 + 服务端原子** |
| 本次最大的坑 | **Redisson 的 codec 会编码 `ARGV[]`**：`Long` 变 `["java.lang.Long",3]`、`String` 变 `"3"`，`tonumber` 全部取不到值，**只有 `Integer` 是纯数字** |
| 第二个坑 | 脚本返回值含 `nil` → Redisson 解码报 `Unable to decode data` → **只返回纯数字** |
| 第三个坑 | `getAtomicLong` 对不存在的 key 返回 **0 而不是 null** → 不能用它判存在性 |
| 为什么要做 | 远程 Redis 实测 RTT p99 = **1084ms**、丢包 20%，瓶颈在**往返次数**不在处理能力 |
| 收益 | 占用流程 4 次往返 → **1 次**；Redis key 4 个 → **2 个**；顺带摘掉一个**根本拦不住人的假锁** |

---

## 1. 先纠正一个理解："整体一次提交"

你说「Lua 脚本是整体一次提交」——方向对，但这个词不准确，容易在排查问题时想歪。精确的说法是**两件事同时发生**：

### 1.1 网络层面：1 次往返（RTT）

普通方式要发 4 条命令，就是 4 次「请求 → 等响应 → 请求 → 等响应」：

```
客户端 ──GET target──▶ Redis ──响应──▶ 客户端 ──INCR cnt──▶ Redis ──响应──▶ ...
        └──────────── 4 个来回，每个来回都吃一次网络延迟 ────────────────────┘
```

Lua 只发 1 条命令：

```
客户端 ──EVAL "整段脚本"──▶ Redis ──执行完整段──▶ 客户端
        └──────────── 1 个来回 ──────────────────────────┘
```

**关键**：往返次数从 4 降到 1，等待时间不是降 4 倍而是**降得更多**——因为 4 次往返的延迟是**累加**的（4 × RTT），1 次只吃 1 个 RTT。

### 1.2 服务端层面：原子执行

Redis 是**单线程**处理命令的。执行 EVAL 时：

1. Redis 拿到这段脚本；
2. **把整个脚本一口气跑完**，期间**不会**去处理任何其他客户端的命令；
3. 跑完才回复客户端，才开始处理下一个请求。

所以脚本里的 `GET` → `INCR` → `判满` → `DECR` 这一串，**中间不可能被别的请求插进来**。这叫 **原子性（atomicity）**。

> 通俗版：Lua 脚本 = 让 Redis 亲自当了一次"服务员"，你把要它做的几件事写在一张纸条上，它照着做，做完才接下一位客人。中间没人能插队。

### 1.3 原子性的代价（必须知道）

Redis 整个实例在这个脚本执行期间是**停摆**的。所以：

| 规则 | 原因 |
|---|---|
| 脚本必须**短** | 脚本跑 1 秒，整个 Redis 停 1 秒 |
| 脚本里**不能**写循环遍历大批量 | 同上 |
| 脚本里**不能**调外部网络 | Lua 沙箱没有网络能力（会报错） |
| 脚本里**不能**用 `math.random` / `TIME` 等非确定性命令 | 旧版 Redis 主从复制会因此不一致 |

**判断标准**：如果这段逻辑用 O(1) 次 Redis 命令就能表达，就用 Lua；如果需要循环 N 次，就别用脚本，老老实实 Pipeline。

---

## 2. 为什么需要它：本次的实测数据

改造前我们对远程 Redis（跨网段部署，地址见 `MIDDLEWARE_HOST`）做了一轮链路诊断：

| 指标 | 实测值 | 解读 |
|---|---|---|
| RTT p50 / p90 / p99 | 55ms / 361ms / **1084ms** | p99 是 p50 的 20 倍 → 长尾极重 |
| ICMP 丢包率 | **20%** | 丢包 → TCP 重传指数退避（1s/2s/4s）→ 长尾 |
| 1MB GET 耗时 | 29s（≈ 0.28 Mbps） | 带宽极窄 |
| 32 并发连接吞吐 | 121 QPS | 看着很低 |

**第一反应容易搞错**：会说"Redis 单实例扛 10 万 QPS 毫无压力，你的 121 QPS 说明 Redis 服务端不行"。

**实测证明服务端没问题，链路有问题**：

| 手段 | 每命令耗时 | 说明 |
|---|---|---|
| Pipeline batch=1 | 121.9 ms | 单命令往返 |
| Pipeline batch=100 | **4.1 ms** | **降 30 倍** |

**Pipeline 把往返摊薄 30 倍** → 证明瓶颈**在往返次数**，不在 Redis 的命令处理能力。

于是结论很清楚：

```
优化方向 = 减少往返次数   （而不是 换更快的 Redis / 加机器）
```

Lua 正好是干这个的：4 次往返 → 1 次。

> 顺带一提，**Pipeline 也能降往返次数**。选 Lua 而不是 Pipeline 的理由是：Pipeline 只是"打包发送"，**服务端仍是一条条执行**，中间的 `INCR` 和 `判满` 之间仍可能被别的请求插入 → 需要额外加锁兜底；Lua 是**服务端原子**，天然没有中间态。

---

## 3. Lua 脚本的 5 个核心机制

### 3.1 EVAL vs EVALSHA（客户端怎么省流量）

| 命令 | 传什么 | 说明 |
|---|---|---|
| `EVAL script numkeys key1 key2 ... arg1 arg2` | **完整脚本文本** | 每次都传几百字节脚本 → 带宽浪费 |
| `EVALSHA sha1 numkeys key1 key2 ... arg1 arg2` | **脚本的 SHA1** | 只传 20 字节；Redis 找不到该 SHA 就报 `NOSCRIPT` |

Redisson 的 `redissonClient.getScript().eval(...)` **内部自动做这事**：先试 EVALSHA → 收到 `NOSCRIPT` → 回退发完整脚本 EVAL → 并把脚本缓存在服务端（`SCRIPT LOAD`）。**调用方不用管**，但要知道有这回事（排查时看到 `NOSCRIPT` 不是错误）。

### 3.2 KEYS vs ARGV：脚本的参数从哪来

| | 位置 | 用途 | 约束 |
|---|---|---|---|
| `KEYS[]` | 脚本第 1 个参数后紧跟的 key 列表 | **Redis key** | 集群模式下**所有 key 必须声明在这里**，且必须同 slot |
| `ARGV[]` | 最后的参数列表 | **普通值**（数字、字符串） | 数量必须与 `numkeys` 对得上 |

脚本里怎么取：

```lua
redis.call('GET', KEYS[1])    -- 第 1 个 key
redis.call('SET', KEYS[2], ARGV[1], 'EX', tonumber(ARGV[2]))
```

> **单机 vs 集群的差异（本次踩到的隐形坑）**
> 我们实测过：在脚本里用 `KEYS[1]..'1'` 拼动态 key **单机能跑通**。
> 但**集群模式下不行** —— 集群需要靠 `KEYS` 列表做路由（计算 slot），你在脚本内部拼出来的 key 不在列表里，Redis 根本不知道该发给哪个节点。
> **教训**：单机跑通的脚本不代表集群能跑。凡是脚本里要用 key，必须老实通过 `KEYS[]` 传进来。

### 3.3 redis.call 与返回值

脚本里用 `redis.call('命令', 参数...)` 调用 Redis 命令，返回值是 Lua 类型：

| Redis 返回 | Lua 里拿到 |
|---|---|
| 整数（INCR、EXISTS、DECR） | number |
| 字符串（GET） | string |
| **不存在的 key 的 GET** | **`false`**（不是 nil！） |
| 数组（LRANGE、HGETALL） | table |

**`false` 不是 `nil` 是个大坑**，详见 §5.4。

### 3.4 Redis 事务（MULTI/EXEC） vs Lua

很多人会问：Redis 不是有事务吗？为什么要 Lua？

| | MULTI/EXEC | Lua |
|---|---|---|
| 命令怎么发 | 先 `MULTI`，再逐条发命令，最后 `EXEC` | 一条 EVAL |
| 能不能**中途判断** | **不能**。`GET` 拿到的值只能在 `EXEC` 之后在客户端判断，此时已经晚了 | **能**。`if count > limit then` 在服务端判断 |
| 能不能**条件回滚** | 不能。`EXEC` 里的命令要么全执行要么全不执行，**不能"如果满了就撤销 INCR"** | **能**。`if count > limit then redis.call('DECR', KEYS[1]) end` |
| 网络往返 | N+2 次 | **1 次** |

**本次的核心场景恰好是 MULTI 做不到的**：

```
INCR cnt                    -- 计数 +1
if count > target then      -- 满了？
  DECR cnt                  -- 把号退回去 ← MULTI/EXEC 做不到！
  return FULL               -- 直接拒绝，不进 DB
end
```

「先加再判，判完可能要撤销」这种模式，就是 Lua 的主场。

> 另外还有 `WATCH` 乐观锁，但需要重试逻辑（`WATCH` 失败要重跑整个事务），在 Java 里写起来比 Lua 麻烦得多。

### 3.5 脚本返回值怎么传回 Java

Redisson 的 `RScript.ReturnType` 决定 Java 侧拿到什么类型：

| ReturnType | 对应 Redis 返回类型 | Java 侧拿到 |
|---|---|---|
| `MULTI` | 数组 | `List<Object>` |
| `INTEGER` | 整数 | `Long` |
| `STRING` | 字符串 | `String` |
| `MULTI` | 数组 | `List<Object>` |

我们的写法是 **MULTI + `return {1}`**（Lua 返回数组）：

```java
redissonClient.getScript().eval(
    RScript.Mode.READ_WRITE,   // 对应 EVAL（可写）
    script,
    RScript.ReturnType.MULTI,  // 脚本返回数组 → List
    keys,
    args);
```

拿到的是 `List`，所以封装了个取值方法：

```java
public static int resultCode(Object result, int defaultCode) {
    if (result instanceof List<?> list && !list.isEmpty()) {
        Object first = list.get(0);
        if (first instanceof Number number) {
            return number.intValue();
        }
    }
    if (result instanceof Number number) {
        return number.intValue();
    }
    return defaultCode;
}
```

> **为什么不用 `INTEGER`？** 因为 `INTEGER` 只能返回一个数，而我们的降级场景想一次返回多个信息（比如"状态 + 当前计数"）。用 MULTI 留了扩展余地。
> 另外 `MULTI` + `return {1}` 的方式在 Java 侧拿到的是 `List<Long>`，取值时用 `instanceof Number` 兼容 `Integer`/`Long` 两种可能，避免类型猜错。

---

## 4. 本次的三段脚本逐行讲解

### 4.1 INIT —— 开团初始化

```lua
redis.call('SET', KEYS[1], ARGV[1], 'EX', tonumber(ARGV[2]))
redis.call('SET', KEYS[2], ARGV[3], 'EX', tonumber(ARGV[2]))
return {1}
```

| 行 | 解释 |
|---|---|
| `KEYS[1]` | 计数 key：`group_buy:team:cnt:{activityId}:{teamId}` |
| `KEYS[2]` | 上限 key：`group_buy:team:target:{activityId}:{teamId}` |
| `ARGV[1]` | 计数初值 = 1（团主已占一个位置，与 DB `lock_count=1` 对齐） |
| `ARGV[2]` | TTL 秒数 = `(validTime + 60) * 60` |
| `ARGV[3]` | 人数上限 = `target` |
| `redis.call('SET', ...)` | **Redis 原生 SET**，不是 `redisService.setValue()` —— 见 §5.5 |
| `'EX', tonumber(ARGV[2])` | 同时设过期时间（EX = 秒） |
| `return {1}` | 返回纯数字，MULTI 模式 → Java 拿到 `[1L]` |

**为什么一次脚本写两个 key？** 因为开团不是高频操作，但既然要用脚本，把"写计数 + 写上限 + 设两个 TTL"合成一次往返是顺手的事。**更重要的是：两个 key 同生共死**——TTL 一样，一起生一起死，不会出现"计数还在但上限没了"的半截状态。

### 4.2 OCCUPY —— 参团预筛（核心）

```lua
local raw = redis.call('GET', KEYS[2])
if not raw then return {2} end
local cleaned = string.gsub(raw, '"', '')
local limit = tonumber(cleaned)
if not limit then return {2} end
if redis.call('EXISTS', KEYS[1]) == 0 then return {2} end
local count = redis.call('INCR', KEYS[1])
if count > limit then
  redis.call('DECR', KEYS[1])
  return {0}
end
return {1}
```

逐行：

| 行 | 解释 | 为什么这么写 |
|---|---|---|
| `GET KEYS[2]` | 读人数上限 | 读不到 → 降级 |
| `if not raw then return {2} end` | **key 不存在时 GET 返回 `false`**，不是 nil | `not false` == true，能兜住；写成 `raw == nil` 就漏了 |
| `string.gsub(raw, '"', '')` | 去掉可能存在的引号 | 兼容旧数据格式，见 §5.5 |
| `tonumber(cleaned)` | 转成数字 | 转换失败 → 降级（**不能报错拒人**） |
| `EXISTS KEYS[1] == 0` | 计数器必须存在 | 不存在说明 Redis 重启过 → 计数不可信 → 降级 |
| `INCR KEYS[1]` | 计数 +1 | Redis 单命令原子 |
| `if count > limit` | 超限判定 | 在服务端判，不需要回客户端再判一次 |
| `DECR KEYS[1]` | **当场把号退回去** | 关键：不能只加不减，让计数虚高 |
| `return {0}` / `{1}` / `{2}` | 满 / 成功 / 降级 | 纯数字返回 |

**返回码约定**：

| 码 | 含义 | Java 侧动作 |
|---|---|---|
| `1` | 占位成功 | 写凭证进上下文，继续走 DB 条件更新 |
| `0` | 团已满 | 抛 E0006，**本次请求不进 DB** |
| `2` | 降级（Redis 不可用/数据异常） | 跳过 Redis 判定，**直接走 DB 条件更新裁决** |

**关键设计**：降级时**绝不能报错拒人**。Redis 一抖动全场无法参团是不可接受的。降级只是"少一层预筛"，DB 那边有 `lock_count < target_count` 兜底，安全。

### 4.3 RELEASE —— 退号

```lua
if redis.call('EXISTS', KEYS[1]) == 0 then return {0} end
local count = tonumber(redis.call('GET', KEYS[1]))
if not count or count <= 0 then return {0} end
return {redis.call('DECR', KEYS[1])}
```

| 行 | 解释 |
|---|---|
| `EXISTS == 0` | key 不存在 → 不用退（否则会凭空造出 -1） |
| `count <= 0` | 已经到 0 了 → 不能再减（**新团路径绝不退号**，否则计数变负数） |
| `DECR` | 正常退号 |

> 之前 Java 版退号是 `redisService.decr(cntKey)` 单条命令，为什么改成脚本？
> 因为 Java 版需要"先判断存在、再判断是否 >0、再减" = 3 次往返（或者用 EXISTS + DECR 两次）。合成脚本还是 1 次。
> **而且脚本里这 3 步是原子的**——不会两个请求同时退号把计数减到负数。

---

## 5. 踩坑清单

> 这一节是本文档最有价值的部分。以下每一条都是**本次真实踩到并验证过**的。

### 5.1 ★★★ codec 会编码 ARGV[]（最坑的一个）

**现象**：脚本里 `tonumber(ARGV[1])` 永远返回 nil，脚本逻辑跑不通。

**根因**：Redisson 全局 codec 是 `JsonJacksonCodec.INSTANCE`（在 `RedisClientConfig` 里配的）。**它对脚本的 `ARGV[]` 也生效**——Java 对象会被 Jackson 序列化成 JSON 文本再传过去。

**实测结果**：

| Java 传入 | Lua 里 `ARGV[1]` 实际是 | `tonumber` 结果 |
|---|---|---|
| `3L`（Long） | `["java.lang.Long",3]` | **nil** ❌ |
| `"3"`（String） | `"3"`（带引号） | **nil** ❌ |
| `3`（Integer） | `3`（纯数字） | **3** ✅ |

**解法**：脚本里的数值参数**一律用 `Integer`**。

```java
// ❌ Long：编码成 ["java.lang.Long",3]，tonumber 取不到
redisService.eval(script, keys, 3L);

// ✅ Integer：纯数字，tonumber 正常
redisService.eval(script, keys, 3);
```

**连带约束**：TTL 只能用 `int` 秒（`long` 会被编码坏）。我们的 TTL 换算成秒后刚好在 int 范围内。

**怎么自己验证**：见 §8 方法论。

### 5.2 ★★★ 脚本返回值含 nil → `Unable to decode data`

**现象**：

```
org.redisson.client.RedisException: Unable to decode data
```

**根因**：Lua 的 `nil` 在转成 Redis 返回值时会被**截断**（Lua table 里的 nil 会让数组长度不确定）。Redisson 拿到的字节流解不出来。

**解法**：**只返回纯数字**。

```lua
-- ❌ table 里有 nil，Redis 侧数组被截断，解码失败
return {status, nil, count}

-- ✅ 纯数字，MULTI 模式解出来是 List<Long>
return {1}
```

**验证过的安全形态**：

| 脚本返回 | Java 侧 |
|---|---|
| `return {1}` | `List<Long>` ✅ |
| `return {1, 2, 3}` | `List<Long>` ✅ |
| `return {nil, 1}` | ❌ `Unable to decode data` |

**设计启示**：**用数字状态码，不要用字符串/table 传复杂结构**。复杂数据回 Java 再用对象组装。

### 5.3 ★★ `getAtomicLong` 对不存在的 key 返回 0，不是 null

**现象**：

```java
Long v = redisService.getAtomicLong("不存在的key");
System.out.println(v);   // 0  ← 不是 null！
```

**根因**：`RAtomicLong.get()` 底层是 `GET` + 解析，key 不存在时 Redis 返回 nil，Redisson 转成 **0**（原子类的语义：计数器没有就是 0）。

**危害**：如果把"人数上限"存成 AtomicLong，Redis 重启后读出来是 **0** → 被当成「上限 0」→ **全团被判满** → Redis 一抖动全场无法参团。

**解法**：本方案改用 **Lua 原生 SET 写纯数字**，脚本里 `GET` 不存在时返回 `false`（`not false` 能判），语义明确。

> 顺带记住：`getBucket().get()` 对不存在的 key 返回 **null**，语义正常。所以"要不要用 AtomicLong"要看你要的是"计数"语义（0）还是"存在性"语义（null）。

### 5.4 ★★ GET 不存在的 key 返回 `false`，不是 `nil`

**现象**：脚本判断写错，导致该降级的时候没降级，直接崩在下一行。

```lua
local raw = redis.call('GET', KEYS[2])
if raw == nil then return {2} end      -- ❌ 永远不成立！
local limit = tonumber(raw)            -- 💥 tonumber(false) 报错，脚本中断
```

**根因**：Redis 的 GET 返回 nil，**Lua 层面被转成 `false`**（不是 Lua 的 `nil`）。Lua 里 `nil` 主要用于"键不存在于 table"。

**解法**：用 `if not raw then`（`not false` == true），或者 `if raw == false then`。

### 5.5 ★★ `setValue` 存 String 会带引号，`INCR` 会因此失败

**现象**：
- 旧代码 `redisService.setValue(targetKey, "3")` 存的字节是 `"3"`（**带 JSON 引号**，因为 Jackson 编码 String）
- 旧代码 `redisService.setValue(cntKey, "1")` 之后 `INCR cntKey` 直接报错：`value is not an integer`

**根因**：
- `setValue` 走 JsonJacksonCodec → String 被序列化成 JSON 字符串 `"3"`（带引号）
- `INCR` 要求 value 是**纯整数文本**

**解法**：**脚本里用 `redis.call('SET', ...)` 直接写纯数字**，绕开 codec 的 String 编码：

```lua
redis.call('SET', KEYS[2], ARGV[3], 'EX', tonumber(ARGV[2]))
```

**兼容处理**：本项目 Redis 里可能还留着旧格式的 `"3"`（带引号），所以 OCCUPY 脚本里加了一行去引号：

```lua
local cleaned = string.gsub(raw, '"', '')
local limit = tonumber(cleaned)
```

> **教训**：Java 侧用 `setValue` 存 String 和 Redis 侧的原生命令之间有**编码鸿沟**。同一个 key，Java 写进去的和 Lua 读出来的可能不是一回事。**跨 Java/Lua 边界操作同一个 key 时，要么全用 Lua 原生命令写，要么全用 Java API 写，别混。**

### 5.6 ★★ `string.gsub` 返回两个值

**现象**：

```lua
local limit = tonumber(string.gsub(raw, '"', ''))
-- 💥 tonumber 实际收到 ("3", 1) 两个参数
-- tonumber 的第二个参数是「进制」！tonumber("3", 1) → 非法进制 → 返回 nil
```

**根因**：Lua 的 `string.gsub` 返回 **(新字符串, 替换次数)** 两个值。放在函数参数位置会**展开成多个实参**。

**解法**：先赋值给一个变量，只取第一个：

```lua
local cleaned = string.gsub(raw, '"', '')   -- 只取第一个返回值
local limit = tonumber(cleaned)
```

> 这是 Lua 的通用坑：**任何返回多个值的函数（`string.gsub` / `string.match` / `pcall` / `string.find`）在参数位置都会展开。**
> 特别注意 `pcall`：它返回 `(是否成功, 结果)`，很多人写 `if pcall(f) then` 是对的，但 `local v = pcall(f)` 拿到的是**布尔值**不是结果。

### 5.7 ★ `INCR` 要求 value 是纯整数

`INCR` 只能对**纯整数文本**操作。如果 key 上存的是 `"3"`（带引号）或 `abc`，会报：

```
ERR value is not an integer or out of range
```

而且——**这个错误发生在脚本执行中途**。Redis 脚本出错时，**之前已经执行的命令不会回滚**（Lua 脚本不是事务回滚语义）！比如：

```lua
redis.call('INCR', KEYS[1])   -- 💥 这里报错
redis.call('SET', KEYS[2], 1) -- 这行不会执行
```

不过 `INCR` 报错时它自己也没生效，所以影响可控。但**要记住这个语义**：Lua 脚本**不是** `MULTI/EXEC` 那种"全成功或全回滚"。

### 5.8 ★ 集群模式下 key 必须同 slot（CROSSSLOT）

脚本访问多个 key 时，**Redis 集群要求它们在同一个 hash slot**，否则执行前就报：

```
CROSSSLOT Keys in request don't hash to the same slot
```

**解法**：用 **hash tag** 把相关 key 绑到同一 slot：

```
group_buy:team:{activityId:teamId}:cnt
group_buy:team:{activityId:teamId}:target
                      ↑ 大括号里的内容是 hash tag，永远算到同一个 slot
```

当前项目用的是单机 Redis，暂无此问题，但**上集群前必须改**。

### 5.9 ★ 集群模式下 key 必须在 KEYS[] 里声明

上面提过：单机版脚本内部拼 key 能跑通（我们实测过 `KEYS[1]..'1'`），**集群版不行**。集群靠 KEYS 列表做路由，脚本内拼出来的 key 不在列表 → Redis 不知道发给谁。

**教训**：**单机能跑 ≠ 集群能跑**。写脚本时按集群的规矩来。

### 5.10 ★ EVALSHA 的 NOSCRIPT 不是错误

客户端发 EVALSHA，Redis 说"我没这个脚本"→ 客户端自动回退发完整 EVAL → Redis 缓存它。这套流程 Redisson 全自动。

看到 `NOSCRIPT` 不用慌，那是**正常的协议流程**，不是故障。

### 5.11 ★ Lua 数字是 double，不是 64 位整数

Lua 5.1 的 number 是 **double**（双精度浮点），整数精确到 2^53。

我们的计数场景（几千）完全没问题。但如果哪天有"全局自增 ID"这类需求，**别用 Lua 返回大整数**——用 `redis.call('INCR', key)` 直接拿 Redis 的 64 位整数，或者用 `redis.call('GET', key)` 拿字符串再在 Java 里 parse。

### 5.12 ★ `redis.call` 出错会中断脚本，`pcall` 不会

```lua
redis.call('INCR', KEYS[1])   -- 出错 → 整个脚本中断，抛到客户端
pcall(function() redis.call('INCR', KEYS[1]) end)  -- 出错 → 返回 false，继续跑
```

我们没用 `pcall`，因为脚本里的命令都是安全的。但**如果你要吞掉某个命令的异常**（比如"key 类型不对就当它不存在"），得用 `pcall`。

### 5.13 ★ Redis 单线程：脚本执行期间整个实例停摆

再强调一次，因为这是**可用性风险**：

- 脚本里**别**写 `for i = 1, 100000 do ... end`
- 别在脚本里做复杂计算
- 别把"查 DB 再判断"的逻辑搬进脚本（脚本里查不了 DB）

**红线**：脚本执行时间最好 **< 1ms**。Redis 有 `SLOWLOG` 能看到慢脚本。

---

## 6. 顺带澄清：什么是"真锁"

本次改造顺手摘掉了一个**看起来是锁、实际拦不住任何请求**的东西，值得单独说清楚。

### 6.1 初版方案（照搬源码）

```
incr(noKey)              -- 发一个票号，例：12345
setNx(lockKey(..., 12345))  -- 对第 12345 份库存加独占锁
```

看起来是"分段独占锁"，但实际上：

| 环节 | 行为 | 结论 |
|---|---|---|
| `incr(noKey)` | 票号单调递增、**永不复用** | 每次拿到的都是全新号 |
| `setNx(lockKey(..., 全新号))` | key 每次都是新的 | **必然成功** |
| "拿不到锁"的分支 | 只有 Redis 异常才会走到 | **形同虚设** |

源码里 `setNx` 的价值是"防 `incr` 撞号"——源码注释写得很清楚：生产上遇到过集群运维配置问题导致 `incr` 返回重复值，两个请求抢同一份库存，`setNx` 让其中一个失败。

**而 Lua 方案里，`INCR` 在服务端原子执行，两个并发请求不可能拿到同一个计数结果** → 撞号从根上不存在 → 段锁失去了存在理由。

### 6.2 真正的锁在哪

**在数据库的条件更新里**：

```sql
UPDATE group_buy_order
SET lock_count = lock_count + 1
WHERE team_id = ?
  AND lock_count < target_count     -- ← 这就是那把锁
  AND valid_time > NOW()
```

- InnoDB 的**行锁**保证这个 UPDATE 对同一行串行执行；
- `lock_count < target_count` 是**原子条件判断**；
- 条件不满足 → 影响行数 0 → 业务层判失败。

**这才是防超卖的那把锁。** Redis 的任何机制（包括段锁）都只是"预筛"，是性能优化层，不是正确性层。

### 6.3 一个更普适的判断法

> **问自己：如果这个锁"拿到失败"的分支在正常情况下永远走不到，它就不是锁，是摆设。**

判断一把锁是不是真锁，看三件事：
1. **谁会失败？** —— 真锁必须存在"正常并发下就会失败"的情况；
2. **失败意味着什么？** —— 真锁失败 = 资源被占，本请求拿不到；
3. **锁的保护对象是什么？** —— 段锁保护的是"第 N 份库存"，而**份这个概念本身**在 Lua 方案里已经不存在了（只有一个计数）。

---

## 7. 沉淀下来的设计原则

这次改造不只是"用了 Lua"，有三条更重要的原则：

### 7.1 Redis 是性能层，不是正确性层 ★

**任何 Redis 故障都不许阻断正常业务。**

| 异常 | 处理 | 后果 |
|---|---|---|
| `targetKey` 不存在 | 跳过预筛，走 DB | 安全，只是削峰暂时失效 |
| `cntKey` 不存在 | 同上 | 安全 |
| Redis 整体不可用 | catch → 降级走 DB | 安全，DB 压力大但能扛 |
| 脚本执行异常 | 同上 | 安全 |

**红线**：绝不能因为 Redis 读不到数据就报错拒人。那会导致 Redis 一抖动全场无法下单。

### 7.2 退号纪律：每一次 +1 必须配对一次 -1 ★

Redis 的操作**不在数据库事务里**。DB 能回滚，Redis 不能。所以：

```
DB 失败 → 事务回滚 → lock_count 没涨
        → 但 Redis 的计数涨了！   ← 这就是"漂移"
```

必须手工补偿。补偿的**唯一入口**是上下文里的凭证：

```
占位成功 → 把凭证写进 DynamicContext
        → 事务里任何地方抛异常 → catch 里读凭证 → 退号
```

**关键细节**：凭证**只在 Redis 占位成功时**才写进上下文。

| 状态 | 写凭证？ | 为什么 |
|---|---|---|
| `OCCUPIED` | ✅ 写 | Redis 真的占了号，需要退 |
| `FULL` | ❌ 不写 | 脚本内已当场 DECR，再退就退两次 |
| `DEGRADED` | ❌ 不写 | Redis 没做任何操作 |
| `INIT` | ✅ 写（另一种凭证） | 团记录会随事务回滚消失，Redis 团库存也要清 |

> **踩过的坑**：一开始以为"进方法就写凭证"，结果 FULL 场景下脚本已经退过号，catch 里又退一次 → 计数越退越小 → 团明明满员却一直放行。
> **正确做法**：凭证 = "Redis 上确实发生了需要补偿的变更"。

### 7.3 幂等：DB 唯一索引兜底

Redis 和 DB 都不保证幂等（网络重试会重发请求）。真正的幂等靠：

```
bizId = activityId + "_" + userId + "_" + (参与次数 + 1)
```

配合 `group_buy_order_list.biz_id` 唯一索引 → 重复插入直接撞索引 → 事务回滚 → 抛 `INDEX_EXCEPTION`。

**Redis 不做幂等**（它只是计数器，不是业务事实）。

---

## 8. 方法论：怎么探清"框架的未知行为"

本次最花时间的不是写脚本，而是**搞清楚 Redisson 到底怎么编码 ARGV / 怎么解码返回值**。文档没写、源码不直观、只能实测。

**有效的做法：写一个"探针"测试，用最小脚本把行为打出来。**

```java
@SpringBootTest
public class TempArgProbeTest {
    @Resource private IRedisService redisService;

    @Test
    public void probe() {
        // 把 ARGV 原样回显出来，看它到底是什么
        String echo = "return {cjson.encode(ARGV[1])}";
        System.out.println("Long  -> " + redisService.eval(echo, Arrays.asList("probe:p"), 3L));
        System.out.println("String-> " + redisService.eval(echo, Arrays.asList("probe:p"), "3"));
        System.out.println("Int   -> " + redisService.eval(echo, Arrays.asList("probe:p"), 3));

        // 看看 Redis 里到底存了什么字节
        String get = "return {cjson.encode(redis.call('GET', KEYS[1]))}";
        redisService.setValue("probe:s", "3", 600000);
        System.out.println("bucket-> " + redisService.eval(get, Arrays.asList("probe:s")));
    }
}
```

**实测输出**（本次真实结果）：

```
Long  -> [["java.lang.Long",3]]     ← Long 被编码成 JSON 数组
String-> ["3"]                      ← String 带引号
Int   -> [3]                        ← Integer 纯数字 ✅
bucket-> ["3"]                      ← setValue 存的是带引号的 "3"
```

**四个要点**：

1. **探针要"回显"而不是"计算"** —— `cjson.encode(ARGV[1])` 把原始字节打出来，比 `tonumber` 成功/失败更有信息量；
2. **一次探针测多个变体** —— Long / String / Integer 各打一行，一次跑完；
3. **探针用完就删** —— 别留在代码库里；
4. **把结论写进注释** —— `TeamStockLuaScript` 的类注释里那句"数值参数必须以 Integer 形式传入"，就是这次探针的产物，半年后的人不用再探一遍。

> **推广**：任何"框架做了我不知道的转换"（序列化器、编解码器、代理、拦截器），都值得花 10 分钟写个探针打出来。**猜是猜不出来的。**

---

## 9. 什么时候**不**该用 Lua

| 场景 | 建议 |
|---|---|
| 只需要 1 条命令 | 直接发命令，别包脚本（多一层编解码开销） |
| 需要循环 N 次 | 用 **Pipeline**（批量打包，1 次往返），别用脚本（会阻塞 Redis） |
| 需要跨多个 key 且 key 很多 | Pipeline |
| 逻辑复杂（字符串处理很多） | Lua 可以，但注意执行时间；或者干脆在 Java 里做 |
| 数据量大的扫描 | 绝对别用 Lua（会阻塞整个实例） |
| 需要真正的互斥 | **别在 Redis 上找**，用 DB 的条件更新 / 唯一索引 |
| 需要跨 Redis 节点的事务 | Lua 做不到（脚本只在单节点内原子） |

**判断口诀**：

> **O(1) 次命令 + 需要中间判断 → Lua**
> **N 次命令 + 无需中间判断 → Pipeline**
> **N 次命令 + 需要中间判断 → 拆成多次往返 + 业务层补偿**（或换设计）

---

## 10. 速查表

### 命令

```
EVAL script numkeys key1 [key2 ...] arg1 [arg2 ...]
EVALSHA sha1 numkeys key1 [key2 ...] arg1 [arg2 ...]
```

### 常用脚本片段

```lua
-- 读计数器（不存在返回 false）
local v = redis.call('GET', KEYS[1])
if not v then return {0} end

-- 原子加一，超限回退
local c = redis.call('INCR', KEYS[1])
if c > limit then redis.call('DECR', KEYS[1]); return {0} end
return {1}

-- 安全退号（不越界）
if redis.call('EXISTS', KEYS[1]) == 0 then return {0} end
local c = tonumber(redis.call('GET', KEYS[1]))
if not c or c <= 0 then return {0} end
return {redis.call('DECR', KEYS[1])}

-- 条件写（不存在才写）
if redis.call('EXISTS', KEYS[1]) == 0 then
  redis.call('SET', KEYS[1], ARGV[1], 'EX', tonumber(ARGV[2]))
  return {1}
end
return {0}
```

### Java 侧

```java
// 写：数值参数用 Integer
Object r = redissonService.eval(script, keys, 1, (int) ttlSeconds, targetCount);

// 读：MULTI → List，取第一个
int code = TeamStockLuaScript.resultCode(r, TeamStockLuaScript.CODE_DEGRADED);
```

### 禁忌清单

| ❌ 别做 | ✅ 改成 |
|---|---|
| ARGV 传 `Long` | 传 `Integer` |
| 脚本返回含 `nil` 的 table | 只返回纯数字 |
| `if raw == nil` 判断 GET 结果 | `if not raw` |
| `tonumber(string.gsub(...))` | 先赋值再 `tonumber` |
| 脚本内拼动态 key | key 全部通过 `KEYS[]` 传 |
| 集群下多个 key 不同 slot | 用 hash tag `{...}` |
| 脚本里写大循环 | 用 Pipeline |
| 用 Redis 锁当正确性保证 | 用 DB 条件更新 |

---

## 附：本次改动的验证结果

```
VERIFY cnt=1                          ← 开团：计数 1、上限 3
VERIFY target=3
VERIFY occupy#0 -> OCCUPIED           ← 计数 1→2
VERIFY occupy#1 -> OCCUPIED           ← 计数 2→3
VERIFY occupy#2 -> FULL               ← 计数 4 > 3，当场 DECR 退回
VERIFY occupy#3 -> FULL
VERIFY cnt after=3                    ← 超限不污染计数 ✅
VERIFY after release -> OCCUPIED      ← 退号后可再占 ✅
VERIFY cnt final=3
VERIFY after clear -> DEGRADED        ← key 不存在 → 降级走 DB ✅
```

回归：`TradeLockOrderTest`（6 场景）全绿、`RedisServiceTest`（9 场景）全绿。
`TagBatchJobTest` 失败是既有测试数据腐化问题（硬编码的 `start_time` 落在 7 天窗口外），与本次改动无关。
