<div align="center">

# 研数竞技场 · MathArena

[🎯 功能展示](#功能展示)　[🚀 快速开始](#快速开始)　[🏗️ 系统架构](#系统架构)　[⚙️ 核心技术](#核心技术)　[📊 性能实测](#性能实测)　[🧪 测试与复现](#测试与复现)

![Java 17](https://img.shields.io/badge/Java-17-2545A1) ![Spring Boot 3](https://img.shields.io/badge/Spring_Boot-3-397832) ![Vue 3](https://img.shields.io/badge/Vue-3-087556) ![Docker Compose](https://img.shields.io/badge/Docker-Compose-1464D2)

</div>

**MathArena** 是基于 Spring Boot、Netty、Redis、RabbitMQ 和 Vue 3 构建的考研数学在线实时竞技与学习平台，支持 **ELO 动态匹配、双人限时对战、断线重连、异步结算、错题复习与个性化学习分析**。

## 功能展示

**⏱️ 双人限时对战**　两名考生同卷竞答，实时查看彼此的答题进度。比赛结束后，双方都能看到对战成绩，各自回看自己的逐题解析。

![数学三排位赛，双方分别完成两题和一题，当前题目为函数极限](assets/screenshots/duel.png)

| 📚 题库与专项练习 | 📈 学习中心 |
| :--- | :--- |
| [![题库中心按知识点筛出十道函数极限题](assets/screenshots/bank.png)](assets/screenshots/bank.png) | [![学习中心展示近七天的答题量和正确率](assets/screenshots/learning.png)](assets/screenshots/learning.png) |
| 覆盖数学一、二、三。按章节、知识点、题型和难度组卷，练习时可即时查看分步解析。 | 对照答题量、正确率与知识点表现，从到期错题和薄弱考点中选出下一组练习。 |

<sub>截图来自本地演示环境。双人对战由两个独立浏览器会话完成，学习趋势采用七天的模拟练习记录。</sub>

## 快速开始

### 用 Docker 启动

准备 Git 和支持 Compose v2 的 Docker，使用 Linux 容器。首次构建需要访问镜像仓库、Maven Central 和 npm，宿主机无需单独安装 JDK 或 Node.js。

```bash
git clone https://github.com/FLY-GAO/MathArena.git
cd MathArena
docker compose up -d --build --wait
```

打开 [登录页](http://127.0.0.1:18088/login) 注册学生账号。首次启动时，Flyway 会导入 31 道示例题，覆盖高等数学、线性代数和概率统计。[健康检查](http://127.0.0.1:18088/health/ready) 返回 `READY` 即可体验。

### 体验第一场对战

1. **登录两个账号**　在普通窗口和隐私窗口分别登录，进入「实时 PK」，等待页面显示「实时已连接」。
2. **选择相同规则**　双方都选择「数学三 → 函数极限 → 5 题」，点击「开始匹配」。匹配成功后，双方点击「准备就绪」。
3. **限时答题**　默认每局 10 分钟。每题首次有效提交后锁定，答满或到期自动交卷。中途刷新页面可恢复已答题号，倒计时继续。
4. **复盘成绩**　先比答对题数，同分时用时短者获胜，未答满按整场时长计算。两项都相同则为平局。赛后可在「学习中心」重练错题。

想和指定同学切磋，可以用邀请码开一场不计分的好友赛。独自体验时，进入「题库中心 → 高等数学 → 函数与极限 → 函数极限」，点击「专项练习」。

## 系统架构

MathArena 采用 **Java 模块化单体**。Nginx 提供静态页面和同源代理，Spring MVC 与 Netty 运行在同一个 JVM 中。HTTP 负责提交答案、交卷和读取结果，WebSocket 负责同步准备状态、对手进度和终局通知。

```mermaid
flowchart TB
    UI["Vue 3 · TypeScript"] --> Web["Nginx"]
    subgraph App["Java 应用"]
        Http["Spring MVC · 8080"]
        WS["Netty · 8081"]
        Core["题库 · 匹配 · 竞技 · 判分"]
        Publisher["Outbox 投递任务"]
        Worker["结算消费者"]
        Http --> Core
        WS <--> Core
    end
    Web -->|/api/v1| Http
    Web <-->|/ws| WS
    Core --> DB[("MySQL")]
    Core --> Cache[("Redis")]
    DB -->|领取到期事件| Publisher
    Publisher --> MQ["RabbitMQ"]
    MQ --> Worker
    Worker -->|评级、学习记录、榜单版本| DB
```

| 模块与源码 | 主要技术 | 职责 |
| --- | --- | --- |
| [前端](web/src) | Vue 3、TypeScript、Pinia、KaTeX、ECharts | 会话管理、公式渲染、学习趋势展示 |
| [身份认证](backend/src/main/java/cn/matharena/identity) | Spring Boot 3、Spring Security、JWT | 登录鉴权、令牌刷新、角色校验 |
| [实时通信](backend/src/main/java/cn/matharena/realtime) | Netty、WebSocket | 连接认证、心跳、定向推送 |
| [排位匹配](backend/src/main/java/cn/matharena/matching) | Redis 7.4、Lua | 队列索引、分差筛选、配对预留 |
| [数据存储](backend/src/main/resources/db/migration) | MySQL 8.4、Flyway、MyBatis-Plus、Spring JDBC | 试卷版本、作答回执、积分流水、事件 |
| [异步结算](backend/src/main/java/cn/matharena/messaging) | Spring AMQP、RabbitMQ | 消息投递、重试、消费去重 |
| [构建与部署](docker-compose.yml) | Maven、Node.js 24、Docker Compose | JDK 17 编译，Java 21 JRE 运行 |

## 核心技术

### ELO 动态匹配与原子预留

按考类、年份、知识点和题量划分匹配池。[Redis Lua 脚本](backend/src/main/resources/lua/match.lua) 用三个 ZSet 分别索引等待时间、ELO 积分和过期时间，优先选择分差更小的对手，分差相同时优先选择等待更久的人。

**分差必须同时落在双方的匹配范围内。** 初始允许相差 80 分，每等 10 秒放宽 40 分，上限为 400 分。例如两人相差 110 分，即使甲已等了 20 秒，刚入队的乙也需要等满 10 秒，两人才有机会配对。

```mermaid
flowchart TD
    A["进入同一匹配池"] --> B{"双方都能接受当前分差？"}
    B -->|否| W["继续排队，逐步放宽分差"]
    W --> B
    B -->|是| C["Lua 原子预留两张匹配票"]
    C --> D{"MySQL 复核票据和租约"}
    D -->|通过| E["创建房间并绑定双方席位"]
    D -->|失败| F["恢复仍有效的排队票"]
    F --> B
```

[匹配服务](backend/src/main/java/cn/matharena/matching/Matching.java) 按票号顺序加锁，复核有效期、分差和预留租约。只有房间与双方席位成功写入 MySQL，匹配才算完成。Redis 故障时暂停新排位，已开局的用户仍可提交答案。

### WebSocket 实时同步与断线恢复

客户端先通过 HTTP 申请 [30 秒有效的一次性票据](backend/src/main/java/cn/matharena/realtime/SocketTickets.java)，再通过 WebSocket 完成认证。断线后，[客户端](web/src/stores/useArena.ts) 重新取票并读取场次快照，恢复已答题号和原截止时间。对局期间，服务端只向对手推送进度，保留答案和判分结果。

```mermaid
sequenceDiagram
    participant A as 考生甲
    participant API as HTTP 服务
    participant WS as Netty
    participant B as 考生乙
    A->>WS: 认证并准备
    B->>WS: 认证并准备
    WS-->>A: 开局与截止时间
    WS-->>B: 开局与截止时间
    A->>API: 提交答案及幂等键
    API-->>A: 作答回执
    WS-->>B: 甲的已答题数
    opt 甲断线后重连
        A->>API: 申请新票据
        A->>WS: 重新认证
        A->>API: 请求场次快照
        API-->>A: 已答题号和原截止时间
    end
    A->>API: 交卷
    B->>API: 交卷
    WS-->>A: 终局通知
    WS-->>B: 终局通知
```

### 并发作答与精确判分

假设考生在最后一秒提交答案，服务器已保存，但浏览器没有收到响应。此时刷新页面，重试请求可能已经超过截止时间。服务端按以下顺序处理。

1. **先查回执**　[请求回执](backend/src/main/java/cn/matharena/shared/Commands.java) 和作答记录在同一事务中提交。同一用户用相同的 `Idempotency-Key` 重发同一请求，即使已过截止时间，也能读到原回执。用同一个键更换答案会被拒绝。
2. **再检查截止时间**　对没有回执的新请求，[房间服务](backend/src/main/java/cn/matharena/duel/RoomService.java) 在取得房间锁后读取数据库时间。到达截止时刻即停止接收，同一道题也不能通过更换请求键重复提交。
3. **精确比较数值**　[判分器](backend/src/main/java/cn/matharena/bank/Grading.java) 将有限小数和整数分式转换为约分后的分数。因此 `0.5`、`1/2` 和 `2/4` 等价，分母为零等非法输入不会占用作答机会。

### Outbox 可靠投递与异步结算

比赛结束时，MySQL 在同一个事务中保存胜负和 Outbox 事件。考生可以立即查看成绩，积分、错题与学习统计随后更新。

```mermaid
flowchart TD
    A["保存比赛结果与 Outbox 事件"] --> B["领取事件并投递至 RabbitMQ"]
    B -->|确认失败或超时| C["退避重试"]
    C -->|未超限| B
    C -->|超限| D["记录异常，等待管理员处理"]
    B -->|消息到达| E{"事件已完成？"}
    E -->|是| G["手动 ACK"]
    E -->|否| F["写入消费记录、评级流水与学习明细"]
    F -->|事务提交| G
    F -->|事务回滚| C
```

- **防止重复加分**　[投递任务](backend/src/main/java/cn/matharena/messaging/Delivery.java) 检查 RabbitMQ 的发布确认和退回状态。[消费者](backend/src/main/java/cn/matharena/messaging/Worker.java) 在同一事务内完成去重和[结算](backend/src/main/java/cn/matharena/settlement/Settlement.java)，成功提交后手动 ACK。管理员可按原事件 ID 重放失败事件。
- **保证积分一致**　每个考类的排位初始分为 1200，[ELO 算法](backend/src/main/java/cn/matharena/settlement/Elo.java) 采用 K = 32。双方增减分相抵。上一场积分结算完成后，考生才能参加同一考类的下一场排位。

### 多级缓存与排行榜

| 场景 | 读取与恢复策略 |
| --- | --- |
| [公开题面](backend/src/main/java/cn/matharena/bank/PaperCache.java) | 按题目版本依次查询 Caffeine、Redis 和 MySQL。短期缓存空结果，并用有过期时间的锁减少并发重建。答案与个人作答单独读取。 |
| [排行榜](backend/src/main/java/cn/matharena/ranking/Boards.java) | Redis ZSet 保存排名。结算时更新 MySQL 中的榜单版本号，新版本按需重建。Redis 故障时回退到 SQL 查询。 |

## 性能实测

在每轮 **256 个模拟账号、128 场双人对战** 的单机测试中，从入队到匹配成功的 P95 从 2.88 秒降至 1.23 秒。对手更早看到了答题进度，集中交卷耗时则有所上升。

| 用户操作 | 对照版 P95 | 优化版 P95 | 耗时变化 |
| --- | ---: | ---: | ---: |
| 入队到匹配成功 | 2,879.72 ms | 1,232.38 ms | −57.2% |
| 提交答案到收到回执 | 292.65 ms | 257.65 ms | −12.0% |
| 提交答案到对手看到进度 | 558.36 ms | 388.62 ms | −30.4% |
| 集中交卷 | 296.54 ms | 318.62 ms | +7.4% |

**测试条件**　i9-14900HX、Docker Desktop、容器可用内存约 7.62 GiB、JDK 17、Hikari 连接池上限 12。两个版本交替运行，各测三轮，表中取三轮 P95 的中位数。每轮先用 k6 运行 40 个虚拟用户的 HTTP 测试，再用 Node.js 模拟双人对战，包含 8 次计划重连。

**适用范围**　压测端与服务端共用一台机器，当前运行镜像已升级至 Java 21。这组数据可用于比较两个历史版本，不能据此推算生产并发上限。集中交卷的两组耗时范围有重叠，数据库连接竞争仍需复测。

## 测试与复现

Docker 构建阶段会执行 [Maven 单元测试](backend/src/test/java/cn/matharena)、[前端测试](web/tests)、类型检查和生产打包。下面的验证均从仓库根目录执行。

### 浏览器回归

验证排位、断线恢复和交卷需要 Node.js 24、Microsoft Edge 和空闲的 `18089` 端口。脚本在隔离环境创建测试账号，截图保存在 `test-results/`。

```bash
docker compose --env-file deploy/test.env -p matharena-test -f docker-compose.yml up -d --build --wait
npm --prefix web ci
npm --prefix scripts/browser ci --ignore-scripts
node scripts/browser/duel.mjs
docker compose --env-file deploy/test.env -p matharena-test -f docker-compose.yml stop
```

[双浏览器脚本](scripts/browser/duel.mjs) 会主动丢弃一次成功的 HTTP 响应，检查自动重试是否复用同一幂等键。其他故障测试可能临时停启测试中间件，请只在隔离环境串行执行。

### 性能对照

从空库重新采样需要 Git、Node.js 24、Python 3.12 和支持 `!reset`、`additional_contexts` 的 Compose。预留两套容器的资源。每次选未使用过的数字后缀，以下以 `3` 为例。

```bash
docker pull grafana/k6:1.3.0
docker pull node:24-alpine
node loadtest/paired.mjs 3
python loadtest/report.py --deep bcontrol3 bfinal3
```

[压测驱动](loadtest/paired.mjs) 交替运行对照版与优化版，各三轮。[源码准备脚本](loadtest/source.mjs) 在临时目录还原对照版本并检查摘要。原始样本和汇总写入本地 `loadtest/results/phase-b/`。修改后端后，历史补丁可能需要重新适配。

## 部署与维护

### 端口与数据

- **调整端口**　默认只开放 `127.0.0.1:18088`。如有冲突，参照 [.env.example](.env.example) 创建 `.env`，修改 `MA_PORT` 后重新执行启动命令。
- **保留数据**　`init` 首次运行时生成随机凭据和签名密钥，完成后正常退出。备份时请一并保留数据卷和凭据卷。
- **暂停与恢复**　运行 `docker compose stop` 暂停服务，运行 `docker compose up -d --wait` 恢复服务。
- **公网部署**　默认配置用于本机体验。对外开放前请配置 HTTPS、可信来源、安全 Cookie 和独立凭据管理。

### 创建管理员

系统没有默认管理员账号。服务就绪后，在仓库根目录运行以下命令，按提示创建账号。管理员可审核和发布题目、查看异常结算并重放失败事件。

```bash
docker compose exec app java -jar app.jar --server.port=0 --ma.bootstrap-admin=true
```

### 检查启动状态

```bash
docker compose ps -a
docker compose logs --tail 80 init app web mysql redis rabbit
```

正常启动后，`web`、`app`、`mysql`、`redis` 和 `rabbit` 均应为 `healthy`，`init` 的退出码应为 `0`。
