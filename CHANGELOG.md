# 0.2.0

## Input takeover

- Rewritten from scratch. The client times your key presses, plays the move at once and sends the times to the server, which judges them again with SlashBlade's own rules. Ping, jitter and low TPS no longer change which move you get.
- Fast clicking no longer loses clicks.
- A short click is no longer counted as a charge, so it cannot set off a Slash Art by accident.
- Combo C and Combo B keep the same timing windows at any ping or TPS.
- Directional moves come out when the direction key and right click go down together.
- Late server updates no longer rewind or restart the move on screen.
- Right click combos, left click combos, charging and Slash Arts are all covered.

## Installation

- Install it on both the client and the server. With the client alone it runs in a reduced mode: clicks are not lost and directional moves work, but combo windows and charge time still follow the server.
- Requires SlashBlade:Resharped 1.9.68. No other version is accepted.
- If one of its hooks does not apply, for example because of another mod, the takeover switches itself off and the log lists the hook.

## Configuration

`config/slashblade_reclient-common.toml`

- `useRealTime` (default `true`): set it to `false` to let combo windows and charge time slow down with the server's TPS, as in SlashBlade.
- `inputBufferMs` (default `0`, off): a click up to this many milliseconds too early is played as soon as the combo accepts it.
- The other settings are described in the file.

## Known limits

- Damage, slash effects and slash sounds still need a round trip to the server.
- How long the dodge key and the summoned sword key are held is still timed by the server.

## 输入接管

- 整个模组重写。按键时刻由客户端记录，招式立刻播放，再把时刻发给服务端，由服务端按拔刀剑自己的规则重新判定。延迟、网络抖动和低 TPS 不再影响出什么招。
- 连点不再吞键。
- 短按不再被算成长按，不会误放 SA。
- Combo C 和 Combo B 的出招窗口不再随延迟和 TPS 变化。
- 方向键和右键同时按下时，能正常出方向技。
- 画面上的动作不再被服务端迟到的数据改回或重播。
- 右键连招、左键连招、蓄力和 SA 都已覆盖。

## 安装

- 客户端和服务端都要装。只装客户端时进入精简模式：不吞键，方向技正常，但出招窗口和按住时长仍由服务端计时。
- 需要拔刀剑重锋 1.9.68，不接受其他版本。
- 如果某个注入点没有生效（例如和别的模组冲突），接管会自动关闭，并在日志里列出来。

## 配置

`config/slashblade_reclient-common.toml`

- `useRealTime`（默认 `true`）：改为 `false` 后，出招窗口和按住时长跟着服务器 TPS 一起变慢，和拔刀剑原版一样。
- `inputBufferMs`（默认 `0`，关闭）：比窗口早这么多毫秒以内的点击，会在窗口打开时自动执行。
- 其余选项见配置文件里的说明。

## 已知限制

- 伤害、刀光和斩击音效仍要等服务端，会晚一个往返。
- 闪避键和幻影剑键的长按时长仍由服务端计时。

---

# 0.1.0

- First version, client only, for SlashBlade:Resharped 1.9.65. Sends the movement keys before each attack or use action, so SlashBlade sees them in time.
- 首个版本，仅客户端，适用于拔刀剑重锋 1.9.65。在左右键动作之前先发送方向键状态。
