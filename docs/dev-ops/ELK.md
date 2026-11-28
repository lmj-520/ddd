# 日志采集方案：ELKB（Elasticsearch + Filebeat + Kibana）

> 状态：**已实施**（编排文件 + grok 规则已落地；traceId 缺口已修复并验证）　适用项目：ddd-demo　最后更新：2026-11-28

---

## 0. TL;DR

| 项 | 结论 |
|---|---|
| 方案选型 | **ELKB**：Elasticsearch + **Filebeat** + Kibana，**不引入 Logstash** |
| 为什么不用 Logstash | 本项目日志已是单行固定格式且按级别分好文件，解析需求仅一条 grok 规则；Logstash 是 JVM 应用（1~2GB 堆），其 90% 的加工能力用不到 |
| 官方演进 | Beats 官方文档已写明 "Beats has been replaced by Elastic Agent for most use cases"；8.x 起主推 Elastic Agent + Fleet。本期不追 Agent（学习成本高、简历认知度低），但简历里要能讲清这条演进线 |
| 版本 | Elasticsearch / Kibana / Filebeat 统一 **9.1.10**（同版本号，ES 客户端向后兼容但 Kibana 建议严格同版本） |
| 许可 | 7.11 起 ES/Kibana 由 Apache 2.0 改为 SSPL / Elastic License 双许可，2024-09 起新增 AGPLv3 选项；**7.17.x 是最后一个 Apache 2.0 版本**。自建/商用需评估合规 |
| 内存 | ES 堆 1GB + Kibana ~1GB + Filebeat ~200MB ⇒ 本机至少预留 **3GB** |
| 前置必读 | 本文档第 5 节三个坑：日志路径、ERROR 重复、多行堆栈 |

---

## 1. 现状盘点（只读调研结论）

### 1.1 日志产生端

配置文件：[`ddd-demo-app/src/main/resources/logback-spring.xml`](../../ddd-demo-app/src/main/resources/logback-spring.xml)

```
%d{yy-MM-dd.HH:mm:ss.SSS} [%-16t] %-5p %-22c{0}%X{ServiceId} -%X{trace-id} %m%n
```

| 片段 | 含义 | 实际产出示例 |
|---|---|---|
| `%d{yy-MM-dd.HH:mm:ss.SSS}` | 时间，**2 位年**，点分隔 | `26-11-05.00:00:00.004` |
| `[%-16t]` | 线程名，左对齐 16 | `[scheduling-1    ]` |
| `%-5p` | 日志级别，左对齐 5 | `INFO ` / `ERROR` |
| `%-22c{0}` | logger **简类名**（`{0}` 去掉包名），左对齐 22 | `GroupBuyNotifyJob      ` |
| `%X{ServiceId}` | MDC，**当前无写入 ⇒ 恒空** | （空） |
| ` -%X{trace-id}` | MDC，**当前无写入 ⇒ 恒空** | `-` |
| `%m` | 消息体 | `拼团结算-定时回调任务开始` |

真实样例（来自 `data/log/log_info.log`）：

```
26-11-05.00:00:00.004 [scheduling-1    ] INFO  GroupBuyNotifyJob      - 拼团结算-定时回调任务开始
```

### 1.2 输出文件

| 文件 | 过滤器 | 内容 | 保留策略 |
|---|---|---|---|
| `./data/log/log_info.log` | 无（root=info 收 INFO+） | INFO / WARN / **ERROR** | 15 天 / 10GB / 单文件 100MB 滚动 |
| `./data/log/log_error.log` | ThresholdFilter ≥ WARN | WARN / **ERROR** | 7 天 / 5GB |
| `./data/log/log-info-YYYY-MM-DD.N.log` | 归档滚动文件 | 同 info | 同上 |

滚动文件名：`log-info-%d{yyyy-MM-dd}.%i.log` / `log-error-%d{yyyy-MM-dd}.%i.log`

**两个异步 Appender**：`ASYNC_FILE_INFO`（queueSize 8192，neverBlock=true）、`ASYNC_FILE_ERROR`（queueSize 1024）。

### 1.3 部署现状

| 文件 | 关键内容 |
|---|---|
| [`docker-compose-environment.yml`](./docker-compose-environment.yml) | mysql 8.0.32(13306) / phpmyadmin(8899) / redis 6.2(16379) / redis-admin(8081)，network `my-network` |
| [`docker-compose-app.yml`](./docker-compose-app.yml) | 应用容器 `ddd-demo`，8091，**`./log:/data/log`** |
| [`ddd-demo-app/Dockerfile`](../../ddd-demo-app/Dockerfile) | **未声明 WORKDIR** ⇒ 容器内工作目录为 `/` ⇒ `./data/log/` 即 `/data/log/`，与挂载点**恰好一致** |

### 1.4 关键缺口

| 缺口 | 影响 |
|---|---|
| **全库无 MDC 写入**（grep `MDC` / `traceId` / `trace-id` 无匹配） | `%X{ServiceId}` 与 `%X{trace-id}` 恒为空 ⇒ ES 里按 traceId 检索**完全失效**，跨实例串联日志做不了 |
| **`%X{ServiceId}` 与 `%X{trace-id}` 之间无分隔符** | pattern 里是 `...{0}%X{ServiceId} -%X{trace-id} %m`，一旦 ServiceId 开始有值，会与 logger 字段粘连；且 traceId 无独立分隔符，靠 message 前的空格推断 |
| 全库无 Elasticsearch / Logstash / Kibana / Filebeat / 任何 compose | 本期全新搭建 |
| 无 Micrometer / Prometheus / SkyWalking / Zipkin | 日志是当前唯一可观测数据源 |

---

## 2. 为什么是 ELKB 而不是 ELK

### 2.1 豆包说的「ELKB」是什么

ELKB = **ELK + Beats**，本质是**用 Beats 家族（主要是 Filebeat）替换掉 Logstash 承担采集**，组件从 3 个变 4 个，**不是版本升级**。

演进主线：

```
Logstash（重，JVM）──▶ Beats（轻，Go 单二进制）──▶ Elastic Agent（统一代理 + Fleet 集中管控）
   经典 ELK                    ELKB                     Elastic Stack 现代形态
```

官方文档原文（Ingesting time series data）：
> Beats has been replaced by Elastic Agent for most use cases. When you use Elastic Agent, you're getting core Beats functionality, but with more added features.

### 2.2 本项目三方案对比

| 维度 | 经典 ELK | **ELKB（Filebeat）** | Elastic Agent |
|---|---|---|---|
| 采集组件 | Logstash | **Filebeat** | Elastic Agent（内嵌 Beats） |
| 运行时 | JVM | Go 单二进制，无依赖 | Go + 内嵌 Beats |
| 内存 | 1~2 GB 堆 | 100~300 MB | 300~600 MB |
| 加工能力 | 强（filter 插件链） | 弱（grok/dissect 够用） | 中（走 ES ingest pipeline） |
| 多源接入 | 好 | 好 | 最好（集成市场） |
| 集中管理 | 弱 | 弱 | 强（Fleet 下发策略） |
| 学习成本 | 低 | 低 | 中高 |
| 简历关键词 | ★★★ | ★★☆（要解释） | ★★☆（国内认知低） |
| 官方定位 | 维护模式 | 仍维护 | 主推方向 |

### 2.3 决策依据（不是跟风，是项目现状决定的）

1. **日志已是"干净的单行固定格式"** ⇒ 一条 grok 规则即可结构化，不需要 filter 链
2. **日志已按级别分好文件** ⇒ Filebeat 两个 input 即可，不需要 Logstash 做路由
3. **少一个 JVM = 少一个故障点**：JVM 堆调优、GC 停顿、Pipeline 队列堆积都不存在
4. **产出物聚焦**：项目还在学阶段，引入一个纯转发、无加工需求的 JVM 组件是纯负担

### 2.4 简历写法（重要）

简历上**写 "ELK"**（HR / 面试官认知度最高），面试时讲清：

> "我实际用的是 Filebeat 而非 Logstash，因为日志已经是固定格式的单行文本、且已按级别分文件，用 Logstash 属于杀鸡用牛刀。采集端从 JVM 降到 Go 单二进制，内存省了 10 倍。"

**这句话本身是加分项**——体现架构取舍判断力，而不是跟风堆组件。

---

## 3. 整体架构

```
┌──────────────────────────── 宿主机 ────────────────────────────┐
│                                                                  │
│  ddd-demo 进程                                                   │
│    └─ logback ──▶ ./data/log/log_info.log   （单行固定格式）      │
│                    ./data/log/log_error.log                     │
│                                                                  │
│  ┌────────────────────┐                                        │
│  │ filebeat 容器       │  filestream + multiline + grok        │
│  │ (Go, ~200MB)       │───────► HTTP bulk ───────┐             │
│  └────────────────────┘                        │             │
│       ▲ 挂载同一宿主机日志目录                    ▼             │
│  ┌────────────────┐                    ┌──────────────────┐   │
│  │ elasticsearch  │◄───────────────────│  kibana (5601)   │   │
│  │  (9200, 1GB堆) │                    │  Discover/Dashboard│  │
│  └────────────────┘                    └──────────────────┘   │
│  索引：ddd-demo-logs-2026.11.25 （按天）                          │
└──────────────────────────────────────────────────────────────────┘
```

**数据流五步**（务必能口述）：

1. **应用写行**：Logback 按 pattern 输出一行文本
2. **Filebeat 收割（harvester）**：goroutine 持续 tail 文件，**按行**切出，记住读到第几字节（**offset**），重启从 offset 续 ⇒ 不重不漏
3. **多行归并**：堆栈行不匹配日期开头 ⇒ 归并到上一条事件（见 5.3）
4. **结构化**：grok 把行拆成 `ts / thread / level / logger / message`，date processor 把 `ts` 转成标准 `@timestamp`
5. **入 ES + Kibana 消费**：按天建索引，Kibana 建 Data View 后可检索可聚合

---

## 4. 部署编排（新增文件，不动现有代码）

### 4.1 新增文件清单（**均已落地**）

| 文件 | 作用 | 状态 |
|---|---|---|
| `docs/dev-ops/docker-compose-observability.yml` | ES + Kibana + Filebeat 编排 | ✅ 已创建 |
| `docs/dev-ops/filebeat/filebeat.yml` | 采集配置 | ✅ 已创建 |
| `docs/dev-ops/filebeat/patterns/ddd-log` | 自定义 grok pattern | ✅ 已创建（已按新分隔符重写） |
| `docs/dev-ops/ELK.md` | 本文档 | ✅ 已更新状态 |
| `ddd-demo-app/src/main/java/org/example/filter/TraceIdFilter.java` | traceId / ServiceId 写入 MDC | ✅ 已创建（5.3 节） |
| `ddd-demo-app/src/main/resources/logback-spring.xml` | pattern 加分隔符 | ✅ 已改造（5.3 节） |

> 下面 4.2 ~ 4.4 是文件的**正文内容**，与仓库里的实际文件一致；直接复制即可。

### 4.2 docker-compose-observability.yml

```yaml
# 命令执行 docker-compose -f docker-compose-observability.yml up -d
version: "3.9"

services:
  elasticsearch:
    image: docker.elastic.co/elasticsearch/elasticsearch:9.1.10
    container_name: elasticsearch
    restart: always
    environment:
      - node.name=es01
      - discovery.type=single-node
      - bootstrap.memory_lock=true
      # 本地学习关闭安全（生产请开启 TLS + 账号密码）
      - xpack.security.enabled=false
      - xpack.security.http.ssl.enabled=false
      - ES_JAVA_OPTS=-Xms1g -Xmx1g
      - TZ=Asia/Shanghai
    ulimits:
      memlock: { soft: -1, hard: -1 }
      nofile: { soft: 65536, hard: 65536 }
    ports:
      - "9200:9200"
    volumes:
      - es-data:/usr/share/elasticsearch/data
    networks:
      - my-network
    healthcheck:
      test: ["CMD-SHELL", "curl -s http://localhost:9200/_cluster/health | grep -q '\"status\":\"\\(green\\|yellow\\)\"'"]
      interval: 10s
      timeout: 5s
      retries: 12
      start_period: 40s

  kibana:
    image: docker.elastic.co/kibana/kibana:9.1.10
    container_name: kibana
    restart: always
    environment:
      - ELASTICSEARCH_HOSTS=http://elasticsearch:9200
      - I18N_LOCALE=zh-CN
      - TZ=Asia/Shanghai
    ports:
      - "5601:5601"
    depends_on:
      elasticsearch:
        condition: service_healthy
    networks:
      - my-network

  filebeat:
    image: docker.elastic.co/beats/filebeat:9.1.10
    container_name: filebeat
    restart: always
    user: root                      # 需读宿主机挂载的日志目录
    command: ["filebeat", "-e", "--strict.perms=false"]
    volumes:
      # ★ 关键：与日志实际产生处必须是同一个宿主机目录
      - ./log:/data/log:ro
      - ./filebeat/filebeat.yml:/usr/share/filebeat/filebeat.yml:ro
      - ./filebeat/patterns:/usr/share/filebeat/patterns:ro
      - filebeat-data:/usr/share/filebeat/data
    depends_on:
      elasticsearch:
        condition: service_healthy
    networks:
      - my-network

volumes:
  es-data:
  filebeat-data:

networks:
  my-network:
    driver: bridge
```

**版本说明**：ES / Kibana / Filebeat **必须同版本号**（Kibana 对 ES 版本敏感，跨小版本可能报 index_not_found_exception）。统一 9.1.10。

### 4.3 filebeat/filebeat.yml

```yaml
filebeat.inputs:
  # 只采 log_info.log —— log_error.log 是它的子集，采两个会重复
  - type: filestream
    id: ddd-demo-info
    enabled: true
    paths:
      - /data/log/log_info.log
    # ★ 多行归并：堆栈行没有时间戳开头，归并到上一条事件
    parsers:
      - multiline:
          type: pattern
          pattern: '^\d{2}-\d{2}-\d{2}\.\d{2}:\d{2}:\d{2}\.\d{3} \['
          negate: true
          match: after
          timeout: 5s
    fields_under_root: true
    fields:
      service: ddd-demo
      env: dev
    # 采集端限速，防止日志洪峰打爆 ES
    prospector.scanner.check_interval: 5s
    close.on_state_change.inactive: 5m

processors:
  # 1) 结构化：自定义 pattern 见 patterns/ddd-log
  - grok:
      patterns_dir: ["/usr/share/filebeat/patterns"]
      pattern: "%{DDD_LOG}"
      overwrite_keys: true
  # 2) 时间戳标准化：ts 是 2 位年 + 点分隔，需显式指定格式
  - date:
      field: ts
      formats: ["yy-MM-dd.HH:mm:ss.SSS"]
      target: "@timestamp"
      timezone: Asia/Shanghai
  # 3) 补齐空字段占位，避免 mapping 里出现 null 导致聚合困难
  - add_fields:
      target: service
      fields:
        name: ddd-demo
        env: dev
  # 4) 丢掉采集器自身噪音
  - drop_event:
      when:
        not:
          equals:
            event.dataset: ddd-demo-info

setup.kibana:
  host: "http://kibana:5601"

setup.ilm.enabled: false          # 我们自己按天建索引，不用默认 rollover 策略
setup.template.name: ddd-demo-logs
setup.template.pattern: "ddd-demo-logs-*"

output.elasticsearch:
  hosts: ["http://elasticsearch:9200"]
  index: "ddd-demo-logs-%{+yyyy.MM.dd}"
  bulk_max_size: 500
  bulk_max_bytes: 10485760

# 本地开发：Kibana 需要重建索引时可打开（会清空该索引的数据）
# setup.ilm.overwrite: true

logging.level: info
logging.to_files: false
```

### 4.4 filebeat/patterns/ddd-log

```
# 自定义时间戳：2 位年 + 点分隔，与 logback 的 %d{yy-MM-dd.HH:mm:ss.SSS} 严格对齐
CUSTOM_TS %{\d{2}-\d{2}-\d{2}\.\d{2}:\d{2}:\d{2}\.\d{3}}

# 整行日志结构（对应改造后的 logback pattern）
#   ts         : 26-11-05.00:00:00.004
#   thread     : scheduling-1
#   level      : INFO
#   logger     : GroupBuyNotifyJob
#   service_id : ddd-demo-app          （MDC 的 ServiceId）
#   trace_id   : 1c8eccb6d6d44de3a2ae213b903c5d0a  （MDC 的 trace-id）
#   message    : 拼团结算-定时回调任务开始
#
# 说明：MDC 已由 TraceIdFilter 补齐（见 5.3 节），ServiceId 与 traceId 已单独建字段。
#      logger 用 NOTSPACE 而非 DATA —— %-22c{0} 是左对齐补空格，DATA 会把补白空格吞进字段值。
DDD_LOG %{CUSTOM_TS:ts}\s+\[%{DATA:thread}\]\s+%{LOGLEVEL:level}\s+%{NOTSPACE:logger}\s*\|%{NOTSPACE:service_id}\|%{NOTSPACE:trace_id}\|\s*%{GREEDYDATA:message}
```

> ⚠️ 这条规则与 **改造后的** logback pattern 严格一一对应。改 pattern 必须同步改这里，否则字段会切错位。

### 4.5 日志目录对齐（必须先确认）

logback 写的是**相对路径** `./data/log/`，落点取决于进程工作目录。当前项目里存在**两份**日志目录：

| 场景 | 宿主机实际路径 | Filebeat 容器应挂载 |
|---|---|---|
| 应用在**容器**里跑（`docker-compose-app.yml`） | `docs/dev-ops/log/` | `./log:/data/log:ro` ✔ 已在上面 compose 中采用 |
| 应用在**本地**跑（`mvn test` / IDE，工作目录=项目根） | `d:\java1\ddd-demo\data\log\` | 需改挂载为 `../../data/log:/data/log:ro` |
| 应用在 IDE 里跑（工作目录=模块目录） | `ddd-demo-app/data/log/` | 需改挂载为 `../../ddd-demo-app/data/log:/data/log:ro` |

**排查命令**（先确定日志到底在哪，再决定挂哪个）：

```bash
# Windows
dir D:\java1\ddd-demo\data\log
dir D:\java1\ddd-demo\ddd-demo-app\data\log
```

> ⚠️ `docker-compose-app.yml` 里 `./log` 是**相对 compose 文件所在目录**（即 `docs/dev-ops/log`），不是相对项目根。首次 `up` 时 Docker 会自动创建该目录（root 属主），需确认写入方有权限。

---

## 5. 必知三个坑

### 5.1 坑一：ERROR 日志会被采集两遍

`log_info.log` 的 root level = info ⇒ **ERROR 同时出现在 info 和 error 两个文件里**。

| 做法 | 结果 |
|---|---|
| 采两个文件 | 同一条 ERROR 在 ES 里 **2 份** ⇒ "今天 ERROR 有多少条"统计翻倍 |
| ✅ 只采 `log_info.log` | 靠 `level` 字段筛选，唯一正确 |

**结论：只配一个 input，指向 `log_info.log`。** `log_error.log` 保留作本地快速 tail 用。

### 5.2 坑二：堆栈是多行的，默认按行采集会炸

真实日志（ERROR）：

```
26-11-05.00:00:00.058 [scheduling-1    ] ERROR GroupBuyNotifyJob      - 拼团结算-定时回调任务失败
org.springframework.jdbc.BadSqlGrammarException:
### Error querying database.  Cause: java.sql.SQLSyntaxErrorException: Unknown column 'notify_m_q' in 'field list'
    at org.springframework.jdbc.support.SQLErrorCodeSQLExceptionTranslator.doTranslate(...)
```

第 2 行起是异常堆栈，**不匹配日志行首格式**。若不做 multiline 配置，Filebeat 会把每一行堆栈都当成独立事件 → `level`/`logger` 字段全空 → ES 里一堆垃圾文档、聚合彻底失真。

**必须配 `parsers.multiline`**，规则见 4.3：

```yaml
pattern: '^\d{2}-\d{2}-\d{2}\.\d{2}:\d{2}:\d{2}\.\d{3} \['
negate: true
match: after
```

含义：**不匹配**该正则的行 ⇒ 属于上一条事件的续行（`match: after`）。

### 5.3 坑三：traceId 检索是失效的（最大的能力缺口）

`%X{trace-id}` 没有任何 MDC 写入方 ⇒ 恒为空。

后果：
- ES 里 `traceId: xxx` 查不到任何东西
- **跨实例串联一次请求的日志**做不到（这是 ELK 最有价值的能力）
- 一次请求在 3 台机器上产生的日志无法归集

#### 已修复（2026-11-28 落地并验证）

三处代码改动，全部已提交：

1. **`ddd-demo-app/src/main/java/org/example/filter/TraceIdFilter.java`**（新增）
   - `OncePerRequestFilter`，`@Order(HIGHEST_PRECEDENCE + 10)`
   - 优先复用上游透传的 `X-Trace-Id` 请求头（长度 > 64 视为非法，丢弃重建），否则生成 32 位无横线 UUID
   - `MDC.put("trace-id", id)` + `MDC.put("ServiceId", serviceId)`（ServiceId 取 `spring.application.name`）
   - 响应头回写 `X-Trace-Id`，便于前端/调用方反馈时直接定位
   - **`finally` 里 `MDC.remove`** —— Tomcat 线程池会复用线程，不清理会串号（这是最常见的踩坑点）
   - 放在 **app 模块**而不是 trigger：MCP 端点虽然不是 `@RestController`，但它同样是 Servlet 请求（由 `RouterFunctionMapping` 分发），放这里一次覆盖 HTTP + MCP 两个入口

2. **`ddd-demo-app/src/main/resources/logback-spring.xml`**（改造）
   - 三处 appender（CONSOLE / INFO_FILE / ERROR_FILE）的 pattern 同步改为带明确分隔符：
     ```
     %d{yy-MM-dd.HH:mm:ss.SSS} [%-16t] %-5p %-22c{0}|%X{ServiceId:-none}|%X{trace-id:-none}| %m%n
     ```
   - 用 `|` 分隔，且 MDC 用 `:-none` 兜底默认值（logback 1.5.34 的 `MDCConverter` 支持 `key:-default` 语法，已用 javap 核实 `OptionHelper.extractDefaultReplacement` 的分隔符就是 `:-`）
   - 不加默认值的话，定时任务线程（无 MDC）会打出 `||`，grok 规则里的 `NOTSPACE` 会匹配失败
   - **为什么必须加分隔符**：原来 `%X{ServiceId}` 与 `%X{trace-id}` 前后没有任何分隔，一旦有值就会和 logger 名、message 粘连，grok 根本切不出来

3. **`docs/dev-ops/filebeat/patterns/ddd-log`**（同步更新）
   ```
   CUSTOM_TS %{\d{2}-\d{2}-\d{2}\.\d{2}:\d{2}:\d{2}\.\d{3}}
   DDD_LOG %{CUSTOM_TS:ts}\s+\[%{DATA:thread}\]\s+%{LOGLEVEL:level}\s+%{NOTSPACE:logger}\s*\|%{NOTSPACE:service_id}\|%{NOTSPACE:trace_id}\|\s*%{GREEDYDATA:message}
   ```
   - 字段名改为下划线风格（`service_id` / `trace_id`），与 ES mapping 契约对齐
   - 用 `NOTSPACE` 而不是 `DATA`：`%-22c{0}` 是左对齐补空格，logger 名后带空格，`DATA` 会把补白空格一起吞进字段值

#### 验证结果（已实测）

```
26-11-28.14:23:00.184 [http-nio-8091-exec-4] ERROR GlobalExceptionHandler|ddd-demo-app|my-trace-id-12345| 系统异常
26-11-28.14:22:31.243 [http-nio-8091-exec-5] INFO  McpTraceFilter        |ddd-demo-app|1c8eccb6d6d44de3a2ae213b903c5d0a| MCP request done, method=POST, uri=/mcp, status=200, cost=22ms, sessionId=54c7abb8-...
26-11-28.14:23:00.347 [scheduling-1    ] INFO  GroupBuyNotifyJob     |none|none| 拼团结算-定时回调任务开始
```

- HTTP 请求：响应头返回 `X-Trace-Id`，日志里能按这个 ID 精确检索
- 上游透传：带 `X-Trace-Id: my-trace-id-12345` 请求 ⇒ 响应头与日志里都是同一个值（跨服务串联的基础）
- MCP 请求：`/mcp` 的日志同样带 traceId，AI 调用链和业务链能在 ELK 里合并检索
- 定时任务等非 HTTP 线程：`none|none|`，grok 仍能正常切分（这就是 `:-none` 默认值的作用）

#### 由此解锁的 Kibana 查询

```
trace_id: "1c8eccb6d6d44de3a2ae213b903c5d0a"     # 串联一次请求的全部日志
service_id: "ddd-demo-app"                          # 多服务部署时按服务筛
```

### 5.4 补充：索引与 mapping 契约

ES 是 schema-less：第一条文档进来时**自动推断 mapping**。字段类型一旦定错，后续冲突会报 `mapper_parsing_exception`，且**改 mapping 需要 reindex**。

| 字段 | 建议类型 | 理由 |
|---|---|---|
| `message` | `text`（默认）+ `keyword` 子字段 | 支持全文检索 + 精确匹配 |
| `level` | `keyword` | 要做聚合统计，**不能用 text** |
| `logger` | `keyword` | 同上 |
| `thread` | `keyword` | 同上 |
| `service` / `env` | `keyword` | 同上 |
| `trace_id` | `keyword` | 精确匹配用（MDC 已补齐，可直接启用） |
| `service_id` | `keyword` | 同上 |
| `@timestamp` | `date` | 时间范围查询 / 排序 |

一期可以让 ES 自动推断，但**上线前必须用 `_mapping` 核对 level/logger 是否被推成了 text**（text 不能直接聚合，必须建 keyword 子字段）。

---

## 6. Kibana 使用

### 6.1 建 Data View

1. 打开 `http://localhost:5601`
2. **Stack Management → Data Views → Create data view**
3. Name: `ddd-demo-logs`；Index pattern: `ddd-demo-logs-*`
4. **Time field**: `@timestamp`（必须选，否则时间筛选不可用）

### 6.2 常用查询（Discover 的 KQL）

| 需求 | 查询语句 |
|---|---|
| 所有 ERROR | `level: "ERROR"` |
| 某类日志 | `logger: "GroupBuyNotifyJob"` |
| 按关键字搜消息 | `message: "拼团结算"` |
| 排除噪音 | `NOT logger: "GroupBuyNotifyJob"` |
| 时间过滤 | 用右上角时间选择器（配好 `@timestamp` 后可用） |
| traceId 串联 | `trace_id: "a1b2c3"` |

### 6.3 看板（Dashboard）建议

| 图表 | 类型 | 配置 |
|---|---|---|
| 日志量趋势 | Line | Y: Count of `message`（或 `event`），X: `@timestamp` 按天 |
| 各级别占比 | Pie | Slice by `level` |
| TOP 报错类 | Horizontal bar | Y: `logger`，Metric: Count |
| 错误突增告警 | Lens + Threshold rule | `level=ERROR` 数量 > N 触发 |

### 6.4 数据生命周期

对齐 logback 的保留期：**15 天**（与 `maxHistory 15` 一致）。

两种做法：
- **简单**：在 Kibana 用 **ILM Policy** 给 `ddd-demo-logs-*` 配 "删除 15 天前的索引"
- **手工**：`DELETE /ddd-demo-logs-2026.11.10`（秒级，比 `delete by query` 快几个数量级）

一期建议先用 ILM 界面点选配置；二期再进 `ilm/policy` API 声明式管理。

---

## 7. 实施步骤（照做即可，无需先懂原理）

| 步骤 | 动作 | 验收标准 |
|---|---|---|
| 0 | 确认日志目录（4.5 节命令） | 找到 `log_info.log` 的真实宿主机路径 |
| 1 | 启动 ES：`docker-compose -f docker-compose-observability.yml up -d elasticsearch` | `curl localhost:9200` 返回集群信息 |
| 2 | 装 Kibana 并建 Data View（6.1） | Discover 页面能打开（此时还没数据） |
| 3 | 起 Filebeat，看日志：`docker logs -f filebeat` | 无报错；ES 里 `curl "localhost:9200/ddd-demo-logs-*/_count"` 数字在涨 |
| 4 | 核对字段：`_search` 看一条 doc | `level`/`logger`/`thread`/`message` 都有值且不为空 |
| 5 | 检查多行归并 | 搜 `message: "BadSqlGrammarException"` ⇒ 堆栈与首行在**同一条** doc 里 |
| 6 | 检查 mapping | `GET ddd-demo-logs-*/_mapping` ⇒ `level`/`logger` 是 keyword（否则补 template） |
| 7 | 建看板 + ILM 15 天 | 图表出数；ILM 生效 |

---

## 8. 风险与注意事项

| 风险 | 等级 | 应对 |
|---|---|---|
| 日志洪峰打爆 ES | 高 | filebeat 侧限速（`bulk_max_size` 500 / `bulk_max_bytes` 10MB）+ ES 侧 `thread_pool.write.queue_size` 调优；必要时在采集端丢弃 DEBUG |
| ES 磁盘写满 | 高 | 挂 volume + ILM 15 天 + 监控 `/_cat/indices?v&h=index,store.size` |
| 许可合规 | 中 | 8.x 起默认 SSPL/ELv2/AGPLv3 三选一；对外分发或 SaaS 场景须法务确认（7.17.x 是最后 Apache 2.0 版） |
| 版本错配 | 中 | ES/Kibana/Filebeat 锁同版本；升级走"先 Kibana 后 ES"或直接滚动重建 |
| 安全 | 中 | 本地关闭 `xpack.security` 仅为省事；生产必须开 TLS + 账号密码 + Kibana 登录 |
| 多行归并配置错 | 中 | 见 5.2；上线前用真实 ERROR 日志验证 |
| traceId 能力缺失 | ~~中~~ **已解决** | 见 5.3；`TraceIdFilter` + 带分隔符的 logback pattern + 更新后的 grok 规则均已落地并验证 |
| 归档文件未入库 | 低 | `log-info-*.log` 归档不会被采集（只监控活动文件）；需要历史回溯时用 `filebeat` 的 `open`/`close` 手工导入或直接改 paths 监控归档目录（注意去重） |

---

## 9. 二期引入 Logstash 的判断条件

**只有出现下列需求才引 Logstash**，否则保持 Filebeat：

- 需要接**多来源**（Nginx access log、MySQL slow log、K8s 事件）且统一 enrich
- 需要**字段关联**（日志 join 用户表、IP 归属地）
- 需要**多输出**（同时打到 ES + Kafka / S3 / 冷备）
- 需要**统一脱敏**（手机号、身份证、银行卡）

到那一步就是真正的 ELKB → ELK 升级决策，而不是白学。

---

## 10. 面试话术模板

**Q：日志采集怎么做的？**

> 用的是 Elastic Stack 的 Filebeat 采集 + Elasticsearch 存储 + Kibana 可视化。日志由 Logback 按固定 pattern 输出到本地文件，Filebeat 以 filestream 方式收割，按行切分并记录 offset 保证不重不漏，落地前用 multiline 规则把异常堆栈归并回主事件，再用自定义 grok pattern 把时间、线程、级别、logger、消息、traceId、serviceId 拆成结构化字段。

**Q：为什么不用 Logstash？**

> 因为我们的日志是固定格式的单行文本，而且已经按级别分好文件，解析只需要一条 grok 规则，Logstash 强大的 filter 链和多输出能力用不到。Filebeat 是 Go 单二进制，常驻内存一百多兆，而 Logstash 是 JVM 应用要一两个 G 堆，还多一个故障点。组件少、内存省、故障面小。

**Q：踩过什么坑？**

> 三个：一是 ERROR 日志同时落在 info 和 error 两个文件里，两个都采会重复，统计翻倍——所以只采 info 文件；二是异常堆栈是多行的，不配 multiline 会被当成独立事件，聚合直接失真；三是我们的日志 pattern 里预留了 traceId 字段但没有任何 MDC 写入，导致按 traceId 检索完全失效，跨实例串联日志做不到。
>
> 第三个坑我们已经补完了，加了一个 Servlet Filter 生成或透传 traceId 写进 MDC，同时给 pattern 里的 ServiceId 和 traceId 加了竖线分隔符和 `:-none` 默认值。分隔符是必须的——原来的 pattern 里两个 MDC 字段之间没有分隔，一旦有值会和 logger 名粘连，grok 就切不开；`:-none` 默认值是为了非 HTTP 线程（定时任务、MQ 消费线程）也能打出合法行，不会在 ES 里产生一堆解析失败的脏数据。

**Q：traceId 是怎么生成和串联的？**

> 入口处统一生成：HTTP 请求优先取上游透传的 `X-Trace-Id` 头，没有就生成一个 32 位无横线 UUID，同时写回响应头，方便调用方反馈问题时直接给 ID。写 MDC 的 Filter 放在 app 模块而不是 trigger 模块，这样 HTTP 入口和 MCP 入口一次覆盖——MCP 端点虽然不是普通 Controller，但同样是 Servlet 请求，Filter 一样生效。

**Q：Elastic 现在的版本趋势？**

> Beats 官方文档已经写明大多数场景被 Elastic Agent 取代，8.x 起主推 Elastic Agent 配合 Kibana 里的 Fleet 做集中管控。我们一期用了 Filebeat，因为它更轻、认知度更高；架构演进上是清楚的，二期如果要接多来源或做集中管控，再上 Agent。

**Q：日志保留多久？怎么清理？**

> 应用侧 Logback 保留 15 天、10GB 上限；ES 侧按天建索引，用 ILM 策略 15 天后自动删索引。之所以按天建索引，是因为删索引是秒级的，比 delete by query 快几个数量级，查询时还能自动带时间范围。

**Q：这块和 AI/MCP 能力怎么联动？**

> MCP 接入的时候我们发现了一个强关联点：AI 调用链比 HTTP 长得多——客户端、协议层、工具方法、领域责任树、Redis、MySQL 全在里面，出问题必须能一键捞出整条链。所以 traceId 改造既是 ELK 的前置，也是 MCP 的前置，我把它当成两个需求的共同前置项一次做完。工具方法内部也接了 Sentinel 编程式限流，避免模型并发把 DB 打穿。

---

## 11. 参考

- Elastic 官方：Ingesting time series data（Beats 与 Elastic Agent 关系）
- Elastic 官方：Plaintext application logs（Filebeat / Elastic Agent 两种采集方式对比）
- Elastic 官方：Logstash breaking changes（9.0 移除 Logstash modules 框架）
- Elastic 软件许可 FAQ（7.11 SSPL/ELv2、2024-09 增加 AGPLv3、7.17.x 末版 Apache 2.0）
- MCP / Spring AI 相关见 `.trae/documents/ai-mcp-design.md`
