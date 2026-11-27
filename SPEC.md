# ArgutusRaces — fantasy races plugin spec (Tyler-approved, 2026-11-25)

Paper plugin for the Argutus Gaming Minecraft server (Paper 26.3, ThinkPad).
Player picks a race on first join (menu). Choice is permanent; changes only via
admin command (`/race set`) — exact change rules (cost/cooldown) to be workshopped
later, does not block the build. Race tag shows in chat + tab list. Effects engine
ticks every 2s for conditional effects. ALL numbers live in config.yml (tuning
needs no recompile).

## Human
+ 25% XP from all sources
+ Hunger drains 20% slower
- No cons (baseline)

## Elf
+ 10% movement speed (permanent)
+ Fall damage -50%
+ Arrow damage +20%
+ Night Vision in darkness
- Max health 18 (9 hearts)
- Mining Fatigue while below Y=0

## Dwarf
+ Max health 24 (12 hearts)
+ Haste I while below Y=40
+ Night Vision below Y=30
+ 15% chance ores drop double
- 8% slower movement
- Hunger drains 25% faster in surface daylight

## Vampire
+ At night: Strength I, Speed I, Night Vision
+ Lifesteal: heals 20% of melee damage dealt
+ Hostile mobs do NOT target vampires (undead trait); a mob the vampire attacks
  first can fight back
+ Hunger does not drain at night
+ BLOOD FEEDING (see below) — the real way vampires eat
- Sunlight: damage over time (NO fire/ignition) in direct sun; shade, water, or
  a worn helmet prevents it
- Normal food restores 50% hunger
- Cannot sleep

### Blood feeding (Tyler's design, 2026-11-25)
- Trigger: RIGHT-CLICK a mob or player with an EMPTY main hand (no weapon,
  nothing held — bare hand = fangs). Bite range (normal interact reach).
- The bite deals NO damage. It is a drink, not an attack.
- Cooldown: 2 seconds between sips.
- From a living mob: vampire gains 2 hunger + saturation.
- From a player: TRANSFER — 2 hunger is removed from the victim's food bar and
  given to the vampire (plus saturation). Cannot drain what the victim doesn't
  have.
- Undead give nothing: zombies, skeletons, etc. — and vampires cannot feed on
  vampires.
- Feedback: drink sound + red particles at the bite; victim gets a felt
  notification (they should know they're being fed on).
- Sipping at a full hunger bar wastes the sip.
- Melee lifesteal (health) is separate and still works on normal attacks.

## Orc
+ Max health 26 (13 hearts)
+ Melee damage +15%
+ Resistance I while below half health
- XP gain -25%
- Hunger drains 30% faster
- Bow damage -20%

## Halfling
+ Luck attribute bonus
+ 25% chance crops drop double at harvest
+ Fall damage -75%
+ Shorter mob detection range
- Max health 18 (9 hearts)
- Melee damage -15%

## Tiefling
+ Fire damage -50% (not lava immunity)
+ Night Vision in darkness
+ Hellish Rebuke: 20% chance an attacker catches fire when it hits the tiefling
- Freezes twice as fast in powder snow; double freeze damage
- Healing potions 25% less effective

## Merfolk — water tiers (Tyler's refinement, 2026-11-25)
+ Permanent water breathing; Night Vision underwater
+ OCEAN / deep water (full strength): Dolphin's Grace swim speed, trident
  damage +25%, immersion resets the dry-out clock
+ RIVERS & LAKES (partial): breathing + vision as normal, immersion resets
  dry-out, but NO Dolphin's Grace and trident bonus only +10%
+ RAIN (mercy tier): pauses the dry-out clock (never resets it), Speed I on land
- DRY-OUT: after 5 minutes out of water -> Weakness I + Slowness I until the
  merfolk is immersed in real water again

## Demon
+ Fully immune to fire and lava (swims in lava)
+ Strength I while in the Nether
+ Melee hits set targets on fire
- WATER IS ACID: damage over time while in water or out in rain; splash water
  bottles also hurt
- Slowness I in cold (snow/ice) biomes

## Aarakocra (bird race — Tyler's addition, 2026-11-25)
+ FLIGHT: can take off and fly (creative-style), gated by the cons below
+ Slow Falling whenever airborne and not flying — a fall never kills you
+ Dive Bomb spell (below)
- Max health 12 (6 hearts) — hollow bones
- Flight burns hunger fast (flying is exercise); grounded when starving
- No flight in medium/heavy armor (diamond or netherite pieces ground you)
- No flight in rain — wet wings
- Weakness I deep underground (below Y=20) — sky creatures hate the deep earth

## Spells (one signature active per race)
CASTING: sneak + right-click with an empty hand. Aimed spells go where the
player is looking. No mana — cooldowns only, all values in config. (Vampire
feeding stays plain right-click, no sneak — no conflict.)
- Human — RALLY: heal 6 HP, Speed I for 10s. Cooldown 90s.
- Elf — ENTANGLE: root the target you're looking at (within 12 blocks):
  total immobilize for 3s. Cooldown 60s.
- Dwarf — STONEFORM: Resistance III + Slowness I for 6s. Cooldown 90s.
- Vampire — SUMMON THRALL: summon a random hostile mob that fights for you
  for 30s (pool: zombie, husk, drowned, zombie villager, skeleton, stray,
  spider, cave spider, witch, pillager — NEVER creeper, NEVER enderman).
  One active summon at a time; recasting replaces it. The thrall never targets
  the vampire, drops no loot and no XP. Cooldown 90s.
- Orc — WAR CRY: Strength II + Speed I for 8s; allies within 8 blocks get
  Strength I. Cooldown 90s.
- Halfling — VANISH: Invisibility for 6s, breaks if you attack. Cooldown 75s.
- Tiefling — INFERNO: ignite every enemy within 5 blocks and deal fire
  damage. Cooldown 75s.
- Merfolk — TIDAL SURGE: radial knockback + Slowness on enemies within
  6 blocks, and resets your own dry-out clock. Cooldown 60s.
- Demon — FLAME LEAP: blink forward up to 10 blocks; arrival ignites the
  ground and nearby enemies. Cooldown 60s.
- Aarakocra — DIVE BOMB: while flying, dive at a target — next melee hit
  within 3s deals +100% damage and heavy knockback. Cooldown 45s.

## Treant (11th race — approved 2026-11-25)
+ Photosynthesis: in direct sunlight, hunger slowly refills (+1 per 8s) and
  never drains
+ Regeneration I while rained on
+ VERDANT PRESENCE (signature power): crops and plants within 8 blocks of a
  treant grow faster — the garden literally thrives around them
+ Bark hide: max health 22 (11 hearts)
+ Spell — BLOOM: heal allies within 6 blocks for 4 HP and bonemeal-burst all
  crops/plants in the radius. Cooldown 75s.
- Fire damage +50% and burns longer; axes deal +25% damage to treants
- Light-dependent: without sunlight (night, underground), hunger drains 2x
  as fast

## Approved additions (Tyler, 2026-11-25 — "yes to all")
1. INFORMED PICK MENU: the race-selection GUI shows each race's FULL rundown
   (pros AND cons) with a confirm step before the choice locks.
2. STARTER KITS, granted once when a race is picked: human = bread + torches;
   elf = bow + arrows; dwarf = iron pickaxe; orc = stone axe + leather armor;
   halfling = bread + shears; vampire = black-dyed leather armor set;
   tiefling = flint and steel; merfolk = bucket + fishing rod; demon = golden
   sword; aarakocra = Feather Falling leather boots; treant = sapling +
   bone meal.
3. ADMIN TOOLKIT: /race set <player> <race>, /race info <player>,
   /race reload (config reload without rebuild).

## Open items
- Race-change rules beyond "admin command only" — workshop later (Tyler).
- Server whitelist: NONE by Tyler's decision 2026-11-25 — the address stays
  inside the Argutus server only.
