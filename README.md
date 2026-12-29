[<img alt="Mod Loader: Forge" src="https://img.shields.io/badge/loader-forge-1976d2?style=flat-square"/>](https://files.minecraftforge.net/)
[<img alt="Curse Forge" src="https://cf.way2muchnoise.eu/1118198.svg?badge_style=flat"/>](https://www.curseforge.com/minecraft/mc-mods/full-stop)
[<img alt="Discord" src="https://img.shields.io/discord/824044029502292011?style=for-the-badge&logo=discord"/>](https://discord.gg/c9DshjA8jF)

<img src="https://raw.githubusercontent.com/CamaCraft/FullStop/main/src/main/resources/fullstop.png" alt="Mod Logo" width="128" height="128">

# Full Stop!

Full Stop! makes speed dangerous. Crashes, falls and collisions hurt by how hard you stop, and the world around you cracks, breaks and bounces. It replaces vanilla fall damage.

Download it from [CurseForge](https://www.curseforge.com/minecraft/mc-mods/full-stop) or [Modrinth](https://modrinth.com/mod/full-stop!-). The mod is in beta. Please report bugs on the [issue tracker](https://github.com/CamaCraft/FullStop/issues).

## Features

- Running, flying or falling into something hurts. The damage depends on your speed, your weight, the block and your armor.
- A plain fall hurts about as much as in vanilla. Attacks hit harder when you run at your target.
- Fast and heavy bodies crack and break blocks. Glass shatters, ice cracks hit by hit, and big mobs leave craters.
- At high speed you fly through leaves and dive into sand, gravel and snow.
- Slime bounces you off any side. Beds, seats and powder snow soften a landing.
- A clean dive into water is harmless and a belly flop hurts. At a shallow angle you skip across the surface.
- Bodies and projectiles collide in mid-air. Land gently on a mob, boat or minecart to ride it.
- Crash into doors, gates, buttons, bells and note blocks to use them.
- Hard turns and stops cause tunnel vision and blackouts. Spinning makes you dizzy.
- The air gets thin high up, and deep water crushes you.
- Loose slime and honey blocks fall like sand.
- New enchantments: Kinetic Protection, Reflective, Pullback, Tumbler and Stomp. New potions: Clarity, Vertigo and Acclimation.

## With other mods

- Valkyrien Skies: ships have weight, crash into terrain, mobs and each other, bounce off slime and stick to honey. A hard stop throws you off the deck.
- Create: contraptions, gears, water wheels and flywheels push, hurt and break things.
- Gravity Unbound, VS Genesis and Ad Astra: impacts follow the local gravity. A space suit gives you air in space.
- Open Parties and Claims: your own crashes don't break blocks in your claim.
- Trials Chambers: a mace smash that hits spares you the fall.
- Simple Voice Chat: a blackout muffles the voices.
- Dimensional Doors: landing in Limbo is harmless.

CustomNPCs doesn't work with Full Stop!: its NPCs don't look at players.

## Installation

Full Stop! needs Forge 47.4 or later and [Camafy](https://github.com/CamaCraft/Camafy) 0.1.170 or later. Put both jars in the `mods` folder of the server and of every client, in the same versions.

Remove the old WeightRS mod if you have it. Full Stop! replaces it and imports its settings.

## Commands

All commands need operator level 2 or the permission.

| Command | What it does | Permission |
|---|---|---|
| `/fullstop weigh <targets>` | Shows how much entities weigh | `fullstop.command.fullstop` |
| `/fullstop weigh held` | Shows how much the item in your hand weighs | `fullstop.command.fullstop` |
| `/fullstop rideable <targets>` | Tells whether a landing would ride an entity, and why not | `fullstop.command.fullstop` |
| `/fullstop ship info` | Shows mass and motion of the nearest ship | `fullstop.command.fullstop` |
| `/fullstop ship weight [<ship id>] [on\|off]` | Switches whether a ship takes the weight of what is on it | `fullstop.command.fullstop.ship.weight` |
| `/fullstop ship weight list` | Lists the ships with their weight switched off | `fullstop.command.fullstop.ship.weight` |

## Configuration

- `<world>/serverconfig/fullstop-server.toml` has damage, block breaking, ships and Create.
- `config/fullstop-client.toml` has camera, blackout and sound effects.
- `config/camafy-weight.toml` has the weight of mobs, items and blocks.

Every option is explained in the file. These are the ones people ask for:

| Option | Default | What it does |
|---|---|---|
| `fallDamageMode` | `KINETIC` | `VANILLA_PARITY` makes impacts hurt exactly like a vanilla fall at the same speed |
| `kineticDamageMultiplier` | 1.0 | Scales the damage of all falls and crashes |
| `kineticBlockBreaking` | true | Impacts crack and break blocks |
| `ownClaimImpactsSpared` | true | Your crashes spare the blocks in your own claims |
| `enableEntityRiding` | true | Landing on a mob, boat or minecart rides it |
| `enableGForceEffects` | true | Tunnel vision and blackouts |
| `enablePressureSimulation` | true | Thin air and the pressure of deep water |
| `enableGravityBlocks` | true | Loose slime and honey blocks fall |
| `breakTerrain`, `hullDamage` | true | Ships break terrain and get damaged |
| `rotateCamera` (client) | true | Slime bounces turn the camera |
| `flybyTilt` (client) | true | Fast objects that pass you tilt the camera |

Data packs can change what Full Stop! does to a block or a mob. The tags are in `data/fullstop/tags/`:

- Blocks: `fragile`, `crackable`, `cushioning`, `phaseable`, `engulfing`, `springy`, `gravity_affected` and `ship_unbreakable`
- Entity types: `kinetic_immune` (no impact damage), `fall_damage_immune` (no landing damage), `physics_blacklist` (ignored completely), `riding_blacklist` and `arena_bosses`

## For developers

You need Java 17. Run `./gradlew publishToMavenLocal` in Camafy first, then `./gradlew build` here. Use the jar in `build/libs` that ends in `-all`.

`./gradlew runGameTestServer -PshipTests` runs the game tests. Add `-Pcreate` for Create's and `-PmaceTests` for Trials Chambers'. `./gradlew test` runs the unit tests. [TESTING_CHECKLIST.md](TESTING_CHECKLIST.md) lists what to check by hand, and all changes are in the [changelog](CHANGELOG.md).

A minigame mod can switch parts of Full Stop! off for its players through Camafy's `MatchPolicies`: `fullstop:phasing`, `fullstop:block_breaking` and `fullstop:impact_damage`.

## License and credits

GPL-3.0, see [LICENSE.md](LICENSE.md).

Full Stop! started as a fork of [Velocity Based Damage Deluxe](https://www.curseforge.com/minecraft/mc-mods/velocity-based-damage-deluxe) by kawaiicakes. It is inspired by [Collision Damage](https://www.curseforge.com/minecraft/mc-mods/collision-damage) by fonnymunkey.
