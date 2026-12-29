# Full Stop! Changelog

## 2.0.25 (2026-12-29)

### Fixed
- A fast ram between two ships breaks blocks every time. Before, a crash that reached the game a moment late found no block on the ship that was knocked away.

## 2.0.24 (2026-12-28)

### Fixed
- Ship weight settings taken over from WeightRS stay. Before, the game could write the defaults back right after the import.
- Clarity, Vertigo and Acclimation have icons and descriptions.
- A ship made of a single sticky piston is no longer thrown sideways when the piston pulls back.
- Getting out of a car or boat on a moving ship no longer slides you across the deck.
- Players standing on slime or honey are no longer thrown off now and then when a fast ship brakes hard.
- Standing on slime aboard a moving ship no longer slides you backward off the deck.
- Slime on another ship, or on a lower deck of a moving one, bounces you the right way.
- In singleplayer, arrows and other projectiles skip off slime as often as on a server.
- On a cruising ship its rotors and doors no longer hit you with the whole ship's speed.
- Boarding a boat in mid-air off a moving ship no longer throws you back when you get out later.
- Getting up from a seat on a very fast ship no longer kills you now and then, over a slow connection above all. The seat you left, or the cockpit wall, hit you at the ship's speed.
- On a fast ship you and a boat or mob beside you are no longer flung apart.

### Changed
- Needs Camafy 0.1.170.

## 2.0.23 (2026-12-23)

### Fixed
- Riding a fast ship or a spinning rotor no longer tilts the camera for things that stand still nearby.

## 2.0.22 (2026-12-23)

### Changed
- Jumping on a moving ship no longer shakes you or throws you back. New server options: `jumpsRideTheDeck` and `deckWind`.
- Thin air runs out slowly just above the clouds and faster the higher you climb. New server options: `highAltitudeStartSeconds` and `highAltitudeTopLevel`.

### Fixed
- Standing in a closed room of a ship no longer hurts when the ship sets off, stops or turns.
- A ship that speeds up no longer throws you into a wall right beside you.
- A cabin's roof no longer pushes you aside when you jump.
- The camera no longer tilts for the ship you are riding.

## 2.0.21 (2026-12-19)

### Added
- Minigames and safe areas can stop players from falling through loose blocks, breaking blocks on impact and taking impact damage. Rules: `block_phasing`, `impact_block_breaking`, `impact_damage`.

### Fixed
- A boss's own leaps, slams and shots no longer break blocks, and its slams don't hurt it. Server option: `bossesKeepTheirArenas`, entity tag: `#fullstop:arena_bosses`.
- Mobs that live in airless worlds, golems and summoned weapons no longer die in a vacuum. Server option: `airlessLifeSpared`, entity tag: `#fullstop:needs_no_air`.

## 2.0.20 (2026-12-16)

### Fixed
- Teleporting mobs and pets no longer tilt the camera.
- An arrow shot past you from behind tilts the camera again.

## 2.0.19 (2026-12-15)

### Added
- Your own impacts no longer break blocks in your claim or your party's (Open Parties and Claims). Server option: `ownClaimImpactsSpared`.
- Claim owners can turn this off with the claim option `claims.protection.ownImpacts`.

### Changed
- Mobs that take no fall damage in vanilla take no landing damage. Server option: `vanillaFallImmunityHonoured`.
- Flying and floating mobs take no impact damage. The entity tag `#fullstop:kinetic_immune` lists them.

### Fixed
- A complete space suit with oxygen lets you breathe in thin air and deep water. Server option: `spaceSuitsGiveAir`.
- A space suit with an empty tank no longer protects you from a vacuum.
- The weight of riders on a ship no longer flickers.

## 2.0.18 (2026-12-13)

### Added
- Landing on bosses, summons, pets, villagers, endermen and small mobs no longer makes you ride them.
- New entity tags `#fullstop:riding_blacklist` and `#fullstop:riding_allowed`.
- New server options: `entityRidingBlacklist`, `entityRidingAllowed` and `entityRidingRulesOff`.
- New command: `/fullstop rideable <targets>` tells whether a landing would ride an entity, and why not.

### Fixed
- A mob that jumps or flies into you from below no longer picks you up.
- Riding a horse or camel up steps no longer causes a blackout.

## 2.0.17 (2026-12-13)

### Changed
- A mace smash that hits spares you the fall, as in Minecraft 1.21 (Trials Chambers). Server option: `maceSmashSparesTheFall`.

## 2.0.16 (2026-12-12)

### Added
- A blackout also muffles the voices of Simple Voice Chat. Client option: `voiceChatMuffle`.

### Changed
- Kinetic Protection reduces the bonus damage of a fast attacker and leaves the weapon's damage alone. Server option: `kineticProtectionAttackSpeed`.
- Kinetic Protection on a helmet reduces the fall bonus of a mace smash. Server option: `kineticProtectionMaceSmash`.

### Fixed
- Breach no longer cancels Kinetic Dampening and Reflective on a mace hit (Trials Chambers).

## 2.0.15 (2026-12-09)

### Added
- The camera tilts a little when something flies past you very fast. Client options: `flybyTilt` and the other `flyby` keys.

## 2.0.14 (2026-12-08)

### Fixed
- Bodies enlarged by Pehkui no longer hurt themselves or black out by walking and jumping.
- Cats and other felines take no landing damage. Add more mobs to the entity tag `#fullstop:fall_damage_immune`.

## 2.0.13 (2026-12-07)

### Changed
- Moving ships break seagrass, tall seagrass and snow layers.

### Fixed
- Landing on the tip of pointed dripstone hurts, even from a hop. Walking into its side doesn't.
- Jumping into a hanging stalactite no longer hurts. Flying into it at high speed does.
- Cushions on a ship's deck soften a landing as they do on the ground.

## 2.0.12 (2026-12-07)

### Changed
- The stonecutter's effects no longer show particles around you. Server option: `effectParticles`.

## 2.0.11 (2026-12-06)

### Added
- The saw of a stonecutter hurts whoever stands on it. Its settings are in `Hazards.stonecutter` in the server config.
- Hitting your head hard gives the new Concussed effect. Server options: `concussions` and `concussionStrength`.

### Changed
- The Acrobat enchantment is now called Tumbler. Enchanted boots keep it.
- Jumps and small steps no longer play the impact sound. Server option: `impactEffectsMinSpeed`.

### Fixed
- Clarity, Vertigo and Acclimation potions show their names.

## 2.0.10 (2026-11-30)

### Fixed
- Deaths by fire, lava and magma no longer name a speed. The damage type tag `#fullstop:impact_speed` lists the ones that do.

## 2.0.9 (2026-11-29)

### Added
- New command: `/fullstop ship weight [<ship id>] on|off` decides whether a ship takes the weight of what is on it.
- Heavy items thrown at glass crack or break it. Server options: `thrownItemsBreakGlass` and `thrownItemGlassBreakJoules`.

### Changed
- Falls hurt about as much as in vanilla. Server options: `fallCurve`, `safeFallDistance` and `minimumFallDamage`.

### Fixed
- Deaths on spikes, cacti and berry bushes right after a fall name your speed.

## 2.0.8 (2026-11-29)

### Fixed
- Fixed a server crash when a ship broke plants with LuckPerms and Open Parties and Claims installed.

### Changed
- Vanilla Backport's cushions bounce you like a bed.

## 2.0.7 (2026-11-28)

### Fixed
- Impacts no longer hurt more while the server lags with Smooth Movement installed. Server option: `stretchedTicksFollowed`.

### Changed
- Seats, sofas and stools soften a landing and bounce you like a bed. Add more to the tag `#fullstop:springy`.

## 2.0.6 (2026-11-23)

### Fixed
- NPCs without AI take impacts like any mob if they carry the scoreboard tag `fullstop_body`.

## 2.0.5 (2026-11-23)

### Fixed
- A huge pile of projectiles in one place no longer freezes the server.

## 2.0.4 (2026-11-22)

### Fixed
- The field of view no longer snaps at the end of a hard stop or landing.
- A block broken by an impact drops only what breaking it by hand would. Server option: `impactDropsFollowTools`.
- Landing in Dimensional Doors' Limbo is harmless. Server option: `limboLandingsHarmless`.
- Fall protection given by other mods works. Server option: `fallCushionsHonoured`.

## 2.0.3 (2026-11-21)

### Removed
- The Rebound boots enchantment. Boots that had it keep their other enchantments.

## 2.0.2 (2026-11-16)

### Added
- New boots enchantment Acrobat: a chance to roll out of a landing for half the damage, or to take none.
- New boots enchantment Stomp: a creature you land on takes part of your landing damage.
- New boots enchantment Rebound, removed again in 2.0.3.
- Acrobat and Stomp are tuned in the `Enchantments` section of the server config.

## 2.0.1 (2026-11-15)

### Added
- Valkyrien Skies ships have weight, crash into terrain, mobs and each other, bounce off slime and stick to honey. WeightRS is now built in.
- Create contraptions, gears, water wheels and flywheels push, hurt and break things.
- Mid-air collisions, riding what you land on, sonic booms, craters, airless space, the Potion of Acclimation and a tab of advancements.

### Changed
- Full Stop needs Camafy, which also decides how much everything weighs (`config/camafy-weight.toml`).

## 2.0.0 — Minecraft 1.20.1 (Forge)

A full rework of the mod.

- Block tags such as `fullstop:fragile`, `fullstop:cushioning`, `fullstop:phaseable` and `fullstop:engulfing` decide how blocks react to impacts.
- Fast bodies pass through leaves and get stuck in sand, gravel and snow. Unsupported slime and honey fall.
- High g-forces cause blackouts. New effects and enchantments come with them.
- Thin air at high altitude and the pressure of deep water hurt.
