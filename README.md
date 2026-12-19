<div align="center">

# 研数竞技场 · MathArena

**面向考研数学的实时双人竞技与学习平台**

[快速体验](#快速体验) · [系统架构](#系统架构) · [关键实现](#关键实现) · [性能实测](#性能实测) · [测试与复现](#测试与复现)

![Java 17](https://img.shields.io/badge/Java-17-2545A1) ![Spring Boot 3](https://img.shields.io/badge/Spring_Boot-3-397832) ![Vue 3](https://img.shields.io/badge/Vue-3-087556) ![Docker Compose](https://img.shields.io/badge/Docker-Compose-1464D2)

</div>

选一个知识点，和水平相近的考生做同一套题。对局中可以看到对手的答题进度，交卷后可以回看自己的解法，再从错题本发起新一轮练习。

![双人排位赛中，双方分别完成两题和一题，当前正在作答函数极限](assets/screenshots/duel.png)

| 专项练习 | 学习反馈 |
| :--- | :--- |
| 按数学一、二、三及章节、知识点、题型和难度筛题。练习提交后即可查看分步解析。 | 查看答题量、正确率和知识点表现，按到期错题或薄弱项选择下一组练习。 |
| [![题库中心筛出十道函数极限题](assets/screenshots/bank.png)](assets/screenshots/bank.png) | [![学习中心展示七天答题趋势](assets/screenshots/learning.png)](assets/screenshots/learning.png) |

三张截图均来自本地隔离环境。对局由两个浏览器会话完成，学习曲线使用按七天分布的演示练习记录。

## 快速体验

安装 Git 和支持 Compose v2 的 Docker，切换到 Linux 容器。首次构建需要访问镜像仓库、Maven Central 和 npm。宿主机无需单独安装 JDK 或 Node.js。

```bash
git clone https://github.com/FLY-GAO/MathArena.git
cd MathArena
docker compose up -d --build --wait
```

打开 [登录页](http://127.0.0.1:18088/login) 注册学生账号。[就绪检查](http://127.0.0.1:18088/health/ready) 应返回 `READY`，MySQL、Redis 和 RabbitMQ 均为 `UP`。Flyway 首次启动会写入 31 道示例题，覆盖高等数学、线性代数和概率统计。

**一个人练习**　进入「题库中心」，选择「高等数学 → 函数与极限 → 函数极限」，点击「专项练习」。单选和数值题自动判分，解答题支持自评。交卷后从「学习中心」查看错题与推荐。

**两个人对战**　在普通窗口和隐私窗口分别登录两个账号，进入「实时 PK」。双方选择数学三、函数极限、5 题，点击「开始匹配」，再分别点击「准备就绪」。也可以创建好友房间，用邀请码加入。排位需要另一位真人同时排队，好友赛不改变积分。

默认每局 10 分钟。首次有效提交锁定该题，答满或到期自动交卷。先比正确数，再比有效用时，未答满按整场时长计算。两项相同则平局。

<details>
<summary>端口、管理员、数据保留与故障排查</summary>

- 默认只开放 `127.0.0.1:18088`。如有端口冲突，参照 [.env.example](.env.example) 创建本地 `.env` 并修改 `MA_PORT`，然后重新执行启动命令。
- `init` 首次启动生成随机凭据和签名密钥，完成后退出码为 0。没有预设管理员。在项目根目录执行下方命令，按提示创建管理员，登录后可审核和发布题目、检查异常结算。
- `docker compose stop` 暂停服务，`docker compose up -d --wait` 恢复。数据和凭据保存在配套的 Docker 命名卷中，备份时需一并保留。
- 默认配置用于本机体验。部署到公网前应配置 HTTPS、可信来源、安全 Cookie 和独立凭据管理。

```bash
docker compose exec app java -jar app.jar --server.port=0 --ma.bootstrap-admin=true
```

启动失败时先检查容器状态和服务日志。

```bash
docker compose ps -a
docker compose logs --tail 80 init app web mysql redis rabbit
```

</details>

## 系统架构

Nginx 提供静态页面和同源代理。Spring MVC 与 Netty 运行在同一个 JVM 中。浏览器通过 HTTP 写入答案、交卷和查询结果，通过 WebSocket 接收就绪、进度和终局通知。

```mermaid
flowchart TB
    UI["Vue 3 · TypeScript"] --> Web["Nginx"]
    subgraph App["Java 模块化单体"]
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

| 位置 | 技术及职责 |
| --- | --- |
| [浏览器端](web/src) | Vue 3、TypeScript、Pinia、Vue Router 管理页面与会话，KaTeX 渲染公式，ECharts 展示学习趋势 |
| [身份认证](backend/src/main/java/cn/matharena/identity) | Spring Boot 3、Spring Security、JWT，短期访问令牌与轮换刷新会话 |
| [数据层](backend/src/main/resources/db/migration) | MySQL 8.4、Flyway、MyBatis-Plus、Spring JDBC，保存试卷、回执、积分流水与事件 |
| [实时通信](backend/src/main/java/cn/matharena/realtime) | Netty WebSocket、Redis 7.4、Lua，分别负责连接推送和排队协调 |
| [异步任务](backend/src/main/java/cn/matharena/messaging) | Spring AMQP、RabbitMQ，处理终局事件、重试及死信 |
| [部署](docker-compose.yml) | Maven 与 JDK 17 编译，Java 21 JRE 运行，Node 24 构建前端，Docker Compose 编排 |

## 关键实现

### 1. 如何让双方都接受这次匹配？

[Lua 脚本](backend/src/main/resources/lua/match.lua) 在同一个匹配池内维护等待时间、Elo 分数和过期时间三个 ZSet。双方都能接受当前分差时才配对。初始容许分差为 80 分，每等待 10 秒增加 40 分，最多 400 分。例如两人相差 110 分，即使先入队的人已经等了 20 秒，后入队的人仍需要等到自己的窗口扩大。

Redis 原子预留两张票后，[匹配服务](backend/src/main/java/cn/matharena/matching/Matching.java) 按票号顺序加锁，复核有效期、分差与租约。只有 MySQL 成功写入房间和席位，双方才算匹配成功。Redis 不可用时暂停新排位，避免创建无法协调的队列。

<details>
<summary>查看匹配和建房流程</summary>

```mermaid
flowchart LR
    A["按考类、年份、考点、题量入池"] --> B{"双方分差均达标？"}
    B -->|否| W["等待窗口扩大"]
    W --> B
    B -->|是| C["Lua 原子预留"]
    C --> D{"数据库认领成功？"}
    D -->|是| E["建房并绑定席位"]
    D -->|否| F["恢复仍有效的排队票"]
    F --> B
```

</details>

### 2. 最后一秒点了提交，刷新后怎么算？

[写入回执](backend/src/main/java/cn/matharena/shared/Commands.java) 与业务变更同时提交。若响应丢失，客户端用同一 `Idempotency-Key` 重试，服务端先查回执。即使比赛刚刚结束，已成功的提交仍能拿到原结果。同键换内容会被拒绝。

没有回执的新请求必须在[房间加锁后](backend/src/main/java/cn/matharena/duel/RoomService.java)读取数据库时间。到达截止时刻即停止接收，换一个请求键也无法覆盖已锁定的题目。[判分器](backend/src/main/java/cn/matharena/bank/Grading.java) 将有限小数和整数分式转成约分后的整数对，`0.5`、`1/2` 和 `2/4` 判为等价。

[连接票据](backend/src/main/java/cn/matharena/realtime/SocketTickets.java) 有效期 30 秒且只能使用一次。[前端重连](web/src/stores/useArena.ts) 时重新取票、认证并同步场次，计时沿用原截止时间。终局前对手只能看到进度，无法看到具体答案。

<details>
<summary>查看对局和断线恢复时序</summary>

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
    A->>API: 重连时申请新票据
    A->>WS: 重新认证
    A->>API: 读取场次和已答题号
    A->>API: 交卷
    B->>API: 交卷
    WS-->>A: 终局通知
    WS-->>B: 终局通知
```

</details>

### 3. 为什么成绩出来了，排名还在更新？

关场事务同时保存胜负和 Outbox 事件。用户可以先查成绩。[投递任务](backend/src/main/java/cn/matharena/messaging/Delivery.java) 领取事件并等待 RabbitMQ 的发布确认。[消费者](backend/src/main/java/cn/matharena/messaging/Worker.java) 在同一事务内完成去重、[双方评级与学习记录更新](backend/src/main/java/cn/matharena/settlement/Settlement.java)，成功提交后手动 ACK。重投已完成事件不会重复加分。

排位初始分为 1200，[Elo 计算](backend/src/main/java/cn/matharena/settlement/Elo.java) 使用 K = 32。双方增减分相抵。待结算期间限制同一考类再次排位，避免用旧分参加下一场。失败事件有重试上限，管理员可检查死信并按原事件 ID 重放。

<details>
<summary>查看结算与消息重投流程</summary>

```mermaid
flowchart TD
    A["MySQL 提交比赛结果与 Outbox 事件"] --> B["领取事件并向 RabbitMQ 投递"]
    B -->|确认失败或超时| C["退避重试"]
    C -->|未超限| B
    C -->|超限| D["记录异常，等待管理员处理"]
    B -->|消息到达| E{"事件已完成？"}
    E -->|是| G["手动 ACK"]
    E -->|否| F["事务写入消费记录、评级流水和学习明细"]
    F -->|提交成功| G
    F -->|回滚| C
```

</details>

### 4. 哪些数据可以缓存？

[公开题面](backend/src/main/java/cn/matharena/bank/PaperCache.java) 按版本依次查询 Caffeine、Redis 和 MySQL，通过短时空值缓存与有期限的重建锁减少重复回源。答案和个人作答独立读取。[排行榜](backend/src/main/java/cn/matharena/ranking/Boards.java) 用 Redis ZSet 查询排名，结算更新 MySQL 中的榜单版本号。新版本按需重建，Redis 故障时可回退到 SQL。

## 性能实测

重点观察两段用户可感知的等待时间，即从入队到匹配成功，以及提交答案到对手看见进度。下表同时列出集中交卷的代价。每个数值是三轮 P95 的中位数，单位为毫秒。

| 指标 | 对照版 | 优化版 | 变化 |
| --- | ---: | ---: | ---: |
| 入队到匹配成功 | 2,879.72 | 1,232.38 | 降低 57.2% |
| 对手收到进度 | 558.36 | 388.62 | 降低 30.4% |
| 作答回执 | 292.65 | 257.65 | 降低 12.0% |
| 集中交卷 | 296.54 | 318.62 | 增加 7.4% |

**实验条件**　单机 Docker Desktop，i9-14900HX，容器环境可用内存约 7.62 GiB，JDK 17，Hikari 连接池上限 12。两组隔离环境交替施压，每轮先做 k6 的 40 虚拟用户 HTTP 测试，再用 Node.js 模拟 256 个账号完成 128 场对战，包含 8 次计划重连。

**如何解读**　匹配和进度推送的三轮结果都更快。交卷的两组耗时范围存在重叠，仍需复测连接竞争。压测端和服务端共用一台机器，当前日常运行镜像已切换到 Java 21。这组历史结果只用于比较两个版本，不能据此推算生产并发上限。

## 测试与复现

Docker 构建阶段会执行 [Maven 单元测试](backend/src/test/java/cn/matharena)、[前端测试](web/tests)、类型检查和生产打包。下面的验证均从仓库根目录执行。

<details>
<summary>浏览器回归 · 排位、断线恢复和交卷</summary>

需要 Node.js 24、Microsoft Edge 和空闲的 `18089` 端口。脚本在隔离环境创建测试账号，截图保存在 `test-results/`。

```bash
docker compose --env-file deploy/test.env -p matharena-test -f docker-compose.yml up -d --build --wait
npm --prefix web ci
npm --prefix scripts/browser ci --ignore-scripts
node scripts/browser/duel.mjs
docker compose --env-file deploy/test.env -p matharena-test -f docker-compose.yml stop
```

[双浏览器脚本](scripts/browser/duel.mjs) 会主动丢弃一次成功的 HTTP 响应，检查自动重试是否复用同一幂等键。其他故障测试可能临时停启测试中间件，请只在隔离环境串行执行。

</details>

<details>
<summary>性能对照 · 从空库重新采样</summary>

需要 Git、Node.js 24、Python 3.12 和支持 `!reset`、`additional_contexts` 的 Compose。预留两套容器的资源。每次选未使用过的数字后缀，以下以 `3` 为例。

```bash
docker pull grafana/k6:1.3.0
docker pull node:24-alpine
node loadtest/paired.mjs 3
python loadtest/report.py --deep bcontrol3 bfinal3
```

[压测驱动](loadtest/paired.mjs) 交替运行对照版与优化版，各三轮。[源码准备脚本](loadtest/source.mjs) 在临时目录还原对照版本并检查摘要。原始样本和汇总写入本地 `loadtest/results/phase-b/`。修改后端后，历史补丁可能需要重新适配。

</details>
