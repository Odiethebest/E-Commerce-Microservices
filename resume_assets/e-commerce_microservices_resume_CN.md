# E-Commerce Microservices — 契约优先(contract-first)的电商微服务系统,集成 RabbitMQ 异步订单管道与可选的 quorum 复制 KV 存储

> 项目类型判断:**A 类(后端 / 全栈系统)**。判断依据:仓库根目录由 `pom.xml`(Spring Boot 3.3.5 多模块聚合)统一组织,`services/` 下 5 个独立 Java 服务、`api/openapi.yaml` 契约、`deploy/docker-compose*.yml` 容器编排、`infra/terraform/` AWS 资源(EC2 + ALB + Security Groups)、`.github/workflows/ci.yml` 流水线。代码中**完全没有** LLM / agent loop / tool calling / RAG / 向量库相关内容,因此不属于 B 类。

---

## 项目描述

一个面向电商核心场景的 Java 微服务系统:用 **Spring Boot 3.3.5 + Java 17** 实现 5 个服务,通过 **OpenAPI 3.0.3 契约 + 代码生成 SDK** 解耦上下游,核心交易链路由 **RabbitMQ** 把下单写路径异步化到仓储消费者。仓库内还附带一个独立的、支持 **leader-follower 与 leaderless 两种模式、可配置 W/R quorum** 的内存 KV 节点(`kv-node`),可作为购物车快照后端通过 `APP_KV_ENABLED` 灰度接入;CI 在 GitHub Actions 中并行执行 Maven 构建、单元测试、Java/Shell/Terraform lint、`docker compose config` 校验、shell 驱动的 smoke / integration 测试,以及 **OpenAPI 后向兼容 + 生成 SDK 漂移检查**。

## 个人贡献边界(原始课程作业 + 后续重构)

> 本仓库的代码**前身**是 CS6650 课程作业 A3(电商微服务)+ A4(KV 存储),团队 4 人各负责一个 Module。**当前仓库**是我课后做的合并、简化、契约化与重构。把课程贡献与重构贡献分开写,简历表述才不会失真。源数据来自 `~/Documents/Projects/CS6650/cs6650-assignments/assigement3/PROJECT_SUMMARY.md`、`assignment4/team-plan.md` 与 `assignment4/report.md`。

- **A3 团队(电商微服务,4 人)**:
  - Yunhong Huang(Module 1):`shopping-cart-service` + RabbitMQ publisher confirms
  - Qingyu Cheng(Module 2):`warehouse-consumer` 多线程消费(`basicQos(1)` + manual ack)
  - Runxin Shao(Module 3):`credit-card-authorizer`(90% 通过率)+ `bad-product-service`(50% 错误注入 + 恒 200 健康检查)
  - **Ziqi Yang(我,Module 4)**:Terraform(VPC + 公网子网 + Security Groups + **ECS Fargate** 服务 + **RabbitMQ NLB** + ALB **基于路径的 listener rule** + **ATW(Automatic Target Weights)** 权重)+ Docker Compose 本地编排 + 部署 / 报告
- **A4 团队(5 节点 quorum-replicated KV,同 4 人)**:
  - Yunhong:load tester 客户端、CSV 输出、stale-read 检测
  - Qingyu:KV node 核心、Leader-Follower 写/读、internal endpoint
  - Runxin:Leaderless coordinator + 单测
  - **Ziqi(我)**:基础设施 / 部署 / 报告 / 最终集成硬化 —— Terraform(5 × `t3.micro` KV 节点 + 1 × `t3.micro` load tester + ALB)、`deploy-aws.sh` / `run-aws-experiments.sh` 部署脚本、Security Group 与 Target Group 收敛、`KvStore.putWithVersion` **版本守卫**(防乱序覆盖)、**quorum 失败时的 503**、**follower 拒写**、load tester 路由(写打 leader,读 round-robin 5 节点)、为两种架构各拆一份 Compose 文件、跑通 **600 s × 32 线程 × 16 个配置组合(≈ 210 万请求)** 的完整 AWS 实验矩阵并写报告
- **A2 / A1**:与 Runxin 结对完成(load testing 客户端 + OpenAPI 生成 SDK / Echo Service)
- **当前仓库(我个人后续重构,solo)**:
  - 把 A3 + A4 两份独立工程合并到一个根 Maven 多模块工程,统一到 Spring Boot 3.3.5 / Java 17
  - 把 A3 原本的 **ECS Fargate + RabbitMQ NLB + 多 ALB listener rule** 简化为 docker-compose 主导的本地运行 + A4 的 **EC2 + ALB 单 stack**(IaC 行数显著缩减,但少了 Fargate 的演示价值 —— 见 ⚠️ 区块)
  - 引入「**OpenAPI 单一事实源 + CI 重新生成 SDK + `git diff --exit-code` 漂移门禁**」+ OpenAPI 后向兼容脚本(原作业里没有)
  - 落地失败模式契约(`failure-modes.md`)与服务约定(`service-conventions.md`)统一 error response schema
  - 写 shell 驱动的 integration 测试,显式覆盖 KV 不可达降级路径
  - 把 A3 的 good-product / bad-product 双服务收敛成一个,通过 `PRODUCT_SERVICE_ERROR_RATE` 参数化错误率(`design-rationale-a2-a3-a4.md` 里有显式背书)

## 架构图

```mermaid
flowchart TD
    Client[Client / Load Tester]
    LT[clients/load-tester<br/>HttpURLConnection threads]

    subgraph Core["Core Services (Spring Boot 3.3.5)"]
        SC[shopping-cart-service :8081<br/>ConcurrentHashMap cartStore<br/>idempotent checkout]
        CCA[credit-card-authorizer :8082<br/>configurable approval-rate]
        PROD[bad-product-service :8080<br/>PRODUCT_SERVICE_ERROR_RATE]
        WH[warehouse-consumer<br/>plain Java amqp-client 5.20<br/>10 worker threads]
    end

    subgraph MQ["Async Order Pipeline"]
        RMQ[(RabbitMQ 3.13<br/>warehouse_queue<br/>basicQos 1, manual ack)]
    end

    subgraph KV["Optional KV Cluster (services/kv-node)"]
        N1[node1 :8080]
        N2[node2 :8081]
        N3[node3 :8082]
        N4[node4 :8083]
        N5[node5 :8084]
    end

    subgraph Contract["Contract Layer"]
        OAS[api/openapi.yaml<br/>OpenAPI 3.0.3]
        SDK[clients/generated-client<br/>Jackson Java SDK]
    end

    subgraph Infra["AWS Infra (infra/terraform)"]
        EC2[5x EC2 KV nodes + load-tester EC2]
        ALB[Application Load Balancer<br/>HTTP :80 -> :8080]
        SG[Security Groups<br/>kv_nodes / load_tester / alb]
    end

    Client --> SC
    LT --> ALB
    LT --> N1
    OAS --> SDK
    SDK --> SC
    SC -->|HTTP retry x3<br/>exp backoff 100-500ms| CCA
    SC -->|optional snapshot<br/>RestTemplate retry| N1
    SC -->|publish on checkout<br/>5s ack timeout| RMQ
    RMQ -->|consume| WH
    N1 <-->|PUT /kv/internal<br/>leader -> followers| N2
    N1 <-->|leaderless peer mesh| N3
    N1 <-->|leaderless peer mesh| N4
    N1 <-->|leaderless peer mesh| N5
    ALB --> N1
    ALB --> N2
    ALB --> N3
    ALB --> N4
    ALB --> N5
    SG -.-> EC2
    EC2 -.-> N1
```

## Domain Knowledge(业务领域 + 数据/请求生命周期)

- **业务领域**:电商购物车 + 信用卡授权 + 仓储下游处理。产品域用 `bad-product-service` 注入可配置错误率(`PRODUCT_SERVICE_ERROR_RATE`,默认 0.5)来模拟下游不稳定,健康检查端点恒为 200,用于验证 ALB / 客户端在「health 探针 OK 但业务接口 503」组合下的行为。
- **核心请求生命周期(checkout)**:
  1. `POST /shopping-cart` 创建购物车 → 内存 `ConcurrentHashMap` 持久化 `cartId`
  2. `POST /shopping-carts/{cartId}/addItem` 追加条目
  3. `POST /shopping-carts/{cartId}/checkout`:
     a. 通过 OpenAPI 生成 SDK 调用 `credit-card-authorizer`,最多 3 次重试 + 100–500 ms 指数退避,返回 `APPROVED / DECLINED / INVALID_FORMAT`
     b. 授权通过后向 RabbitMQ `warehouse_queue` 发布订单消息,阻塞等待 publisher confirm,5s ack 超时 → 503
     c. `completedCheckouts` map + 按 `cartId` 同步锁保证 checkout 幂等
  4. `warehouse-consumer`(独立进程,纯 Java + `amqp-client` 5.20.0)10 个 worker 线程消费,`basicQos(1)` + manual ack-before-stats 顺序,聚合 `OrderStats`(`ConcurrentHashMap` + `AtomicInteger`),JVM shutdown hook 打印汇总
- **可选 KV 快照路径**:当 `APP_KV_ENABLED=true`,`shopping-cart-service` 通过 `KvCartSnapshotStore`(RestTemplate + 50–250 ms 指数退避重试)把购物车快照写入 KV 集群,失败降级为只走内存,集成测试 `tests/integration/run-compose-integration.sh` 显式覆盖了 KV 不可达时仍能完成下单的场景

## 项目架构

### a. 整体架构

- **风格**:5 个独立可部署单元 + 1 个内存 KV 服务(可选) + 异步消息中间件
- **后端栈**:Java 17 + Spring Boot 3.3.5(`shopping-cart-service` / `credit-card-authorizer` / `bad-product-service` / `kv-node`);`warehouse-consumer` **不依赖 Spring**,纯 Java + `com.rabbitmq:amqp-client:5.20.0`(主类 `WarehouseConsumer.java` + `WorkerThread.java`)
- **前端栈**:无前端;客户端面是 `clients/load-tester`(Java + `HttpURLConnection`,自带 CSV 指标导出 `results_wr{writeRatio}_{threads}.csv`)
- **持久层**:全部为**进程内内存**(`ConcurrentHashMap`),没有关系型 DB。`kv-node` 内部用 `KvStore`(`ConcurrentHashMap<String, KVEntry>`),每个 key 携带一个单调递增整数 `version`
- **契约**:`api/openapi.yaml`(OpenAPI 3.0.3)作为单一事实源 → `clients/generated-client` 用 Jackson 生成 Java SDK,被 `shopping-cart-service` 用于调用 `credit-card-authorizer`

### b. 服务间通信

- **同步 HTTP**:`shopping-cart-service → credit-card-authorizer`,走 OpenAPI 生成 SDK 而非裸 RestTemplate(`CreditCardAuthorizerClient.java`),包装了 3 次重试 + 指数退避(100–500 ms)
- **同步 HTTP(可选)**:`shopping-cart-service → kv-node`,`KvCartSnapshotStore` 用 `RestTemplate` + 50–250 ms 指数退避
- **异步消息**:`shopping-cart-service` 在 checkout 成功后向 RabbitMQ `warehouse_queue` 发布;`warehouse-consumer` 多线程消费。生产者侧使用 publisher confirms,5s ack timeout 抛出 503
- **KV 节点内部协议**:
  - `PUT /kv` / `GET /kv` 是客户端入口,由 `KVController` 路由到 `LeaderFollowerService` 或 `LeaderlessService`
  - `PUT /kv/internal` / `GET /kv/internal` 是节点间复制专用通道
  - `GET /local_read?key=...` 旁路 quorum,直接读本地(也用作 ALB target group 健康检查路径)

### c. 数据访问层

- 无 ORM、无连接池(没有外部 DB)
- 所有 KV 读写都通过 `KvStore`(`ConcurrentHashMap`)+ 每 key 携带 `version`(单调递增整数)
- `version` 在 leaderless 模式下用作冲突排序依据(读时取最高 version)

### d. 安全(认证授权)

- **应用层鉴权(Spring Security)**:4 个 Spring Boot 服务(shopping-cart / credit-card-authorizer / bad-product-service / kv-node)各自的 `security/` 子包里都有一份 `SecurityConfig`(基于 `SecurityFilterChain`)+ `ApiKeyOrJwtAuthenticationFilter`(继承 `OncePerRequestFilter`),按 `api/openapi.yaml` 声明的 `securitySchemes` 实现:
  - **`X-API-Key` header**:对比配置 `app.auth.api-key`(env `APP_AUTH_API_KEY`)
  - **`Authorization: Bearer <jwt>`**:用 `jjwt 0.12.6` 校验 HS256 签名,密钥从 `app.auth.jwt-secret`(env `APP_AUTH_JWT_SECRET`)读,通过则把 `subject` claim 作为 principal 注入 `SecurityContextHolder`
  - 二者**任一通过即放行**,匹配 OpenAPI `security: - ApiKeyAuth: [] - BearerAuth: []` 的 OR 语义
  - **`app.auth.enabled` 灰度开关默认 `false`**(`SecurityConfig` 在关闭时直接 `permitAll`),保证既有 docker-compose / CI / 集成测试 0 改动可跑;开启后 `/health` 永远放行,`kv-node` 额外把 `/local_read`(ALB 健康探针)和 `/kv/internal/**`(节点间走 Security Group 隔离)放行
  - 测试:`ApiKeyOrJwtAuthenticationFilterTest`(5 个用例:合法 API Key / 合法 JWT / 无凭证 / 错 API Key / 用不同 secret 签名的 JWT 被拒)
- **传输层**:RabbitMQ 用默认 `guest/guest`(本地 compose),credit-card-authorizer 日志只打印 last-4 卡号脱敏
- **网络层**:Terraform 用 3 个 Security Group(`kv_nodes_sg` / `load_tester_sg` / `alb_sg`)做端口隔离;SSH/HTTP 入站 CIDR 由 `allowed_cidr_block` 变量控制

### e. 事务 / 一致性

- **幂等**:checkout 维护 `completedCheckouts` map + `synchronized(cartId.intern())` 级别的同步锁,重复 checkout 同一 `cartId` 返回相同结果
- **消息可靠性**:发布侧 publisher confirms + 5s ack timeout → 503;消费侧 `basicQos(1)` + 手动 ack-after-process,先 ack 再更新内存统计(`WorkerThread.java` 与教授的 `RecvMT.java` 参考实现保持一致)
- **分布式一致性(kv-node)**:
  - **Leader-Follower 模式**(默认,`PEER_URLS` 为空):写只走 leader,leader 串行级联到 follower,每节点 200 ms 写延迟 × W(默认 W=5);读时 leader 自身延迟 50 ms,然后查 R-1 个 follower 返回最高 version;follower 直接拒绝客户端写
  - **Leaderless 模式**(`PEER_URLS` 配置后启用):每个节点都是 coordinator,默认 W=N=5、R=1,写时本地 50 ms 后串行向 4 个 peer `PUT /kv/internal`,**全部 ack 才返回**;读为本地读(50 ms 延迟)
  - 配置层用 `ClusterProperties.java` + `@ConfigurationProperties`,支持 YAML list 与逗号分隔环境变量两种 relaxed binding

### f. 可观测性

- **日志**:Spring Boot 默认 logback,credit-card-authorizer 在 error 响应里附带 `traceId`,`bad-product-service` 错误注入时也带 `traceId`(`docs/runbooks/service-conventions.md` 规定了统一的 error response schema:`code / message / details / traceId / timestamp`)
- **健康检查**:每个服务都有 `/health`(规范 `{ status: "UP", service: "...", timestamp: "..." }`);`bad-product-service` 的 `/health` 故意恒为 200 用于测试 ALB 探针策略
- **监控**:仓库内未集成 Prometheus / Grafana / OpenTelemetry(没有 `actuator/prometheus` 依赖,也没有 OTel SDK 引用)
- **链路**:无分布式 trace(没有 Sleuth / OTel 接入),`traceId` 只是单服务内部的错误关联字段

### g. 部署

- **本地**:`deploy/docker-compose.yml` 拉起 RabbitMQ 3.13(`rabbitmq:3.13-management-alpine`)+ 4 个核心服务,带 healthcheck(RabbitMQ 用 `rabbitmq-diagnostics ping`)+ `depends_on: condition: service_healthy` 串联启动顺序;命名卷 `rabbitmq-data` 做消息持久化
- **KV 模式**:`docker-compose.kv.yml` 起 5 个 KV 节点,通过 overlay 文件 `docker-compose.leader-follower.yml` 或 `docker-compose.leaderless.yml` 切换拓扑
- **云上**:`infra/terraform` 提供 1 套有效 stack,资源类型包括:5 × `aws_instance`(KV 节点,默认 `t3.micro`)+ 1 × load-tester EC2、1 × `aws_lb`(application)+ `aws_lb_target_group` 健康检查 path `/local_read?key=healthcheck` + `aws_lb_listener`(80→target group)、3 × Security Group + 6 条 ingress rule,输出 `leader_url` / `leaderless_alb_url` / `kv_node_public_ips` 等
- **CI/CD**:`.github/workflows/ci.yml` 单 job `verify`(ubuntu-latest + Temurin Java 17 + Maven cache),依次执行:Maven 构建 → 单测 → Java/Shell/Terraform lint → 3 套 compose config 校验 → smoke (`tests/smoke/run-compose-modes.sh`) → integration (`tests/integration/run-compose-integration.sh`) → `terraform init -backend=false` + `validate` → OpenAPI lint + **后向兼容检查** + **SDK 漂移检查**(`generate-sdk.sh` + `git diff --exit-code`)
- **域名**:仓库内未配置(没有 Route53 或 ACM 资源);Terraform 输出 ALB DNS 名

### h. 其他工程亮点

- **契约优先 + SDK 漂移门禁**:OpenAPI 是单一事实源,CI 中重新生成 SDK 并用 `git diff --exit-code` 检测漂移,后向兼容用 `check-openapi-backward-compat.sh` 单独把关
- **错误注入用配置而非代码分支**:`bad-product-service` 通过 `PRODUCT_SERVICE_ERROR_RATE` 控制错误率,而不是维护 good/bad 两份服务,这一选择在 `docs/runbooks/design-rationale-a2-a3-a4.md` 里有显式背书
- **失败模式契约化**:`docs/runbooks/failure-modes.md` 给出 checkout 流程下每一步的确定性错误码映射(404 / 409 / 503 …),`docs/runbooks/service-conventions.md` 规定统一 error schema
- **Shell 驱动的集成测试**:`tests/integration/run-compose-integration.sh` 不仅跑 happy path(create cart → addItem → checkout → 队列消费),还显式覆盖 KV 不可达降级场景(`APP_KV_ENABLED=true` + 不可达 endpoint `127.0.0.1:65535`,通过抓 "Failed to persist cart" 日志判定降级生效);通过 RabbitMQ Management API(`:15672/api/queues/%2F/warehouse_queue`)做队列状态断言
- **多模式 KV 用同一镜像 + 环境变量切换**:同一个 `cs6650/kv-node:latest` 镜像通过 `ROLE` / `FOLLOWER_URLS` / `PEER_URLS` 环境变量切换 leader-follower 与 leaderless 拓扑,配置层用 `@ConfigurationProperties` 同时支持 YAML 列表与逗号分隔字符串

## 简历可用 bullet 草稿

> 写法建议:第 1、2、5 条以「团队项目里我的 Module 4 + 集成硬化」为口径(动词用 Led / Owned / Designed and integrated);第 3、4 条以「solo 重构」为口径(动词用 Refactored / Consolidated / Introduced)。

1. 作为团队 4 人项目 **Module 4 负责人**,用 **Terraform** 把电商微服务栈部署到 **AWS ECS Fargate** —— VPC + 公网子网 + Security Groups + Fargate services + **RabbitMQ NLB(5672 / 15672)** + ALB **基于路径的 listener rule**(`/product*` / `/shopping-carts*` / `/credit-card*`),并对 product target group 启用 **ATW(Automatic Target Weights)+ anomaly mitigation** 用于隔离 50% 错误注入的「bad product」实例;搭配 Docker Compose 提供本地一键运行(2 good + 1 bad product 多实例拓扑)。
2. 作为团队 KV 项目的 **基础设施 / 集成 / 部署负责人**,用 Terraform 在 AWS 部署 **6 实例拓扑**(5 × `t3.micro` KV 节点 + 1 × `t3.micro` load tester + Application Load Balancer),并在其上跑通 **16 种 quorum 配置 × 600 s × 32 并发线程 ≈ 210 万请求** 的完整实验矩阵,定量验证 quorum 一致性 / 延迟 / 吞吐三角:**W=5/R=1** 吞吐 35–529 req/s、p50 写延迟 1006 ms / 读 51 ms、stale read ≈ 0;**W=1/R=5** 写延迟降到 201 ms 但 90% 写比例下 stale read 升至 **5.4%**;**W=3/R=3** 落在中间。集成层我贡献了 `KvStore.putWithVersion` **版本守卫**、quorum 失败 503、follower 拒写、load tester 写→leader / 读→5 节点 round-robin 路由。
3. 课后将两份团队课程作业(A3 电商微服务 + A4 KV 存储)solo **重构合并**到一个 **Spring Boot 3.3.5 / Java 17 多模块 Maven 工程**:统一构建入口、引入 **OpenAPI 3.0.3 单一事实源 + CI SDK 漂移门禁**(GitHub Actions 中 `generate-sdk.sh` + `git diff --exit-code`)+ **后向兼容检查脚本**,把 API 破坏性变更前置到 PR 阶段拦截;同时落地统一的 `error response schema`(`code / message / details / traceId / timestamp`)与 `failure-modes` 契约文档。
4. 重构同期消除「good-product / bad-product 双服务」副本,改为同一份服务用 `PRODUCT_SERVICE_ERROR_RATE` 环境变量参数化错误率(`design-rationale.md` 里写清楚理由);写 shell 驱动的集成测试(`tests/integration/run-compose-integration.sh`)显式覆盖 **KV 后端不可达降级路径**(指向 `127.0.0.1:65535`,用 RabbitMQ Management API + 日志模式做断言),保证可选 KV 接入不会影响主交易链路。
5. 设计 checkout 异步管道并做集成硬化:`shopping-cart-service` 用 **publisher confirms + 5s ack 超时 + 503 降级**向 RabbitMQ 投递订单,`warehouse-consumer` 以 **10 worker 线程 + `basicQos(1)` + manual ack-before-stats** 消费;并用 `completedCheckouts` map + 按 `cartId` 同步锁实现 **checkout 端点幂等**(注:`shopping-cart` 与 `warehouse-consumer` 的核心代码由队友实现,异步可靠性 contract、错误码映射与 KV 降级路径由我在 Module 4 整合阶段补齐)。
6. 把 OpenAPI 声明的鉴权方案**落地到代码**:基于 **Spring Security `SecurityFilterChain`** + 自定义 `OncePerRequestFilter`,在 4 个 Spring Boot 服务上接入「**`X-API-Key` 或 HS256 JWT Bearer**(OR 语义)」鉴权,JWT 用 `jjwt 0.12.6` 校验签名并把 `subject` claim 作为 principal 注入 `SecurityContextHolder`;通过 `app.auth.enabled` 灰度开关默认关闭以保证既有 docker-compose / CI / 集成测试 0 改动,5 个 filter 用例覆盖合法/缺失/篡改三类路径,**`mvn test` 全部通过**(60+ 测试,含原有 KV 一致性测试)。

## ⚠️ 需我本人确认 / 补充的点

> 已落地的项目(原 ⚠️#5 OpenAPI 鉴权)已在本轮接入 Spring Security + jjwt,详见 bullet 6 与「安全」小节;原 ⚠️#3「terraform apply 缺证据」也已通过 `infra/terraform/terraform.tfstate.backup`(Apr 16 2025,34 个 AWS 资源,`cs6650-a4-*` 前缀)确认过往部署。下列仍需要你自己定夺。

1. **性能数字的语境**:bullet 2 中的吞吐 / 延迟 / stale read 数字来自 A4 课程作业实验报告(`~/Documents/Projects/CS6650/cs6650-assignments/assignment4/report.md`),是**当时团队在 AWS 上实际跑出来的**。它度量的是 **KV 存储的 quorum 行为**,**不是电商微服务整体的 QPS**。简历表述请用「benchmarked a 5-node quorum-replicated KV store」之类口径,不要写成「我的电商微服务支持 X req/s」—— 那是另一回事。
2. **Fargate vs. 当前 EC2 stack 的展示策略(还没做)**:A3 原作业的 Terraform 是 **ECS Fargate + RabbitMQ NLB + 多 ALB listener rule**(我本人写的,见 `~/Documents/Projects/CS6650/cs6650-assignments/assigement3/infrastructure/terraform/`);**当前仓库** `infra/terraform/` 是 A4 的 **EC2 + ALB 单 stack**(tfstate.backup 确认部署过,2025 Apr,5 × t3.micro)。**bullet 1 中的 Fargate / ATW / NLB 都是 A3 那版**,简历真的要这么写,最好在 GitHub 上**保留并链接 A3 原始 IaC**,或者把 Fargate 版本恢复到当前仓库的 `infra/terraform/` 子目录里。
3. **README 文档口径**(纯文档清理,不是整合):
   - README badge 写「Replication Quorum (W+R>N)」。实际可调,A4 实验跑过 W5R1 / W3R3 / W1R5 三组都满足 W+R>N=5。注意 **W=5/R=1 在 N=5 上等价于 ROWA(read-one-write-all)**。面试时按「可调 quorum,benchmark 覆盖了 3 个代表点」回答最稳。
   - README 列出 KV node 在 Compose 中映射到 `:8085`,但 `docker-compose.kv.yml` 实际映射的是 `8080–8084` 共 5 端口。简历里只提「5 个 KV 节点占 8080–8084」最稳。
4. **个体 vs 团队归属(已澄清,但简历仍需谨慎)**:
   - **A3(电商微服务)** 4 服务的核心代码 = 队友实现(Yunhong: shopping-cart + RabbitMQ;Qingyu: warehouse-consumer;Runxin: credit-card + bad-product)。**我的部分 = Module 4(Terraform + Compose + 部署 + ALB 路由 + ATW + 报告)+ 后期重构合并 + 本轮 Spring Security 接入**。bullet 1 / 2 / 5 / 6 已经按这个口径标注。
   - **A4(KV)** 核心算法代码 = 队友实现(Qingyu: leader-follower;Runxin: leaderless;Yunhong: load tester)。**我的部分 = 基础设施 / 部署 / 集成硬化(版本守卫 / 503 / follower 拒写 / 路由)/ 实验矩阵 / 报告**。
   - 简历里写「I built」要换成「I led infrastructure / deployment / integration for a team-built …」,否则与 GitHub commits / 报告对照容易翻车。
5. **`docs/product.md` 与 `docs/REFACTOR_CHECKLIST.md`**:这两份我没逐行读完。如果里面有具体重构项(LOC 改动、模块合并)或产品叙事(为什么做、目标用户),挑 1–2 条 impact 大的进 bullet 3 / 4;但要先自己审一遍是事实而非修辞。
6. **`Module3/javaCon.md`** 是你 Java 并发学习笔记(32 KB),与本仓库无代码关联;别放进项目 bullet,但可以在面试聊 `ConcurrentHashMap` / `AtomicInteger` / `synchronized` / `basicQos(1)` 时引用一下背景。
