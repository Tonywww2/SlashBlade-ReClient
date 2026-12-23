# 0.3.0

## Slashes

- The slashes of your own attacks and their sounds now appear together with the blade. In 0.2.0 they came one round trip late, when the blade had already moved on. The server still makes the real slashes and deals the damage.
- New client option `predictSlashes` (default `true`). Set it to `false` to wait for the server again.
- The server plays your moves as soon as it hears of them, not in its next tick. Damage comes up to 50 ms earlier.

## Fixes

- Rapid Slash dashes its full distance again. In 0.2.0 it only went about half as far. It now covers the single player distance at any ping; SlashBlade alone dashes twice at high ping, because the server's answer restarts the move.
- Dodges cover their full distance again. In 0.2.0 more than half of them were cut short. A quick tap of the dodge key still counts.
- An attack right after a dodge no longer takes the dodge back and turns into an aerial attack.
- Rising Star lifts you off the ground again and keeps its second slash, at any ping. In 0.2.0 both were missing at high ping. SlashBlade alone loses the second slash there.
- Moves the server starts by itself play from their beginning, including the dash or jump in them.
- Aerial Cleave no longer falls and lands a second time at high ping.

## Compatibility

- 0.2.0 and 0.3.0 can be mixed between client and server. Slashes then come from the server, as in 0.2.0.

## Known limits

- Damage, hit effects and the projectiles and effects of Slash Arts still need a round trip to the server.

## 刀光

- 自己普攻的刀光和挥刀音效现在跟着刀一起出。0.2.0 里它们要晚一个往返，刀已经挥过去了才出来。真正的刀光仍由服务端生成，伤害也由服务端结算。
- 新增客户端选项 `predictSlashes`（默认 `true`）。改为 `false` 则恢复成等服务端。
- 服务端一收到消息就执行招式，不再等自己的下一个 tick，伤害最多提前 50 毫秒。

## 修复

- 迅冲斩的冲刺距离恢复正常。0.2.0 里只能冲出约一半，现在任何延迟下都和拔刀剑单人游戏一致。只装拔刀剑时，高延迟下会因为服务端回包让动作重播而多冲一次，现在不会了。
- 瞬步回避的距离恢复正常。0.2.0 里一多半的回避会被截短。快速点按仍然有效。
- 回避后立刻攻击，回避不再被撤销，也不再出成空中招。
- 按住迅冲斩命中后的星旋天翔，恢复正常的起跳和第二刀，不随延迟变化。0.2.0 在高延迟下两样都没有；只装拔刀剑时，高延迟下也会丢第二刀。
- 服务端自己触发的招式从头播放，其中的冲刺和跳起也会完整执行。
- 高延迟下，空坠斩落地后不再重新下落、再落地一次。

## 兼容

- 客户端和服务端可以一边 0.2.0、一边 0.3.0，此时刀光和 0.2.0 一样由服务端显示。

## 已知限制

- 伤害、命中反馈，以及 SA 的投射物和特效，仍要等服务端，会晚一个往返。

---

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
