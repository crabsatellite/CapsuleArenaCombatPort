# Imported AI policies

AI practice rooms run on the server. Open the room menu with **B**, select the AI
practice mode and choose a unit. In the lobby, the host presses **D** to cycle
Easy, Medium and Hard. The selected difficulty is replicated to the room and
retained for the round. Changing it clears readiness and advances the room
revision. Start, replay and leave use the existing room controls.

Install the same AI pack collection on the server and clients through
`capsulearena/content-roots.txt`, then restart both processes. The collection
contains hashed `host_data` policy members and a `table_fragment` publishing
those documents to `runtime/ai_policies.json`. Optional room labels and their
textures use the ordinary external resource pack. The framework consumes the
selected collection without a source repository or exporter dependency.

Each policy uses the profile `combatcontent:tactical-ai/1` and declares its own
identity, difficulty, target selector, attack interval, visibility memory,
strafe period, boost reserve, jump duration, projectile lead limit and permitted
special/transform requests. Timings are milliseconds. Distances supplied to the
runtime are host-world blocks. The importer rejects malformed values, duplicate
difficulty bindings and unsupported profile versions.

The shared planner selects targets and weapons from observed capabilities.
Minecraft supplies collision, supported path search and the server clock. The
controller remembers the last observed position through temporary occlusion.
It requests movement, weapon selection and attack through the actor's existing
control interfaces. Hit tests, ammunition, recharge, damage, action interruption
and directed transformation rules retain their normal consumers.

The supplied selectors support basic nearest-target decisions, opportunity
selection with spaced ordinary attack starts, and continuous requests with
active evasive positioning. An accepted ordinary action starts its interval.
Changing weapons or a rejected press cannot reset that interval. Active melee
and special actions keep their existing owner until completion or interruption.

The server can select a validated `combatcontent:script-ai/1` package per
difficulty through `capsulearena.ai.script.easy`, `capsulearena.ai.script.medium`,
or `capsulearena.ai.script.hard`. Set the property to the directory containing
the package manifest. Each match runs its own Lua 5.0.3 VM, and each actor life
has its own script state. When a package declares actor profiles, the selected
unit and its forms must already be available through the room's content packs.

The package must declare every host callback it uses. The host validates the
required callbacks and the script hashes before the match. Scripted lock,
movement, weapon selection, combo, and attack requests pass through the same
combat controllers as player input. Exact behavior depends on the package's
bindings, actor profiles, and the match's map data.

### Space pursuit / 太空追击

An authored space map supplies its play extents, lower death plane, raw
terrain flags, and world placement. AI can pursue at its current altitude on
validated open-air edges, including routes around obstacles. Normal movement
and gravity still own the actual displacement. The server reads cells at
the actor's exact position and synchronizes the current raw flags to clients.
The released air-movement controller supplies the Jump membership used by
the retained movement pose when the bot fires in flight.

太空地图包提供活动范围、死亡地面、原始地形格和世界摆放。AI 可检查空中的路线，
绕开障碍后继续追击。实际位移由现有移动和重力系统执行。服务器按机体实际位置采样，
并将当前地形标志同步给客户端。

### Map hazards / 地图死亡区

The battle map pack may include authored death volumes and their dimension
placement. A running room applies environmental defeat when the unit's
collision bounds touch a volume. The same bounds constrain AI steps,
transport corridors and candidate fall-escape routes. Defeat and respawn
use the room's normal life rules.

对局地图包可提供死亡区和该维度的摆放记录。对局开始后，机体的碰撞体接触
死亡区会触发环境败北。AI 的行走、跳板和脱离坠落路线使用同一份边界校验，
败北和重生沿用房间规则。

A map-defeated AI actor skips the detached destruction effect and death sound.
Other actors use the alternate destruction effect and unit-owned sound.
Weapon defeats retain their ordinary presentation.
When a supported cinematic is active, map defeat records the loss and starts the
respawn clock immediately. The old unit finishes the cinematic before its ordinary
destruction event.

AI 因地图击坠时会跳过脱离机体的爆炸和击坠音效。玩家机体使用地图击坠专用
特效和音效。武器击坠沿用普通战斗表现。刀必杀或枪必杀遇到地图击坠时，
先计分并开始重生计时，机体销毁等演出结束后再播放。

### Destructible support / 可破坏支撑

A battle map pack may bind a platform identity to one or more collision cells
with `combatcontent:map-supports/1`. Falling recovery first checks that the
actor's physical support and the downward support probe refer to the same
authored platform. A fall from another block leaves normal navigation and map
defeat in effect. Existing packs without the binding use the block-contact
adapter.

地图包可以用 `combatcontent:map-supports/1` 将多个碰撞方块绑定到同一个可破坏平台。
AI 确认机体物理接触和向下探测都指向该平台后，才会在支撑消失时尝试脱离坠落。
其他方块仍使用普通移动和地图击坠流程。旧包继续使用原有方块接触判定。

### Map transport / 地图跳板

Set the server property `capsulearena.battleMapPacks` to the directory of a
pack with `combatcontent:map-transports/1` and
`combatcontent:map-transport-placement/1` documents. A placement binds the
transport coordinates to the room dimension, origin and scale. Use authored
placements for the corresponding terrain. The AI checks the launch corridor
and reachable support before committing to a jump pad. On compatible terrain
it can steer after launch and resumes the route only once it lands.

服主可用 `capsulearena.battleMapPacks` 指定带有跳板定义和地图摆放记录的外部包。
地图摆放记录绑定维度、原点和比例。AI 会检查起跳路径和落脚点，在支持的地形上
起跳后可以调整方向，实际落地后才继续原来的路线。

机器人在服务器执行。按 **B** 打开房间菜单，选择 AI 对练并选机，房主在准备界面按
**D** 切换简单、普通和困难。三档策略通过外部协议包加载，机器人使用现有的移动、
换武器和攻击入口。视线被遮挡后只保留最后观察到的位置。弹药、伤害、硬直和变形
继续由机体原有规则处理。服主可用 `capsulearena.ai.script.easy`、
`capsulearena.ai.script.medium` 和 `capsulearena.ai.script.hard` 为指定难度绑定
外部 Lua 包。服务端开局前校验脚本哈希、回调以及机体配置。每场对局独立执行脚本，
攻击、换武器和移动继续走正常的战斗控制器。
