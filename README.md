# MaceRoyale

A server-side Fabric mod for mace battle royale. Drop from a happy ghast, loot chests, and fight inside a shrinking arena. Each player gets two lives. Vanilla clients can join without installing any mods.

## Server setup

Requires Minecraft **26.4.1**, Java **25**, Fabric Loader **0.20.1** or a newer compatible version, and a matching Fabric API.

1. Put MaceRoyale and Fabric API in the dedicated server’s `mods/` folder.
2. Enable PvP. Use a dedicated arena or a backup world. Keep the arena separate from survival storage, portals, and redstone builds.
3. Run these commands in the arena’s dimension, replacing the example coordinates with your own:

```mcfunction
/maceroyale map center 0 72 0
/maceroyale map bounds -96 72 -64 96 72 64
/maceroyale map chest add 2 72 2
/maceroyale map chest add 48 72 4
/maceroyale map chest add -80 72 -30
/maceroyale map check
```

Each side of the rectangle must be 16–4,096 blocks long. Bounds include both corners and ignore their Y coordinates. The center’s Y sets the reference height for drops. Leave open sky for the ghasts.

Register only regular single chests, including at least one in the core.

## Start a match

You need at least two online players. Only one match can run per server at a time.

| Command | Action |
| --- | --- |
| `/maceroyale` | Check match status |
| `/maceroyale join` | Join |
| `/maceroyale leave` | Leave |
| `/maceroyale start` | Start the match (admin) |
| `/maceroyale stop` | Cancel the match (admin) |

Disconnecting counts as leaving. Rejoining won’t reset your lives or give you another kit. You get your original inventory back when you leave, the match ends, or you log back in.

## How to play

- **Drop:** Press **Shift** to dismount, then **Jump** in midair to glide. Your chestplate replaces the temporary elytra when you land. Players on the same ghast can’t see each other.
- **Survive:** The safe zone shrinks toward the center in stages. The action bar shows the stage, time left, safe X/Z range, and remaining lives.
- **Respawn:** On your first death, you drop your gear and get a new starter kit, a regular golden apple, and another drop. On your second death, you become a spectator.
- **Loot:** Chest tiers stay fixed as the zone shrinks. Protection books get stronger from outer to middle to core. Only core chests contain enchanted golden apples, with 1–2 total per match.

### Upgrade gear

- **Diamond armor:** Pick up netherite ingots with your cursor, then click a diamond armor piece in your inventory or armor slot. Each upgrade costs one ingot.
- **Protection:** Place a match anvil on a supported block and apply a Protection book for free. No XP required.
- **Mace:** Click a mace enchantment book in a match chest. It enchants the mace in your main hand. If you aren’t holding one, you must have exactly one mace in your inventory.

During a match, you can only break short or tall grass and place match anvils. Afterward, the server restores grass and registered chest contents and removes match anvils and dropped items.

## Configuration

All paths are relative to the world folder.

- `maceroyale-arena.json`: Stop the server before editing `settings`. You can adjust shrink timing, stage sizes, damage outside the zone, loot tier thresholds, and drop height.
- `maceroyale-recovery/`: Keeps match and player data for recovery after a cancellation or crash. Don’t delete these files.
- `maceroyale-loot.json` (optional): Override `outer`, `middle`, or `core` loot. The server reads this file at the start of each match. Omitted fields keep their defaults.

Example loot settings:

```json
{
  "outer": { "minWindCharges": 4, "maxWindCharges": 8 },
  "core": { "netheriteChance": 18 }
}
```

Use `minSupplies` and `maxSupplies` for breeze rod and regular golden apple counts, and `minProtection` and `maxProtection` for Protection levels.

Chance fields accept whole percentages from 0 to 100: `breezeRodChance`, `goldenAppleChance`, `anvilChance`, `diamondArmorChance`, `maceBookChance`, and `netheriteChance`. These settings don’t change the enchanted golden apple limit.

## Build and test

```powershell
.\gradlew.bat build
.\gradlew.bat runGameTest
```

On Linux or macOS, use `./gradlew` instead of `.\gradlew.bat`.

`build` runs unit tests. `runGameTest` starts an isolated, headless Fabric world. To check rider visibility, elytra deployment, and inventory sync, use at least three vanilla clients on the same Minecraft version.
