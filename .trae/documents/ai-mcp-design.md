# AI MCP 接入方案：把 ddd-demo 的营销能力暴露给大模型

> 状态：**已实施并验证**（3 个只读工具全部可调用，`/mcp` 握手通过）　适用项目：ddd-demo　最后更新：2026-11-28
> 配套文档：`docs/dev-ops/ELK.md`（可观测性侧）

---

## 0. TL;DR

| 项 | 结论 |
|---|---|
| 目标 | 让 Claude / Trae / 任意 MCP 客户端用自然语言调用本项目的拼团营销能力（试算、查团、查配置） |
| 形态 | 本项目作为 **MCP Server**（被调用方），暴露 `@McpTool`；不做 MCP Client |
| 落地位置 | 新增 **`ddd-demo-mcp`** 模块（依赖 api + domain），由 `ddd-demo-app` 组装启动 —— 不塞进 `trigger`，保持"接口适配器"职责单一 |
| 依赖 | Spring AI **1.1.x**（`spring-ai-bom` + `spring-ai-starter-mcp-server-webmvc`）—— **不能用 2.0.x** |
| 版本关键约束 | Spring AI **2.0.0 GA 要求 Spring Boot 4.0/4.1**；本项目是 **Boot 3.5.16** ⇒ 只能用 **1.1.x**（官方支持 Boot 3.4.x / 3.5.x） |
| 传输协议 | `spring.ai.mcp.server.protocol=STREAMABLE`（SSE 自 2.0 起已废弃，STATELESS 适合 k8s 多副本） |
| 安全 | **默认 `POST /mcp` 无鉴权，任何能访问端口的客户端都能枚举并调用全部 tool** ⇒ 必须自行加鉴权拦截 |
| 一期只读 | 只暴露 3 个**只读**工具（试算 / 查可参团小组 / 查活动配置）；写操作（锁单、改配置）**不暴露给 AI** |
| 实施状态 | **已实施并验证**（2026-11-28）：编译通过、`/mcp` 握手 200、匿名调用 401、3 个 tool 均可 `tools/call` 返回真实业务数据 |

---

## 1. MCP 是什么（0 到 1）

### 1.1 一句话

**MCP（Model Context Protocol）= 给大模型用的"USB-C 接口"**。Anthropic 2024-11 发布，基于 JSON-RPC 2.0。

解决的问题：每个 AI 应用要接一个新工具/数据源，就得单独写一遍集成代码。MCP 把这件事标准化——**服务端声明能力，客户端自动发现并调用**。

### 1.2 三种原语

| 原语 | 是什么 | 类比 | 本项目对应 |
|---|---|---|---|
| **Tools** | 可执行的函数，模型决定何时调用 | REST 的 POST 接口 | 试算优惠价、查可参团小组 |
| **Resources** | 可读取的上下文数据（URI 寻址） | REST 的 GET 接口 | 某个活动的配置快照 |
| **Prompts** | 预定义的提示词模板 | 快捷指令 | "帮我算这个商品拼团价" |

**90% 的实际场景只用 Tools**，本方案一期只做 Tools。

### 1.3 传输层

| 协议 | 说明 | 适用 |
|---|---|---|
| **STDIO** | 进程内 stdin/stdout 通信 | 本地工具（Claude Desktop 启动子进程） |
| **Streamable HTTP** | 单个 HTTP 端点，POST 发请求、SSE 回流 | **服务端部署（本方案选它）** |
| **SSE**（HTTP+SSE） | 老协议，**Spring AI 2.0 起标记 deprecated** | 不用 |
| **Stateless** | 无会话状态 | k8s 多副本 / 无状态网关 |

### 1.4 一次调用的完整链路

```
用户在 Claude 说："这个商品拼团多少钱？"
        ↓
Claude（Host）读取本 Server 暴露的 tool 列表（MCP 握手：initialize → tools/list）
        ↓
Claude 判断该调 query_market_config，构造 JSON 参数
        ↓
POST /mcp   {"method":"tools/call","params":{"name":"query_market_config","arguments":{...}}}
        ↓
Spring AI MCP Server 路由到 @McpTool 方法 → 调用 domain 门面 → 拿结果
        ↓
返回 JSON 结果 → Claude 组织成自然语言回答
```

**关键点**：模型**永远不会自己编造参数值**——它从 tool 的 JSON Schema（由 `@McpToolParam` 自动生成）里知道有哪些参数、哪些必填、什么含义。**参数描述写得好不好，直接决定模型调得准不准**（这是 MCP 落地的第一难点，不是技术难点）。

---

## 2. 版本选型（最容易踩坑的一环）

### 2.1 事实

| Spring AI 版本 | 状态 | 要求的 Spring Boot | 本项目 Boot 3.5.16 |
|---|---|---|---|
| 1.0.0 | GA（2025-05） | 3.4.x / 3.5.x | ✅ 可用 |
| **1.1.x** | **GA（2025-11），1.1.1 已发布** | **3.4.x / 3.5.x** | ✅ **推荐** |
| 2.0.0 | GA（2026-06） | **4.0.x / 4.1.x** | ❌ 不兼容 |
| 2.1.0-M1 | 里程碑（2026-09） | 4.x | ❌ |

**结论：本项目锁定 `spring-ai-bom` 1.1.1。**

> ⚠️ 网上大量教程是 Spring AI 1.0 时代或 Spring Boot 4 时代的，直接抄会踩版本坑。抄教程时**先看它的 Spring Boot 基线**。

### 2.2 依赖坐标

```xml
<properties>
    <java.version>17</java.version>
    <spring-ai.version>1.1.1</spring-ai.version>
</properties>

<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>org.springframework.ai</groupId>
            <artifactId>spring-ai-bom</artifactId>
            <version>${spring-ai.version}</version>
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

**不需要额外仓库**：Spring AI 1.0.0+ 已发布到 Maven Central（1.0 之前的 milestone 才需要 `spring-milestones` 仓库）。

```xml
<dependencies>
    <dependency>
        <groupId>org.springframework.ai</groupId>
        <artifactId>spring-ai-starter-mcp-server-webmvc</artifactId>
    </dependency>
</dependencies>
```

> 只做 MCP Server **不需要** `spring-ai-starter-model-openai` 之类的大模型依赖 —— 那是给"应用内调用大模型"用的。本项目是"被大模型调用"，方向相反。

### 2.3 依赖装配位置

| 模块 | 加什么 | 原因 |
|---|---|---|
| **根 pom** | `spring-ai-bom` 到 `dependencyManagement` | 全局统一版本 |
| **`ddd-demo-mcp`**（新建） | `spring-ai-starter-mcp-server-webmvc` | 只在 MCP 模块引入，不污染其他模块 |
| `ddd-demo-app` | 依赖 `ddd-demo-mcp` | 装配启动 |

---

## 3. 分层设计：新增 `ddd-demo-mcp` 模块

### 3.1 为什么单开模块

本项目已有清晰的六模块分层（api / trigger / domain / infrastructure / types / app）：

```
ddd-demo-app ──► ddd-demo-trigger ──► ddd-demo-domain ──► ddd-demo-types
      └────────► ddd-demo-infrastructure ──► ddd-demo-types
                            ▲
                     ddd-demo-api（对外契约）
```

MCP Server 和 HTTP Controller **是同一种角色**：都是"外部调用方的适配器"（driving adapter），都只做参数绑定 + 调用 domain 门面 + 包装响应，**都不写业务规则**。

**但它不是 HTTP**，硬塞进 `trigger` 会让 `trigger` 同时依赖 Web MVC 栈和 MCP 栈。所以：

**新增 `ddd-demo-mcp` 模块**，依赖 `ddd-demo-api` + `ddd-demo-domain`：

```
ddd-demo-mcp ──► ddd-demo-domain ──► ddd-demo-types
      └────────► ddd-demo-api
```

由 `ddd-demo-app` 依赖并启动。好处：
1. `trigger` 保持纯 HTTP 适配器
2. MCP 的依赖（Jackson / spring-ai）不污染其他模块
3. 未来要下线 AI 能力，摘掉一个模块即可

### 3.2 目录规划

```
ddd-demo-mcp/
├── pom.xml
└── src/main/java/org/example/mcp/
    ├── tool/
    │   ├── MarketQueryTools.java        # 工具一：优惠试算
    │   └── ActivityConfigTools.java     # 工具二、三：查团 / 查活动配置
    ├── config/
    │   ├── McpAuthInterceptor.java      # /mcp 端点鉴权（fail-closed）
    │   └── McpWebMvcConfig.java         # 注册拦截器（只拦 /mcp）
    └── filter/
        └── McpTraceFilter.java          # MCP 会话 ID + 请求耗时
```

> **实施调整说明**：
> - 原计划的 `tool/dto/`（独立入参 POJO）**没有建** —— 原因见第 7 节坑三：MCP 工具参数按**参数名**取值，用 POJO 会导致 Schema 与取值路径错位，改用扁平标量参数。
> - 原计划的 `resource/`（Resources 原语）**没做** —— 一期只用 Tools，Resources 属于二期。
> - 原计划的 `config/McpSecurityConfig.java` 拆成了 `McpAuthInterceptor` + `McpWebMvcConfig` 两个类：拦截器只管鉴权逻辑，注册逻辑单独放，便于阅读。

---

## 4. 一期工具清单（只读）

### 4.1 选型原则

| 原则 | 说明 |
|---|---|
| **只读优先** | 写操作（锁单、改活动配置）由 AI 触发风险极高（价格错误、配置误改、乐观锁冲突）⇒ 一期不暴露 |
| **参数描述即提示词** | `@McpToolParam(description=...)` 的文字直接决定模型填参准确率，要写清业务语义与取值范围 |
| **薄适配** | 工具方法只做"参数 → 调 domain 门面 → 翻译结果"，不写任何业务分支 |
| **返回结构化** | 返回 `Map`/DTO 而非拼接字符串，模型对结构化数据的理解远好于自然语言 |
| **错误结构化** | 业务异常要转成 `{code, info}` 形式返回，模型才能据此向用户解释失败原因 |

### 4.2 工具一：营销优惠试算

对应现有能力：`IIndexGroupBuyMarketService.queryMarketConfig`（domain 层对外入口，异常语义与内部试算不同）

**实际实现**（`ddd-demo-mcp/.../tool/MarketQueryTools.java`）：

```java
@McpTool(name = "query_group_buy_market_config",
         description = "查询指定商品参与拼团营销活动的优惠试算结果。"
                 + "返回原价 originalPrice、优惠金额 deductionPrice、实付价格 payPrice、"
                 + "成团目标人数 targetCount、活动起止时间以及命中人群与否。"
                 + "商品没有配置营销活动、或活动当前不可参与时，success=false 并给出错误码与原因。")
public Map<String, Object> queryGroupBuyMarketConfig(
        @McpToolParam(description = "商品ID，字符串形式，例如 \"9890001\"。必须是系统中已存在的商品ID",
                      required = true) String goodsId,
        @McpToolParam(description = "用户ID，用于判断用户是否命中活动限定人群（人群标签）。"
                      + "必须是系统中存在的用户ID，例如 \"user_1001\"",
                      required = true) String userId,
        @McpToolParam(description = "来源端标识，H5 / APP / 小程序等渠道编码，默认 \"s01\"。一般无需指定",
                      required = false) String source,
        @McpToolParam(description = "推广渠道编码，默认 \"c01\"。一般无需指定",
                      required = false) String channel) {
    // 组装 api DTO → 调 domain → 翻译成 Map 返回
}
```

> **⚠️ 设计与真实代码的一处不一致（原设计稿写错了，已修正）**：
> 原设计稿把 `userId` 标成 `required = false`（"可为空表示不校验人群"）。
> 但底层试算链路的 `RootNode` **强制校验 userId / goodsId / source / channel 四项非空**，
> 任一为空就抛 `AppException(ILLEGAL_PARAMETER)`。
> 所以 `userId` 必须**必填**；`source` / `channel` 允许省略，由工具层用配置默认值
> （`mcp.market.default-source` / `default-channel`，对应 `sc_sku_activity` 表的 `s01` / `c01`）兜底。

### 4.3 工具二：查询可参团小组

对应：`ITradeLockOrderService.queryGroupBuyProgressList`（**直接调 domain 门面**，不经过 Controller）

```java
@McpTool(name = "query_group_buy_progress",
         description = "查询指定拼团活动下当前仍可加入的小组列表。"
                 + "返回每个小组的团ID teamId、已成团人数 lockCount、目标人数 targetCount、"
                 + "剩余名额 remainCount、团有效期 validTime 以及已参团用户列表。"
                 + "活动下没有可加入的小组时返回空列表。")
public Map<String, Object> queryGroupBuyProgress(
        @McpToolParam(description = "拼团活动ID，数字形式，例如 100123",
                      required = true) Long activityId) { ... }
```

### 4.4 工具三：查询活动配置

对应：`IActivityConfigAdminService.queryActivityConfig`（**直读数据库真值，不走缓存**）

```java
@McpTool(name = "query_activity_config",
         description = "查询拼团活动的当前配置快照。"
                 + "返回活动名称、折扣策略 discountId、起止时间、成团目标人数 target、团有效期 validTime、"
                 + "每人限购次数 takeLimitCount、活动状态 status（0创建 1生效 2过期 3废弃）、"
                 + "限定人群标签 tagId 与人群范围 tagScope，以及乐观锁版本时间 updateTime。"
                 + "活动ID不存在时 success=false。")
public Map<String, Object> queryActivityConfig(
        @McpToolParam(description = "拼团活动ID，数字形式，例如 100123",
                      required = true) Long activityId) { ... }
```

> 三个工具的返回**统一是 `Map<String,Object>`**，不用 DTO：
> - Spring AI 的 `ReturnMode` 判定里，**只有** `generateOutputSchema() == true` 且返回类型是复杂对象时才会走 `STRUCTURED`；
>   默认 `generateOutputSchema()` 是 `false` ⇒ 走 `TEXT` 分支，**非 String 结果会被 `JsonParser.toJson` 序列化成 JSON 文本**。
> - 所以返回 DTO 还是 Map，模型拿到的都是一段 JSON 字符串。直接给 Map 可以自己控制字段顺序和类型（日期统一格式化成 `yyyy-MM-dd HH:mm:ss`），比 DTO 自动序列化更可控。

### 4.5 明确**不**暴露的工具（及原因）

| 能力 | 现有接口 | 不暴露的原因 |
|---|---|---|
| 拼团锁单 | `lockMarketPayOrder` | **写操作**：会真实创建订单、占用库存、触发成团流程。模型误判参数（userId/goodsId/outTradeNo）就可能产生脏订单与幂等键冲突 |
| 更新活动配置 | `updateActivityConfig` | **写操作 + 乐观锁**：模型无法正确维护 `updateTime` 版本令牌，必然冲突；且误改折扣会直接造成资损 |
| 执行人群跑批 | `ITagService.execTagBatchJob` | 重量级批处理，触发时机敏感，AI 调用时机不可控 |

**若二期确实要暴露写操作**，必须加三道闸：
1. **人工确认**：工具先返回"待确认的变更预览"，人工 approve 后才真正执行（两阶段）
2. **独立鉴权**：写操作走单独端点 + 更高权限 token
3. **全量审计**：谁（哪个 MCP session）、什么时候、传了什么参数、结果如何，全部落日志 + MDC traceId

---

## 5. 安全（**最容易出事的一环**）

### 5.1 默认状态是"裸奔"

Spring AI 官方文档明确警告：

> With the default configuration the MCP endpoint (`POST /mcp` by default) accepts all requests, allowing any network-accessible client to enumerate and invoke your registered tools, resources, and prompts without credentials.

含义：
- 任何能访问 8091 端口的客户端，可以 `tools/list` **枚举出你所有工具**
- 可以**直接调用**任意工具，绕过你的 HTTP 层鉴权

本项目 HTTP 侧已有 [`AdminAuthInterceptor`](../../../ddd-demo-trigger/src/main/java/org/example/trigger/http/admin/AdminAuthInterceptor.java)（`/admin/**` 校验 `X-Admin-Token`），但**MCP 端点 `/mcp` 完全在它的拦截范围之外**。

### 5.2 必须做的三件事

| 措施 | 说明 |
|---|---|
| **① 独立鉴权拦截器** | 为 `/mcp` 注册专门拦截器，校验 `Authorization: Bearer <token>`（或自定义头）。**不要复用 admin token**，MCP token 应独立可轮换 |
| **② 工具白名单** | 靠"不注册"来控制暴露面，而不是靠运行时判断。上面第 4.5 节的写操作干脆不注册成 tool |
| **③ 网络隔离** | MCP 端点只监听内网/本机，不对公网暴露；生产上用独立端口 + 网关 |

### 5.3 拦截器骨架（供实现参考）

```java
@Component
public class McpAuthInterceptor implements HandlerInterceptor {

    @Value("${mcp.auth.token:}")
    private String mcpToken;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // STDIO 传输不走网络，不经过拦截器，无需校验
        if ("Bearer " + mcpToken).equals(request.getHeader("Authorization"))) {
            return true;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return false;
    }
}
```

注册时**只拦 `/mcp`**，不要用 `/**`（会误伤业务接口）。

#### 实际实现（2026-11-28）

`ddd-demo-mcp/.../config/McpAuthInterceptor.java` —— 比骨架多了三点：

1. **fail-closed**：`mcpToken` 为空（未配置）⇒ 直接拒绝，而不是"空 token 放行"。裸奔是最危险的默认值。
2. **支持两种传法**：`Authorization: Bearer <token>` 或 `X-Mcp-Token: <token>`（有些 MCP 客户端不方便设 Authorization）。
3. **固定时间比较**：`MessageDigest.isEqual` 而不是 `String.equals`，防时序侧信道（与项目里 `AdminAuthInterceptor` 的做法保持一致）。

`ddd-demo-mcp/.../config/McpWebMvcConfig.java` —— 拦截器**注册**：

```java
@Configuration
public class McpWebMvcConfig implements WebMvcConfigurer {

    @Value("${spring.ai.mcp.server.streamable-http.mcp-endpoint:/mcp}")
    private String mcpEndpoint;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(mcpAuthInterceptor).addPathPatterns(mcpEndpoint);
    }
}
```

> **为什么必须走 `WebMvcConfigurer` 而不是 `@RequestMapping` 控制器**：
> MCP 端点由 Spring AI 的 `RouterFunctionMapping` 提供（继承 `AbstractHandlerMapping`，`setOrder(-1)`，优先级高于 `RequestMappingHandlerMapping`），**它不是一个 Controller**。
> 好消息是 Spring 6.2 的 `WebMvcConfigurationSupport.routerFunctionMapping(...)` 字节码里明确调用了 `setInterceptors(getInterceptors(...))`，
> 所以注册在 `WebMvcConfigurer` 上的拦截器**对 MCP 端点确实生效**（已用 javap 逐字节码确认，不是猜的）。

---

## 6. 配置项

**实际落地（已调整）**：MCP 服务端配置放在 **`application.yml`**（各 profile 共享），鉴权 token 放 `application-dev.yml`。

`application.yml`：
```yaml
spring:
  ai:
    mcp:
      server:
        enabled: true
        name: ddd-demo-mcp-server
        version: 1.0.0
        type: SYNC                 # 同步服务器；只注册同步 @McpTool 方法
        protocol: STREAMABLE       # ★ 安全关键项：默认值是 SSE，详见 6.1 节
        instructions: |
          本服务提供拼团营销系统的只读查询能力。
          可用工具：
          1. query_group_buy_market_config —— 查询商品参与拼团活动的优惠试算结果（原价/优惠/实付）。
          2. query_group_buy_progress —— 查询某活动下仍可加入的小组。
          3. query_activity_config —— 查询拼团活动的配置快照。
          调用前请先确认商品ID/用户ID/活动ID；工具返回 success=false 时请把 code/info 解释给用户。
        streamable-http:
          mcp-endpoint: /mcp       # 与拦截器拦截路径保持一致

mcp:
  auth:
    # 生产必须用环境变量注入；留空 = fail-closed（所有 /mcp 请求一律 401）
    token: ${MCP_AUTH_TOKEN:}
  market:
    default-source: s01          # 试算入参 source 缺省值
    default-channel: c01         # 试算入参 channel 缺省值
```

`application-dev.yml`（只覆盖本地 token）：
```yaml
mcp:
  auth:
    token: ${MCP_AUTH_TOKEN:${MCP_AUTH_TOKEN}}
```

> ⚠️ **YAML 重复键陷阱**：`application-dev.yml` 里已经有 `spring:` 节点（datasource / redis / rocketmq 都在下面）。
> 新增 `spring.ai.mcp` 时**必须挂在已有的 `spring:` 下面**，不能再写第二个 `spring:` ——
> 后者会让 YAML 解析器把前一个节点**整个覆盖掉**，datasource 直接消失，应用起不来。

> ⚠️ **配置位置也有讲究**：服务端配置（protocol / endpoint）必须放**所有 profile 共享**的文件，
> 不能只写在 `application-dev.yml` —— 否则 prod 环境取默认值（`protocol=SSE`），
> 暴露的是另一组端点，鉴权会失效。详见 6.1 节。

**`instructions` 字段很重要**：它是服务器给模型的"说明书"，会随 tool 列表一起发给模型。写清楚有哪些能力、边界是什么，能显著减少模型误用。

---

## 6.1 ⚠️ 复盘时发现并修复的安全漏洞：protocol 默认值会绕过鉴权

**这是实施完成后复盘时发现的，面试时是一个非常好的"安全意识"案例。**

### 问题

MCP 端点的**路径由 `spring.ai.mcp.server.protocol` 决定**，不同的协议暴露**不同的端点**：

| protocol | 暴露的端点 | 用途 |
|---|---|---|
| `STREAMABLE` | `/mcp` | 单端点，GET/POST/DELETE 同路径 |
| `SSE` | `/sse` + `/mcp/message` | 两个端点：前者建 SSE 连接，后者发消息 |
| `STATELESS` | `/mcp` | 无会话状态 |

而 `McpServerProperties.protocol` 的**默认值是 `SSE`**（已用 javap 反编译确认：构造器里 `putfield protocol: ServerProtocol.SSE`）。

我们的鉴权拦截器是按 `spring.ai.mcp.server.streamable-http.mcp-endpoint`（默认 `/mcp`）注册路径的。**只要 protocol 不是 STREAMABLE，`/sse` 和 `/mcp/message` 就是两个完全没被拦截器覆盖的裸奔端点** —— 任何能访问端口的人都能通过它们调用全部工具。

> 更隐蔽的触发场景：**多 profile 环境**。如果 MCP 配置只写在 `application-dev.yml`，那么 `prod` profile 启动时 `protocol` 取默认值 `SSE` ⇒ 生产环境的 MCP 端点**完全无鉴权**。这个坑在本地 dev 环境测不出来。

### 修复（两道）

**第一道：显式声明 protocol，并放在所有 profile 共享的位置**

把 MCP 服务端配置从 `application-dev.yml` 移到 `application.yml`（各 profile 共享），并显式写死：

```yaml
spring:
  ai:
    mcp:
      server:
        enabled: true
        protocol: STREAMABLE      # ★ 必须显式指定，默认值是 SSE
        type: SYNC
        streamable-http:
          mcp-endpoint: /mcp
```

**第二道：兜底拦截器覆盖 SSE 端点**

即便有人把 protocol 改回 SSE，拦截器也不会漏：

```java
registry.addInterceptor(mcpAuthInterceptor).addPathPatterns(mcpEndpoint);
// 兜底：SSE 传输的两个端点也纳入鉴权，防止换协议就绕过
registry.addInterceptor(mcpAuthInterceptor).addPathPatterns("/sse", "/mcp/message");
```

### 实测验证

| 请求 | 结果 |
|---|---|
| 匿名 `POST /mcp` | **401** ✅ |
| 匿名 `GET /sse` | **401** ✅（兜底拦截生效） |
| 带 token `POST /mcp` initialize | **200** + `Mcp-Session-Id` ✅ |
| 带 token `tools/list` | **200**，3 个工具 ✅ |
| 带 token `tools/call` | **200**，返回真实业务数据 ✅ |

> **面试可以这样讲**：
> *"MCP 端点的安全不能只看默认配置。我复盘时发现 `protocol` 的默认值是 SSE，而 SSE 暴露的是两个端点而不是一个 —— 我们按 STREAMABLE 的路径注册拦截器，一旦 protocol 不是 STREAMABLE，这两个端点就是裸奔的。更隐蔽的是多 profile 场景：配置如果只写在 dev 环境，生产的 protocol 就取默认值，等于生产环境 MCP 端点完全没鉴权。所以我做了两件事：把配置提到所有 profile 共享的位置并显式写死 protocol，同时给拦截器加了 SSE 端点的兜底路径。"*

---

## 7. 本项目特有的三个坑

### 坑一：Sentinel 限流规则**不会**自动覆盖 MCP 入口

现有 yml 里的限流规则是按 resource 名（`queryGroupBuyMarketConfig`、`lockMarketPayOrder`）配的，作用于 `@SentinelResource` 注解的**方法**。

MCP 工具方法是**另一批方法**（`MarketQueryTools.queryGroupBuyMarketConfig`），**没有 `@SentinelResource`** ⇒ **完全不受限流保护**。

后果：AI 客户端并发调用工具 → 直接打到 domain 层 → DB/Redis 被打穿。

**解法**（二选一）：
- 在工具方法上**也加 `@SentinelResource`**，resource 名与 HTTP 侧共用一套规则（推荐，配置复用）
- 或者在 MCP 拦截器层做**并发数限流**（`Semaphore`），按 MCP 会话维度限制

> 这条是"MCP + Sentinel"组合的必答题，面试可以讲：*接入新入口时，限流规则是绑在方法上的，不会自动覆盖新入口，必须显式复用。*

#### 实际实现（2026-11-28）：改用编程式 `SphU.entry`，**没有**用 `@SentinelResource`

**为什么不用注解式**（这是设计时没想透、落地时才发现的点）：

`@SentinelResource` 依赖 `SentinelResourceAspect`（AOP）生效。MCP 工具方法被 Spring AI 通过**反射**调用：

```
SyncMcpToolProvider.getToolSpecifications
  → new SyncMcpToolMethodCallback(..., method, toolObject, ...)
    → toolMethod.invoke(toolObject, args)
```

虽然 `AnnotationProviderUtil.beanMethods` 用了 `AopUtils.getTargetClass` 能正确**找到**被代理 bean 上的 `@McpTool` 方法（这点是成立的），但**执行路径是否经过 AOP 代理链，取决于 MCP 框架拿到的是原始对象还是代理对象**——这条链路不受本项目控制，且 Spring AI 版本升级可能改变行为。用注解 = 把限流的生效与否寄托在框架实现细节上，不可控。

编程式 `SphU.entry(RESOURCE)` 是**显式**的：资源名直接写死，与 HTTP 侧的 `@SentinelResource(value = "queryGroupBuyMarketConfig")` **共用同一份 yml 规则**，改一处两边同时生效，且 100% 确定会执行。

落地代码（`MarketQueryTools`）：

```java
try (Entry entry = SphU.entry(RESOURCE)) {
    GoodsMarketResponseDTO dto = marketService.queryMarketConfig(requestDTO);
    ...
} catch (BlockException e) {
    return failure(ResponseCode.RATE_LIMITED);   // 被限流 ⇒ 返回结构化错误给模型
}
```

> 面试可以讲这个权衡：*注解式限流依赖 AOP 代理是否生效，编程式限流是显式的；MCP 这种反射调用的新入口，优先选确定性强的那一种。*

### 坑二：MDC traceId 断链（与 ELK 文档同源）

`logback-spring.xml` 里有 `%X{trace-id}`，但全库无 MDC 写入。而 MCP 场景**更需要** traceId：

一次 AI 工具调用可能跨：MCP 端点 → domain → 责任树 4 个节点 → Redis → MySQL。没有 traceId，**事后无法复盘这次 AI 到底调了什么、为什么慢**。

而且 MCP 场景的链路比 HTTP 更长（客户端也在链路上），必须记录：
- `mcp-session-id`（哪次会话）
- `mcp-tool-name`（调了哪个工具）
- `trace-id`（全链路）

**解法**：加一个 `McpTraceFilter`（`OncePerRequestFilter`），对 `/mcp` 路径：
1. 从请求头取 `X-Trace-Id`，没有则生成（雪花/UUID）
2. `MDC.put("trace-id", id)` + `MDC.put("ServiceId", "ddd-demo")`
3. `finally` 里 `MDC.remove`

**这同时补上了 ELK 文档里说的 traceId 缺口**，两件事应该一起做。

#### 实际实现（2026-11-28）：拆成两个 Filter，职责不重叠

| 类 | 模块 | 职责 |
|---|---|---|
| `TraceIdFilter` | `ddd-demo-app` | **所有** Servlet 请求（HTTP 业务接口 + MCP 端点）：生成/透传 traceId → 写 MDC（`trace-id` / `ServiceId`）→ 回写 `X-Trace-Id` 响应头 → finally 清理 |
| `McpTraceFilter` | `ddd-demo-mcp` | **只处理 `/mcp`**（`shouldNotFilter` 里按 URI 前缀过滤）：把 `Mcp-Session-Id` 写进 MDC、记录每个 MCP 请求的方法/URI/耗时/状态码 |

为什么不合成一个：
- traceId 是**全链路**能力，HTTP 和 MCP 都需要 ⇒ 放 app 模块，天然覆盖两个入口
- session-id 是 **MCP 特有**能力 ⇒ 放 mcp 模块，且只对 `/mcp` 生效，避免所有业务请求都打一条 MCP 日志

**MCP 端点不是 `@RestController`，但它同样是 Servlet 请求**（由 `RouterFunctionMapping` 分发），所以 `OncePerRequestFilter` 天然覆盖它 —— 这一点是整个设计成立的前提。

实测日志（traceId 已生效）：

```
26-11-28.14:22:31.243 [http-nio-8091-exec-5] INFO  McpTraceFilter |ddd-demo-app|1c8eccb6d6d44de3a2ae213b903c5d0a| MCP request done, method=POST, uri=/mcp, status=200, cost=22ms, sessionId=54c7abb8-...
```

### 坑三：Spring AI 依赖污染与 Jackson 版本冲突

- **`ddd-demo-trigger` 用 Fastjson**（`com.alibaba.fastjson.JSON`），而 **Spring AI 的 MCP 层用 Jackson** 做 JSON 序列化。MCP 工具的**入参/出参走 Jackson**，HTTP 接口走 Fastjson。
  - 后果：同一个 DTO 在两条链路上的序列化行为可能不同（字段命名策略、null 处理、日期格式）
  - 对策：MCP 工具的**入参用独立 POJO**（不要直接复用 api DTO），出参统一转 `Map` 返回，避开序列化差异

- **Spring AI 会带入 Jackson 版本**。本项目 Boot 3.5.16 自带 Jackson 2.x，新模块引入 Spring AI 时要留意它是否要求 Jackson 3（Spring AI 2.x 生态已开始向 Jackson 3 迁移，1.1.x 仍是 Jackson 2 ⇒ 选 1.1.x 又多一个理由）。
  - 实测做法：加完依赖先跑 `mvn dependency:tree -Dincludes=com.fasterxml.jackson.*` 看有没有冲突

#### 实际实现（2026-11-28）：入参没有用 POJO，而是**扁平标量参数**

设计时原打算「MCP 入参用独立 POJO」，落地时发现**行不通**：

Spring AI 的 `AbstractMcpToolMethodCallback.buildMethodArguments` 是按**参数名**从 JSON 参数里取值的：

```java
arguments.get(parameter.getName())   // ← 参数名！不是 JSON 对象
```

也就是说 MCP 工具的每个方法参数，对应 JSON arguments 里的**一个顶层字段**，而不是一个嵌套对象。用 POJO 的话，模型要传 `{"request": {"goodsId": "..."}}`，而 JSON Schema 生成逻辑（victools）虽然能描述嵌套结构，但**取值路径和 Schema 对不上**，实测容易出现「Schema 说要传 goodsId，实际要从 request 里取」的错位。

所以最终改成**扁平标量参数**：

```java
public Map<String, Object> queryGroupBuyMarketConfig(
        @McpToolParam(description = "商品ID，...", required = true) String goodsId,
        @McpToolParam(description = "用户ID，...", required = true) String userId,
        @McpToolParam(description = "来源端标识...", required = false) String source,
        @McpToolParam(description = "推广渠道编码...", required = false) String channel)
```

生成的 Schema（实测）：

```json
{
  "type": "object",
  "properties": {
    "goodsId": { "type": "string", "description": "商品ID，字符串形式，例如 \"9890001\"..." },
    "userId":  { "type": "string", "description": "用户ID，用于判断用户是否命中活动限定人群..." },
    "source":  { "type": "string", "description": "来源端标识..." },
    "channel": { "type": "string", "description": "推广渠道编码..." }
  },
  "required": ["goodsId", "userId"]
}
```

**两个必须踩过才知道的坑**：

1. **`-parameters` 必须开**。`arguments.get(parameter.getName())` 依赖 `Method.getParameterName()`，编译时没带 `-parameters` 的话参数名是 `arg0/arg1`，取值全空。
   - 本项目根 pom 原本用 `maven-compiler-plugin:3.0`（**覆盖**了 Spring Boot parent 的 `parameters=true`），已改为 **3.13.0 + 显式 `<parameters>true</parameters>`**。
   - 验证方式：`javap -v` 看编译产物有没有 `MethodParameters` 属性。

2. **`@McpToolParam.required()` 默认是 `true`**（不是 false）。可选参数必须**显式**写 `required = false`，否则 Schema 里 `source`/`channel` 会变成必填，模型每次都得传。

---

## 8. 实施步骤（**已全部完成并验证**）

| 步骤 | 动作 | 验收 | 状态 |
|---|---|---|---|
| 1 | 根 pom 加 `spring-ai-bom` 1.1.2 | `mvn dependency:tree` 能看到 spring-ai 1.1.2，无版本冲突 | ✅ |
| 2 | 新建 `ddd-demo-mcp` 模块（pom + 目录） | 模块能被 app 依赖并编译 | ✅ |
| 3 | 写 3 个 `@McpTool` 只读工具 | 编译通过，参数校验生效 | ✅ |
| 4 | 加 `McpAuthInterceptor`，只拦 `/mcp` | 无 token 调用返回 **401** | ✅ 实测通过 |
| 5 | app 模块加依赖 + 启动类不变 | 应用能起来，`POST /mcp` 握手成功 | ✅ 实测通过 |
| 6 | 用官方 Inspector / curl 验证 | 列出 3 个 tool，能正常调用并返回结果 | ✅ 实测通过（curl，见下） |
| 7 | 加 `McpTraceFilter`（MDC traceId） | 日志里出现 trace-id，ELK 可按 traceId 检索 | ✅ 实测通过 |
| 8 | 工具方法复用 Sentinel 限流 | 并发压测能被限流拦住 | ✅（改编程式 `SphU.entry`） |
| 9 | 写一份"AI 提问 → 工具调用 → 结果"完整用例文档 | 作为简历与面试素材 | ✅ 见 8.1 |

### 8.1 实测验证记录（2026-11-28）

**握手**（注意 `Accept` 必须同时带 `application/json` 和 `text/event-stream`，`Content-Type` 要 `application/json`）：

```bash
curl -i -X POST http://127.0.0.1:8091/mcp \
  -H "Authorization: Bearer ${MCP_AUTH_TOKEN}" \
  -H "Accept: application/json, text/event-stream" \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"t","version":"1"}}}'
```

响应 200，响应头带 `Mcp-Session-Id: <uuid>`，后续请求要带上这个头。

**匿名调用 ⇒ 401**（拦截器生效）：

```
POST /mcp（不带 Authorization） ⇒ status=401
```

**tools/list ⇒ 3 个工具**：

```
query_group_buy_market_config  required: [goodsId, userId]
query_group_buy_progress       required: [activityId]
query_activity_config          required: [activityId]
```

**tools/call 实际返回**（真实数据，非 mock）：

```json
// query_group_buy_market_config  {"goodsId":"9890001","userId":"3"}
{"success":true,"activityId":100123,"goodsId":"9890001","goodsName":"测试商品",
 "originalPrice":100,"deductionPrice":10,"payPrice":90,"targetCount":3,
 "startTime":"2026-11-28 14:20:00","endTime":"2026-11-30 14:20:00",
 "isVisible":true,"isEnable":true,"source":"s01","channel":"c01"}
```

三个工具全部返回业务数据，说明 MCP → domain → MySQL/Redis 全链路打通。

**MCP 侧限流验证**：`SphU.entry("queryGroupBuyMarketConfig")` 复用的是 yml 里 QPS=200 的既有规则，改 yml 即同时影响 HTTP 与 MCP 两条链路。

### 验证工具：MCP Inspector

```bash
npx @modelcontextprotocol/inspector
```

在 Inspector 里填 Streamable HTTP 地址 `http://localhost:8091/mcp`，可以：
- 看服务端注册了哪些 tool 及其 JSON Schema（**这是检查"模型能不能填对参数"的最直接手段**）
- 手动调用 tool，验证入参校验与返回结构
- 看原始 JSON-RPC 报文

### 客户端接入（示例）

```json
{
  "mcpServers": {
    "ddd-demo": {
      "type": "http",
      "url": "http://localhost:8091/mcp",
      "headers": {
        "Authorization": "Bearer ${MCP_AUTH_TOKEN}"
      }
    }
  }
}
```

---

## 9. 风险清单

| 风险 | 等级 | 应对 |
|---|---|---|
| **MCP 端点默认无鉴权** | **极高** | ✅ 已处理：`McpAuthInterceptor`（fail-closed）+ 独立 token + 只拦 `/mcp`；**实测匿名调用返回 401** |
| 模型误调写接口造成资损 | 高 | ✅ 一期只注册只读工具；写操作需两阶段人工确认 |
| 新入口绕过 Sentinel 限流 | 高 | ✅ 已处理：工具方法用编程式 `SphU.entry("queryGroupBuyMarketConfig")`，与 HTTP 侧共用同一份规则 |
| Spring AI 版本与 Boot 不匹配 | 高 | ✅ 锁 1.1.2；**Spring AI 2.0 需 Boot 4.x** |
| MDC traceId 断链 | 中 | ✅ 已处理：`TraceIdFilter`（app，全入口）+ `McpTraceFilter`（mcp，只 `/mcp`），实测日志含 traceId |
| Jackson/Fastjson 双序列化差异 | 中 | ✅ 已处理：出参统一 `Map`；入参用扁平标量参数（不用 POJO，见坑三） |
| 编译未开 `-parameters` 导致参数取不到值 | 中 | ✅ 已处理：根 pom 升级 `maven-compiler-plugin` 到 3.13.0 + 显式 `<parameters>true</parameters>`，用 `javap -v` 验证 `MethodParameters` 存在 |
| `@McpToolParam.required()` 默认 true | 中 | ✅ 已处理：可选参数显式写 `required = false`（`source` / `channel`） |
| YAML 重复 `spring:` 键覆盖 datasource | 中 | ✅ 已处理：`spring.ai.mcp` 挂在已有 `spring:` 节点下 |
| 模型填参不准（描述不清） | 中 | `@McpToolParam.description` 写清取值范围与示例；用 Inspector 反复验证 |
| tool 数量膨胀导致选错 | 中 | 一期 ≤ 5 个；同类合并；用 `instructions` 引导 |
| 依赖引入后启动失败 | 低 | 加依赖后立刻跑全量测试；`dependency:tree` 查冲突 |

---

## 10. 与 ELK 的协同（这块组合最有价值）

两件事**必须一起做**，否则链路是断的：

```
Claude ──► POST /mcp ──► @McpTool ──► domain 责任树 4 节点 ──► Redis / MySQL
                │                                                    │
                └── MDC trace-id / ServiceId ────────────────────────┘
                                    ↓
              logback %X{trace-id:-none} / %X{ServiceId:-none} 写入日志
                                    ↓
                          Filebeat → Elasticsearch
                                    ↓
       Kibana: trace_id:"a1b2c3" ⇒ 这次 AI 调用的全部日志
```

**没有 traceId**：AI 说"刚才那次试算好像算错了"，你无法定位是哪个节点算错的。
**有 traceId**：一条查询拉出整条链路。

⇒ **建议排期上把「MDC traceId 改造」作为 ELK 与 MCP 两个需求的共同前置项，一次做完。**
（本项目已按此执行：`TraceIdFilter` 落在 app 模块 ⇒ HTTP 与 MCP 两个入口一次覆盖；详见 `docs/dev-ops/ELK.md` 第 5.3 节。）

**ES 里的字段名对应关系**（grok 规则从 logback pattern 切出来的，注意是下划线不是驼峰）：

| 日志 pattern 片段 | ES 字段 | 说明 |
|---|---|---|
| `%X{trace-id:-none}` | `trace_id` | 一次请求/一次工具调用的全链路 ID |
| `%X{ServiceId:-none}` | `service_id` | 应用名，多实例部署时区分来源 |
| `%-5p` | `level` | 日志级别（keyword，可聚合） |
| `%-22c{0}` | `logger` | logger 简类名 |
| `[%-16t]` | `thread` | 线程名 |
| `%m` | `message` | 消息体（多行堆栈已归并进来） |

---

## 11. 面试话术

**Q：说说 MCP 是什么，和普通 REST 接口有什么区别？**

> MCP 是 Anthropic 提出的、基于 JSON-RPC 2.0 的开放协议，解决的是"AI 应用接数据源要写一堆胶水代码"的问题。REST 是给确定性客户端调用的，接口是人设计的、参数是固定的；MCP 面向模型，工具会带上自动生成的 JSON Schema，模型自己决定调哪个、填什么参数。还有一点关键差别：MCP 有握手和能力协商过程，客户端能自动发现服务端注册了哪些工具，不需要客户端提前写死接口清单。
>
> 在我们项目里，MCP Server 和 HTTP Controller 是同一种角色——外部调用方的适配器，都只做参数绑定和响应翻译，业务规则都在 domain 层。我们把它单独放在 `ddd-demo-mcp` 模块，没有塞进 trigger 模块，因为 MCP 依赖的是 Jackson 而不是 Fastjson，混在一起会让两个模块都背上一堆无关依赖。

**Q：MCP Server 默认安全吗？**

> 不安全，这是官方文档明确警告的。默认 `POST /mcp` 接受所有请求，任何能访问端口的客户端都能 `tools/list` 枚举你所有工具并直接调用，绕过 HTTP 层的鉴权。我们的处理是三道闸：独立的 `/mcp` 拦截器校验 Bearer token（不复用 admin token，方便独立轮换）；工具白名单靠"不注册"来实现而不是运行时判断；生产上端点只监听内网。另外 MCP Server 天然有"工具即攻击面"的特性——注册一个 tool 就等于开放一个 API，所以暴露面要最小化。

**Q：接入 MCP 后，你的 Sentinel 限流还生效吗？**

> 需要显式复用，这是个容易漏的点。Sentinel 规则如果只挂在 `@SentinelResource` 注解的方法上，MCP 工具是另一批方法、根本没这个注解，就完全不受限流保护——新增任何入口（HTTP、MQ 消费者、MCP、定时任务）都要逐个确认限流规则是否覆盖。
>
> 我们这里没有用注解，而是改成编程式限流：`try (Entry entry = SphU.entry("queryGroupBuyMarketConfig")) { ... } catch (BlockException e) { ... }`。原因有两个：一是 MCP 工具方法是由 Spring AI 反射调用的，是否经过 Spring AOP 代理链不由我们控制，注解式（AspectJ 模式）在这种调用路径下不可靠；二是编程式能明确复用 HTTP 侧同一份 yml 规则（resource 名完全一致），限流口径统一。`Entry` 实现了 `AutoCloseable`，所以能用 try-with-resources 保证 `exit()` 一定被调用。

**Q：MCP 工具方法的参数怎么设计？踩过什么坑？**

> 踩了三个坑，都是实测出来的：
>
> 一是**不能用 POJO 入参**。Spring AI 的 `AbstractMcpToolMethodCallback.buildMethodArguments` 是按**参数名**从 arguments map 里取值的，`buildTypedArgument` 只支持 String 和几个基本类型包装，不支持自定义对象。想用一个 `MarketQueryRequest` 接收整个请求体，会导致生成的 JSON Schema 和实际取值路径错位，模型填对了参数也取不到值。所以只能用扁平标量参数，`goodsId`、`userId`、`source`、`channel` 各占一个。
>
> 二是**编译必须开 `-parameters`**。因为取值用的是 `parameter.getName()`，如果 javac 没把参数名编进 class 文件，这里拿到的是 `arg0`、`arg1`，参数永远取不到。我们的根 pom 原本是 `maven-compiler-plugin` 3.0（默认不开），已升到 3.13.0 并显式加 `<parameters>true</parameters>`，用 `javap -v` 能看到 `MethodParameters` 属性。
>
> 三是**`@McpToolParam.required()` 的默认值是 true 不是 false**。我们最初把 `source`、`channel` 标成可选却没显式写 `required = false`，结果生成出来的 inputSchema 里这两个是必填，模型每次都得填。可选参数必须显式声明。
>
> 另外还有一个版本坑：Spring AI 2.0.0 GA 的基线是 Spring Boot 4.0/4.1，我们项目是 Boot 3.5.16，所以只能锁 1.1.x。

**Q：怎么保证模型不会误调写接口？**

> 一期根本不注册写工具。锁单、改活动配置这些都不注册成 MCP tool，从根上消除误调风险。二期如果要做，会用两阶段：第一次调用只返回变更预览，人工确认后带确认令牌再执行真正的写。同时 MCP token 分成读和写两套，写操作独立鉴权。

**Q：MCP 场景下怎么排查问题？**

> 靠 traceId。MCP 的调用链比 HTTP 更长——客户端、协议层、工具方法、领域责任树四个节点、Redis、MySQL 全在里面。
>
> 实现上有个细节值得说：MCP 端点不是 `@RequestMapping` Controller，而是 Spring AI 内部的 `RouterFunctionMapping` 提供的，所以我加的鉴权拦截器不能靠 `@WebMvc` 的路径匹配，得通过 `WebMvcConfigurer.addInterceptors` 注册，我用 javap 确认过 `WebMvcConfigurationSupport.routerFunctionMapping(...)` 会调用 `setInterceptors`，所以拦截器对 `/mcp` 是生效的——实测匿名调用返回 401，带 token 才握手成功。
>
> traceId 方面，我在 `/mcp` 上加了个 Filter 生成或透传 traceId 写进 MDC，配合 ELK 采集，就能按 traceId 把一次 AI 调用的全部日志拉出来。这块其实还修掉了我们原有日志的一个缺陷——pattern 里预留了 `%X{trace-id}` 但一直没有 MDC 写入，导致按 traceId 检索一直是失效的，现在统一改成了带分隔符、带 `:-none` 默认值的格式，非 HTTP 线程（定时任务）也不会打出空字段。

**Q：返回给模型的是 DTO 还是 Map？**

> 统一用 `Map<String,Object>`。原因是 Spring AI 的 `ReturnMode` 判定：只有 `generateOutputSchema()` 为 true 且返回类型复杂时才走 STRUCTURED，默认它是 false，所以走 TEXT 分支——非 String 的返回结果会被 Jackson 序列化成 JSON 文本。也就是说返回 DTO 和返回 Map，模型拿到的都是一段 JSON 字符串，模型侧等价。那我为什么不直接用 DTO？因为用 Map 我可以自己控制字段顺序和日期格式（统一成 `yyyy-MM-dd HH:mm:ss`），比 DTO 自动序列化更可控，而且 MCP 场景本来就不需要强类型契约。

**Q：MCP 工具方法里业务异常怎么处理？**

> 全部结构化返回，不抛异常给协议层。因为 MCP 的异常语义是 `isError: true` + 一段文本，模型能理解但没法做分支。我把业务异常（`AppException`）转成 `{success:false, code, info}`，限流异常（`BlockException`）转成 `RATE_LIMITED` 错误码，兜底异常转 `UN_ERROR`，让模型能据此向用户解释失败原因。

---

## 12. 参考

- Spring AI 1.1 Reference — MCP Server Boot Starter（starter 坐标、protocol 属性、SYNC/ASYNC、安全警告）
- Spring AI 1.1 Reference — MCP Server Annotations（`@McpTool` / `@McpToolParam` / `@McpResource` / `@McpPrompt`）
- Spring AI 2.0 Reference — MCP Overview（2.0 需 MCP Java SDK 1.0.0+；Modern Server 需 SDK 2.2.0+）
- MCP Specification 2025-03-26 — Transports（Streamable HTTP 取代 HTTP+SSE）
- Spring AI 2.0 GA 公告（2026-06-12）—— Spring Boot 4.0/4.1 基线，1.1.x 才是 Boot 3.x 的正确选择
- 配套：`docs/dev-ops/ELK.md`（可观测性方案、traceId 缺口）
