# Villager Zero Dollar Club (`villager_troll`)

A comedic Minecraft **Fabric 26.4.1** prank mod featuring intimidate-to-freeload zero-dollar villager trading, persistent per-villager traits, obstacle-avoiding high-speed ground escapes, and a custom challenge advancement.

## Compatibility & Versions
- **Mod Name**: Villager Zero Dollar Club
- **Mod ID**: `villager_troll`
- **Minecraft**: `26.4.1` (Fabric, unobfuscated)
- **Fabric Loader**: `0.20.1` (`>=0.20.1`)
- **Fabric API**: `0.170.1+26.4.1`
- **Java**: **Java 25** (`>=25`)

## Key Features
1. **Normal Trading by Default & Master Toggle (`/trolltrade`)**
   - All villager trades cost their normal emerald/item prices by default.
   - `/trolltrade on` and `/trolltrade off` act as the master switch (default: **ON**), and `/trolltrade` displays the current status.
2. **Persistent Per-Villager Traits & Player-Only Whitelist**
   - Persisted across chunk unloads and world restarts using Fabric Data Attachments (`villager_troll:villager_data`):
     - **10% Stubborn Payer (`stubbornPayer`)**: Rolled once on first interaction or damage. Stubborn Payers refuse free trades even when hit and taunt the player in chat (e.g., `[Villager]: Nice try! Pay up anyway!`).
     - **Per-Player Intimidation Whitelist (`intimidatedPlayerUuids`)**: Only when a **Player** damages a non-stubborn (90%) villager is that player's UUID added to the villager's whitelist.
   - Only whitelisted players receive `$0` free trades, crossed-out prices in the trading GUI, and unlimited stock (no lockout). Other players still pay normal prices.
   - Damage from non-player sources (zombies, skeletons, fall damage, etc.) never adds anyone to the whitelist or unlocks free trades.
3. **Any-Damage Escape Split (40% vs 60%, Strictly Grounded)**
   - Triggered whenever any villager (normal or stubborn) takes damage from **any source** (players, zombies, other mobs, or environment):
     - **Mode 1 — Accelerated Vanilla Flee (60% chance)**: Triggers normal vanilla panic/flee AI sped up with a moderate `SPEED` effect (amplifier `2–4` for `4–5` seconds), with no custom velocity overrides.
     - **Mode 2 — High-Speed Obstacle-Avoiding Ground Escape (40% chance)**: Runs in a dedicated state/handler while temporarily suppressing competing vanilla navigation/look AI to prevent jitter. Uses 3–5 block fan-ray lookahead (`0°`, `±25°`, `±50°`, `±75°`, `±105°`), 12-tick detour hysteresis, smooth heading/velocity/yaw interpolation (`lerp`), clean grounded step-up/auto-vaulting over 1-block ledges and fences (never launching upward into the sky), and 10-tick anti-stuck `±90°` flank recovery. Covers **40–150 blocks** normally, or **200–260 blocks** on a **4% rare extreme trigger**, complete with frantic `SPEED` animation, `CLOUD`/`CAMPFIRE_COSY_SMOKE` dust trails, panicked sounds, English escape chat lines, and a 12-block / 50% village chain reaction.
4. **Free-Trade Breakdown Reactions & Custom Advancement**
   - Every free trade triggers angry/hurt villager sounds, `ANGRY_VILLAGER` particles, a brief hop/panic scurry, and a random English protest line in chat.
   - After **5+ free trades** with the same villager, plays a brief thunder sound effect and automatically unlocks the **`VASA Honorary Freeloader`** challenge advancement (`villager_troll:vasa_freeloader`).

## Building from Source
Make sure **JDK 25** is installed and active (`java -version` reports `25.x`):

```bash
# Linux / macOS
./gradlew build

# Windows
gradlew.bat build
```

The compiled mod JAR is generated at `build/libs/villager_troll-1.0.0.jar`.

To test locally in a development client:
```bash
# Linux / macOS
./gradlew runClient

# Windows
gradlew.bat runClient
```

## Installation
1. Install **Fabric Loader `0.20.1`** (or newer) for **Minecraft `26.4.1`** using **Java 25**.
2. Download **Fabric API `0.170.1+26.4.1`** (or newer for `26.4.1`).
3. Copy both `villager_troll-1.0.0.jar` and the Fabric API JAR into your `.minecraft/mods/` folder.

## Credits / AI Disclosure
This project was developed with AI assistance from **Gemini** and **Claude** via **Antigravity**.

## License
Licensed under the [MIT License](LICENSE).
