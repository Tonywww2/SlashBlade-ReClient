# ReClient 测试环境

在只装拔刀剑的游戏里，用脚本回放按键，测量不同延迟、TPS 下服务端实际判成了什么。独立的 Gradle 工程，不会打进发布的 jar。

## 组成

| 部分 | 作用 |
|---|---|
| 主机进程 | 用集成服务端建一个超平坦世界并开放局域网，可以限制 TPS，记录服务端收到的每个输入和判定结果 |
| 玩家进程 | 普通客户端，每帧把脚本里到期的按键送进 `MouseHandler` / `KeyboardHandler`，和真实按键走同一条路 |
| `tools/NetemProxy.java` | 两个进程之间的 TCP 代理，按设定的延迟、抖动和断流转发 |
| `tools/make_plan.py` | 生成测试计划：条件 × 输入。随机种子固定，每个条件收到完全相同的按键 |
| `tools/run_matrix.py` | 启动以上进程，跑完一份计划并收集日志 |
| `tools/analyze.py` | 汇总日志，并和“应得”结果对比 |
| `tools/compare.py` | 对比两次运行里拔刀剑实际放出的每一刀，用来确认低延迟下和原版等价 |
| `tools/timeline.py` | 按时间列出一组输入期间两边发生的事，用来查问题 |
| `tools/make_frame_plan.py` | 生成看画面的计划：刀光和音效，或者（`--moves`）带位移的招式和闪避 |
| `tools/frames.py` | 逐帧看画面：按键后多久刀开始动，动作有没有跳，刀光在动作的哪一刻出现，每道刀光是否恰好出现一次 |
| `tools/moves.py` | 每一招把玩家带出多远、多高，最后落在哪一招 |
| `tools/run_dedicated.py` | 在专用服务端上跑 `src/reclient` 里的服务端用例 |

“应得”结果：把拔刀剑自己的规则直接用在按键的真实时刻上。招式时长从运行中的注册表读取，不是写死的。

## 用法

需要 JDK 17 和 Python 3。

```
./gradlew writeLaunchFiles -PreclientJar=<ReClient jar 的完整路径>
python3 tools/make_plan.py plan.json --conditions lan,ping120_j20
python3 tools/run_matrix.py plan.json results/a
python3 tools/analyze.py results/a
```

- 不加 `-PreclientJar` 就是原版拔刀剑，可以拿来做对照。
- 每个条件约 10 分钟。`make_plan.py` 加 `--quick` 只跑每种输入的一小部分，每个条件约 1.5 分钟，用来在改动后快速确认。一次跑多个条件时结果写在同一个目录；要分开看，就每个条件各跑一次。
- `analyze.py` 默认以按键的真实时刻为准。加 `--clock t` 改为以游戏收到按键的时刻为准，两者最多差一帧。
- 默认不渲染画面，没有显卡也能跑；要看画面加 `--render`。
- 用到的端口：25565（主机）、25566（代理）、25597～25599（控制）。只监听本机。
- 已在 Linux 上跑通，Windows 上还没试过。

`run_matrix.py` 的其他选项：

| 选项 | 作用 |
|---|---|
| `--solo` | 单人游戏：只开一个进程，客户端和服务端在一起 |
| `--player-launch <目录>` | 玩家用另一份构建的 `build/launch`。例如服务端不装 ReClient、客户端装，测精简模式 |
| `--reclient-config <文件>` | 两边都用这份 `slashblade_reclient-common.toml` |
| `--real-input :98` | 不再由程序送入按键，改为在 X 显示器上真的按下（只支持 Linux，需要 `python-xlib` 和一个只给玩家用的 Xvfb）。用来测卡帧，因为真实按键会被卡住的画面拖住 |
| `--player-jvm "<参数>"` | 玩家进程的额外 JVM 参数 |

要同时装别的模组：`-PextraMods=<jar>,<jar>`。那些模组内嵌的普通库另用 `-PextraLibs` 指定。

## 条件

| 名称 | 单向延迟 | TPS |
|---|---|---|
| `lan` | 0 | 20 |
| `ping60` | 30 ± 3 ms | 20 |
| `ping120_j20` | 60 ± 20 ms | 20 |
| `ping244` | 122 ± 2 ms | 20 |
| `ping200_j60` | 100 ± 60 ms | 20 |
| `tps10`、`tps5` | 0 | 10、5 |
| `tps_spike` | 0 | 20，平均每 1.5 秒卡 450 ms |
| `ping120_tps10` | 60 ± 20 ms | 10 |
| `hitch` | 0 | 20，客户端平均每 1.5 秒卡 200 ms |
| `loss` | 40 ± 5 ms，4% 的包触发 250 ms 停顿 | 20 |
| `outage` | 40 ± 5 ms，1% 的包触发 1.2 秒停顿 | 20 |

延迟服从正态分布，不低于均值的 30%；包的顺序不变，所以一个包晚到会拖住后面的包，和 TCP 一样。

## 输入

用 `--parts` 选择，默认是前五项。

| 名称 | 内容 |
|---|---|
| `spam` | 右键连点 15 秒，每秒 5、6.5、8、10 下，按住约一半时间 |
| `comboC` | 右键三连，第三下在第二下之后 400～1200 ms |
| `dir` | 潜行 + 前 + 右键，方向键比右键早 0～120 ms |
| `sa` | 按住右键 200～900 ms |
| `comboB` | 按固定节奏点 10 下，应打出完整的 Combo B |
| `heavy` | 同样的连点，但每次按得更久（占周期的 55%～75%） |
| `attack` | 左键三连打一只僵尸 |
| `air` | 跳起后的空中连招、空中下劈、上挑，中途落地 |
| `robust` | 连点或蓄力时插入干扰：服务端清空连招、改招、拒绝出招、中断使用、替换物品，以及切刀、换成盾牌、打开聊天栏、死亡、换维度 |

## 指标

| 字段 | 含义 |
|---|---|
| `swallowed` | 按下了，但没有发给服务端的点击 |
| `phantom` | 没有按下，客户端却自己补发的右键 |
| `false_sa` | 不该出却出了的 SA |
| `chains_as_ideal` / `chains` | 出招顺序和“应得”完全相同的组数 / 总组数 |
| `shown_not_done` / `shown` | 画面上出了招、服务端没执行 / 画面上出的招。网络会整段停顿的条件，等待时间相应放宽 |
| `rollbacks` | 客户端已经进入的招式被改回旧招式 |
| `replays` | 正在播放的动作被服务端的回包从头重播 |
| `pose_jumps` | 画面上的动作没有接着往下走的 tick 数（跳帧、倒退、中途切入） |
| `ghost_use` | 已经松手，又被服务端回传的状态重新判为“正在按住” |
| `progress` / `progress_ideal` | 实际推进的招式数 / 应得 |
| `sa` / `sa_ideal` | 实际触发的 SA / 应得 |
| `session` | ReClient 自己的计数：`corrected` 是被服务端改掉的输入，`pushed` 是服务端主动改的招式（每组输入开始前的重置也算一次），`nanos` − `nativeNanos` 是本模组自己的耗时 |
| `same_end` | `robust`、`air` 里结束时两边状态一致的组数 |

## 画面和位移

招式出对了，画面和距离仍可能不对：刀光可能晚一个往返，冲刺可能只冲一半。改过出招时机后，这两项也要测。

```
python3 tools/make_frame_plan.py results/f                # 刀光、音效
python3 tools/make_frame_plan.py results/m --moves        # 冲刺、跳起、闪避
python3 tools/run_matrix.py results/f/on.json results/f/out --solo "--player-jvm=-Dtestbed.frames=true"
python3 tools/frames.py results/f/out
python3 tools/run_matrix.py results/m/on.json results/m/out --solo "--player-jvm=-Dtestbed.frames=true"
python3 tools/moves.py results/m/out
```

- 同一次启动里先跑接管，再关掉接管跑一遍作对照（日志名字前面带 `2-`）。加 `--only-on` 只跑接管。
- 对照要看 0 延迟的那一组：高延迟下，原版会因为服务端回包重播动作，多冲一次。
- `moves.py` 后面加招式名，会列出每个 tick 的位置和计数。

## 整合包里测试

`tools/make_pack_plan.py <目录>` 生成 `on.json`（装着 ReClient 的结果）和 `off.json`（同一次启动里关掉 ReClient 再跑一遍，作对照）。把测试模组的 jar（不带 `-PreclientJar` 执行 `./gradlew build`）和 ReClient 放进整合包实例的副本，给实例加上 JVM 参数后启动，游戏会自己建一个新世界跑完并退出：

```
-Dtestbed.role=solo -Dtestbed.plan=<目录>/on.json -Dtestbed.serverLog=<目录>/server.jsonl -Dtestbed.clientLog=<目录>/client.jsonl
```

- 单人世界没有真正的网络，延迟由测试模组在进程内模拟（`LocalNet`），效果和代理相同。
- 第二个世界的日志名字前面带 `2-`。
- 除了常规输入，还会用每个附属的一把刀各打一轮，并测试 AP 不足、物品冷却、切刀、换维度。
- `--setup` 可以在开始前执行命令。SDBF 需要解锁主世界、装备一个带 AP 的 Umapyoi 魂，再铺一块平地：

  ```
  --setup "cmd kubejs stages add %player% sdbf.world_lock" --setup "soul 20000" --setup "cmd execute in minecraft:overworld run fill -6 120 -6 6 120 20 minecraft:stone"
  ```

- SDBF 进世界约 40 秒后，JEI 会让画面停住 5～7 秒。落在这段时间里的那一组不算数。
- 不要在平时用的实例里跑：它会清空背包、改世界规则。
