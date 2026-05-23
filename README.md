<p align="center">
  <img src="Public/Images/logo.png" alt="AntiFreeCam Logo" width="200"/>
</p>

<h1 align="center">AntiFreeCam</h1>

<p align="center">
  <strong>Packet-level anti-freecam, anti-ESP, anti-X-Ray, and mod-detection plugin for Paper 1.21 – 26.1.2 (latest) servers.</strong>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-yellow.svg" alt="License: MIT"/></a>
  <a href="https://papermc.io"><img src="https://img.shields.io/badge/Paper-1.21%20--%2026.1.2-blue.svg" alt="Paper"/></a>
  <a href="https://adoptium.net"><img src="https://img.shields.io/badge/Java-21+-orange.svg" alt="Java"/></a>
  <a href="https://discord.gg/YJnufqBADF"><img src="https://img.shields.io/badge/Discord-Join-5865F2.svg" alt="Discord"/></a>
</p>

![AntiFreeCam Hero](Public/Images/hero-image.png)

AntiFreeCam intercepts outgoing chunk and entity packets at the network layer, masking everything the player can't legitimately see *before* it reaches the client. Freecam mods, X-Ray clients, ESP mods, and ore-finder utilities all stop working — they have no data to draw with.

---

## 🎬 Before vs After

See the difference AntiFreeCam makes when a freecam cheater tries to peek through walls:

<table>
  <tr>
    <td align="center"><strong>❌ Before — Cheater sees everything</strong></td>
    <td align="center"><strong>✅ After — Cheater sees nothing useful</strong></td>
  </tr>
  <tr>
    <td><img src="Public/Images/before.png" alt="Before AntiFreeCam"/></td>
    <td><img src="Public/Images/after.png" alt="After AntiFreeCam"/></td>
  </tr>
</table>

---

## ✨ Features

- **Packet-level chunk masking** — distant/out-of-view sections never leave the server
- **Anti-X-Ray** — diamonds, ancient debris, ores, and chests obfuscated client-side
- **Anti-ESP / Entity hiding** — entities outside the player's view bubble are removed
- **Anti-player-ESP** — hidden players stay hidden from radar/ESP clients
- **Fake-cave illusion** *(optional)* — freecam viewers see procedural cave tunnels instead of solid stone
- **Separate surface / underground masking** — surface looks vanilla, underground bubble is tight
- **Mod detection** — listens to plugin-message channels to flag known cheat clients (Wurst, Meteor, Future, Impact, etc.) with Discord webhook support
- **Light masking** — masked sections render dark (no false light leaks)
- **LuckPerms support** — per-group view limits via `view-limit.groups.<group>`
- **Per-world overrides** — different limits for survival / resource / event worlds
- **In-game GUIs** — `/antiesp xray`, `/antiesp stats`, `/antiesp debug status`
- **Performance optimized** — palette-aware masking, tested for 600–800 player servers
- **Auto-bypass for OPs, spectators, and permission holders**
- **Discord webhook alerts** for mod-detection events

---

## 📋 Requirements

| Requirement | Version |
|---|---|
| Paper | 1.21 – 26.1.2 (latest) |
| Java | 21+ |
| [PacketEvents](https://www.spigotmc.org/resources/packetevents-api.80279/) | 2.12.1+ (required) |
| [LuckPerms](https://luckperms.net/) | 5.4+ (optional, for per-group limits) |

### 🆕 About Minecraft's new version numbering

Starting in 2026, Mojang [changed the Minecraft version scheme](https://www.minecraft.net/en-us/article/minecraft-new-version-numbering-system) — versions now use a year prefix (e.g., `26.1.2`) instead of the legacy `1.21.x` format. AntiFreeCam supports **both naming systems** seamlessly:

| Old format (legacy) | New format (2026+) | Supported |
|---|---|---|
| `1.21` (Tricky Trials, June 2024) | — | ✅ |
| `1.21.1` – `1.21.4` | — | ✅ |
| `1.21.5` (Spring to Life) | — | ✅ |
| `1.21.6` (Chase the Skies) | — | ✅ |
| `1.21.7` (The Copper Age) | — | ✅ |
| `1.21.8` (Mounts of Mayhem) | — | ✅ |
| — | `26.1.x` (latest stable) | ✅ |

> Compiled against Paper `26.1.2.build.65-stable`. Runtime-compatible with every release in the range above.

---

## 🚀 Installation

1. Download the latest `AntiFreeCam.jar` from [Releases](https://github.com/sugampokhareldev/AntiFreeCam/releases)
2. Download **PacketEvents** from SpigotMC and place it in `plugins/`
3. *(Optional)* Install LuckPerms if you want per-group limits
4. Drop `AntiFreeCam.jar` into your `plugins/` folder
5. Start the server once — `plugins/AntiFreeCam/config.yml` will be generated
6. Tune the config to taste, then `/antiesp reload`

---

## 📸 Screenshots

### Surface view — identical to vanilla
*Players above ground see the world exactly as Minecraft intended. No masking artifacts, no missing terrain.*

![Surface View](Public/Images/surface-view.png)

### Underground player view — normal cave experience
*Legitimate underground players see caves naturally — torches light their surroundings, walls render correctly.*

![Underground Player View](Public/Images/underground-player%20view.png)

### X-Ray config GUI — `/antiesp xray`
*Toggle which ore and container blocks should be obfuscated client-side. Changes apply instantly.*

![X-Ray Config GUI](Public/Images/Xray-gui.png)

### Stats GUI — `/antiesp stats`
*Live plugin statistics: active players, chunks masked per second, mod-detection flags, performance metrics.*

![Stats GUI](Public/Images/status-gui.png)

---

## 🔧 Commands

| Command | Description |
|---|---|
| `/antiesp info` | Show plugin info, GitHub, and Discord links |
| `/antiesp reload` | Reload `config.yml` without restart |
| `/antiesp bypass [player]` | Toggle anti-ESP bypass for self or another player |
| `/antiesp xray` | Open the X-Ray block configuration GUI |
| `/antiesp brand <player>` | Show a player's client brand and registered channels |
| `/antiesp probe <player>` | Manually scan a player for cheat-mod channels |
| `/antiesp stats` | Open the live statistics GUI |
| `/antiesp debug` | Toggle debug logging |
| `/antiesp debug status [player]` | Open debug snapshot GUI |

Aliases: `/antifreecam`, `/afc`

---

## 🔐 Permissions

| Permission | Default | Description |
|---|---|---|
| `antiesp.use` | op | Access the `/antiesp` command |
| `antiesp.bypass` | op | Bypass all Y-window masking (admins / builders) |
| `antiesp.reload` | op | Reload config / toggle debug |
| `antiesp.xray` | op | Open the X-Ray GUI |
| `antiesp.brand` | op | View any player's client brand |
| `antiesp.probe` | op | Probe any player for cheat channels |
| `antiesp.notify` | op | Receive in-game mod-detection alerts |
| `antiesp.probe.bypass` | false | Bypass mod detection on join (trusted players) |

---

## ⚙️ Configuration

`plugins/AntiFreeCam/config.yml` — full reference:

### `view-limit`

#### Surface vs Underground modes
The plugin uses two different visibility windows based on player Y position.

```yaml
view-limit:
  # SURFACE (playerY >= underground-y-threshold) — fixed absolute band
  max-visible-y: 320     # Top of visible band
  min-visible-y: 62      # Bottom of visible band

  # UNDERGROUND (playerY < underground-y-threshold) — relative window
  underground-y-threshold: 60     # Below this Y -> underground mode
  y-below: 16                     # Visible blocks below player
  y-above-underground: 14         # Visible blocks above player
```

#### Horizontal range
```yaml
  # Surface horizontal range (blocks). Match to view-distance * 16.
  x-range: 128
  z-range: 128

  # Underground tight bubble - hides distant bases/ores from freecam
  underground-x-range: 48
  underground-z-range: 48
```

#### Illusion options
```yaml
  # Fill masked sections with stone carved by fake cave tunnels
  fake-cave: false   # set true for cave illusion in freecam viewers
```

#### ESP protection
```yaml
  entity-esp: true
  player-esp: true
  entity-esp-radius: 48
  entity-esp-whitelist-decorative: true   # don't hide paintings, item frames, etc.
```

#### Other
```yaml
  light-masking: true              # Zero light data in masked sections
  proximity-sections: 1            # Safety buffer around player (sections)
  max-y-per-move-event: 8          # Anti-cheat: max Y delta per move event
  use-sky-light-detection: true    # Detect underground via sky light
  sky-light-margin: 20

  auto-bypass-ops: true
  auto-bypass-spectators: true
  bypass-permission: "antiesp.bypass"
```

#### Per-world / per-group overrides
```yaml
  worlds:
    world_nether:
      max-visible-y: 128
      min-visible-y: 0

  groups:
    vip:
      y-below: 30
      y-above-underground: 25
```

### `xray`
```yaml
xray:
  enabled: true
  hidden-blocks:
    - DIAMOND_ORE
    - DEEPSLATE_DIAMOND_ORE
    - ANCIENT_DEBRIS
    - CHEST
    - SHULKER_BOX
    # ... (full default list in config.yml)
```

### `mod-detection`
```yaml
mod-detection:
  enabled: true
  auto-kick: false
  kick-message: "&cYou have been kicked for using a restricted client."
  alert-format: "&c[!] AntiFreeCam &7- &e{player} &7flagged &8| &fchannel: &c{channel}"
  discord-webhook: ""              # Paste Discord webhook URL here
  webhook-cooldown-seconds: 30

  known-channels:
    - meteor-client
    - wurst
    - future
    - freecam
    - baritone
    - impact
    - xaero
    # ... (extend as needed)
```

### `disabled-worlds`
```yaml
disabled-worlds:
  - creative_world
  - lobby
```

### `transitions` / `resend`
```yaml
transitions:
  dead-zone-ms: 100         # Debounce for window shifts
  lookahead-ticks: 10       # Predict player Y based on velocity
  blend-enabled: true
  blend-duration-ms: 2000

resend:
  max-chunks-per-tick: 8    # Auto-halved when TPS < 19
```

---

## 🛠️ How It Works

```
Player joins / moves
        |
        v
Compute visibility window
(based on Y, world, LuckPerms group, mode)
        |
        v
Outgoing chunk packet intercepted (PacketEvents)
        |
        v
For each section in chunk:
  +- Outside x-range underground? -> fill with stone (or fake cave)
  +- Above maxY?                  -> fill with air
  +- Below minY?                  -> fill with stone (or fake cave)
  +- Inside visible band?         -> apply X-Ray obfuscation
        |
        v
Strip tile entities (chests, shulkers, spawners) outside band
        |
        v
Zero light data for masked sections
        |
        v
Forward packet to client
```

---

## 🎯 Performance

- Palette-aware section masking — O(palette_size) pre-check, ~5–15 entries typical
- Public PacketEvents API used throughout — no reflection in hot path
- Tested under simulated load for 600–800 concurrent players
- Auto-throttling: `max-chunks-per-tick` halves under TPS pressure
- Debug logging is fully toggleable per-category (no overhead when disabled)

---

## 🐛 Troubleshooting

**Players see void/black areas at distance**
→ Increase `x-range` to match your `view-distance` setting (e.g., view-distance 10 → x-range 160).

**Underground players notice walls at the edge of their vision**
→ Lower visibility is already maxed by darkness, but you can raise `underground-x-range` to 64 or 96.

**Performance issues**
→ Lower `resend.max-chunks-per-tick`, disable `light-masking`, or set `fake-cave: false`.

**Builders/admins see masking effects**
→ Give them `antiesp.bypass` permission.

**Plugin doesn't load**
→ Check PacketEvents is installed and up to date.

---

## 💬 Support

- **GitHub**: [github.com/sugampokhareldev](https://github.com/sugampokhareldev)
- **Issues**: [Report a bug](https://github.com/sugampokhareldev/AntiFreeCam/issues)
- **Discord**: [discord.gg/YJnufqBADF](https://discord.gg/YJnufqBADF) — community help and plugin support

---

## 📜 License

Licensed under the [MIT License](LICENSE) — free for any use, including commercial servers.

---

## 🙌 Credits

- Built by **[sugam](https://github.com/sugampokhareldev)**
- Powered by [PacketEvents](https://github.com/retrooper/packetevents) by retrooper
- Inspired by the constant need to keep cheaters from ruining survival servers
