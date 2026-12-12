# Oroborus Gem — MYTHIC (Paper 1.21.11)

A standalone companion plugin for Minecraft Java servers running **Paper 1.21.11** with **Java 21**. It adds the **Oroborus Gem**, a green beveled gem with a two-tone green name and a gold **MYTHIC** rarity label.

> **Bliss compatibility:** This is a companion plugin, not an edit of Bliss SMP's private gem registry. It can run alongside other Paper plugins, but it will not automatically appear in another plugin's private gem picker unless that plugin exposes an integration API.

## Latest update — v1.5.0

- **Serpent's Grace:** While the gem is in the offhand, melee hits inflict **Poison II for 5 seconds**, in addition to Speed I and poison cleansing.
- **Venom Cloud:** The green fog expands to a **10-block radius**. It applies **Poison III and Slowness II for 30 seconds** after a target's most recent exposure and returns **50% lifesteal** from damage dealt to marked, poisoned targets.
- **Oroborus Restricter:** Replaces Ouroboros Coil. Sneak + right-click arms the next melee hits for **5 seconds**. Hitting a player locks them out of **wind charges, shields and ender pearls for 8 seconds**. Cooldown: **26 seconds**.

Existing config files are upgraded to v4. A previous default 6-block cloud radius is migrated to 10 blocks, while other custom radius values are preserved.

## Abilities

### Serpent's Grace — passive
Keep the Oroborus Gem in your **offhand**. You receive **Speed I**, and the plugin removes Poison from you once per second. Your direct melee hits inflict **Poison II for 5 seconds** on living targets. Passive poison on other players follows the `affect-players` setting.

### Venom Cloud — active
Hold the gem in your **main hand** and **right-click** while not sneaking. The gem releases a thick cloud of dark smoke mixed with bright emerald and deep forest-green particles. The fog expands over **5 seconds** to a **10-block radius**. Living targets caught inside repeatedly receive **Poison III for 30 seconds** and **Slowness II for 30 seconds** after their most recent exposure. While a target remains marked by the cloud and poisoned, **any damage they take** heals the caster for **50% of that damage**. Cooldown: **14 seconds**.

### Oroborus Restricter — active
Hold the gem in your **main hand** and **sneak + right-click**. This arms Restricter for **5 seconds**. During that window, every successful melee hit on another player seals their use of **Wind Charges, Shields and Ender Pearls for 8 seconds**. The plugin blocks right-click use, cancels wind-charge/ender-pearl launches, blocks pearl teleports already in flight, and applies visible vanilla item cooldowns. Cooldown: **26 seconds**.

Both active abilities affect players by default. Set `affect-players: false` to prevent effects against other players (mobs can still be poisoned by the passive and cloud).

## Commands

- `/oroborus give <player> [amount]` — give a player the Mythic Oroborus Gem (1–64).
- `/oroborus reload` — reload the plugin configuration.
- `/oroborus help` — show controls and commands.

Permission: `oroborus.admin` (OP by default).

## Configuration

The file `plugins/OroborusGem/config.yml` is generated on first startup.

```yaml
config-version: 4
passive-poison-seconds: 5
passive-poison-level: 2
venom-cloud-radius: 10.0
venom-cloud-duration-seconds: 5
venom-cloud-poison-seconds: 30
venom-cloud-poison-level: 3
venom-cloud-slowness-seconds: 30
venom-cloud-slowness-level: 2
venom-cloud-lifesteal-percent: 50.0
venom-cloud-cooldown-seconds: 14
oroborus-restricter-activation-seconds: 5
oroborus-restricter-lock-seconds: 8
oroborus-restricter-cooldown-seconds: 26
affect-players: true
```

## Build the plugin JAR

The source project targets the Paper API `1.21.11-R0.1-SNAPSHOT` and Java 21. The included GitHub Actions workflow builds it automatically:

1. Upload the contents of this project folder to your GitHub repository (include `.github/workflows/build.yml`).
2. Open the repository's **Actions** tab.
3. Select **Build Oroborus Gem** and run the workflow (or push a commit to start it automatically).
4. Open the completed run and download the `OroborusGem-Paper-1.21.11` artifact. The plugin JAR is inside.

The build requires internet access so Gradle can download Paper API from PaperMC's Maven repository. This environment does not currently have Gradle installed, so the updated source has **not** been compiled into a JAR here.

## Install

1. Put `OroborusGem-Paper-1.21.11-1.5.0.jar` in the server's `plugins/` folder.
2. Restart the Paper 1.21.11 server.
3. Install the included resource pack on clients. Keep `pack.mcmeta` at the root of the resource-pack ZIP. Without the pack, the item still works but looks like a normal emerald.
4. Give the gem with `/oroborus give <player>`.

For a public server, host the resource-pack ZIP at a direct HTTPS download URL and configure `resource-pack=` in `server.properties` so players are prompted to install it.

## Files

- `src/` — plugin source and configuration.
- `resource-pack/` — 1.21.11 item model and custom green gem texture (without a snake emblem in the center).
- `.github/workflows/build.yml` — cloud build workflow.

This is a fan-made companion project and is not an official Bliss SMP product.
