# ddd-demo —— 拼团营销试算系统

> Java DDD 分层架构 + 拼团营销核心链路 + RocketMQ 异步解耦 + Sentinel 限流熔断 + ELKB 日志可观测 + Spring AI MCP 接入

---

## 一、项目定位

以「**拼团营销试算**」为核心域的电商营销系统，覆盖从优惠试算 → 锁单 → 结算 → 成团通知 → 退单的完整交易闭环，并额外提供：

- **AI 接入（MCP Server）**：把试算、查团、查配置三个只读能力暴露给大模型
- **日志可观测（ELKB）**：Filebeat + Elasticsearch + Kibana 采集，带完整 traceId 链路

---

## 二、技术栈

| 分类 | 选型 |
|---|---|
| 语言 / 框架 | JDK 17（编译）、Spring Boot 3.5.16、Spring AI 1.1.2 |
| 持久层 | MyBatis-Plus 3.5.12 + MySQL 8 |
| 缓存 | Redis 6.2（Redisson 3.52 + Caffeine 两级缓存 + Bitmap） |
| 消息 | RocketMQ（starter 2.3.6 / client 5.3.2），广播模式 + 本地消息表 Outbox |
| 限流熔断 | Sentinel 1.8.8（注解式 + 编程式 `SphU.entry`） |
| 可观测 | Logback 1.5.34 + MDC traceId、Filebeat / Elasticsearch / Kibana 9.1.10 |
| AI 接入 | Spring AI MCP Server（STREAMABLE HTTP 协议） |
| 工具 | Fastjson 2.0.28、commons-lang3 3.9、Lombok |

---

## 三、模块结构

```
ddd-demo-app            启动模块：配置、装配、TraceIdFilter
   ├─► ddd-demo-trigger     接入层：HTTP Controller、定时任务、MQ 消费者
   ├─► ddd-demo-mcp         AI 接入层：MCP Server（@McpTool + /mcp 端点鉴权）
   ├─► ddd-demo-api         接口契约：DTO + Service 接口
   ├─► ddd-demo-infrastructure  基础设施层：Repository、Redis、MQ、缓存
   └─► ddd-demo-domain      领域层：聚合根、规则链(link)、决策树(tree)、领域服务
          └─► ddd-demo-types  公共类型：设计框架、枚举、异常
```

**依赖方向单向**：`trigger → api → domain ← infrastructure`。
`domain` 不依赖 Spring Web / MyBatis / Redis 具体实现，因此可以脱离容器直接 new 出来做单测。

---

## 四、核心业务链路

| # | 链路 | 关键技术点 |
|---|---|---|
| 1 | 优惠试算 | 决策树（tree）：人群 → 可见性 → 折扣计算；Redis Bitmap O(1) 判人群命中 |
| 2 | 拼团锁单 | Redis Lua 原子预扣 + DB 条件更新双层防超卖；Redis 挂降级 DB 裁决 |
| 3 | 拼团结算 | 单事务：明细更新 + 人数累加 + 团置完成 + 写本地消息表 |
| 4 | 拼团退单 | 规则链（link）拦截 + 订单级 Redis `setNx` 幂等锁（30 天 TTL） |
| 5 | 超时退单 | 定时任务 + Redisson 全局锁复用退单链路 |
| 6 | 通知投递 | Outbox + `version` 乐观锁 + `notify_status` CAS 抢占 + 僵死任务 10 分钟回收 |
| 7 | 配置变更 | 领域事件 + RocketMQ **广播模式**同步各实例本地缓存 |
| 8 | 人群标签 | 定时批次跑批，明细表 + Redis Bitmap 同批重建 |
| 9 | **MCP 工具调用** | 只读旁路，最终落到与 HTTP 相同的 domain 链路 |

---

## 五、快速开始

### 5.1 依赖中间件

| 组件 | 默认地址 | 说明 |
|---|---|---|
| MySQL | `127.0.0.1:3306/group_buy_market` | 见 `application-dev.yml` |
| Redis | `${middleware.host}:6379` | 默认 `127.0.0.1` |
| RocketMQ | `${middleware.host}:9876` | NameServer；未部署时应用仍可启动（消费者开关降级） |

> ★ **仓库内不写死任何真实服务器地址、账号密码与密钥**，全部由环境变量注入。
> 本地开发先复制模板并填写（`.env` 已在 `.gitignore` 中，不会被提交）：
>
> ```bash
> cp .env.example .env
> # 编辑 .env 填入本机的 MySQL 密码、Redis 地址、Token 等
> ```
>
> 变量清单：

| 变量 | 用途 | 默认值 |
|---|---|---|
| `MIDDLEWARE_HOST` | Redis / RocketMQ 主机 | `127.0.0.1` |
| `MYSQL_USERNAME` / `MYSQL_PASSWORD` / `MYSQL_URL` | 数据库连接 | `root` / 空 / `jdbc:mysql://127.0.0.1:3306/group_buy_market` |
| `ADMIN_API_TOKEN` | 管理端令牌 | 空（留空即拒绝所有管理请求） |
| `MCP_AUTH_TOKEN` | MCP 端点令牌 | 空（留空即 fail-closed，所有 `/mcp` 请求 401） |
| `MQ_CONSUMER_ENABLED` | MQ 消费者开关 | `true` |

### 5.2 构建与测试

```bash
mvn clean install -DskipTests    # 打包
mvn test                         # 跑测试
java -jar ddd-demo-app/target/ddd-demo-app.jar
```

> Maven 未加入 PATH 时需先把它加进 PATH，例如：
> `export PATH="/path/to/maven/bin:$PATH"`

### 5.3 调用 MCP 端点

```bash
# 1) 握手（protocolVersion 必填，且 Accept 头需同时含 json 与 event-stream）
curl -i -X POST http://localhost:8091/mcp \
  -H "Authorization: Bearer $MCP_AUTH_TOKEN" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"c","version":"1"}}}'
# 响应头带 Mcp-Session-Id，后续请求需带上

# 2) 列工具
curl -X POST http://localhost:8091/mcp -H "Authorization: Bearer $MCP_AUTH_TOKEN" \
  -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream" \
  -H "Mcp-Session-Id: <sessionId>" \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}'

# 3) 调工具
curl -X POST http://localhost:8091/mcp -H "Authorization: Bearer $MCP_AUTH_TOKEN" \
  -H "Content-Type: application/json" -H "Accept: application/json, text/event-stream" \
  -H "Mcp-Session-Id: <sessionId>" \
  -d '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"query_group_buy_market_config","arguments":{"goodsId":"9890001","userId":"user001"}}}'
```

> 匿名访问 `/mcp` 一律 401（fail-closed）。

---

## 六、可观测性（ELKB）

```bash
cd docs/dev-ops
docker-compose -f docker-compose-observability.yml up -d
```

- Elasticsearch `:9200` / Kibana `:5601` / Filebeat
- 日志格式：`%d{yy-MM-dd.HH:mm:ss.SSS} [%-16t] %-5p %-22c{0}|%X{ServiceId:-none}|%X{trace-id:-none}| %m%n`
- Kibana 里按 `trace_id` 过滤可拉出一次请求的完整链路

详见 [docs/dev-ops/ELK.md](docs/dev-ops/ELK.md)。

---

## 七、文档索引

| 文档 | 内容 |
|---|---|
| [docs/interview/05-面试速查卡.md](docs/interview/05-面试速查卡.md) | ⭐ **一页纸背诵版**：自我介绍三档、技术栈、九条链路、必背数字、Q&A 关键词、绝不能说错的 10 条 |
| [docs/interview/00-项目总览.md](docs/interview/00-项目总览.md) | 项目介绍、技术选型、模块清单、面试要点速查 |
| [docs/interview/01-业务链路详解.md](docs/interview/01-业务链路详解.md) | 九条链路逐层调用链 |
| [docs/interview/02-并发与一致性专题.md](docs/interview/02-并发与一致性专题.md) | 超卖 / 幂等 / 一致性 / 降级完整方案 |
| [docs/interview/03-面试问答稿.md](docs/interview/03-面试问答稿.md) | 42 个高频问题及参考答案 |
| [docs/resume-project-highlights.md](docs/resume-project-highlights.md) | 简历素材（可直接改写成简历 bullet） |
| [docs/dev-ops/ELK.md](docs/dev-ops/ELK.md) | 日志采集方案与三个落地坑 |
| [.trae/documents/ai-mcp-design.md](.trae/documents/ai-mcp-design.md) | MCP 接入方案（版本选型、四个坑、实测记录） |
