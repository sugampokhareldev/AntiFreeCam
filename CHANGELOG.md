# Changelog

All notable changes to AntiFreeCam will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [1.0.0] - 2026-05-22

### Initial public release

**Supported Minecraft versions:** Paper 1.21 – 26.1.2 (latest)

#### Added — Core protection
- **Packet-level chunk masking** — intercepts outgoing `CHUNK_DATA` packets via PacketEvents and rewrites sections outside the player's view window before they reach the client.
- **Surface / underground dual-mode** — automatic mode switch based on player Y, sky-light detection, and configurable threshold.
- **Vertical view window** — `min-visible-y` / `max-visible-y` for surface, `y-below` / `y-above-underground` for underground.
- **Horizontal range masking** — `x-range` / `z-range` for surface, `underground-x-range` / `underground-z-range` for underground (tighter bubble where it matters).
- **Anti-X-Ray** — palette-aware obfuscation of configurable ore/chest block types, applied to every visible section.
- **Anti-ESP** — entities outside the visibility bubble are stripped from spawn / movement / teleport packets.
- **Anti-player-ESP** — hidden players stay hidden from radar mods.
- **Tile entity stripping** — chests, shulkers, spawners, barrels stripped from masked sections.
- **Light masking** — light data zeroed for masked sections so cheaters can't infer cave structure via light leaks.
- **Fake-cave illusion** (optional) — noise-based procedural cave tunnels in masked sections so freecam viewers see plausible terrain instead of solid stone.

#### Added — Mod detection
- Plugin-message channel listener for known cheat clients (Wurst, Meteor, Future, Impact, Baritone, Xaero, Freecam, etc.).
- Configurable known-channel list.
- Optional auto-kick on detection.
- Discord webhook integration with per-player cooldown.
- In-game staff alerts via `antiesp.notify` permission.
- `/antiesp brand` and `/antiesp probe` admin commands.

#### Added — Admin tooling
- `/antiesp info` — plugin info, GitHub, and Discord support links.
- `/antiesp reload` — hot config reload, no restart needed.
- `/antiesp bypass [player]` — toggle anti-ESP bypass.
- `/antiesp xray` — in-game GUI for configuring obfuscated block types.
- `/antiesp stats` — live statistics GUI.
- `/antiesp debug` / `/antiesp debug status [player]` — toggle debug logs, open debug snapshot GUI.

#### Added — Integrations
- **LuckPerms** soft-dependency for per-group view limits (`view-limit.groups.<group>`).
- Per-world overrides (`view-limit.worlds.<worldname>`).
- Auto-bypass for OPs, spectators, and `antiesp.bypass` holders.
- `disabled-worlds` list for skipping masking entirely (Nether and End auto-skipped).

#### Added — Performance
- Palette-aware section masking — O(palette_size) pre-check (~5–15 entries) instead of O(4096) blocks.
- Public PacketEvents API used throughout the hot path — no reflection per packet.
- Adaptive chunk re-send budget (`resend.max-chunks-per-tick`) — auto-halves when TPS < 19.
- Transition lookahead + dead-zone for smooth Y-window shifts during fast vertical movement.
- Tested under simulated load for 600–800 concurrent players.

#### Added — Quality of life
- Per-category debug logging (window updates, transitions, chunk masking, entity ESP, mod detection, NMS).
- Y-window prediction based on player velocity (`transitions.lookahead-ticks`).
- Dead-zone debounce to prevent thrash during rapid movement.

---

## [Unreleased]

### Planned
- Per-biome obfuscation rules.
- Statistics persistence across restarts.
- Heatmap of mod-detection flags.
- Optional integration with major anti-cheat plugins.

---

[1.0.0]: https://github.com/sugampokhareldev/AntiFreeCam/releases/tag/v1.0.0
