# SlashBlade ReClient

Forge 1.20.1 附属模组，适用于拔刀剑重锋（SlashBlade:Resharped）**1.9.68**。接管拔刀剑的输入：按键时刻只在客户端量一次，客户端立刻判定并播放动作，服务端用同一个时刻、按拔刀剑自己的规则再判一遍。

出什么招不再受网络延迟、抖动和 TPS 影响，连点不会吞键，短按不会被算成长按而误放 SA。

## 安装

客户端和服务端都要装。

| 情况 | 效果 |
|---|---|
| 两边都装 | 完整接管 |
| 只有客户端装，或服务端版本不同 | 精简模式：按键不再等客户端 tick，方向键和右键同时按也能出方向技；窗口和按住时长仍由服务端计时 |
| 只有服务端装 | 没有作用，拔刀剑照原样工作 |

启动时会检查所有注入点。只要有一个没有生效，就关闭接管并在日志里列出来，拔刀剑照原样工作，不会崩溃。

## 配置

`config/slashblade_reclient-common.toml`。`client` 一节各玩家自己决定，重新进入世界后生效；`server` 一节由服务端决定。

| 项 | 默认 | 说明 |
|---|---|---|
| `client.enabled` | `true` | 关闭后和没装一样 |
| `client.predictSlashArts` | `true` | 松手时立刻播放 SA 动作，不等服务端 |
| `server.enabled` | `true` | 关闭后所有客户端都进入精简模式 |
| `server.useRealTime` | `true` | `true`：服务器卡顿时，出招窗口和按住时长仍按真实时间走。`false`：跟着 TPS 一起变慢，和拔刀剑原版一样 |
| `server.inputBufferMs` | `0` | 预输入。窗口打开前这么多毫秒内的点击，会在窗口打开时自动执行。0 为关闭 |
| `server.patienceMs` | `1500` | 出招时多久收不到客户端的消息，就由服务端自己把动作走完 |
| `server.timeCreditMs` | `2000` | 客户端时刻最多能比真实时间超前多少。用来容忍网络抖动，也是防加速的上限。用掉后按 5% 的速度恢复 |
| `server.minSlashArtHoldTicks` | `3` | 至少按住几个 50 ms 才可能放出 SA。3 是拔刀剑原版的值 |

## 原理

- `KeyMappingMixin` 记下按键时刻，`ClientSession` 在下一帧开头执行，走的是原版的 `startUseItem` 等方法，其他模组的拦截照常有效。
- 在原版数据包前插一个 `InputMessage`（时刻、当时的招式），后面跟一个 `ResultMessage`（客户端算出的结果）。原版数据包仍然是触发者。
- `ServerSession` 是服务端的动作时间轴。它只推进到客户端已经报告过的时刻，每 50 ms 调用一次拔刀剑自己的招式 tick，所以卡顿时不会漏、不会重复，也不用倒退。
- 结果一致时服务端不回包。不一致，或服务端自己改了招式时，发 `SyncMessage`，客户端改成服务端的结果。
- `SlashBladeStateMixin` 让 `getElapsedTime` 返回时间轴上的时间。所有招式、附属模组都通过它判断窗口，不需要逐个适配。

客户端报告的时刻必须递增，总时长不能超过服务端实际经过的时间，所以加速客户端得不到更快的连招。

## 构建

```powershell
.\gradlew.bat :1.20.1-forge:build --console=plain
```

运行 Gradle 需要 Java 21（把 `JAVA_HOME` 指向 JDK 21），编译目标仍是 Java 17。输出在 `versions/1.20.1-forge/build/libs/`。

## 测试

`testbed/` 是独立的测试工程，用脚本回放按键，测量不同延迟、TPS 下的实际结果。用法见 [testbed/README.md](testbed/README.md)。

## 已知限制

- 伤害仍要等请求到达服务端才结算，高延迟下怪物掉血还是会晚一个往返。刀光和斩击音效也由服务端生成，同样会晚。
- V（闪避）和 M（幻影剑）的短按会立刻上报，长按时长仍由服务端计时。
- 弹反没有改动。
- 注入点依赖拔刀剑的内部实现，所以只接受测试过的版本。
