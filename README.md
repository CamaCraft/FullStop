[<img alt="Mod Loader: Forge" src="https://img.shields.io/badge/loader-forge-1976d2?style=flat-square"/>](https://files.minecraftforge.net/)
[<img alt="Curse Forge" src="https://cf.way2muchnoise.eu/1118198.svg?badge_style=flat"/>](https://www.curseforge.com/minecraft/mc-mods/full-stop)
[<img alt="Discord" src="https://img.shields.io/discord/824044029502292011?style=for-the-badge&logo=discord"/>](https://discord.gg/c9DshjA8jF)

<img src="https://raw.githubusercontent.com/Camawama/FullStop/main/src/main/resources/fullstop.png" alt="Mod Logo" width="128" height="128">

# Full Stop!

Full Stop! makes velocity dangerous. Every sprint, dive, crash and fall is measured, and the world pushes back: walls hurt at speed, blocks crack and shatter under hard impacts, boats skip across water, sand swallows divers whole, and the sky runs out of air if you climb too high. Vanilla fall damage is replaced entirely. Forge 1.20.1, both sides. Inspired by [Collision Damage](https://www.curseforge.com/minecraft/mc-mods/collision-damage) by fonnymunkey; started as a fork of [Velocity Based Damage Deluxe](https://www.curseforge.com/minecraft/mc-mods/velocity-based-damage-deluxe) by kawaiicakes. [CurseForge](https://www.curseforge.com/minecraft/mc-mods/full-stop) · [Modrinth](https://modrinth.com/mod/full-stop!-). Still in beta: report bugs on the issue tracker.

## Install

The jar into `mods` on the server and every client, with [Camafy](https://github.com/Camawama/Camafy) 0.1.134 or later (below 0.2), mandatory. Optional, used when present: Valkyrien Skies 2.4.11 (ship weight, collisions, riders), Gravity Unbound (gravity frames), Create (contraptions, gears and water wheels), Iron's Spells 'n Spellbooks, Dimensional Doors; VS Genesis' space and Ad Astra's planets are read through Camafy. Config: `<world>/serverconfig/fullstop-server.toml`, `config/fullstop-client.toml`. Entity weights are Camafy's (`config/camafy-weight.toml`).

## Features

### Kinetic physics
- **Kinetic damage** from the measured stopping force: mass, speed, direction, block hardness and armour. A landing costs what vanilla charges for the fall that lands at its speed: nothing up to 3.5 blocks, then a point a block, scaled by what you land on; a body thrown or slammed down is billed for the height its speed needs (`fallCurve` VANILLA or LINEAR, `safeFallDistance`, `minimumFallDamage`; `fallDamageMode` KINETIC or VANILLA_PARITY). Attacks deal more moving toward the target and less retreating.
- **Kinetic block breaking**: fast, heavy bodies crack and shatter blocks; glass gives way easily, ice cracks in tiers (the cracks persist and save unless `crackHealSeconds`), a wide body leaves a hole its footprint's width and a bowl below (`impactCraters`, `impactCraterMaxRadius`, `impactCraterMaxDepth`). Thrown and dropped items crack and break glass by their weight and speed, and the thrower is who breaks it (`thrownItemsBreakGlass`, `thrownItemGlassBreakJoules`). A block broken by a body drops what mining it bare-handed would (`impactDropsFollowTools`). Under server lag a body is billed at its real speed (`stretchedTicksFollowed`).
- **Phasing and engulfment**: at speed you punch through leaves and dive into sand, gravel or snow, which bleed off your speed and bury you (`phaseMinimumSpeed`).
- **Gravity-affected blocks**: slime and honey fall like sand when unsupported and cling to neighbours on any face (`enableGravityBlocks`); never on a ship or in zero gravity.
- **Entity collisions** (`Entity Collisions`): bodies meeting faster than 10 m/s trade momentum by mass and each takes the damage of the speed it lost; every projectile meets every other in flight (`Projectile Collisions`); falling blocks collide at their mass. Landing on a mob, boat or minecart at a jump's speed rides it (`Entity Riding`: the mob panics and bolts; crouch to drop on without mounting).

### The world reacts
Sprint into doors and gates to fling them open, crash into note blocks, ring bells, press wooden buttons by running into them, turn grass to path by landing hard (`kineticDoorOpening`, `kineticNoteBlocks`, `kineticBellRinging`, `kineticButtonPressing`). Falling sand strips logs and scrapes copper (`sandBlasting`). Bounce off slime in any direction, walls and ceilings included, with an optional camera turn (`slimeBounce`; client `rotateCamera`, `rotateCameraOnlyWhenFlying`). Beds and honey have their own landings; seats, cushions, sofas and stools (`#fullstop:springy`, blocks and entities) land as beds do. Skim across water at a shallow angle, dive clean, or belly flop (`bellyFlopFactor`, `sprintingBellyFlops`). Honey and soul sand slow you beside them too. Powder snow, cobwebs and berry bushes cushion a fall (`#fullstop:catching`, `stuckBlocksCushion`). The stonecutter's saw cuts whoever stands on the blade (the strip across the middle of its top; the edges are safe): half a heart every half second, a slow, the saw's sound and configurable effects, Majrusz's Progressive Difficulty's Bleeding by default where that mod is installed (`Hazards.stonecutter`: `enabled`, `damage`, `intervalTicks`, `hurtsMobs`, `slownessTicks`, `slownessAmplifier`, `sound`, `soundVolume`, `effects` as `<id>:<amplifier>:<ticks>`, given without their swirls unless `effectParticles` is on (Majrusz's blood drops stay); death message "was cut up by a stonecutter"). A body's own impact plays the block's fall sound and throws its chips only from `impactEffectsMinSpeed` (12 m/s lost: a fall of 3 blocks or more, as vanilla; a jump, a step down a block or a walk into a wall are silent).

### The body reacts
Speed blows fire out (`windPutsOutFire`). Sustained high G brings tunnel vision, muffled sound and blackout; spinning long makes you dizzy (`enableGForceEffects`, `minGForceThreshold`, `maxGForceThreshold`, `spinNauseaThreshold`, `spinNauseaTurns`). Air thins at altitude and deep water crushes you from `deepWaterStartDepth` (63 blocks of still water overhead) and `pressureDamageDepth` (95), by the liquid's density and the local gravity (`Pressure Simulation`, `pressureByWeight`). Respiration is renamed Better Breathing and slows thin-air suffocation. Death messages name the fatal speed, for deaths a spike, cactus or bush deals right after a slam too (`#fullstop:impact_speed`; `deathMessageAppend`).

- **Effects**: Clarity (resists G effects), Vertigo (amplifies them), Sprain (a limp after a hard landing), Concussed (a head-first impact that hurts, a ceiling flown or bounced into: dizzy while it lasts, blind for a moment, g-forces felt as under Vertigo; longer and stronger the harder the blow; `concussions`, `concussionStrength`), Acclimation (the high-altitude Water Breathing; brewed with a phantom membrane).
- **Attributes**: Kinetic Dampening (reduces impact damage; leather gives some) and Lung Capacity.
- **Enchantments**: Pullback (the opposite of Knockback), Reflective (armour that throws kinetic energy back), Kinetic Protection (armour against impacts), Tumbler (boots I to III, registry id `fullstop:acrobat`: a chance to roll out of a landing for half its damage, or rarely land perfectly for none; `Enchantments` section) and Stomp (boots I to III: land on a creature and it takes 20/40/60 percent of your landing's damage, which you are spared).

### Valkyrien Skies
- **Ship weight** (`Ship Weight`; formerly the WeightRS mod, whose settings import): what stands on a ship weighs it down, jumping off kicks it, landing on it slams it, as a two-body exchange with the ship's effective mass where you stand. `/fullstop ship weight on|off` switches it per ship.
- **Ship collisions** (`Ship Collisions`): a moving ship knocks away and hurts what it hits (the seated pilot gets the credit), crushes what it pins, collides with whatever runs into it as two bodies, and crashes into terrain the way its materials say: at each contact the weaker block gives, by toughness = hardness x (VS mass / 1000 kg)^`massInfluence`, paid from the ship's kinetic energy (`breakMinSpeed`, `terrainEnergyFraction`, `breakCostMultiplier`, `shipVsShipBreaking`, `mutualBreakRatio`, `crushPinnedShips`, `shipShoveLimit`, `shipClashSweep`). Hulls are solid at any speed (`solidHulls`). Ships plough through canopies and soft plants (`sweepVegetation`, `sweepMinSpeed`, `sweepPlacedLeaves`); every impact sounds like both blocks that met (`impactSounds`). Soft hull blocks hit softly (`#fullstop:cushioning`, `softStrikeDamage`). Ships joined by VS joints, honey glue or Camafy's joints are one machine and never crash into each other.
- **Slime and honey ships**: slime hulls and floors bounce ships back at `slimeRestitution`; honey sticks and glues the two where they touched until pulled apart harder than `honeyGlueStrength` (`honeyGlue`, `honeySoftening`).
- **Ship riders** (`Ship Riders`): what rides a ship keeps the momentum the ship loses when it stops, lurches or spins up harder than riders can hold (`deckMomentum`, `deckGrip` 9.81, `deckThrowLift`, `deckMomentumSeated`, `releaseLeavingRiders`); a steady turn carries them round; riders anchored to the deck (slime, honey, Gravity Unbound's plating, Surface Cling) stay put.
- **Punch a ship** (`punchShips`, `punchShipImpulse`, `punchShipEnchantBonus`), **TNT goes off on impact** (`tntImpacts`, `tntImpactMinSpeed`, `tntImpactInstantSpeed`), **pistons move ships** (`pistonsPushShips`, `pistonShipReaction`, `pistonPushMassKg`), **hulls press buttons and plates** (`shipRedstone`, `shipWeightedPlateKgPerSignal`), **sonic booms** from a hull past 343 m/s and a supersonic rotor's roar (`shipSonicBooms`). Crashes work on every VS physics backend (PhysX and Jolt through VS's collision events, KRUNCH_CLASSIC through Camafy's detection).
- Tags: `#fullstop:ship_unbreakable`, `#fullstop:ship_sweepable`, `#fullstop:ship_immune`, `#fullstop:bouncy`, `#fullstop:gluey`, `#fullstop:sticky`.

### Create
With Create (`enableCreateCompat`, `Create` section): every moving contraption strikes what it runs into as a ship's hull does (`contraptionImpacts`, `contraptionDamageMultiplier`, `gentlePushSpeed`), breaks or is broken by terrain and ships (`contraptionTerrainImpacts`, `contraptionBlocksBreak`), loads its network with stress and jams against what won't give (`contraptionImpactStress`, `contraptionStressPerImpact`); Create's own train damage stands down (`contraptionsReplaceTrainDamage`); standing on a turning bearing turns your view with it (`contraptionRidersTurn`); supersonic arms boom (`contraptionSonicBooms`). Meshing gears draw in and crush whoever is caught in their nip and jam under the body (`gearHazards`, `gearPullStrength`, `gearDamage`, `gearMinRpm`, `gearJamStress`, `gearFlingSpeed`); a single fast gear flings; water wheels sweep you off and hold you under (`waterWheelHazards`, `waterWheelHoldSeconds`); gears push ships and cars (`gearsPushShips`, `gearsPushVehicles`). Death messages per kind ("was caught in the gears", "was hit by Steve's train"). Tag `#fullstop:contraption_immune`; damage type `fullstop:contraption`.

### Compatibility
- **Gravity Unbound**: impacts are measured in your gravity frame; momentum exchanged with the mod stays in world space.
- **Zero and low gravity** through Camafy (Gravity Unbound's fields, VS Genesis' space, Ad Astra, the `forge:entity_gravity` attribute): in zero gravity nothing is a fall, a floating body weighs nothing on a ship, loose slime and dripstone don't fall; on the Moon grip, lift and weight are a sixth.
- **Movement mods**: what another mod scripts (MKW's karts, grapples, meteors) is claimed through Camafy's `PhysicsOwnership` and left alone; a Camafy NPC tagged `fullstop_body` is a body like any mob.
- **Iron's Spells 'n Spellbooks**: its slam damage stands down for Full Stop's on the same hit (`ironsSpellbooksSlamDamage`). **Dimensional Doors**: landings in Limbo are harmless (`limboLandingsHarmless`); a fall distance a mod set below zero is a cushion (`fallCushionsHonoured`).
- **Tags**: fragile, crackable, cushioning, phaseable, engulfing, gravity-affected, slowing and the rest are block tags under `data/fullstop/tags/`; `fullstop:physics_blacklist` keeps entities out of the physics, `fullstop:physics_projectiles` opts modded projectiles in.
- **Debug**: F3+V draws the collision rays (red hits, yellow touching, green clear; ship hits in magenta), a moving ship's rays, projectiles' swept paths, each contraption's coming path and each gear's catch ring.

### Advancements
A tab of its own, each earned by something Full Stop judged: Ouch, that hurts! (first kinetic damage), Terminal velocity (a landing at 50 m/s survived), Belly flop, Bouncy (slime at 20 m/s), Crater maker, Hit by a ship, Flattened (killed by a ship, hidden), Boom (a sonic boom), Thunderscreech (ten seconds near a supersonic rotor), Mid-air collision (two of your projectiles meeting). The triggers are criteria `fullstop:<name>` a data pack can reuse.

## Commands

`/fullstop` (alias `/weightrs`) needs operator level 2, or `fullstop.command.fullstop` from a permissions mod (LuckPerms, through Camafy's `Permissions`).

| Command | What it does | Node |
|---|---|---|
| `/fullstop weigh <targets>`, `/fullstop weigh held` | Camafy's weight of entities or the held item | `fullstop.command.fullstop` |
| `/fullstop ship info` | The nearest ship's mass, motion, grace and weight switch | `fullstop.command.fullstop` |
| `/fullstop ship weight [<ship id>] on\|off`, `... list` | Whether a ship takes the weight of what is on it | `fullstop.command.fullstop.ship.weight` |

## Configuration

`<world>/serverconfig/fullstop-server.toml`, sections `General settings`, `Kinetic Damage settings`, `Projectile settings`, `Projectile Collisions`, `Entity Collisions`, `Entity Riding`, `Bounces and booms`, `Pressure Simulation`, `Hazards`, `Enchantments`, `Ship Weight`, `Ship Collisions`, `Ship Riders`, `Create`, `Pistons`, `IronsSpellbooks`, `DimDoors`; every key is explained beside its value, and a `configVersion` carries renamed keys over (the old depth keys `deepWaterStartLevel` and `pressureDamageStartDepth`). The G-force thresholds are server settings (gameplay, shifted per player by Clarity and Vertigo). `config/fullstop-client.toml` (`Client settings`): the bounce camera only. Known incompatibility: CustomNPCs (its NPCs don't look at players).

## Building

Java 17, Forge 1.20.1: `./gradlew build` after Camafy's `./gradlew publishToMavenLocal`; the jar that bundles MixinExtras and MixinSquared is the `-all` one in `build/libs`. `./gradlew runGameTestServer` runs the gametests (`-Pcreate` adds Create's). In-game checks: `TESTING_CHECKLIST.md`; the history: `CHANGELOG.md`.

## Licence

GPL-3.0 (`LICENSE.md`): copy, distribute and modify it as long as any derivative work is GPL-3.0 too, with its source available.
