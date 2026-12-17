# Mindustry DSH

一个让 Coding Agent 自己研究如何通关 Mindustry 的实验。第一张地图是 Fungal Pass，使用 Attack 模式。我们给 DSH 源码、开发工具、游戏地址和一个目标，客户端、策略、实验方法与子任务分工由它自行决定。

```text
Docker Compose
 ├─ agent       Ubuntu · DSH 0.3.0-rc.3 · 一个根会话 · Team 开启
 │    ├─ /workspace/Mindustry     可编辑的 v160.8 源码及服务端扩展
 │    └─ /home/ubuntu             会话、设置、用户工具和缓存
 │
 │    普通客户端协议，TCP + UDP 6567
 └─ mindustry   独立的 Fungal Pass 服务器 · 独立存档和胜负记录
```

正式服务器使用原版网络协议。游戏操作通过普通玩家指令执行，扩展只提供计时、检查点、重开及结果查询。策略应根据当局观测做决定，禁止把特定地图的布局、坐标或出兵规律硬编码到策略、手册或长期记忆中。通关以正式服务器的结果为准。允许回档的通关和全新开局无回档通关应分开记录。这套环境用于自主研究，不能防止读过源码的模型记住地图。

## 运行

准备 Linux、Docker Engine、Compose v2 或更新版本、Bash、curl、sha256sum。开发镜像支持 ARM64 和 x86-64。两个服务的默认内存上限共 5 GiB，构建镜像还需要额外空间和内存。请在专用机器或受控环境运行。容器内 DSH 以普通 Linux 用户执行命令，关闭逐次审批，可联网。不要挂载宿主机主目录、SSH 密钥、Docker 套接字或生产凭据。

```bash
git clone https://github.com/tuxiu21/mindustry-dsh.git
cd mindustry-dsh
./scripts/prepare
cp .env.example .env
```

准备脚本下载并校验 [Mindustry v160.8](https://github.com/Anuken/Mindustry/releases/tag/v160.8) 的服务端 JAR 和 [对应源码](https://github.com/Anuken/Mindustry/tree/19a0f40d44514f4802a8b79770456e7e32e34da0)。镜像基于 Ubuntu 版 Temurin JDK 21，预装 Node.js 24.22.3、pnpm、Python、venv、GCC、G++、CMake、Git、tmux 和常见命令行工具。Java 项目可使用仓库自带的 Gradle Wrapper。

### 配置模型

使用支持流式响应、工具调用和 reasoning_effort 的 OpenAI Chat Completions 兼容端点。编辑本地 `.env`，设定模型 ID 和思考等级。首次运行时 [profile.mjs](agent/profile.mjs) 将配置写入独立的 DSH 用户目录，默认上下文 1,048,576、单次最大输出 65,536 token。若上游限制更小，请在首次构建前调整。已有配置会保留，可在 Web 界面修改。

推荐在宿主机用 Node.js 24 运行受限转发。它仅接受指定模型的聊天请求，凭据保留在宿主机。先执行 `scripts/prepare` 创建套接字目录。以下命令在项目根目录的单独终端运行。Linux 上使用 root 或 UID 1000 的用户，让容器内 UID 1000 可以连接套接字。

```bash
export GAME_MODEL=deepseek-flash  # 与 .env 一致
export UPSTREAM_URL=https://api.deepseek.com/chat/completions
read -rs -p 'API key ' UPSTREAM_KEY
export UPSTREAM_KEY
node scripts/model-gateway.mjs
```

长期运行可交给宿主机服务管理器。需要短期令牌时，设置 `GATEWAY_AUTH` 指向宿主机的绝对路径 ES 模块，默认导出异步函数，返回 `{url, key}`。端点须为 HTTPS。请在上游设置实验预算，套接字可调用模型，转发器不限制总费用。

也可以直接在 `.env` 配置 `GAME_BASE_URL` 和专用的 `GAME_API_KEY` 并省略转发器。此方案的密钥对容器内程序可见。两种方式选一种，存在套接字时优先使用套接字。

### 启动与设置目标

```bash
docker compose build
# 使用 Linux Docker 的 iptables 后端时，可先隔离宿主机及常用私网地址
sudo ./scripts/restrict-network apply
docker compose up -d --wait
./scripts/web-url
```

网络脚本只匹配本项目网桥发起的新 IPv4 连接。它依赖 DOCKER-USER 链，重启 Docker 后应重新检查。移除规则可运行 `sudo ./scripts/restrict-network remove`。正式服只在 Compose 网络内可达，DSH Web 仅发布到宿主机的 `127.0.0.1:3081`。远程访问可从自己的电脑建立转发。

```bash
ssh -N -L 3081:127.0.0.1:3081 user@host
```

在浏览器打开 `scripts/web-url` 打印的地址。地址和启动日志含登录令牌，请勿公开。在工作区 `/workspace` 创建一个根会话，确认已启用智能体团队，发送 [goal.txt](goal.txt) 内的一行指令。无需预建子 Agent。游戏时钟初始暂停，DSH 自己负责接入和恢复。

- `/goal` 可在 DSH 中查看目标状态。默认最多自动续行 256 轮，轮次与对局数、费用无固定换算关系。
- `/goal pause` 暂停目标。进程重启后回到原会话检查状态，必要时用 `/goal resume` 重新启用续行。保存的会话与 Team 选择可以复用。
- `docker compose stop` 停止两项服务并保留数据。再次启动用 `docker compose up -d`。带 `-v` 的 down 命令会删除持久卷。
- 这些行为可查阅 [DSH Goal](https://github.com/deepseek-ai/deepseek-harness/blob/d87fa15ef2c744cab21b4684eb7bd3d882c36a39/packages/goal/goal/README.zh.md) 和 [Team](https://github.com/deepseek-ai/deepseek-harness/blob/d87fa15ef2c744cab21b4684eb7bd3d882c36a39/packages/team/agent-team/README.zh.md) 文档。

## 游戏指令

以下命令在游戏聊天通道中使用，正式服只接纳一名玩家。

| 命令 | 行为 |
|---|---|
| `/status` | 查看地图、阶段、波次、游戏 tick 和当前检查点 |
| `/pause`、`/resume` | 暂停和继续游戏时钟 |
| `/save`、`/saves` | 新建手动存档、列出可用检查点 |
| `/load <id>` | 载入指定存档并保持暂停 |
| `/reset` | 重新开始当前地图并保持暂停 |
| `/help` | 查看游戏命令 |

每约 60 秒游戏时间生成一个自动检查点。最后一名玩家离开运行中的游戏时自动暂停并保存。最多保留 24 个手动存档和 16 个自动存档。胜负结算后留在当前地图，可以回档或重开。服务器重启后载入最后保存或选中的检查点，未保存的进度可能丢失。回档基于原版 msav 格式，不保证逐帧确定性。DSH 的工作区和会话不随游戏回滚。

```bash
./scripts/status
docker compose logs --tail=30 mindustry
docker compose exec -T mindustry sh -c 'test ! -f timeline/results.log || tail timeline/results.log'
```

状态命令会在容器内读取会话日志，只显示已保存的目标状态、Team 开关、续行轮次、工具调用与返回计数、报错数和最后活动时间（UTC）。`savedGoal=active` 表示目标仍有效。判断当前是否还在推进，请对照两次采样的 `last`、`calls` 和 `results`，重启后另行检查 DSH 中的 `/goal`。

`game` 卷只挂给正式服，`work` 和 `home` 只挂给 DSH。源码在首次启动时导入，已有工作目录不会被覆盖。新增入口为 [RewindServer.java](server/src/mindustry/server/RewindServer.java)，使用原版 ServerLauncher 和 WorldReloader。修改工作区的副本不会改变正式服。升级正式服后，已有工作区仍保留旧副本，请单独核对差异。

## 验证和许可

本地需要 JDK 21、unzip 和空闲的 6567 端口。运行 `./tests/server` 在临时目录中启动真实服务器，检查 Attack 开局、时钟、存取档、无效 ID、重置、断线自动存档、引擎胜负判定与跨进程恢复。测试代码不会进入任何一个镜像。

本项目采用 [GPL-3.0](LICENSE)。上游 [Anuken/Mindustry](https://github.com/Anuken/Mindustry) 的源码、资源与许可证随准备流程下载。[DeepSeek Harness](https://github.com/deepseek-ai/deepseek-harness) 通过 npm 安装。公开仓库只包含实验环境和扩展代码。
