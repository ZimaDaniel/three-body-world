![Three Body World: three suns on their orbits above a blocky sea](docs/banner.jpg)

# Three Body World

[Česky](README_CZ.md) · [Changelog](CHANGELOG.md)

**A Fabric survival mod where three suns on chaotic orbits rule your world.**

Minecraft Java **1.21.11** · Fabric Loader **0.18.1+** · Fabric API · Java **21** · version **1.1.0**

There is no ordinary day cycle and no moon. Three stars pull on each other under real-time three-body gravity. Where they are decides when it is light, and how far away they are decides whether you farm in peace, freeze, or burn.

> **Back up your world.** The climate changes terrain: ice and snow melt or vanish, water dries up, wood can catch fire.

## Screenshots

![Daytime sky over the sea with three suns: yellow, white and red](docs/screenshots/three-suns.png)
*Three suns in the sky at once: Alpha (yellow, low on the left), Gamma (white, at the top) and Beta (red, on the right; it looks pink against the daytime sky).*

![Night lake with the title Approaching: Hot Era](docs/screenshots/era-forecast.png)
*A new era is announced in advance. The chat tells you what to expect.*

![Night lake in grey haze with the title Hot Era and the hint Leather cap and boots](docs/screenshots/hot-era.png)
*The Hot Era has begun: haze moves in and the hint says what to wear.*

![Night forest with burning trees and grass dried to dirt](docs/screenshots/firestorm-night.png)
*Firestorm after dark: the last fires burn out and the grass has dried to dirt.*

## Installation

You need Minecraft Java Edition **1.21.11** and Java **21** (the official launcher brings its own Java).

### Single player

1. Install [Fabric Loader](https://fabricmc.net/use/installer/) **0.18.1 or newer** for Minecraft 1.21.11.
2. Download [Fabric API](https://modrinth.com/mod/fabric-api/versions?g=1.21.11) for 1.21.11. The mod is built against 0.141.4+1.21.11.
3. Download `three-body-world-1.1.0.jar` from [Releases](https://github.com/ZimaDaniel/three-body-world/releases). Do not take the `-sources` file, it is not a playable mod.
4. Put both JAR files into the `mods` folder:
   - Windows: `%appdata%\.minecraft\mods`
   - macOS: `~/Library/Application Support/minecraft/mods`
   - Linux: `~/.minecraft/mods`
5. Start the game with the Fabric profile. You receive the guide book when you first enter a world.

### Multiplayer

The mod is needed on **both server and client**. Put Fabric API and Three Body World into the `mods` folder of the Fabric server and of every player, in the same version.

### Removing the mod

Remove the JAR from `mods`. The vanilla sun, moon and weather return, but terrain that the climate has already changed stays changed, so keep a backup from before the installation.

## The sky

- Three suns: **Alpha** (largest, yellow, strongest), **Beta** (smallest, red, weakest), **Gamma** (medium, white).
- Their motion is simulated, not scripted. Each world seed orients the system differently.
- Day lasts while any sun is up, so days and nights differ in length.
- A sun's apparent size shows how close it is.
- Each sun has its own sunrise and sunset glow. There is no moon.
- Clocks follow the leading sun; daylight detectors and monster burning follow real starlight.

## Climate eras

The combined radiation of all three suns (even below the horizon) sets the era. The planet reacts slowly, and a warning appears about 30–60 seconds before a change. A forecast era may still never arrive.

### Stable
The safe time. Vanilla-like life, a light haze in the distance. Rain quickly turns bare dirt back into grass. After great heat, **a thunderstorm** arrives and plants new saplings where trees are missing. Rain also falls in savannas; only deserts and badlands stay dry. Saplings under the open sky grow three times as fast.

### Cold
- Snow instead of rain, water slowly freezes, a thin snow cover builds up.
- Without leather armour or a nearby heat source you are slowed; without any armour you also get hungry faster.
- Plants stop growing. Exposed fires go out.
- Mobs in the open are slowed; some skeletons turn into strays.
- Visible breath, cold fog, soft wind.

### Deep Freeze
- You freeze unless you wear leather, stand by a heat source or hide deep underground.
- Water freezes fast, snow piles up to a full block.
- Exposed crops die. Skeletons in the open turn into strays.
- Howling wind and thick frost fog.

### Heat
- Bare head in strong sun: nausea. Water or milk relieve it for a while.
- Bare feet on hot ground: small damage. Metal armour overheats and slows you.
- Snow and ice disappear, small pools evaporate, vegetation turns yellow.
- Plants stop growing (sugar cane and cactus grow faster). Dried oaks drop no apples.
- Creepers may set off on their own; they first run for water or away from shores.

### Firestorm
- Direct daylight sets you on fire after a few seconds. Fire Resistance helps; so does any solid roof. **Glass does not.**
- Shallow water scalds, deeper water is a refuge. Placed water evaporates under the open sky, and streams fed by a single source dry up.
- Grass dries to dirt, trees and wooden builds can ignite in direct sunlight. At night exposed fires go out. Logs left without support fall. A bed protects its surroundings.
- Some exposed stone turns to magma and enclosed sand to lava (reverted afterwards; scooped lava is not replaced).
- Creepers explode one after another, and TNT with little cover ignites.
- Magma cubes, rare blazes and very rare ghasts appear; they drop nothing.
- Items left in the sun burn. Fish and squid near the surface boil. Animals suffer. Monsters burn by day.
- Fishing gives cooked cod and salmon.

### Chaos
Hot and cold phases alternate every 45–90 seconds, with a 10-second warning.
- The hot phase burns even at night. The cold phase is a deep freeze.
- **Gravity anomalies:** you and nearby creatures float, you are thrown off boats and mounts, and dirt, sand, gravel, snow and hay rise from the ground. Swimmers near the surface are lifted out of the water.
- Lightning strikes and explosions around players. Explosions stay at least 12 blocks away from water and ice.
- **Phantoms** take the place of ghasts.

## Survival rules

| Topic | Change |
|---|---|
| Sleeping | Sets your spawn and resets insomnia. It does not skip night or weather. |
| Shelter | Deep underground: at least 13 solid blocks overhead is safe. |
| Farming | Lit greenhouses and deep farms survive frost. Against heat you need a solid roof. |
| Bone meal | Does nothing where the climate stops growth. |
| Animals | Breeding, feeding and egg laying only in Stable eras. |
| Villagers | Stay indoors outside Stable eras and at night. |
| Wandering trader | Only arrives in Stable eras. |
| Raids and patrols | None start in Deep Freeze, Firestorm or Chaos. |
| Snow golems | Melt in Heat and Firestorm. |
| Cauldrons | Open ones freeze, thaw or boil dry. |
| Ice Spikes | Ice and snow never melt into water, they sublimate. |
| Lightning on sand | Turns it to glass. |
| Milk | Does not cure climate penalties. |
| Respawn | Short protection from the climate. |
| Nether and End | Completely unchanged. |

## What the mod changes in the game

The mod adds no blocks, items or dimensions. It changes how the **Overworld** behaves:

| Part of the game | What is changed |
|---|---|
| Sky | The vanilla sun and moon are replaced by three suns; sky colour, fog and glow follow them. |
| Light | Sky light, daylight detectors and monster burning use the light of the three suns. |
| Weather | Snow is forced in cold eras and clear sky in hot ones; a thunderstorm follows great heat. |
| Terrain | Water, ice, snow, soil, stone, sand, cauldrons and crops change with the era. |
| Plants | Growth and bone meal depend on the climate; leaves and grass change colour in heat. |
| Mobs | Burning, slowness, skeleton conversion, breeding, creepers, climate-spawned monsters. |
| Player | Cold, heat, scalding water, anomalies, 30 seconds of protection after respawn. |
| Sleeping | No longer skips night or weather. |
| Raids, trader, fishing, milk | Adjusted as described in the table above. |

**Saved with the world:** star positions and velocities, planet rotation, the current era, soil changed by heat, and stone and sand turned to magma or lava. The orbits continue after a restart.

**Game rules:** turning off `mobGriefing` prevents block damage from Chaos explosions. Climate monsters do not spawn on Peaceful difficulty.

**Compatibility:** mods and shaders that replace the sky, fog, day cycle or sleeping may conflict with this one.

## Guide book and commands

Every player receives the **Guide to the Three Suns** on first join (English and Czech).

Operator commands:

```
/climate era status
/climate era set <deep_freeze|cold|stable|heat|firestorm|chaos>
/climate era clear
/climate era phase next    (Chaos only)
/climate era guide         (another copy of the book)
```

A forced era is not saved across restarts.

## Building from source

Use JDK 21 and the included Gradle wrapper:

```bash
./gradlew build
```

The mod JAR is written to `build/libs/three-body-world-<version>.jar`. The version is set by `mod_version` in `gradle.properties`.

## Reporting bugs

Open an [issue](https://github.com/ZimaDaniel/three-body-world/issues) and attach `logs/latest.log` or the crash report, your Fabric Loader and Fabric API versions, and the list of other mods.

## Credits

Created by **Daniel Zima** · [www.labros.cz](https://www.labros.cz) · [MIT License](LICENSE) · © 2027
