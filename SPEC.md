# ArgutusRaces — fantasy races plugin spec (Tyler-approved, 2026-11-25)

Paper plugin for the Argutus Gaming Minecraft server (Paper 26.3, ThinkPad).
Player picks a race on first join (menu). Choice is permanent; changes only via
admin command (`/race set`) — exact change rules (cost/cooldown) to be workshopped
later, does not block the build. Race tag shows in chat + tab list. Effects engine
ticks every 2s for conditional effects. ALL numbers live in config.yml (tuning
needs no recompile).

## MOVEMENT-SPEED CAP — DESIGN DEFAULT (balance-audit E8, Races 1.4.2)

Movement speed composes across three systems with three different
operations and no spec ever named a cap (audit E8): the Races race
attribute (Elf +0.10 / Dwarf -0.08, MULTIPLY_SCALAR_1), the Factions
homeland synergy (Elf in own land +0.05, ADD_SCALAR), and vanilla
potion Speed (+0.20 per level, MULTIPLY_SCALAR_1-class) — worst case
(1 + 0.05) x (1 + 0.10 + 0.20) = x1.365. DESIGN DEFAULT: ArgutusRaces
caps the total movement-speed modifier IT applies through its own
attribute write at `attributes.movement-speed-cap` (default +0.10 —
exactly the Elf's current term, so no current race changes). The cap
is a one-sided ceiling enforced in RaceManager.applyAttributes via
SpeedCap.clampRacesSpeedModifier: any present or future Races-driven
attribute speed term summed into that write can never push Races' own
contribution past the ceiling. COMPOSITION LIMIT, stated honestly:
the cap binds ONLY Races' attribute write. The Factions homeland
scalar is another plugin's attribute write, and potion Speed —
including the Speed I this plugin grants as a potion effect (vampire
night package, Merfolk rain) — is composed by vanilla as a potion
modifier, not an attribute write; neither is reachable from
applyAttributes. Today's worst-case total therefore remains x1.365;
what the cap guarantees is that Races' attribute share of any future
stack can never exceed +10%.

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

## Subraces — the Vampire overlay (Tyler 2026-11-27, SPEC ONLY this pass)

SUBRACE OVERLAY MODEL: the race record gains a SUBRACE field
(nullable, ONE slot — a general mechanism; VAMPIRISM is its
first and only current content, never hardcoded as the sole
possibility). A Dwarf who becomes a vampire is a DWARF-VAMPIRE:
base race retained (identity, traits). Composition reads
BASE race with a vampire marker — SUPERSEDED for all
ethnostate-facing purposes by SUBRACE UNITY (below, Tyler
2026-11-27 17:21): ethnostate math reads EFFECTIVE RACE. The
existing Vampire HOMELAND shade perk becomes a SUBRACE perk
applying per-person, not a separate race's homeland.
TRAIT PACKAGE: the current standalone Vampire race's traits
become THE vampire subrace package, applied ON TOP of each
host race's own traits (host traits remain — that is what
makes a Dwarf-Vampire different from an Elf-Vampire).
CONFLICT TABLE (per axis, no blanket rule):
| Axis | Winner |
|---|---|
| Sunlight / shade | SUBRACE (vampire package) |
| Sleep / phantom interaction | SUBRACE |
| Night senses | SUBRACE |
| Feeding (blood) | SUBRACE |
| Everything else (size, diet breadth, craft/mining/flight axes, homeland affinity beyond shade) | HOST race |
THE NETHER RULE (Tyler 2026-11-27 18:00: "Vampire skills
work in the nether still always on"): the Nether has no
day/night cycle, and for ANY vampire — any base race carrying
the subrace — the NIGHT PACKAGE reads ALWAYS-ON there: night
Strength/Speed/Night Vision active and hunger does not
drain, for as long as they remain in the Nether. It is the
vampire's native dark. (Same-level effects never stack with
themselves: the Blood Demon's own Demon Nether Strength I
and the package's Strength I are still just Strength I.)
CONSEQUENCES: (1) the VAMPIRE-DWARF FORK IS DISSOLVED — closed,
no two-race stacking, no curated hybrid; Dwarf-Vampire is just
the overlay. (2) The old Races<->Vampirism-mod link plan
(Phases 1-3) is SUPERSEDED — the plugin subrace is the
universal layer on BOTH servers (the hybrid's Vampirism mod
keeps its own progression; it may fire the grant hook below).
(3) "Vampire" is no longer a standalone base-race pick.
ACQUISITION — TWO DOORS (Tyler: "Vampire is selectable, and it
is also transmissiable"):
DOOR 1 — SELECTABLE: at race selection any base race may be
picked WITH the Vampire subrace (picker presents the subrace
as an overlay choice on the base race — GUI + text parity;
picking the legacy "Vampire" entry routes into
base-race-then-subrace, no dead ends).
DOOR 2 — TRANSMISSIBLE: plugin-native on both servers. THE
TURNING: a vampire performs a bite/rite on a target (proximity,
per-sire config cooldown, sire pays the feeding/blood cost from
the vampire package's EXISTING economy — no second economy).
The subrace takes hold after a TURNING PERIOD (default one
full night cycle; pending state is a data field). CONSENT:
player targets — OFFER/ACCEPT only, GUI prompt showing the
full trait consequences (no non-consensual player turning —
hard rule, griefing vector). Citizen targets — acceptance by
disposition (Undeath/Death-faith citizens and morbid/curious
traits accept readily; others refuse, flee, or report); a
FORCED turning attempt is an assault-class offense their
faction notices (a hostile-faith Theocracy treats foreign
turning of its citizens as an attack on the faith — grievance).
SIRE-PROGENY links are RECORDED (who turned whom, when; Annals
entries for notable turnings; progeny counts are public data
in the race view). SPREAD SHAPE: NO passive/aura infection —
vampirism moves only by deliberate turning (plus selection and
the mod hook) — and, since Tyler's 21:13 ruling, by ACCIDENT
at the feeding (Door 3, below). A town "going vampire" is
still never weather: it is somebody's campaign, or somebody's
carelessness. GRANT HOOK: subrace grants
fire through ONE pluggable event any system may call (the
hybrid's Vampirism mod among them — the mod bridge itself is
not built this pass). Criminalizing the subrace itself is a
Justice status-offense hook where a constitution allows status
crimes (Justice slot).
DOOR 3 — ACCIDENTAL TRANSMISSION (Tyler 2026-11-27 21:13:
"give vampires the ability to spread vampirism accidentally
through sucking blood"; player exposure corrected 21:14).
THE ACCIDENT: when a vampire FEEDS on a victim (the blood
feeding act above — citizens and players alike), there is a
chance the victim is turned: no consent asked, no intent
required, and the feeder may never know it happened. Chance
per feeding is a config DESIGN DEFAULT
(`subrace.accidental-chance`, default 0.02); risk ACCUMULATES
— each victim carries an exposure count of feedings suffered
inside a rolling window (`subrace.accidental-window-days`,
default 7), and the effective chance scales with that count
(default shape: base chance × (1 + 0.5 × prior feedings in
window)) — a vampire who feeds on the same throat nightly is
running a turning campaign whether he means to or not.
SURVIVAL REQUIREMENT: a victim drained to death does NOT
turn — turning requires surviving the feeding; the dead are
just dead. ONSET IS STAGED, not instant: the turned victim
passes through onset stages over days (DESIGN DEFAULT 3
stages, one per day — the same staged shape as Faith's
relapse ladder, §F13.7, cited for consistency) before the
subrace completes; inside the onset window the infection is
a FRESH infection for cure purposes (the cure section's
shrine-tier rule applies). LINEAGE HONESTY: the sire record
names the feeder with an **ACCIDENTAL** marker, distinct
from consent-turned lineage — the record tells the truth
even when the sire cannot. CONSENT, RE-SCOPED (Tyler
2026-11-27 21:14): the consent law governs DELIBERATE
turning (Door 2) only. An accident is an accident — **players
are fully exposed exactly as citizens are**: same chance,
same accumulation, same survival rule, same staged onset,
same ACCIDENTAL marker. (An earlier protective draft —
players carrying a fading exposure/taint state instead —
was killed by Tyler within the minute: "feeding on players
should be just as dangerous.") Feeding on a player remains
what it always was, a harm act; now it is a dangerous one.
INTERACTIONS, briefly: SUBRACE UNITY applies on completion
(the effective race flips to Vampire; ethnostate, migration
and recruitment consequences follow the existing rules); the
Faith cure, the confirmation pilgrimage and the R49 relapse
machinery apply to the accidentally turned exactly as to any
cured vampire; deliberate-turning consent law is NOT violated
by an accident — but a faction law code COULD treat reckless
feeding as an offense (the Justice status-offense hook
above); that is a note, not a build.
THE BLESSING — the defense (Tyler 2026-11-27 21:14: "they
should be able to get blessings to prevent the sickness from
even taking root"). A person may receive a BLESSING at a
temple: an officiated FAITH rite (Faith-owned — priest desk
or a player of the faith with the role, the cure rite's
officiant pattern, cited) that prevents accidental vampirism
from taking root AT ALL while it holds — transmission chance
against a blessed victim is 0. The feeding itself still
happens and still harms exactly as feeding does; the blessing
stops the sickness, not the bite. The rite is administered to
whoever presents at a temple — players as Tyler framed it,
citizens likewise (a temple town can bless its own people;
citizen uptake rides disposition/faith, not further design).
Cost follows Faith's existing rite patterns: an offering paid
INTO the temple economy, cure-rite rails, priced as
maintenance rather than rescue (DESIGN DEFAULT: a standard
rite offering, `subrace.blessing-offering`). Duration is a
DESIGN DEFAULT (`subrace.blessing-days`, default 30),
renewable at any temple of a willing faith before expiry —
renewal resets the clock; a lapsed blessing is simply gone,
and feedings after the lapse roll at full risk. The strategic
shape, in one line: the blessing is the civilized defense —
settlements with temples protect their people, and the
unblessed take their chances.
DOOR 4 — THE RITE OF THE FIRST NIGHT (Tyler 2026-11-28:
"Add a dark ritual of some kind to make non-vamps into
vamps — so they can change themselves"). A non-vampire may
turn THEMSELVES by dark ritual: no sire, no bite, no one's
permission — an act of the seeker's own will, and therefore
NOT a spread vector (the no-passive-spread law is untouched:
the rite is deliberate, gated, and paid for). ENTRY: /race
ritual (disclosure + requirements + live status) with an
explicit confirm step (/race ritual confirm), and the race
hub GUI carries the same flow (hub entry -> ritual menu ->
PERFORM THE RITE), Interface Law parity. The disclosure
precedes confirmation and states the standing turning
consequences: Summon Thrall takes the signature slot, the
sun/feeding rules apply, and the only cure is the Faith
rite (provisional until pilgrimage-confirmed). CONDITIONS,
all checked at confirm — a failed rite consumes NOTHING and
may be retried the same night: (a) the seeker does NOT
already carry the Vampire subrace; (b) it is NIGHT in the
seeker's world (config window `subrace.ritual.night-start`
/ `night-end`, default the vanilla night 13000-23000);
(c) the seeker is NOT blessed — the Faith blessing that
stops the sickness taking root bars the rite exactly as it
bars Door 3, and must lapse first; (d) the seeker carries
the offerings (config `subrace.ritual.offerings`, default
16x rotten flesh, 4x fermented spider eye, 1x ghast tear).
ON SUCCESS: the offerings are consumed and the seeker pays
the BLOOD PRICE — health falls to config
`subrace.ritual.health-after` (default 2 HP, one heart) and
hunger empties (`subrace.ritual.hunger-after`, default 0).
Theater: a lightning-strike effect at the seeker (visual
only), portal/ash particles, a title line, an in-server
chat announcement that they have performed the Rite of the
First Night, and an Annals entry (type RITUAL). THE TURNING
ITSELF flows through the same one grant door as every other
grant, source RITUAL: the Vampire overlay applies over the
untouched base race, bespoke variants resolve as for any
turning (Treant -> CURSED TREANT, Demon -> BLOOD DEMON),
the signature slot switches to Summon Thrall, and SIRE
LINEAGE records the seeker as their OWN sire with the
**RITUAL** marker — distinct from deliberate lineage and
from the Door 3 ACCIDENTAL marker; a self-sire link never
counts as progeny. NO COOLDOWN: success makes the seeker a
vampire, and condition (a) bars any repeat. DOWNSTREAM, a
ritual-turned vampire is a vampire, full stop: cure,
confirmation pilgrimage, the R49 relapse ladder, blessing
and ethnostate rules all treat them identically to any
other vampire — no special-casing beyond the lineage
marker. (Built Races 1.4.4.)
CURE — REVERSIBLE IS LAW (Tyler: "allow for vampirism to be
reversed somehow"). ASYMMETRY: the base RACE pick stays
permanent under the standing rule; only the subrace OVERLAY is
reversible. A cured Dwarf-Vampire is a Dwarf; there is no road
from Dwarf to Elf. THE CURE IS A FAITH RITE AT A CHURCH (Tyler 2026-11-27:
"yes, let it happen at churches and be a faith cure" — the
proposal collapses to settled law): performed at ArgutusFaith
temple buildings (shrine/temple/cathedral), officiated by a
PRIEST (citizen priest desk or a player of the faith with the
role). The crafted-cure route is CUT; the pilgrimage survives
only as flavor — the journey to a willing church is the ordeal.
SCALING: fresh infections (inside the turning-period window)
are curable at any SHRINE by any priest — cheap, near-certain;
established vampirism needs a TEMPLE and a real rite cost
(offerings/materials paid INTO the temple — the faith's economy
receives them, not a burn); ancient vampires (config age
threshold) need a CATHEDRAL and carry a failure chance
(failure = rite consumed, vampirism remains, partial effect:
the sunlight axis softens for a time — never death, never a
worse state). FAITH POSTURE governs availability: Undeath/
Death-tenet faiths REFUSE (their priests may report the
asking); Sun/healing-tenet faiths cure as a MISSION (reduced
cost; their temples advertise it in the faith directory);
neutral faiths cure at standard cost. A vampire may have to
TRAVEL to a willing faith's church — a hostile border makes
that a story, not a menu. MODULARITY CONSEQUENCE, stated
plainly: the cure requires ArgutusFaith installed — a server
running Races without Faith has selectable/transmissible
vampirism with NO cure, by Tyler's chosen mechanism.
THEOCRACY CURE BONUS (Tyler: "theocracies get the bonus for
doing it" — no new currency; the bundle, flagged as the chosen
form): curing REWARDS the curer in existing currencies —
(1) PRESTIGE: each cure in a THEOCRACY's churches is a Crown
prestige input for that faction (small per cure, capped per
period) — THEOCRACY-ONLY: temples under other governments earn
their offerings and the drift, but the STATE bonus is the
Theocracy's perk (where faith and state are one, saving souls
is statecraft); (2) CONVERSION DRIFT: the cured leaves with a
real drift step toward the CURING faith (+ a smaller household
drift echo); (3) the rite offerings already flow to the temple
economy, and cure-seekers spend in the town as pilgrims
(visitor tag in the normal spending loop). ANTI-FARM: prestige
counts once per unique person per long config window;
turn->cure cycling yields nothing after the first, and the
sire-line/Annals record makes cycles visible (NPC theocracies
cure walk-ins; they never run cure mills). The FAITH DIRECTORY
lists which churches perform cures + their government.
Common mechanics: cure DIFFICULTY scales with
time-as-vampire (inside the turning-period window a dawn rite
suffices; an ancient vampire's cure is a major undertaking
with failure chance and partial effects — never death); the
SIRE LINE keeps the history (cured is a status in the lineage
record, not an erasure — the Annals keep who was what); the
cured may be RE-TURNED later (each turning recorded).
R49 RECONCILIATION (Tyler 2026-11-27, ruling pass 2, as amended
21:12 — implementation note added with the Door 3 build, Races
1.4.0): the cure is PROVISIONAL until the confirmation
pilgrimage (FAITH-SPEC section F13.7) seals it. An unconfirmed
cure relapses in stages back to full vampirism; only a fresh
cure restarts the cycle. This REPLACES any older "the cure is
final / vampirism never returns" reading — that invariant is
dead wherever it appears (spec, config, code comments, player
text), and the Door 3 build reconciled every occurrence in the
Races tree to the provisional wording. The accidentally turned
(Door 3) are under the identical cure/confirmation/relapse
machinery — no separate track. Citizens
are curable by the same routes (their disposition/faith decides
willingness — an Undeath-faith citizen refuses the cart to the
temple). FORCED CURING: never on a player without consent
(hard rule, mirrors turning). Curing a PRISONER citizen against
their will is ledgered as a bodily violation with grievance
weight — and systematic forced curing of co-religionists is
PERSCECUTION EVIDENCE for the religious-war CB (cross-ref
FAITH-SPEC §F11).
MIGRATION — SETTLED (Tyler 2026-11-27 17:21: "cursed treant
is my race"). THE VAMPIRE FILE IS NOW FULLY CLOSED — zero open
items. (a) TYLER'S OWN RECORD: base race TREANT + Vampire
subrace = the CURSED TREANT bespoke variant. His UUID
(4494dd07-9a8b-491d-a73e-6e85f304a2a6) carries race=VAMPIRE on
BOTH servers' players.yml (verified 2026-11-27 against the
live stores); the migration rewrites it to TREANT + VAMPIRE
subrace. The races store is shared/combined — one migration
covers both servers. Do not re-ask his base race, ever. The
identity migration is settled regardless. (The sheet below
was APPROVED by Tyler 2026-11-27 18:05 and its trait runtime
shipped in the subrace release the same evening — see the
BESPOKE VARIANTS section.) (b) EVERY OTHER standalone-Vampire player gets
the one-time base-race CHOICE PROMPT at first login after
migration (the designed default path). STORE CHECK
2026-11-27: Tyler's is the ONLY standalone-Vampire record on
either server (hybrid's other records are HALFLING, DWARF,
ELF) — the prompt currently has no one to serve; it ships
anyway for completeness. Migration tooling: per-player record
rewrite with a FULL pre-migration backup of the races stores,
executed only in the Races release under the empty-window
discipline. The Races release is its own slot AFTER the
current wave.
SUBRACE UNITY (Tyler 2026-11-27 17:21: "subrace unity" —
"make vampire a race that still works as an ethnostate and
overrides the other racial stuff"). THE DESIGN RULE: for
ETHNOSTATE purposes, VAMPIRE COUNTS AS A RACE. Define
EFFECTIVE RACE = the Vampire subrace if present, else the
base race. ONE function, one source of truth (the
constitution article-citation pattern: every consumer cites
it, nobody reimplements it). Effective race wires into:
- COMPOSITION: ethnostate / dominant / melting-pot math
  counts members by EFFECTIVE race. A faction of
  Dwarf-Vampires, Elf-Vampires and a Cursed Treant IS a
  Vampire ethnostate if effective-vampires meet the threshold
  — base-race diversity underneath is invisible to the check.
  Conversely a non-vampire Dwarf in that faction counts as
  NON-state-race (effective Dwarf != Vampire);
  second-class / honorary-citizen rules key on effective race.
- HOMELAND SYNERGY: the Vampire ethnostate's state synergy is
  the vampire one (sunlight damage halved — the existing
  Vampire homeland synergy, applying as the subrace homeland
  benefit to vampire members in own faction land). A vampire
  member does NOT claim their base race's homeland synergy
  for state purposes while the subrace is carried.
- MIGRATION ACCEPTANCE (NPCs): the rule "ethnostate
  destinations accept state-race only" reads EFFECTIVE race —
  a vampire citizen of any base race is acceptable to a
  vampire ethnostate and unacceptable (as non-state) to, e.g.,
  a Dwarf ethnostate; a non-vampire Dwarf IS acceptable to
  the Dwarf ethnostate even if their Dwarf-Vampire cousin is
  not.
- FACTION POLICY / RECRUITMENT checks, Director evaluation of
  composition, and any Justice/Faith rule citing ethnostate
  status read the same function.
SCOPE LIMIT (do not over-read): Subrace Unity governs
ethnostate / composition / acceptance ONLY. Traits still
layer base + subrace per the conflict table; the
signature-active slot rule (Summon Thrall override) is
unchanged; bloodline / succession / faith read base race and
subrace as their own designs specify. CURING strips the
subrace -> effective race reverts to base race at the next
composition check (a cured member can quietly end an
ethnostate's threshold — intended; the composition view shows
a WARNING when a faction sits near the line).
ARGUTUS FACTION POLICY (Tyler 2026-11-27, his faction, his
word): "vampire of anykind is welcome in my faction." Argutus
accepts vampire-effective-race members without base-race
prejudice. Recorded as a policy on the Argutus faction record
(recruitment/acceptance stance, shown in /f — GUI + text
parity) in the Races release; it is a player-set policy for
HIS faction only — no other faction's stance changes.
CITIZEN NOTE (NPCs cross-ref): citizen race tags gain the
subrace field SHAPE in data; whether citizens can BECOME
vampires by turning is covered by Door 2's citizen disposition
rules above; no other citizen acquisition is specced.
SIGNATURE ACTIVE SLOT (Tyler 2026-11-27): ONE signature-active
slot per character — the general rule: a character holds
exactly ONE signature active, their base race's, UNLESS a
subrace with its own signature active overrides the slot. The
Vampire subrace's signature active is SUMMON THRALL (the
existing Vampire race active, carried into the subrace package
unchanged): any character carrying the Vampire subrace has
Summon Thrall in the slot and does NOT have their base race's
signature active. The PASSIVE package layers as ruled (host
passives + vampire passives per the conflict table); only the
active slot is winner-take-all, and the vampire wins it.
COROLLARY: curing the vampirism RESTORES the base race's
signature active (the slot reverts when the subrace lifts;
Summon Thrall is lost with the subrace, including any thrall
currently summoned — the thrall is dismissed at cure, recorded
as released, not killed). INFORMED CONSENT: the selection GUI
and the turning offer/accept prompt both state the override in
plain text before commitment ("Becoming a vampire replaces
your <base race> skill with Summon Thrall for as long as you
carry the subrace"). CITIZENS: citizen vampires carry the
passive package only — signature actives are player-facing in
this pass; citizens do not cast Summon Thrall (no
thrall-summoning AI; a citizen's subrace shows in traits/
standing/faith math only). Scope line, not a bug.

### THE VAMPIRE CHURCH — see FAITH-SPEC §F14

The cure-refusal + bestowal law (Tyler 2026-11-29) lives in
FAITH-SPEC §F14; this subsection is the Races-side cross-reference —
what Races itself carries of the package (Races 1.4.15):

- **GrantSource.BESTOWAL** joins the grant-door enum — the complete
  list of doors stays complete: SELECTION, TURNING, MOD_HOOK, ADMIN,
  MIGRATION, ACCIDENTAL_FEEDING, RELAPSE, RITUAL, BESTOWAL. A
  bestowal is a deliberate temple turning, never passive spread.
- **The seam: `RaceManager.bestowVampire(UUID recipient, UUID sire)`**
  — the one new Races method of the package; ArgutusFaith calls it
  reflectively when a vampire-founded church bestows at its temple,
  the officiant standing as sire. It refuses (false — nothing paid,
  nothing granted) when ANY of: the recipient already carries the
  vampire subrace; the recipient has NO base race; a turning is
  already in progress for the recipient; the recipient is BLESSED
  (Races' own FaithHook read, fail-closed per the 1.4.6 discipline —
  hook uncertainty reads as blocked); or the sire cannot pay the
  hunger cost. The refusal decision is the pure function
  `SubraceLogic.bestowalDecision(alreadyVampire, hasRace,
  pendingTurning, blessed, sireCanPay)`. On the all-clear the seam
  pays the sire's hunger cost (`subrace.turning.sire-hunger-cost`,
  from the sire's food level), stamps the sire cooldown
  (`subrace.turning.cooldown-seconds`), and grants through the ONE
  grant door as `grantSubrace(recipient, VAMPIRE, BESTOWAL, sire)`.
- **The bestowed lineage marker.** A bestowal writes a normal
  deliberate-turning lineage entry — sire = the officiant, when =
  the rite, cured=false, accidental=false, ritual=false — PLUS
  `bestowed=true` on `LineageEntry`, persisted as the RaceStore
  codec field `lineage-bestowed` (round-tripped like the RITUAL
  marker; the brief's one addition to the persisted keys). Progeny
  counts INCLUDE the bestowed — they are the sire's progeny in
  truth (the entry is no self-sire link).
- **Readouts.** `/race status`, `/race info`, and the hub identity
  view render the BESTOWED marker beside the ACCIDENTAL and RITUAL
  markers on the lineage line — "(BESTOWED — temple rite)".
- **cureInfoLines.** The one cure-explanation source both legs
  mirror gains two sentences: vampire-founded churches do not
  cure (they bestow), and a vampire-led faction's churches do not
  cure while that leadership stands.
- **The Mantle of the Dead is a Faith rite with NO Races read** —
  the ward does not mirror here, deliberately: Races keeps no ward
  state and no surface in this plugin reports it.


## Subraces — the Werewolf overlay (Tyler 2026-12-08, Races 1.4.23)

THE SECOND CURSE: WEREWOLF is the second value of the existing single
SUBRACE field — the same one-slot mechanism the Vampire overlay
introduced, never a second slot. The two curses are MUTUALLY
EXCLUSIVE by construction: a carrier of one cannot be turned to the
other (selection, consent turning, bestowal, accident — every door)
until the standing curse is cured; curing strips WEREWOLF to the
base race exactly as it strips VAMPIRE. There are NO bespoke
variants for the werewolf: every base race composes with the generic
overlay only (SubraceLogic.bespokeVariant returns none for WEREWOLF).
SUBRACE UNITY applies unchanged: EFFECTIVE RACE = WEREWOLF while
carried (RaceManager.getEffectiveRace returns the legacy WEREWOLF
Race row, the enum name ArgutusFactions' composition/homeland hook
reads — the row is never a standalone pick, exactly as VAMPIRE's).

CONFLICT TABLE (per axis, no blanket rule — the Vampire table's shape):
| Axis | Winner |
|---|---|
| Moon / night package | SUBRACE (werewolf package) |
| Sleep (full-moon nights) | SUBRACE |
| Diet (meat vs non-meat) | SUBRACE |
| Signature active | SUBRACE (Pack Howl) |
| Morph primary form | SUBRACE (Wolf) |
| Everything else (size, craft/mining/flight axes, homeland affinity beyond the werewolf row) | HOST race |

TRAIT PACKAGE:
- At night: Strength I, Speed I, Night Vision. THE NETHER RULE,
  mirrored: in the Nether the night package reads ALWAYS-ON.
- Hunger drains FASTER at night: werewolf.night-hunger-drain-extra-
  fraction (default 0.5 = +50%), the Nether included.
- DIET: meat foods restore full hunger; non-meat restores
  werewolf.food-nonmeat-effectiveness (default 0.5 — the vampire
  normal-food rule, mirrored on the same consumption path).
- NO sunlight damage. The sun is not the werewolf's enemy; the moon is.
- MORPH: the werewolf's primary form is the WOLF (MorphForm WOLF,
  appended last in the table) regardless of base race — the mirror of
  vampire -> BAT. Form health 20 (tamed wolf), melee only (no
  signature projectile), armor stow works form-generically. The wolf
  is NOT hostile-read by default. SIZE (Tyler's ruling, 2026-12-08):
  the shape is TWICE vanilla size — morph scale 2.0 (MorphForm WOLF
  defaultScale, config morph.scale.wolf) — a WEREWOLF, not a wolf; it
  towers over players and does not fit a 2-block door in form.
- SIGNATURE ACTIVE — PACK HOWL: winner-take-all over the base race
  active while WEREWOLF is carried (the Summon Thrall rule). Sneak +
  right-click empty hand; summons 2 wolves fighting for the caster
  for 30s; cooldown 90s; one active pack at a time (recast replaces);
  wolves never target the caster and drop no loot/XP.

THE FULL MOON (load-bearing): moon phase 0. At dusk on a full-moon
night the werewolf is FORCED into wolf form: unmorph attempts are
refused until dawn, sleep is refused that night (other nights sleep
is normal), and guards read the forced wolf form as HOSTILE through
the same hostile-read seam as Blaze/Hoglin/Skeleton, gated on the
forced state. At dawn the forced FLAG clears; the form REMAINS until
the player unmorphs voluntarily. Worlds without a sky/moon
(Nether/End) NEVER force the transformation.

ACQUISITION — the vampire's doors, mirrored:
DOOR 1 — SELECTABLE: any base race may be picked WITH the Werewolf
subrace (MenuManager WEREWOLF_SUBRACE pick mode, parallel to
VAMPIRE_SUBRACE; /race select <race> werewolf). Generic overlay
display only — no bespoke variants.
DOOR 2 — TRANSMISSIBLE: consent turning by a werewolf sire (the
offer carries the sire's OWN curse; proximity, consent prompt,
turning period werewolf.turning.period-minutes, default 20 = the
vampire's; sire lineage recorded in the same lineage store shape).
Citizen turning follows the same disposition law.
DOOR 3 — ACCIDENTAL SPREAD: a werewolf IN WOLF FORM dealing MELEE
damage to a player accrues infection risk (werewolf.accidental-
chance 0.02 + rolling-window accumulation, the Door-3 shape under
the werewolf namespace); onset is the shared staged onset carrying
WEREWOLF and completes like the vampire's.
BESTOWAL: RaceManager.bestowWerewolf mirrors bestowVampire through
the one subrace-parameterized seam (RaceManager.bestowSubrace); the
refusal table gains the mutual-exclusion refusal (OTHER_CURSE).

HOMELAND SYNERGY (cross-plugin seam, Factions 1.6.15): when a
werewolf-effective member of a faction stands in that faction's own
claimed land, the night hunger-drain PENALTY (the extra fraction
only, never the base 1.0) is scaled by the homeland factor —
Factions' HomelandSynergy.werewolfHungerFactor semantics mirrored
in WerewolfLogic: strength ETHNOSTATE state-race member 1.0 /
DOMINANT 0.5 / MELTING_POT 0.5, factor = 1 - strength x (1 - 0.5),
so a werewolf ethnostate homeland at full strength HALVES the
penalty (factor 0.5; x0.75 at 0.5 strength). Factions supplies
effective-race identity + territory/membership only, read through
Races' own FactionsHook; the passive is delivered entirely inside
Races, as the vampire sunlight-at-home relief is designed to be.

## BESPOKE VARIANTS — combinations that don't stack, they're designed (Tyler 2026-11-27)

The overlay model gains a BESPOKE VARIANT registry: combinations
whose parent mechanics DIRECTLY contradict don't stack — they're
designed as a third thing descended from both. Entries: TREANT
x VAMPIRE = the CURSED TREANT (Tyler 2026-11-27) and DEMON x
VAMPIRE = the BLOOD DEMON (Tyler 2026-11-27 17:55: "Blood
demon"). APPROVAL RECORD (2026-11-27 18:05): Tyler approved
BOTH sheets; the approval gate is LIFTED and both variants'
full trait runtimes shipped in the subrace release that
evening (EffectsEngine / RaceListener / RaceManager, both
build variants). Neither combination is blocked at selection
or at turning. The "DRAFT / APPROVAL-GATED" wording that
survived in this section until the 1.4.2 audit-fix pass was
stale documentation, not a code gate — the balance audit's
D3-c finding ("no runtime exists") was written against that
stale text and is CLOSED by this record.

### CURSED TREANT — SHEET (APPROVED Tyler 2026-11-27 18:05; runtime shipped in the subrace release)

WHY IT EXISTS: a normal treant's core is photosynthesis —
sunlight FEEDS it; the vampire package's core is sun damage. No
stacking rule resolves a contradiction that central; the curse
TRANSFORMS the treant instead.
THE UNIFIED LOOP (the whole sheet hangs on this): DAY = burn
and shelter; NIGHT = feed and hunt. Very hard to kill after
dark; starving and exposed at noon. Counters stay legible:
fire, axes, daylight, dawn sieges. Its strength window is the
same window every vampire already plays around — the night side
of the world grew a tree; it is not a raid boss.
FEEDING — FULLY REPLACED (Tyler 2026-11-27: "moonlight and
blood" rather than food):
- MOONLIGHT [parent: Treant Photosynthesis "+1 hunger per 8s in
  direct sunlight, never drains"] — INVERTED PHOTOSYNTHESIS:
  under open night sky, hunger refills at +1 per 8s (the treant
  number, mirrored exactly — same engine, flipped clock) and
  never drains while under the moon.
- BLOOD [parent: Vampire Blood Feeding] — the standard
  empty-hand bite works UNCHANGED (same numbers, same cooldown,
  same transfer rules): roots-and-fangs as flavor, identical
  mechanics to every other vampire's bite.
- FOOD = NOTHING [parent: Vampire "normal food restores 50%"
  — HARDENED to zero for this variant]: it isn't an animal
  anymore; eating gives it no sustenance at all.
SUN AXIS [parent: Vampire sunlight] — the curse wins outright:
damage over time in direct sun (no ignition), prevented by
shade, water, or a worn helmet, exactly per the package.
NIGHT PACKAGE [parent: Vampire night traits] — Strength I,
Speed I, Night Vision at night; lifesteal 20% of melee damage;
hostile mobs do not target it (undead trait); cannot sleep.
LIGHT-DEPENDENT [parent: Treant "without sunlight, hunger
drains 2x"] — REPLACED by the moonlight loop above: the drain
penalty now belongs to the DAY (a Cursed Treant caught under a
roof at noon neither feeds nor rests; underground it starves
like any vampire away from blood).
VERDANT PRESENCE -> GRAVE BLOOM [parent: Treant Verdant
Presence "crops/plants within 8 blocks grow faster"] —
INVERTED by the curse: fungi, mushrooms, nether wart and dead
things thrive in its radius; LIVING crops get no bonus — the
garden does not thrive around it, it haunts.
SIGNATURE ACTIVE [parent: the slot rule + Treant BLOOM] —
DRAFT DECISION for approval: the slot rule holds (Summon
Thrall, as for every vampire); Bloom's heal is absorbed into
the Grave Bloom presence as flavor rather than kept as a
second active. (If Tyler prefers Grave Bloom as the active,
the slot swaps — one line in this sheet, decided at approval.)
BODY [parent: Treant Bark hide] — max health 22 retained.
RAIN REGENERATION [parent: Treant "Regeneration I while
rained on"] — inherited UNCHANGED (Tyler 2026-11-27 17:20,
corrected in the same breath: "rain i mean"): RAIN ONLY —
falling from the sky, per the base trait. Standing in or
swimming in water grants it NOTHING; the curse did not take
this trait and did not widen it. SYNERGY (the variant's
signature weather): a rainstorm is the Cursed Treant's safest
daytime — regeneration running AND cloud cover against the
sun. The vampire package's sun damage already keys on direct
sun exposure (shade/water/helmet prevent it), so rain cover
mitigates naturally under that rule — no new code concept;
stated here so the approval pass sees it, not silently
assumed.
CONS RETAINED [parent: Treant cons] — fire damage +50% and
burns longer; axes deal +25% damage to it. The counters are
the sheet's honesty: the night tree still fears the axe and
the torch, exactly like its un-cursed parent.

### BLOOD DEMON — SHEET (APPROVED Tyler 2026-11-27 18:05; runtime shipped in the subrace release)

WHY IT EXISTS: two of the Demon's core facts collide with the
vampire package's core survival rule. The package names WATER
as a sun refuge; to a Demon, water is ACID — the refuge every
other vampire dives into would kill this one. And the escape
hatch that looks obvious is not one: vampire sun damage is
explicitly NOT fire damage, so the Demon's fire/lava immunity
does not cover daylight. No stacking rule resolves either; the
turning TWISTS the demon instead. (Tyler 2026-11-27 17:55:
"Blood demon" — this sheet is the designed reading of that
ruling, draft until he approves it.)
THE UNIFIED LOOP (the whole sheet hangs on this): DAY = burn
and shelter, like every vampire — its free shelter is
brimstone, and its water shelter is BLOOD-PRICED (see
BLOOD-WARD below). NIGHT, the NETHER, and anywhere lava
runs = feed and hunt. Blood is the variant's master resource:
it is food, and it is also the ONLY key to water. Counters
stay legible: daylight and unwarded rain will hurt it; fire
will NOT help you — fire is its home. It is the vampire the
sun can still burn and the lake saves only when it has fed.
SUN AXIS [parent: Vampire sunlight] — the package wins,
unchanged: damage over time in direct sun (NO fire/ignition —
stated in the parent sheet and load-bearing here), prevented
by shade or a worn helmet, exactly per the package. The
Demon's fire/lava immunity does NOT apply: sun damage is not
fire damage, and this sheet does not quietly reclassify it.
Daylight hurts the Blood Demon exactly as much as any other
vampire. That is deliberate — a variant that deletes the sun
axis deletes the vampire.
REFUGE — THE ELEMENT SWAPS [parents: Vampire sunlight "shade,
water, or a worn helmet prevents it" + Demon "fully immune to
fire and lava (swims in lava)"] — LAVA is its free refuge:
fully submerged in lava, the Blood Demon is out of the sun's
reach exactly as a submerged vampire is in water — same rule,
flipped element — and the Demon's own immunity is what makes
the refuge survivable. The WATER refuge is not removed; it
is GATED behind the BLOOD-WARD (see below) — a Blood Demon
may shelter in water like any other vampire, but only while
a fresh drink lasts. Shade and helmet refuges stand
unchanged. The NETHER is its second daylight answer [parent:
Demon "Strength I while in the Nether"]: no sun burns there
at all, so a Blood Demon caught by dawn can do what no other
vampire can — step sideways into a sunless world where it is
stronger, not merely safe.
WATER IS ACID [parent: Demon con] — retained as the DEFAULT
state: damage over time while in water or out in rain; splash
water bottles also hurt. The one door through it is the
blood-ward, below. SYMMETRY (stated for the approval pass):
a rainstorm is the Cursed Treant's safest daytime and the
Blood Demon's worst weather — unless it has fed first — and
both facts are readable at a glance by anyone hunting either
of them.
BLOOD-WARD [Tyler 2026-11-27 17:57: "Blood Demon can drink
blood to gain the ability to go in water otherwise they
cannot"] — DESIGNED trait, the variant's answer to the
water paradox: DRINKING BLOOD grants WATER TOLERANCE. Each
successful blood drink (the standard bite, see FEEDING)
grants or refreshes the ward for a config duration
(blood-demon.ward-minutes, proposed default 5). WHILE WARDED:
water and rain deal it no damage, splash water is harmless,
and water counts as a normal vampire sun-refuge. UNWARDED:
WATER IS ACID applies in full — no partial credit, no grace
dip. The ward's state is visible to the player (status shown
in the race info/GUI; expiry is never a surprise death — a
warning pulse as the ward runs out is part of the trait).
Blood is therefore food AND passport: a Blood Demon manages
its feeding not only to eat but to cross rivers, shelter in
lakes at dawn, and walk out into rain. A starving Blood
Demon is a landlocked one.
FIRE AND LAVA [parent: Demon "fully immune to fire and lava"]
— retained UNCHANGED: it swims in lava and walks through
flame. Scope limit, stated plainly: this immunity covers fire
and lava ONLY — it is not sun protection (see SUN AXIS) and
not water protection (see WATER IS ACID).
FEEDING [parent: Vampire Blood Feeding] — UNCHANGED, word for
word: the standard empty-hand bite, same numbers (2 hunger +
saturation from a living mob, TRANSFER from a player, 2s
cooldown, undead give nothing, vampires cannot feed on
vampires). Blood is native to both parents; the bite itself
needed no designing — but for THIS variant every successful
drink also grants the BLOOD-WARD (above), which is where the
bite earns its second job. Hunger does not drain at night [parent:
Vampire]. Normal food restores 50% [parent: Vampire food
penalty] — retained as the package states it: no parent
contradiction on the food axis, so — unlike the Cursed
Treant — this sheet hardens nothing.
NIGHT PACKAGE [parent: Vampire night traits] — Strength I,
Speed I, Night Vision at night; lifesteal 20% of melee
damage; hostile mobs do not target it (undead trait); cannot
sleep.
DEMONIC BODY [parents: Demon pros/cons] — melee hits set
targets on fire, retained (a separate channel from lifesteal,
as in both parents — burning prey still feeds the bite and
the lifesteal). Slowness I in cold (snow/ice) biomes, retained
unchanged: the conflict table gives everything else to the
host, and neither trait touches a vampire axis.
SIGNATURE ACTIVE [parent: the slot rule + Demon FLAME LEAP]
— the slot rule holds: SUMMON THRALL, as for every vampire;
Flame Leap is lost while the subrace is carried and restored
on cure, per the general corollary. Checked for contradiction
and none found (Flame Leap's arrival ignition has no
interaction with the thrall slot or pool) — nothing flagged,
nothing silently redesigned.
NETHER CLOCK — RESOLVED (Tyler 2026-11-27 18:00: vampire
skills in the Nether are always on): the vampire NIGHT
PACKAGE reads ALWAYS-ON in the Nether per THE NETHER RULE
(subrace section) — night Strength/Speed/Night Vision and no
hunger drain hold for the entire stay, and the Demon's own
Strength I in the Nether is the same effect at the same
level (no stacking past Strength I). A Blood Demon in the
Nether is permanently in its night state. Intended: the
Nether is its home water.
APPROVAL RECORD: Tyler approved this sheet 2026-11-27 18:05.
The gate is LIFTED: Demon+Vampire is selectable and turnable,
and the Blood Demon runtime (sun axis, lava refuge, BLOOD-WARD,
unwarded water acid) shipped in the subrace release.

### CONTRADICTION AUDIT — every base race x Vampire (2026-11-27)

Method: check the sun axis, feeding axis, sleep axis, and
water/breath axes for DIRECT contradiction (one side's core
mechanic negating the other's core mechanic). Rate tensions
and redundancies are NOT contradictions and are cleared.
| Pair | Verdict | Note |
|---|---|---|
| Human x Vampire | CLEARED | No axis conflicts; the baseline takes the package whole. |
| Elf x Vampire | CLEARED | Night Vision duplicates (redundant, harmless); Mining Fatigue below Y=0 is a tension with night life, not a negation. |
| Dwarf x Vampire | CLEARED | Daylight hunger con prices a sun life the vampire doesn't live; the deep/night kit synergizes. |
| Orc x Vampire | CLEARED | Hunger +30% is a rate on the feeding axis, not a negation — blood feeding still feeds; the con's weight shifts, noted for balance review. |
| Halfling x Vampire | CLEARED | No axis conflicts. |
| Tiefling x Vampire | CLEARED | Freeze axis untouched by the package; potion penalty and lifesteal are different channels. |
| Merfolk x Vampire | CLEARED | Water is the vampire's sun refuge AND the merfolk's home — synergy, not contradiction; dry-out clock unaffected. |
| Demon x Vampire | BESPOKE | Water refuge negated by the Demon's acid con, and sun damage is not fire damage so lava immunity is no daylight answer. PUT TO TYLER 2026-11-27; ruled the same day 17:55 ("Blood demon") — designed as the BLOOD DEMON, sheet above; APPROVED 2026-11-27 18:05, runtime shipped. |
| Aarakocra x Vampire | CLEARED | Flight hunger runs on the hunger bar, which blood feeding fills; no axis negated. (Sleep axis resolves to the subrace per the conflict table.) |
| Treant x Vampire | BESPOKE | Direct sun contradiction (photosynthesis vs sun damage) — designed as the CURSED TREANT, sheet above; APPROVED 2026-11-27 18:05, runtime shipped. |
Two bespoke designs are authorized: the Cursed Treant (Tyler
2026-11-27) and the Blood Demon (Tyler 2026-11-27 17:55); both
sheets were APPROVED 2026-11-27 18:05 and both runtimes are
live (no approval gate remains on either). Flagged pairs are put to Tyler
with the contradiction named — never silently stacked, never
silently designed around.

---

## STORAGE REBUILD — per-player files (1.4.5, audit CRIT-1 fix, 2026-11-28)

**Audit traceability:** 2026-11-28 codebase audit, finding **CRIT-1** (CONFIRMED): the shared `players.yml` was loaded once at boot and rewritten whole from each server's own memory on every change — picks made on one server were reverted by the other server's next save, and players a server had never loaded were **deleted** from the shared file. Tyler's order 2026-11-28 16:40 EST: fix the two CRITICALs first. Build + stage only; deployment is a separate order.

**What changed (storage layer ONLY — every race, subrace, blink, night-vision and turning rule is behavior-identical):**
- New `RaceStore`: one file per player at `players/<uuid>.yml` in the plugin data folder, one file per NPC citizen at `citizens/<uuid>.yml` — the ArgutusCore 1.4.0 pattern. The hybrid data folder remains the shared master (same bind-mount topology as Core's `players/` directory).
- Lifecycle: a player's record is read **fresh from disk on join** (`RaceListener.onJoin` → `RaceManager.loadPlayerFresh`) and on first touch of an unloaded record; it is written back **only** by the server that has it loaded and **only when it changed** (dirty tracking); quit settles + saves + evicts. Offline players' files are never rewritten. Citizens load at boot and on first touch, with the same dirty-only writes.
- The lineage entry for a player now lives inside that player's own file (`lineage-sire/when/cured/accidental/ritual`); `progenyCount` counts from disk overlaid with in-memory lineage. The legacy-VAMPIRE subrace migration now runs per record at load instead of over a boot-loaded whole file.
- **One-time migration** on first boot: the existing shared `players.yml` is parsed, every player entry written out as a per-player file and every citizen-onset entry as a citizen file, then `players.yml` is **retired to `players.yml.bak-<timestamp>` — never deleted**. If a per-player file already exists, the merge keeps the record with the **most progress** (score: chosen race +8, carried subrace +8, lineage +4, vampire-since +2, kit/turning/onset +1 each, exposure depth up to +5; tie → later latest timestamp; full tie → the existing per-player file). The migration re-runs harmlessly if a boot dies mid-migration (it keys off `players.yml` still existing).
- **Deploy note (for the future deploy order, NOT done here):** vanilla's compose mount must change from the single-file `players.yml` mount to the hybrid ArgutusRaces data folder's `players/` + `citizens/` directories (mirroring the Core mount), and the first 1.4.5 boot on the hybrid (master) should run the migration before vanilla's first 1.4.5 boot.

**Tests:** `RaceStoreTest` (8 tests, both variants): field-by-field round trip of a full vampire-overlay record (every field incl. lineage accidental/ritual/cured), citizen round trip, fresh-read semantics, two-store cross-server simulation (neither store's save touches the other's player file, byte-for-byte), migration completeness against a multi-player fixture incl. vampire lineage, merge-rule unit tests. Suite: 47/47 both variants (was 39).

---

## HOOK DISCIPLINE + BLESSING FAIL-CLOSED (1.4.6, audit HIGH-1 fix, 2026-11-28)

**Audit traceability:** 2026-11-28 codebase audit, finding **HIGH-1** (Races portion): AnnalsHook and FaithHook were cache-first; FaithHook's blessing and relapse sub-seams were cache-first too, and the blessing seam failed OPEN (a dead seam read blessed players as unblessed for the accidental-turning gate); NpcsHook was cache-first AND a null-seam (a null manager() at first touch latched citizen turning off for the session). Races citizen turning also died permanently on the HIGH-3 shape (one-shot state consumed while a hook is dead). Races' own FactionsHook was the audit's cited exemplar and is UNCHANGED. Build + stage only; deployment is a separate order.

**What changed (hook layer + two gate call sites — no race stats, turning chances, or blessing semantics changed beyond the seam failure direction below):**
- New pure-logic `hook/HookResolution`: the ArgutusNPCs 1.4.2 RetryableHook discipline as a state machine — PENDING / CONNECTED / HARD_FAILED. TRANSIENT outcomes (target absent, not yet enabled, manager() still null, a probe invocation still throwing) NEVER latch; only a GENUINE signature failure against an ENABLED target hard-caches, with a distinguishing "PERMANENTLY failed" log line. All three hooks (Annals, Faith, Npcs) now resolve through it, so the enable-path `available()` log calls can no longer poison any seam.
- `NpcsHook`: resolution commits its fields only on full success (locals first); a null manager is transient, never latched. Citizen onset completion was already guarded (EffectsEngine completes an onset only when the NPCs write lands), so with per-call retry a completion tick during a hook outage simply lands on a later tick — the onset is never consumed by a dead hook.
- `RaceCommand` citizen turning (Door 2 ACCEPT): the NPCs write is now attempted FIRST; on failure nothing one-shot is consumed (no sire hunger cost, no sire cooldown) and the sire is told to retry — previously the cost and cooldown were spent even when the write silently failed.
- `FaithHook` relapse sub-seam: each probe part latches only when it COMPLETES; a null manager() leaves the pilgrim-chain part unprobed and the next read retries it (previously one up-front probed flag made a mid-enable null permanent).
- **Blessing seam FAIL-CLOSED (failure direction only):** new tri-state `FaithHook.blessingStatusOf` — BLESSED / UNBLESSED / UNKNOWN. UNBLESSED is a KNOWN answer, including when ArgutusFaith is not installed at all (no Faith, no blessing can be in force, Races runs unchanged). UNKNOWN = the seam cannot answer (Faith mid-enable, base seam hard-failed, isBlessed method missing on an enabled Faith, or the read threw). The turning gates — Door 3 accidental turning (players and citizens, `RaceListener`) and the Door 4 rite eligibility (`RaceCommand`) — now read `blessingBlocksTurning`, which blocks on UNKNOWN exactly as on BLESSED. The display read `isBlessed` keeps its exact contract (true only for a KNOWN live blessing; status/hub text unchanged). No config setting governed this direction before (it was a code-level fail-open, stated in the old javadoc) and none was added; the locked blessing semantics — a LIVE blessing makes transmission chance 0 — are untouched.

**LOW-12 — CLOSED as SUPERSEDED-BY-CRIT-1-FIX (no code change):** the finding was written against the retired whole-file `players.yml` mechanism. Against the 1.4.5 per-player storage: (a) a player OFFLINE — their `players/<uuid>.yml` is never written by either server (flush is loaded-only; quit settles + saves + evicts), and join reads the file FRESH from disk, so a manual on-disk edit takes effect at their next join; (b) a player ONLINE — the loaded in-memory record serves reads and the next dirty flush (or quit settle) overwrites the file, so a hand edit made while they are online is the only stale case. That residual is identical to the ArgutusCore per-player pattern the audit verified as the proven design (its documented residual), and the admin remedy already exists: edit while the player is offline, or `/race reload`. No periodic re-save/reload was added — one would reintroduce cross-server write pressure the CRIT-1 rebuild removed.

**Tests:** `HookResolutionTest` (5) + `FaithHookBlessingGateTest` (3), both variants. Suite: 55/55 both variants (was 47).

---

## INTERFACE PARITY — all eleven Races violations closed (1.4.7, parity audit 2026-11-29)

**Audit traceability:** 2026-11-29 interface-parity audit (`~/workspace/parity-audit-20261129.md`, Races part V1–V11): 17 surfaces, 6 clean, 11 violations — 9 SMALL + 2 LARGE (V7/V8, the turning GUI legs). The LARGE pair entered the build on Tyler's direct order "Fix them all" (2026-11-29 16:06 EST), which also overrode the audit's floated documented exemption for V8. Build + stage only; deployment rides the release train.

**What changed (surfaces only — no race stats, turning chances, or costs moved):**
- **V1 — permanence backstop (the prime fix).** "Choices are permanent" lived only in the text leg's stage/confirm checks; the GUI confirm click called an unguarded `RaceManager.setRace` and overwrote settled races. The rule now lives in the manager: pure `RaceManager.raceChoiceOpen(hasRace, pendingBaseChoice)` + instance read; `setRace` returns boolean and refuses (changing nothing) when the choice is closed; the old body is `applyRace`, reachable otherwise only through `forceSetRace` — the admin door, now the sole caller-pays-attention overwrite (`/race set`). Both confirm legs (GUI click, `/race confirm`) surface the refusal with the text leg's exact words. Turning/cure never pass through setRace (they move the subrace), so no legitimate path is blocked; the owed base choice (migration) stays open.
- **V2 — perks GUI leg.** `RaceCommand.perksLines(player)` is now the one source for the perks readout (tagline, ability, pros/cons, vampire package, variant notes); `/race perks` prints it (per-line colors preserved) and the new hub **Perks & Abilities** item (slot 18) mirrors it verbatim — the ritualInfoLines pattern.
- **V3 — hub Identity carries the full /race info field set:** vampire age, blood-ward state/remaining, pending-turning countdown, owed-base-choice line — same accessors, same wording.
- **V4 — other-player view gate.** `/race info <player>` and `/race status <player>` now refuse non-admin players viewing someone else (`mayViewOther`): the GUI hub only ever renders the opener, so the text leg matches it. Self-views and console/RCON are unchanged. Help text for both commands now says "(another player's: admin)".
- **V5 — cast GUI leg.** Hub **Cast** item (slot 20) routes into the same `SpellManager.tryCast` as `/race spell` and the gesture.
- **V6 — help text tells the truth about the gesture:** "sneak + right-click, empty main hand" replaces the false "(left-click also works)" (the SpellManager handler requires RIGHT_CLICK + sneaking + empty hand; left-click never did anything).
- **V7 — turn-a-player GUI leg (LARGE, built on Tyler's order).** New hub **Offer the Turning** item (slot 23) opens a target picker (one head per other online player, live state as lore). The click lands in `RaceCommand.guiOfferTurningToPlayer` → the extracted shared sire gates (`sireMayTurn`) → the identical `offerTurningToPlayer` the text command runs, every per-target check re-run at click time. The picker is a view, never a second rulebook.
- **V8 — turn-a-citizen GUI leg (LARGE, built on Tyler's order — exemption overridden, named here per his ruling).** Hub **Turn a Citizen** item (slot 25) lands in `guiOfferTurningToCitizen` → shared sire gates → the identical faced-citizen `offerTurningToCitizen`, ray-traced at click time (opening the hub never moves the sire's eyes). Disposition roll, NPCs-write-first discipline, costs and reporting are the text path's own, untouched.
- **V9 — cure GUI leg.** `RaceCommand.cureInfoLines()` is the one source for the cure explanation; `/race cure` prints it and the hub **The Cure** item (slot 21) mirrors it verbatim.
- **V10 — completion stops lying about cure.** Tab completion offers `/race cure <player>` names only to `argutusraces.admin` holders — the only senders whose handler honors the argument.
- **V11 — confirm BACK keeps the mode.** `ConfirmHolder` carries the `PickHolder.Mode` it was reached from; BACK reopens the pick menu in that mode, so a Vampire-subrace flow backs into the Vampire picker instead of silently dropping the subrace intent.

**Tests:** `RaceManagerPermanenceTest` (3 — the rule's truth table, incl. "a settled race survives a picker CONFIRM") + `MenuHolderTest` (2 — ConfirmHolder mode round-trip for all three modes; TurnPickHolder slot→target mapping), both variants. Suite: 60/60 both variants (was 55).

---

## RE-AUDIT MOP-UP — N1 closed (1.4.8, parity re-audit 2026-11-29)

**Audit traceability:** the 2026-11-29 interface-parity RE-audit (`~/workspace/parity-reaudit-20261129.md`, Races part) verified all eleven 1.4.7 closures from code (11 CLOSED, 0 residual) and found one NEW violation on the V7 surface the fix build itself had added. This mop-up closes it; build + stage only, deployment rides the release train.

- **N1 — turn picker: sire gate at open + lore disclosure rule.** The 1.4.7 picker opened unconditionally from the hub (slot 23) and printed every other online player's base race, Vampire-carrying and already-turning state as head lore — a subset of exactly the other-player data V4 admin-gated in `/race info`/`/race status`, readable by anyone, vampire or not, on cooldown or not. No turning could be *effected* from it (the click-time gates held), so it was an information/gate-symmetry gap, SMALL. Both halves now closed:
  - **Gate at open.** The sire gate is one predicate in the manager — pure `RaceManager.sireGateOpen(vampire, onCooldown)` + per-player read, beside `raceChoiceOpen` — and `RaceCommand.sireMayTurn` (the refusal wording every leg already shared) now reads it. `MenuManager.openTurnPicker` consults it via `RaceCommand.guiMayOpenTurnPicker` before building anything: a non-vampire or an on-cooldown sire gets sireMayTurn's own refusal and never sees the candidate list. The click path is unchanged — `guiOfferTurningToPlayer` still re-runs `sireMayTurn` and every per-target check at click time.
  - **Lore disclosure.** Candidate state lines are built by `MenuManager.turnCandidateLore(...)` and ride along only when the viewer may read another player's state under V4's `mayViewOther` rule (self or `argutusraces.admin`; a candidate is never the viewer, so in practice admin). A non-admin sire sees names and the offer prompt only; a target's state still surfaces in the click-time offer messages, exactly as `/race turn <player>` reports it — the shared path's own disclosure, identical on both legs.

**Tests:** `TurnPickerParityTest` (3 — the sire gate's truth table; lore hides all state from a non-admin viewer whatever the candidate's state; lore shows the full state set to an admin viewer, incl. the no-race line), both variants. Suite: 63/63 both variants (was 60).

---

## FULL-AUDIT FIX WAVE — F-1 + F-2 closed (1.4.9, full parity audit 2026-11-29)

**Audit traceability:** the 2026-11-29 FULL interface-parity audit of the final shipping tree (`~/workspace/parity-fullaudit-20261129.md`, Races part in `parity-fullaudit-parts/races.md`) censused 19 surfaces: 17 clean, 2 SMALL violations (F-1, F-2 below), 0 LARGE. Both closed here on Tyler's ruling (B) "fix all 79" (2026-11-29 18:30 EST). Build + stage only; deployment rides the release train.

**RENUMBER NOTE:** 1.4.9 was reserved for the vampire-church package (Faith §F14 cross-reference: bestowVampire seam etc.). This parity wave takes the number; **the vampire-church package renumbers to Races 1.4.10** (building on this tree when its turn comes). No vampire-church content is in this build.

- **F-1 — `/race status` progeny line is no longer sire-gated.** `RaceCommand.sendStatusLines` printed "Progeny turned: N" only inside its `if (sire != null)` block; the hub's Lineage item prints it in both branches and `/race info` prints it sire-or-not. The reachable case: a Door-1 vampire (race selection writes no lineage entry, so `sireOf` is null) who sired progeny via Door 2 saw the count in the hub and nothing on the text leg. **Named choice:** the line set is built by pure `RaceCommand.lineageStatusLines(sireDisplay, accidental, ritual, cured, progeny)` — sire line when a sire is recorded, progeny count ALWAYS (the fuller leg's rule; progeny is a fact about the subject, not about their sire). Suffixes (ACCIDENTAL / RITUAL / cured-provisional) and wording are byte-identical to the old nested block.
- **F-2 — the turn picker paginates; the silent 54-cap is gone.** `MenuManager.openTurnPicker` rendered heads into all 54 slots and broke at the 54th candidate — no pagination, no overflow pointer — while `/race turn <player>` and its completion reach every online player. It now renders 45 heads per page (`TURN_PICK_PAGE_SIZE`) with prev/next arrows (slots 45/53) and a page indicator (slot 49) in the bottom row whenever more than one page exists. **Named choices:** (a) page state rides in `TurnPickHolder` beside the target list it already carried — this plugin's menus keep no per-player page map, and no new state store was invented; the 1-arg holder constructor still defaults to page 0. (b) The candidate list is re-snapshotted on each page render — the picker's existing open-time snapshot semantics, unchanged; a target is still resolved live at click time ("no longer online" path intact). (c) The paging math is pure statics on MenuManager (`turnPickerPageCount` / `turnPickerClampPage` / `turnPickerPageStart` / `turnPickerPageEnd`), GuiSteps-shaped: pageCount ≥ 1, clamp in range, page windows tile the list with no gap and no overlap. Navigation slots are judged before any target mapping, so the bottom row is never an offer.

**Tests:** `StatusParityTest` (3 — progeny prints for a sire with no sire of their own, incl. the exact F-1 case; progeny alongside the sire line; the three sire suffixes survive the extraction byte-for-byte) + `TurnPickerParityTest` F-2 block (4 — page-count boundaries incl. the old 54 cap spanning two pages; clamping; the tiling property over 120 candidates; the holder carries its page, defaulting to 0), both variants. Suite: 70/70 both variants (was 63).

---

## GUI-FLOW FIX WAVE — L1 + S1–S6 closed (1.4.10, GUI-flow audit 2026-11-29)

**Audit traceability:** the 2026-11-29 GUI-flow audit (`~/workspace/gui-flow-parts/races.md`) walked all 6 GUI screens and judged them on reachability, dead ends, flow sense, discoverability, state honesty and consistency — a different lens from the parity audits (legs agreeing) — and found 1 LARGE (L1) + 7 SMALL (S1–S7, S7 an observation). All closed here on Tyler's ruling (B) "fix all 151" (2026-11-29 20:49 EST), the GUI-flow wave ruling across all thirteen plugins. Build + stage only; deployment rides the release train on Tyler's ship word.

**RENUMBER NOTE:** 1.4.10 was reserved for the vampire-church package (Faith §F14 cross-reference: bestowVampire seam etc.). This GUI-flow wave takes the number; **the vampire-church package renumbers to Races 1.4.11** (Faith side renumbers in its own wave record). No vampire-church content is in this build, and the §F14 cross-reference is untouched.

**What changed (navigation + disclosure only — no race stats, turning chances, gates or costs moved; every acting click still lands in the same shared RaceCommand paths):**
- **L1 — the two GUI components are one graph now.** The picker component {picker → confirm} and the hub component {hub → ritual, hub → turn picker} never met: the hub opened only from `/race hub`, the taught door (`/race menu`, the join message) opened the one-time picker, the post-confirm message never mentioned the hub, and an unraced player in the hub got only lore naming a command. Fixes: (a) the pick menu carries a **Race Hub door** (compass, bottom row) in every mode — the click path picker → hub; (b) the hub's Perks slot becomes a **Choose Your Race door** (click opens the picker) for a player with no base race — the click path hub → picker, covering both the unraced and the migration's owed base choice; (c) the post-confirm success message (GUI and `/race confirm` alike) **names the hub** as the player's home; (d) `/race help` lists the hub second, right after the picker, and the menu line says settled players are taken there. The graph edges are pure statics (`MenuManager.pickChromeAction`, `MenuManager.hubPickDoorShown`) so the reachability itself is unit-pinned.
- **S1 — settled players stop at the picker door.** `openPickMenu` (the public entry both `/race menu` and the hub door use) reads the manager's permanence predicate `raceChoiceOpen`: a settled player gets the refusal in chat ("You already have a race — choices are permanent. Your home is the race hub.") and lands on the hub, instead of walking pick → confirm to be refused at the final click. Belt and braces: the confirm screen itself now carries "You already have a race — CONFIRM will refuse." whenever the choice is closed, so no stale or future path can present the lock-in as available. The mode-preserving private opener (confirm BACK, Vampire-entry swap) is deliberately NOT gated — those flows belong to players whose choice is open.
- **S2 — turn picker BACK.** The picker was the only hub child with no BACK (ritual and confirm both have one); Esc stranded the sire in the world. A BACK item (redstone block, bottom chrome row, every page) returns to the hub, judged before any target mapping like the F-2 navigation.
- **S3 — Vampire-subrace picker return.** Clicking "Vampire (Subrace)" swapped the whole inventory with no in-GUI way back but Esc + reopen. The subrace mode now carries a BACK item returning to the plain race list (`pickChromeAction` "BACK_TO_NORMAL", that mode only — the plain and owed-choice modes have no normal list to return to).
- **S4 — the turning prompt: numbers stated, Esc = refusal (NAMED CHOICE: decline on close).** The prompt never stated its 60-second expiry nor quantified "one turning period" (20 minutes), and Esc-closing silently left the offer standing — no refusal reached the sire, and `/race accept` still worked afterwards. The lore is now built by pure `MenuManager.turningPromptLore(sireName, expireSeconds, periodMinutes)` from the live config values: the acceptance consequence reads "one turning period (20 minutes)", and the prompt states the expiry and the rule "Closing this prompt (Esc) REFUSES it — your sire is told." Enforcement: a new `InventoryCloseEvent` handler declines through the shared `declineTurning` path, but only when the offer still standing for the target is the very offer the prompt presented (`turningCloseDeclines(offerSire, holderSire)` — a stale prompt never declines a newer offer from another sire). ACCEPT/REFUSE clicks now run their shared paths BEFORE closing, so their close event reads no standing offer and is never double-counted. `/race accept`/`/race decline` after a prompt was never opened (or after Esc) behave exactly as the shared paths always have — Esc changes the prompt's meaning, not the offer system's.
- **S5 — hub readouts are marked as readouts.** Identity, Onset, Exposure, Blessing, Perks, Cure and Lineage display state and open nothing, but sat in the same grid and styling as the acting items (Cast, Offer, Rite, Turn Citizen), and clicking one did literally nothing. Every readout's lore now ends with the mark "Readout — your state at a glance; not a button." (`MenuManager.readout`), while acting items keep leading with what their click does. No item moved; the distinction is visible on hover before the click, which is the channel a chest GUI has.
- **S6 — the sire's price is printed before the offer.** The 4-hunger cost (`subrace.turning.sire-hunger-cost`) existed only in refusal text after a failed offer. One wording — `MenuManager.sirePriceLine` — now stands on both hub offer doors (Offer the Turning, Turn a Citizen) and as a standing item in the turn picker itself. Picker-lore honesty half: under the N1 privacy rule a non-admin sire's heads carry no state, but the lore printed a bare "Click to offer the turning" over heads that may already be vampires or already turning; the non-admin prompt now says the state is private and the offer itself will say if it cannot land. The disclosure rule itself is unchanged (the N1 pin's expectations were updated for the new wording, the rule it pins is the same).
- **S7 — no admin GUI exists: OBSERVATION, no code change (named disposition).** The audit graded this an observation, not a defect: every player-facing function has a GUI surface and every admin function (`set`, `accident`, admin `cure`, `reload`) is text-only, consistent with the plugin's own split (admins also gate the other-player views). Recorded here so the finding has a disposition; no admin panel was built in this wave.

**Tests:** `GuiFlowFixTest` (10 — hub door in every pick mode; chrome never swallows a race/Vampire slot; hub pick-door shown exactly to the raceless; mode-back only in VAMPIRE_SUBRACE; the settled gate is the permanence predicate's truth table; turn-picker chrome slots are never targets and never collide with the F-2 pager slots; the prompt lore states expiry, period and the Esc rule from its config inputs; close declines only the presented offer; the readout mark appends without mutating; the sire price line names the cost) + `TurnPickerParityTest` N1 lore pin updated for the S6 wording, both variants. Suite: 80/80 both variants (was 70).

---

## GUI-FLOW RE-AUDIT TAIL — NEW-1 + NEW-2 + NEW-3 closed (1.4.11, GUI-flow re-audit 2026-11-29)

**Audit traceability:** the fresh-reader GUI-flow RE-AUDIT of the shipped 1.4.10 code (`~/workspace/gui-flow-reaudit-parts/races.md`) closed all eight 1.4.10 findings (L1 + S1–S6 in code, S7 by its named disposition) and raised three NEW SMALLs against the fixed code — one live defect the S4 fix itself introduced (NEW-1), one leftover of L1's wording shape (NEW-2), and one latent trap for a future race (NEW-3). All three closed here on Tyler's ruling (A) "fix the tail, then ship" (2026-11-29 21:33 EST). Build + stage only; deployment rides the flow-wave release train on the standing gates.

**RENUMBER NOTE:** 1.4.11 was reserved for the vampire-church package (Faith §F14 cross-reference: bestowVampire seam etc.). This tail wave takes the number; **the vampire-church package renumbers to Races 1.4.12** (Faith side renumbers in its own wave record). No vampire-church content is in this build, and the §F14 cross-reference is untouched.

**What changed (the re-audit's three items, nothing else — no race stats, turning chances, gates or costs moved):**
- **NEW-1 — a same-sire re-offer no longer self-declines (the S4 fix, completed).** S4 keyed the prompt's Esc-close decline to the sire: standing offer's sire == presented prompt's sire. But `createOffer` overwrites unconditionally and nothing gates a second offer inside the 60-second window (the sire cooldown stamps only on acceptance), so a sire re-offering produced: new offer installed → new prompt opens → the FIRST prompt's close event fires → sire matches → the shared decline path cleared the NEW offer and told the target "You refuse the turning" — a refusal they never made, in front of a fresh prompt whose ACCEPT then found no offer. **Fix:** the decline is keyed to the offer INSTANCE. `RaceManager.TurningOffer` gains a per-instance sequence `id`; `createOffer` returns the installed instance; `RaceCommand.offerTurningToPlayer` opens the prompt on that instance; `TurningHolder` is stamped with `(sire, offerId)`; `turningCloseDeclines(offerSire, offerId, holderSire, holderId)` fires only when the standing offer IS the presented one. A re-offer — from the same sire or any other — now supersedes cleanly: the stale close declines nothing, the fresh prompt's own close still declines the fresh offer, and the S4 named choice (Esc = refusal, the sire is told) is unchanged for the prompt actually presented. ACCEPT/REFUSE clicks still clear the offer before their close fires, so no path double-counts.
- **NEW-2 — the hub Cast lore names the door on the same screen.** For a player with no base race, the Cast item (slot 20) still read "Pick a race first — /race menu." — the exact lore-pointer shape L1 cited, surviving on the one item the hallway didn't rewrite, so the hub gave two different directions for the same next step. The lore is now the pure `MenuManager.castNoRaceLore()`: "Pick a race first — the Choose Your Race door on this screen opens the picker." — naming the slot-18 door the L1 fix put on that very screen, which renders in exactly the state this lore shows in (no base race). The command still works; the screen no longer teaches it as the way.
- **NEW-3 — the base grid can never alias the Vampire entry (RESOLVED by reassignment, not merely documented).** The pick grid's `SLOTS` table had eleven entries and its last was 23 — `VAMPIRE_SLOT` itself. Dormant only because `Race.selectableBases()` returns ten (VAMPIRE excluded): an eleventh base race would have rendered on slot 23 in every mode and been shadowed there by the Vampire entry in NORMAL mode (`handlePickClick` tests `VAMPIRE_SLOT` before the race loop) — pickable in the subrace modes, unreachable in the plain picker. The grid now runs 10–16 / 20–22 / 24–25 — twelve seats with 23 left to the Vampire entry alone; today's ten bases keep their exact seats (indices 0–9 unchanged), so no live layout moved. The separation is pinned (`GuiFlowFixTest.baseGridNeverAliasesTheVampireEntry`): slots distinct, none equal to `VAMPIRE_SLOT` or either chrome slot, and grid length strictly greater than the selectable-base count — so a future base race that outgrows the grid fails a test at build time instead of failing a player in the menu.

**Tests:** `GuiFlowFixTest` 13 (was 10): the S4 close pin updated to the instance-keyed signature, + `closeDoesNotDeclineASameSireReoffer` (the stale prompt's close declines nothing when the standing offer is the same sire's fresh one; the fresh prompt's own close still declines it), + `castNoRaceLoreNamesTheDoorOnThisScreen` (names Choose Your Race, never "/race menu"), + `baseGridNeverAliasesTheVampireEntry` (the NEW-3 invariant above). Suite: 83/83 both variants (was 80).

## AUDIT-FIX WAVE — NEW-A + NEW-B closed (1.4.13, full audit of the shipped flow train 2026-11-29)

**Audit traceability:** the fresh full audit of the shipped flow-train code (1.4.11; `~/workspace/flowtrain-audit-parts/races.md`) re-verified all eleven prior findings closed (L1, S1–S7, NEW-1–NEW-3) and raised two NEW SMALLs against the shipped code — both leftovers of the L1 wording/consistency shape in places the earlier waves didn't reach. Both closed here on Tyler's ruling "fix all 40" (2026-11-29 22:28 EST); the wave ships on his conditional authorization (22:31 EST) once the re-audit verifies clean.

**RENUMBER NOTE:** the vampire-church package (Faith §F14 cross-reference: bestowVampire seam etc.) was last renumbered to Races 1.4.12 in the 1.4.11 record above. This audit-fix wave takes **1.4.13** (1.4.12 was never built); **the vampire-church package renumbers to Races 1.4.14** (Faith side renumbers in its own wave record). No vampire-church content is in this build, and the §F14 cross-reference is untouched.

**What changed (the audit's two items, nothing else — no race stats, turning chances, gates or costs moved):**
- **NEW-A — the cast refusal teaches the same door the hub teaches.** The no-race cast refusal in `SpellManager` still action-barred "Pick a race first - /race menu" — the exact pre-L1 pointer NEW-2 removed from the hub Cast item's lore, surviving on the very refusal that Cast click produces (both entry points: the cast gesture and the sneak + right-click alike). The text is now the pure `SpellManager.noRaceCastRefusal()`: "Pick a race first — the Choose Your Race door on the race hub (/race hub) opens the picker." — the same destination `MenuManager.castNoRaceLore` names. The command still works; no surface teaches it as the way any more.
- **NEW-B — ineligible hub doors refuse in place, consistently.** Offer the Turning (slot 23) refused in place (hub stays open, refusal fires); Cast (slot 20) and Turn a Citizen (slot 25) closed the hub first and refused into the void — two doors ejecting and one not, for the same class of click. Both now gate the close on a pure predicate: `hubCastRefusesInPlace(hasBaseRace, vampire)` — tryCast's own refusal condition, the same state castNoRaceLore renders in (a baseless vampire still proceeds: Summon Thrall needs no base race) — and `hubCitizenTurnRefusesInPlace(sireGateOpen)` — the sire gate slot 23's picker stands behind, so cooldown refusals stay in place too. Behind a refusal the hub stays open and the shared path's refusal fires; an eligible click still closes first, exactly as it always has.

**Tests:** `GuiFlowFixTest` 16 (was 13): + `castRefusalNamesTheHubDoorNotTheMenuCommand` (names Choose Your Race and /race hub, never "/race menu"), + `hubCastRefusesInPlaceExactlyWhenTryCastMustRefuse` (the full truth table, incl. the baseless-vampire proceeds case), + `hubCitizenTurnRefusesInPlaceExactlyBehindAClosedSireGate`. Suite: 86/86 both variants (was 83).

## CODE-QUALITY PASS — legibility + measured optimization (1.4.14, Tyler's order 2026-11-29)

**Scope discipline:** behaviour-preserving ONLY — no race stats, turning chances, gates, costs, config keys, commands, permissions, or persisted data keys moved. Tyler's order (2026-11-29 20:52 EST): "optimize the code and make it legible for agents and humans"; the pass ran after the audit-fix train shipped.

**RENUMBER NOTE:** the vampire-church package (Faith §F14 cross-reference: bestowVampire seam etc.) was last renumbered to Races 1.4.14 in the 1.4.13 record above. This code-quality pass takes **1.4.14**; **the vampire-church package renumbers to Races 1.4.15** (Faith side renumbers in its own wave record). No vampire-church content is in this build — the bestowVampire seam remains designed-only (no stub exists in the code), and the §F14 cross-reference is untouched.

**What changed:**
- **Legibility — class anchors.** The seven classes that carried no class-level javadoc now open with one naming their job and their SPEC anchors: `ArgutusRaces` (wiring order), `RaceManager` (state hub; permanence rule, sire gate, grant door, storage), `SpellManager` (signature actives + thrall lifecycle), `MenuManager` and `RaceCommand` (the two Interface-Law legs), `RaceListener` (the event leg), `Race` (the data enum). `EffectsEngine`'s javadoc gained its SPEC anchor lines.
- **Legibility — one name, one spelling.** `RaceManager` no longer mixes fully-qualified `java.util.List` / `java.util.Locale` with its own import block: `List` and `Locale` are imported and used plainly throughout.
- **Deduplication (identical behaviour, one home each).** `EffectsEngine`: the sun-damage tail shared by the vampire and Blood Demon sheets is now `applySunDamage`; the treant feeding step shared by photosynthesis and moonlight feeding is now `refillOneFood`; the random-nearby-block pick shared by Verdant Presence and Grave Bloom is now `randomBlockNear` (same random draws, same order). `RaceManager`: the exposure append+prune shared by player and citizen victims is now `appendExposure`. `SpellManager`: a dead empty branch in `spawnThrall` (a captured `ThrallInfo` whose only use was an empty `if` body) is gone; the removal it guarded still runs.
- **ARCHITECTURE.md** added at the repo root: entry points, manager map, hook seams, and where state lives (persisted vs runtime-only).
- **Dead code:** a full sweep found none removable — every public and private method in both trees has at least one caller (grep over main+test sources). Nothing was deleted on suspicion.
- **Optimization, measured honestly:** the hot paths were read first (engine tick, thrall tick, hub render). At this codebase's scale (a 2s tick over online players; thralls bounded by online vampires) no algorithmic waste exists to remove: the tick's per-player work is a fixed switch plus map reads, config reads are Bukkit map lookups, and `tickThralls` already early-returns when empty. The one structural candidate — merging the tick's two passes over online players — was left alone: the tick runs as three ordered phases (relapse poll for everyone → turning/onset completions → per-player reconcile), and folding the poll into the reconcile loop would reorder that phase timing across players to save one small collection walk per 2s. Not a trade a behaviour-preserving pass makes. The deduplications above are the pass's code-motion; they change no complexity class and no numbers are claimed for them.

**Tests:** no test was added, removed, or modified — the pass changes no behaviour for a test to pin. Suite: 86/86 both variants (unchanged from 1.4.13).

## VAMPIRE CHURCH — the Races half (1.4.15, Tyler's order 2026-11-29; FAITH-SPEC §F14)

**RENUMBER NOTE:** the design brief (~/workspace/argutus-faith/VAMPIRE-CHURCH-DESIGN.md) named this build Races 1.4.9; the release, parity, flow, audit-fix, and code-quality trains took 1.4.9–1.4.14 in the meantime (each wave record above carries its own renumber note). The package therefore ships as **1.4.15** — the renumber changes nothing else in the design.

**Scope discipline:** ONE new additive method plus its supporting marker plumbing and two readout touches — nothing else in Races changes. No new player commands. Cure/restore/turning behaviour is untouched by the new source (pinned).

**What changed:**
- `SubraceLogic`: `GrantSource.BESTOWAL` joins the enum (the no-passive-spread invariant test now pins 9 doors, BESTOWAL named); the seam's refusal decision as the pure `bestowalDecision(...)` + `BestowalDecision` enum; `bestowedLineage(source)` beside the RITUAL/ACCIDENTAL marker selectors.
- `RaceManager`: `bestowVampire(UUID, UUID)` — pays the sire hunger cost + cooldown stamp inside the seam, grants through the one door as BESTOWAL with the bestowed marker; `LineageEntry.bestowed` set by the grant door for BESTOWAL grants.
- `RaceStore`: persisted codec field `lineage-bestowed`, round-tripped like `lineage-ritual` (the brief's one addition to the frozen persisted keys).
- Readouts: BESTOWED marker on the `/race info` sire line, the `/race status` lineage lines, and the hub identity view's Lineage item; `cureInfoLines` gains the two §F14 sentences (vampire-founded churches bestow instead of curing; a vampire-led faction's churches do not cure while that leadership stands).
- Seam completion (post-build, same 1.4.15 — nothing had shipped): two additive reads ArgutusFaith 1.2.12 resolves reflectively now exist on `RaceManager` — `hasRace(UUID)` (the UUID twin of the shipped `hasRace(Player)`, which delegates to it; Faith's §F14 bestowal pre-check) and `lineageTurningMillis(UUID)` (the lineage's datable turning instant, `LineageEntry.when`; 0 = none datable, Faith's §F14.2 backfill rung 4 reads 0 as "unknown" and falls to the rung-5 fallback — the read never invents a date).
- SPEC: the "THE VAMPIRE CHURCH — see FAITH-SPEC §F14" cross-reference subsection in the vampire-overlay chapter (above).

**Tests:** `BestowalTest` 11 (new): the seam decision table (each refusal input independently, the brief's refusal order, the all-clear grant), BESTOWAL in the door list, marker selection (only BESTOWAL writes it), the lineage entry a BESTOWAL grant records (sire + marker, no self-sire), and the cure/restore-untouched pin. `StatusParityTest` 4 (was 3): + the BESTOWED status-line rendering. `RaceStoreTest`'s full-record round trip now carries `lineageBestowed`. `SeamReadsTest` 7 (seam completion): Faith's exact reflective lookups replicated as pins (`hasRace(UUID)` → boolean, `lineageTurningMillis(UUID)` → long, the shipped Player overload untouched), plus the turning read's sentinel truth table (turned record → its recorded instant; cured record keeps its instant; absent or undated entry → 0). Suite: 105/105 both variants (was 86/86 before the package, 98/98 at the package build).

## PER-RACE HEIGHTS — native SCALE attribute (1.4.16, Tyler's ruling 2026-12-03)

**The ruling (Tyler, verbatim):** Halfling 0.75, Dwarf 0.85, Human 1.0, Vampire 1.0, Merfolk 1.0, Tiefling 1.0, Elf 1.05, Orc 1.1, Demon 1.1, Treant 1.1. Aarakocra was not in the ruling and stays 1.0. Tyler's own race (Vampire) is 1.0 — his view does not change; the visible proof is a halfling/dwarf/orc body.

**What changed:**
- `RaceManager.applyAttributes` (both variants) now writes the player's SCALE attribute BASE value on every call (join, respawn, race set/change — it self-heals on login): the race's value from the new config `heights:` section, falling back to the approved table. Base value, never a modifier — nothing stacks, and a player with no race resolves to exactly 1.0 (the race-removal reset).
- `RaceScale` (new, pure — SpeedCap's pattern): the approved table as `defaultScale`, and `resolve(race, configured)` — a valid config value wins; missing (NaN), zero, or negative config falls back to the table; null race is always 1.0. Vampirism is a subrace overlay and never resizes the host; the VAMPIRE row covers legacy base-VAMPIRE records only.
- Config: a `heights:` section keyed by race with the approved defaults — tuning needs no rebuild. A value of 1.0 or a deleted line is vanilla size.
- **Scope discipline:** ONLY the scale attribute is written. Vanilla derives hitbox dimensions, eye height and the nameplate offset from scale itself; step height, gravity and block/entity interaction ranges are separate attributes and are deliberately untouched (a 1.1 orc is 1.98 blocks tall and still fits a standard doorway).

**Tests:** `RaceScaleTest` 6 (new): the approved table verbatim, the unruled race at 1.0, the no-race reset, missing/invalid config fallback, valid config overrides. The Bukkit base-value write itself cannot run headless — same as every other `applyAttributes` write, it is decided by the pinned pure mapping.

## MORPHS — the other shape (1.4.17, Tyler's rulings 2026-12-03)

**The table (Tyler, verbatim — one shape per race):** Vampire (subrace) -> Bat, Aarakocra -> Parrot, Tiefling -> Goat, Demon -> Blaze, Merfolk -> Dolphin, Treant -> Bee, Halfling -> Rabbit, Orc -> Hoglin, Dwarf -> Iron Golem, Elf -> Allay, Human -> Horse. (Dwarf was Silverfish in an earlier draft of the ruling; Tyler replaced it with Iron Golem — golem final, single form.) **Vampire precedence:** vampirism is an overlay, and a vampire's shape is the Bat whatever the base race — a Treant + Vampire morphs to Bat, never Bee (the Cursed Treant is the canonical case); the legacy base-VAMPIRE race reads Bat by its own row. The mapping lives in the pure `MorphForm.forIdentity`.

**The shape itself** (`MorphManager`, ticking every tick; decisions in the pure `MorphForm`/`MorphLogic`):
- `/morph` toggles. In form the player is invisible — hidden from every other player's client outright (armor/held items included) plus an invisibility effect — and a REAL entity of the form's type is glued to their position every tick (teleport; respawned across world changes). **The hide is a standing state, not a one-time write (1.4.20): the complete (viewer, morphed) bookkeeping is a pure function of who is online and who is morphed (`MorphLogic.hidePairs`), re-asserted on join, on world change, on respawn, and once a second in the slow tick, and the invisibility skin is refreshed before its hour runs out — 1.4.19 wrote each hide once and a platform tracker rebuild (a flying shape leaving and re-entering a witness's tracking range, above all) silently unmade it, leaving the player visible beside their own proxy.** The player's own SCALE base value becomes the animal's approximate size (config `morph.scale.*`, table fallback in `MorphLogic.morphScale`), so the fit is genuine: a bat at 0.5 stands 0.9 blocks tall and passes a 1-block hole (Tyler's explicit ruling); the Iron Golem is the one form that scales UP (1.5 = 2.7 blocks) and fits nothing small. Exiting restores the race height through the ordinary `applyAttributes` write — restore is exactly the 1.4.16 value, computed from race + `heights:` config with no morph input.
- Flight only for the flying shapes (Bat, Parrot, Blaze, Bee, Allay): `allowFlight` granted in survival/adventure, form fly-speed, revoked on exit via the same attribute write (an Aarakocra keeps its own flight). The Dolphin gets Dolphin's Grace while in water. Ground shapes walk at the form's gait multiplier (Horse 1.6, Iron Golem 0.9) via a dedicated `morph_speed` attribute modifier.
- **Trade-offs:** no attacking (damage-by-entity from a morphed player, projectiles included, is cancelled), no block/entity interaction (interact, interact-entity, break, place all cancelled). **Damage knocks the shape off** — damage drains the form-health pool in form, and the plugin's own environmental burns (demon water-acid) drain it like any other source. **SUNLIGHT IS THE EXCEPTION (Tyler's ruling, 2026-12-05, superseding the original 1.4.17 "bat shape is no sun shelter" law): a vampire in an active morph form is sun-resistant — the engine's sun burn does not apply at all, neither to the player's hearts nor as a drain on the form's pool. Un-morphed vampires burn under the ordinary sun rules.** (The `markPluginBurn` mechanism an earlier draft of this section described was never implemented; the pool routing in `MorphManager.onDamage` is the mechanism that actually shipped.)
- **Hunger burn is SLOW** (Tyler's ruling: a shape is for living in — long-term RP): one food point per `morph.hunger-minutes-per-point` (default 12 — a full bar sustains ~4 hours), computed by `MorphLogic.foodPointsBurned`. Deliberately NOT the Aarakocra flight burn. Starving (food 0) drops the form.
- **NO shift cooldown** — flickering is explicitly allowed (Tyler's ruling); the gate function `MorphLogic.canMorph` takes no time input, and `MorphLogicTest.shiftingHasNoCooldown` pins that.

**The world's reaction (Tyler's ruling: the creature is real, not a costume):**
- **Implemented by Races:** mobs never target the invisible PLAYER as a player — natural targeting of a morphed player is suppressed (`MorphLogic.suppressMobTarget`; a plugin's deliberate CUSTOM target is left alone), and morphing clears the target of every mob already hunting the player. The proxy is NOT invulnerable and NOT a display entity: damage dealt to it is cancelled on the creature and ROUTED to the player (with the damager, when there is one), which knocks them out of form like any damage — the world hit the animal; the person bleeds. **One carve-out (1.4.20, `MorphLogic.proxyDamageRoutes`): SUFFOCATION and CONTACT suffered by the proxy never route — they are imposed by the proxy's glued position (AI off, teleported onto the player's exact spot), not by the world hitting the animal, and the player's own body already pays those causes itself; the events are still cancelled on the creature, so the proxy takes nothing either. Every other cause — attacks, projectiles, fire, lava, falls — routes exactly as before.** The proxy is non-persistent, has no AI of its own (it never wanders, burrows into stone, or fights back — the no-attack trade-off applies to the shape itself), and drops nothing because it never dies: its damage is intercepted before it can fall.
- **Vanilla-natural (not implemented, not suppressed):** what other creatures make of the proxy is vanilla's business, falling out of its real type — zombies hunt an Iron Golem shape, a real iron golem reads a Blaze/Hoglin shape as a hostile presence, predators notice a Rabbit. Races adds no fake reactions and removes none of vanilla's.
- **NPC seam:** Argutus NPCs reads morph state through three public reads on `RaceManager` (the `hasRace(UUID)` reflective pattern, pinned by `MorphSeamTest`): `isMorphed(UUID)`, `morphFormOf(UUID)` (the form's name, null when not morphed), `morphReadsHostile(UUID)` (Blaze/Hoglin — the guard read). NPCs-side behavior (guards reacting to hostile-type shapes in faction land) is NOT in this train; the read side is shipped and documented here for the NPCs train that consumes it.

**Unlock gating — the five channels** (all decisions in `MorphLogic`, state in the per-player record: `morph-rolled`, `morph-unlocked`, `morph-source`, `morph-used`, `morph-beacons`):
1. **MANIFESTATION** — one random roll per character, ever: at race-set, at turning (the grant door), or at first login after 1.4.17 for existing characters (a race or subrace on the record; brand-new players roll at race-set). The roll is a pure function of the UUID (`MorphLogic.manifests`, splitmix64) at config `morph.manifestation-chance` (default 0.07), so both servers always agree; the outcome is stored immediately and never re-rolls. A carrier gets NO badge: they learn by an **omen** — the form's dream line, delivered once per session (join, after sleep, or when the roll lands mid-session) until their first morph.
2. **CHURCH RITE** — churches are ArgutusFaith religions; each carries ONE morph trait, designated by its founder from a form the founder personally HOLDS (unlock included — `MorphLogic.designateDecision`), via `/morph consecrate` at the church's temple. `/morph rite`, standing at a temple (config `morph.rite.radius`), wakes the seeker's shape when the church's trait IS their form, consuming the offering (`morph.rite.offerings`, Door-4 discipline: consumed on success only). Church facts are read through the FaithHook morph seam (manager().temples()/nearestTempleTo/religion — founder id + the §F14 founder stamp). Traits persist in `players/morph-churches.yml` — the shared players/ directory both servers mount (moved there in 1.4.20; the file briefly sat in the data-folder root in the 1.4.17–1.4.19 code, which is NOT shared, and had never been written live, so nothing migrated). **Discovery rule:** no surface lists churches, traits, or holders; the rite at a church reveals only THAT church's trait, to someone standing there.
3. **VAMPIRE LINEAGE** — a vampire may bat-morph while their recorded sire (lineage entry, ACCIDENTAL included) currently HOLDS the unlock: a LIVE check at morph time (`RaceManager.sireLineHolds` walks the sire line over loaded maps + the shared files; never a snapshot). Sire-less/founder vampires use channels 1/2/5.
4. **VAMPIRE CHURCHES** — at the rite, a founder-stamped vampire church (§F14) whose founder holds the Bat trait bestows bat morph on a vampire seeker even when no trait was designated (`MorphLogic.riteDecision`'s vampireChurchBestows input).
5. **TYLER'S GRANT** — settled in code like the Cursed Treant migration: Tyler's record (`SubraceLogic.TYLER_UUID`) holds the unlock outright (`morph-source: GRANT`, applied at load on either server via the shared players directory); his shape is the Bat by vampire precedence over his Treant base.

**Church beacons:** a church's founder toggles its beacon at its temple (`/morph beacon`); the flag lives in `morph-churches.yml` (a beacon may exist before any trait — finding churches is meant to be easy). Beacons render PER PLAYER as a column of END_ROD light at the temple, drawn only for players whose personal master toggle is on (`/morph beacons on|off`, stored per player, config default `morph.beacons.default-on: true`, render distance `morph.beacons.render-distance`) — particles addressed to that player alone, never a world change (`MorphLogic.beaconVisible` = founder lit AND player toggle on).

**Commands:** `/morph` (toggle), `/morph status`, `/morph rite`, `/morph consecrate`, `/morph beacon`, `/morph beacons <on|off>`, `/morph grant <player>` (admin). The hub GUI leg is unchanged in this train; the morph family is text-first (the rite/consecration are place-bound acts, performed standing at a temple).

**Tests:** `MorphFormTest` 10 (table verbatim, golem-not-silverfish, vampire precedence over every base, bat fits a 1-block hole, golem scales up, flight set, swimmer, hostile set), `MorphLogicTest` 17 (roll determinism/distribution/edges, gate incl. sire-line-only-for-vampires and its live-check shape, NO-cooldown pin, rite verdicts incl. channel 4, designation verdicts, scale fallback + restore split, slow-burn math, beacon AND-gate, target suppression, hostile read), `MorphStoreTest` 5 (record round trip, absent-state reads, morph-only record not "empty", church store round trip + beacon preservation + trait-less beacon), `MorphSeamTest` 3 (the NPC seam's exact signatures). Suites: 146/146 both variants (was 111/111 at 1.4.16).

**Founder-agnostic churches + the NPC-faction gate (Tyler's rulings, later 2026-12-03):** the church-trait system does not care what KIND of founder a church has. A church's founder may be an NPC citizen: a citizen who holds a shape (or is a vampire, for the bat) can designate that trait to their church exactly as a player founder does, and the church bestows through the rite the same way — including to players (a player may wake the bat at an NPC-founded vampire church whose citizen founder holds the trait). All founder reads (`formOfStored`, `canMorph`, `founderMayTeach`) resolve player records and citizen records through the same code. Citizens carry the same one-roll-ever manifestation discipline in their own citizen records (`morph-rolled/-unlocked/-source`): NPC vampires roll for the bat on onset, other citizens roll for their shape at citizen creation/onset (the roll rides the citizen's first races load), and a citizen's sire is RETAINED past onset completion (`lineage-sire`) so citizen sire lines stay live-checkable exactly as players'. A citizen bestowal seam (`RaceManager.grantCitizenMorphUnlock`) is the write an NPCs-driven citizen rite lands through, and the one designation path (`RaceManager.designateChurchTrait`) serves the player command and the NPCs plugin alike.

**The gate (Tyler's narrowing):** NPC-founded trait churches are allowed ONLY in NPC factions. A citizen of a PLAYER-led faction may personally carry and inherit a trait — rolls and sire lines are unaffected — but may not found a trait church with it; a player faction's religious landscape stays under player control. The check is `RaceManager.founderMayTeach`, composed of live reads: the founder's citizen record (NpcsHook) → their faction (the citizen's NPCs owner record, ownerType FACTION + ownerId; the Factions membership read as fallback) → the faction's leader (Factions `byId` → `leader()`) → the leader is a citizen = NPC-led (`MorphLogic.founderGatePermits`). The gate binds at designation AND at every rite (a gated church teaches nothing, trait or vampire bestowal alike), and every unreadable step fails CLOSED for citizens. Player founders are never gated.

**What remains NPCs-side (follow-up, not this train):** citizens DECIDING to found religions, choosing traits, and performing their own rites (NPCs calls `RaceManager.designateChurchTrait(religionId, founderId)` and `grantCitizenMorphUnlock` when it does); NPC guards/citizens consuming the morph seam (`RaceManager.isMorphed/morphFormOf/morphReadsHostile`) for behavior; citizen omens (citizens have no screen — their carriers matter through their churches and lines, not through dreams).

**Tests, final:** `MorphFormTest` 10, `MorphLogicTest` 18 (adds the founder-gate truth table), `MorphStoreTest` 6 (adds the citizen record round trip: retained lineage sire + citizen morph state), `MorphSeamTest` 3. Suites: **148/148 both variants**.

**Denial messaging (Tyler's rulings, later 2026-12-03):** a locked player who runs `/morph` is always TOLD — never a silent no-op — by pure-logic denial kinds (`MorphLogic.denialFor/denialLine`, pinned verbatim in tests): NO_SHAPE (no race yet), NOT_BORN (the born-with-it line: the gift "is born in the blood, and you were not born with it", gesturing at the churches' rites without naming any), LINE_DOES_NOT_CARRY (a vampire whose sire's blood lacks the bat — the line is named as the blocker, so the lineage rule is legible), NO_LINE_TO_CARRY (a sire-less vampire). Omens carry the same framing: after the form's dream line, `MorphLogic.OMEN_FRAMING` — "It has been in your blood since the day you were born. It is only now stirring awake." Final suites: **150/150 both variants**.

**Command change (Tyler's ruling, later 2026-12-03):** the morph command is **`/morph`** — a standalone command (own executor `MorphCommand`, declared in plugin.yml), NOT `/race morph`. The whole morph family moved with it: `/morph` (toggle), `/morph status`, `/morph rite`, `/morph consecrate`, `/morph beacon`, `/morph beacons on|off`, `/morph grant <player>` (admin). `/race` no longer routes or completes "morph"; its help carries one pointer line. The omen hint reads `(/morph)`. Non-morph race commands are untouched.

**PER-FORM REDESIGN + NINE AVENUES + COMBAT (Tyler's rulings, later 2026-12-03 — this addendum SUPERSEDES the single-form, no-attack, and damage-knocks-out text above wherever they conflict):**

**Per-form unlock model.** The unlock record is per-character, per-form (`morph-forms: {FORM: channel}` in the player record; legacy single unlocks migrate to the native form on read). A character's NATIVE forms are their base race's form — and for vampires, the base form PLUS the Bat (bat is the vampire DEFAULT, never a replacement: Tyler's cursed treant holds Bat and Bee). Channels grant SPECIFIC forms: a church bestows its trait's form to any supplicant regardless of race; relics/feats/sites grant their own form; mentorship teaches the mentor's form; the deep drink grants the bat. Born-with-it manifestation rolls TWICE, independently: the base roll at race-set (salted function `MorphLogic.manifests`) and the bat roll at turning (`manifestsBat`, differently salted) — a vampire can be born with either, both, or neither. Sire inheritance gates the BAT only. `/morph` = the default form (MorphLogic.defaultFormPick: vampire→bat if accessible; else last-used; else native; else any held); `/morph <form>` = a specific earned form (per-form denial otherwise); `/morph list` (or status) = the player's OWN earned forms — the one list discovery allows. Founders designate from forms they HOLD (plural), one trait per church, `/morph consecrate [form]`.

**COMBAT IN FORM (revises the trade-off).** PvP and PvE are allowed in form — but morphs fight as the CREATURE: gear does not apply (the vanilla blow is cancelled and re-dealt at the form's attack damage: Bat 1, Parrot 1, Rabbit 1, Allay 1, Goat 2, Horse 2, Bee 2+poison sting, Dolphin 3 (+2 and knockback ramming in water), Blaze 6, Hoglin 6+heavy knockback, Iron Golem 15+launch). Signatures: Blaze's fireball volley (3 small fireballs, incendiary off) rides the attack input (left-click) with a config cooldown; a morphed player's arrows are cancelled (creatures don't shoot). Creatures that never attack in vanilla (Bat/Parrot/Rabbit/Allay/Horse) carry token feeble damage — small forms are genuinely weak; that is the point. **FORM HEALTH (Tyler CONFIRMED, settled law):** each form's durability pool is the creature's vanilla HP (Bat 6, Rabbit 3, Parrot 6, Goat 10, Dolphin 10, Bee 10, Horse 15, Blaze 20, Allay 20, Hoglin 40, Iron Golem 100). Damage — to the player or the proxy, from ANY source — drains the pool first (`MorphLogic.poolAbsorb`); the one carve-out is sunlight for a morphed vampire, which never applies at all (Tyler's ruling, 2026-12-05: vampire morphs are sun-resistant); the player's HP is untouched while it lasts; at zero the form BREAKS and only the excess spills onto the player. Pools refill only after `morph.combat.pool-refill-seconds` (60) out of form — re-morphing sooner resumes the drained pool (no flicker-refill). Block/entity interaction remains barred in form (no hands), spellcraft remains barred. **NAMETAGS (Tyler's ruling):** while morphed the player's nametag is fully hidden via a main-scoreboard team (`argutus_morph`, NameTagVisibility NEVER; prior team membership captured and restored — the races codebase runs no team system of its own); the proxy NEVER carries a custom name, so look-at tools read an ordinary creature. The tab list is untouched (out of scope, per the ruling).

**THE TWELVE CHANNELS** (all config-gated under `morph.avenues.*`, all writing the same record via `RaceManager.grantForm`): 1 MANIFESTATION (above). 2 CHURCH RITE (above, per-form grants). 3 SIRE INHERITANCE (bat only, live check). 4 VAMPIRE CHURCHES (above). 5 TYLER'S GRANT (the bat, settled in his record). 6 **MENTORSHIP** (LIVE): `/morph teach <player>` — the teacher's teachable form (native if held, else default) passes to the target; the cost is the TEACHER's cooldown (`mentorship.teacher-cooldown-days: 7`). 7 **NPC MENTORS** (races-side LIVE, NPCs follow-up): petition state (`/morph petition`, `RaceManager.hasOpenPetition`), citizen initiation seam (`initiateDecisionFor/applyInitiate` — citizen's native form, citizen-side cooldown in the citizen record); citizens DECIDING to initiate is NPCs-plugin behavior. 8 **WILD SITES** (mechanism LIVE, config placeholders): `morph.avenues.wild-sites.sites.<FORM> {world,x,y,z,radius}` — empty by design (coordinates are ops facts); `/morph wild` performs the solo ritual there with the rite's offering. 9 **PILGRIMAGE** (mechanism LIVE, placeholders): same schema under `pilgrimage.sites`; reaching it is the gate (`require-offering: false` default); `/morph pilgrimage`. 10 **THEMATIC FEATS** (LIVE): quiet counters in the player record, lived in TRUE shape, one per form — Bat: Night Vigil (a full night ≥400 exposed seconds under open sky, judged at dawn; threshold 1 night), Dolphin: Long Swim 3,000 blocks in water, Parrot: High Roost Y=240 airborne, Goat: Summit Y=180 grounded, Blaze: Baptism of Fire 30s in lava, Bee: Hundred Harvests (100 mature crops), Rabbit: Fleetfoot 5,000 sprinted blocks, Hoglin: Thick Hide 200 hearts survived, Iron Golem: Long Vigil 30 minutes near villagers, Allay: Kindred Song 60s near wild allays, Horse: Long Road 10,000 blocks on foot. Thresholds config: `feats.thresholds.<key>`. 11 **TOURNAMENT BOON** (grant path LIVE): `RaceManager.grantForm(uuid, form, "TOURNAMENT")` + `/morph grant <player> [form]` (admin) — the Tournaments plugin calls it when a champion is crowned; Tournaments-side wiring is a follow-up. 12 **FACTION HONOR** (LIVE minus treasury): `/morph honor <player>` — the bestower must lead the RECIPIENT's faction (FactionsHook.isFactionLeader: factionOf(member).leader()); bestows the leader's teachable form (source HONOR). The treasury cost is NOT implemented — the Factions hook exposes no treasury write; flagged follow-up. 13 **FORM RELICS** (LIVE): a named/lore'd item with a PDC form tag (`argutusraces:relic_form`), right-click to consume and wake its form (source RELIC); drops are config (`relics.drops.<MOB> {form, chance}`) with built-in defaults — each creature drops its OWN relic rarely (Bat 1%, Parrot 5%, Goat 2%, Blaze 2%, Dolphin 2%, Bee 2%, Rabbit 5%, Hoglin 3%, Iron Golem 2%, Allay 5%, Horse 1%); materials config (`relics.items.<form>`); freely tradeable, no soulbinding. 14 **THE DEEP DRINK** (LIVE): the feed gesture on a carrier vampire who is NOT your sire (the ordinary feed still refuses other vampire targets) — eligibility is `AvenueLogic.deepDrinkDecision`; success at `deep-drink.chance` (0.25) grants the bat (DEEP_DRINK); failure lays a BLOOD DEBT: Weakness II 60s + Hunger 30s + 4 food drained, and no deep drink again for `debt-hours` (24).

**Tests, final:** MorphFormTest 12 (adds combat profiles + base-form), MorphLogicTest 25 (adds per-form rite, bat-roll independence, default-form rule, per-form access, pool absorb/spill, per-form denial), MorphStoreTest 8 (adds per-form round trip + legacy migration), AvenueLogicTest 7 (teach/initiate/site/honor/deep-drink/feat/relic decisions), MorphSeamTest 3. Suites: **166/166 both variants**.
## 1.4.18 — Sleep rules: Nether beds for the peoples of the dark, vampires sleep by day (Tyler's rulings, 2026-12-03)

**Lineage note:** this release branches from 1.4.16 (`7903f3f`) and was built in parallel with the 1.4.17 morph train; it merges onto main AFTER 1.4.17 lands. Version numbers: `1.4.18` (Paper 26.3) / `1.4.18-hybrid1` (hybrid 1.21.1). Player-facing only — NPC citizens are untouched.

**The rulings, as implemented:**

1. **Nether beds.** A player whose BASE race is Demon or Tiefling, or who carries the Vampire subrace, may use a bed in the Nether: no explosion — they rest there and the bed sets their respawn point in the Nether. Every other race keeps vanilla behavior exactly (the bed explodes). The End is out of scope: vanilla everywhere there.
2. **The vampire window.** Vampires (the subrace, any base race — and stage-3 relapse, which re-attaches this same axis) may sleep ONLY during overworld day. At night the bed refuses with an action-bar message in the world's voice: **"The night is yours — a vampire's rest comes only with the sun."** (dark red). During the day, vanilla refuses beds to everyone; for vampires the plugin inverts it — day entry is forced open. This REPLACES the pre-1.4.18 blanket ban ("Vampires do not sleep."), which survives only as the message shown when `sleep.vampire-day-sleep` is switched off.
3. **The dusk wake.** A completed vampire day-sleep advances the overworld to DUSK (`sleep.dusk-time`, default 13000 — nightfall, the vampire's waking hour), not dawn. The two populations never share a sleep window (by day only vampires can be in beds; by night vampires cannot), so the dusk target never fights a normal dawn skip — verified in the decision table: an overworld NIGHT_SKIP is redirected to dusk ONLY when a plugin-managed vampire day-sleeper is in deep sleep in that world; every other overworld skip passes through untouched.
4. **The gate reads the overworld clock in every dimension** (Tyler's approved default): a vampire's Nether bed is gated by the sun they cannot see. The day/night test reuses the existing `vampire.night-start`/`vampire.night-end` window (default 13000/23000), so the sleep gate and the vampire night package can never disagree about what night is.
5. **Non-vampire Demon/Tiefling:** overworld = vanilla night rules untouched; Nether = no day/night gate at all — their beds simply work (entry is forced, which also answers the platform's dimension check; see below).

**Config** (new `sleep:` section, both variants): `nether-beds` (master switch for the Nether rule, default true), `nether-sleep-races` (base races, default `[DEMON, TIEFLING]`; an ABSENT key means the defaults, a present-but-empty list means no base race qualifies), `vampire-day-sleep` (default true; off restores the pre-1.4.18 total ban), `dusk-time` (default 13000).

**How it is built — fully event-driven, no watcher task.** All law lives in the pure class `SleepLogic` (`decideBed`, `decideSkip`, `isDay`, `duskTarget`/`duskSkipAmount`, `netherEligible`); `RaceListener`'s sleep section is only glue, and it tracks plugin-managed sleepers (players the plugin itself put into a bed) in a map cleared on bed-leave and quit.

- **Entry/refusal — `PlayerInteractEvent` (HIGHEST, ignoreCancelled).** A right-click on a bed is decided BEFORE vanilla acts. Forced cases: the interact is cancelled and the player is put to bed via `HumanEntity.sleep(location, force=true)`. Refused vampires in the Nether: the interact is cancelled (which is also what prevents the explosion) and the refusal message shows. Refused vampires in the overworld: the interact is left alone and the refusal lands in `PlayerBedEnterEvent` instead, so the message fires exactly once. A `PlayerBedEnterEvent` backstop force-retries next tick if a forced case somehow reached vanilla and was refused (`NOT_POSSIBLE_NOW`/`NOT_POSSIBLE_HERE` — e.g. an off-hand click).
- **Platform evidence (bytecode-verified against a real Paper 1.21.1-133 server jar; the 26.3 variant relies on the same long-standing Bukkit API contracts, javap-checked on both API jars):**
  - The Nether bed explosion is the bed block's use outcome — cancelling the interact prevents it outright.
  - `CraftHumanEntity.sleep(loc, force)` → `ServerPlayer.startSleepInBed(pos, force)`: with force=true the vanilla problem verdict (day, dimension, distance, obstruction — everything except OTHER_PROBLEM) is discarded and entry succeeds; the Bukkit bed-enter event fires inside with result OK. On success the handler ALSO calls `setRespawnLocation(bed, true)` explicitly — vanilla's click path sets respawn as a side effect of its range check, and the explicit call makes "rest in the Nether = respawn in the Nether" deterministic rather than incidental.
  - One cosmetic platform artifact: in a world where vanilla deems sleep impossible, the platform shows its own "sleep.not_possible" action-bar text even on a successful forced entry. It is client noise on top of a working sleep; the plugin does not fight it.
- **Completion — vanilla decides WHEN, the plugin decides WHERE.** The platform's sleep tick was read in bytecode: there is NO time-of-day condition on the skip — a world whose deep-sleepers (sleep ticks ≥ 100) satisfy its `playersSleepingPercentage` rule (counted over that world's own non-spectator population) skips, firing a cancellable `TimeSkipEvent` (NIGHT_SKIP) whose skip amount a plugin may rewrite. So:
  - **Sleep percentage interaction:** vanilla enforces the percentage per-world, unchanged. A lone vampire day-sleeping in the overworld completes when the percentage of OVERWORLD players asleep is met — with the default 100 that means every overworld player (only vampires can be in beds by day, so in practice every overworld player must be a sleeping vampire, or the percentage must be lowered). The plugin never touches the percentage, the gamerule, or the deep-sleep threshold; it only re-aims the resulting skip.
  - Overworld skip + a managed vampire day-sleeper in deep sleep → the skip amount is rewritten so the world lands exactly at the next dusk (`duskSkipAmount`, strict-after math: a skip computed at exactly dusk targets the FOLLOWING dusk, never a zero-length skip backwards).
  - Nether skip + managed sleepers → the skip is CANCELLED (the Nether has no cycle to advance; without the cancel a Nether rest would end the moment deep sleep is reached). Exception: if one of the deep sleepers is a vampire whose day-sleep completed, the overworld is advanced to dusk directly (respecting its `doDaylightCycle` gamerule) and the Nether sleepers are woken — the vampire's rest is over wherever they slept it.
  - 26.3 API note: there `TimeSkipEvent` extends `ClockTimeSkipEvent` and names a world CLOCK rather than a world; the Paper variant resolves the clock against the worlds' default clocks (preferring a world holding a managed sleeper, then the overworld). The hybrid variant uses `TimeSkipEvent.getWorld()` directly. This is the ONLY code difference between the variants' sleep glue.

**Tests:** `SleepLogicTest` 10 per variant (new): the day/night window incl. its exact bounds, the Nether eligibility table (listed races, vampire via subrace, unlisted races, null race), the full bed decision table (Nether vampire gated by the overworld clock in both directions, Demon-vampire decided as a vampire, ineligible Nether races left to explode, master switch off, emptied config list, overworld vampire window, toggle-off restoring the ban, non-vampires untouched, End out of scope), the skip decision table (dusk redirect, plain dawn pass-through, Nether rest cancel, vampire Nether dusk-advance, night-time Nether cancel-without-advance), and the dusk arithmetic (same-day, wrap past midnight, exactly-at-dusk strictness, skip-amount consistency).

## 1.4.21 — Armor stow: a morph wears no armor (Tyler's report, 2026-12-07)

**The report:** Tyler, in bat form: "i am a bat now and my armor is showing — please hide it." **Diagnosis:** the morph hide removes the player from every OTHER client's view outright (hidePlayer), but the morphed player's OWN third-person view still rendered their worn armor — vanilla draws armor through the invisibility skin, so four pieces floated where the bat flew. The armor was never copied to the proxy; it is the player's own equipment rendering through the effect.

**The ruling implemented:** while morphed (ANY form), the player's armor does not exist on their body. On morph, the four pieces (helmet, chestplate, leggings, boots) are STOWED into the player's persisted races record (`morph-stowed-armor` in players/<uuid>.yml — the same per-player store that persists morph-forms) and the slots clear; on unmorph the exact pieces come back. Hand items are untouched; the proxy, the form-health pool, and every other morph behaviour are unchanged.

**How it is built — store-and-swap (this codebase does no packet work, so no equipment-packet masking).** All decisions live in the pure generic seam `ArmorStowLogic` (unit-tested with stand-in pieces — the registry-era APIs cannot construct an ItemStack off a live server); `MorphManager` is the Bukkit hands, `RaceManager`/`RaceStore` persist.

- **No loss, ever — the accounting contract.** The stow is written to disk (record write + save) BEFORE the slots clear, and the record's stow is cleared only AFTER a restore places the pieces. Every stowed piece is accounted for exactly once at restore: **PLACE** (slot empty — it goes home), **DISCARD** (the slot already holds the same piece — the crash-window twin, where the platform's own player-data save restored the worn piece while the stow still stood; the stow copy is dropped, never duplicated), or **DISPLACE** (the slot holds a different piece somebody put there meanwhile — the stowed piece takes its slot home and the interloper is displaced to the inventory, dropping at the player's feet only if the inventory has no room; nothing is voided).
- **Every ending restores.** Unmorph restores. A form switch carries the stow across (slots stay empty throughout). Death sheds the shape WITHOUT restoring — the slots are already empty, so the armor never enters the death drops — and the respawn restores from the standing stow. A player who quits or rides a server restart mid-morph keeps the stow in the record; the next join restores it (they arrive in true shape). A stow standing while unmorphed is therefore always transient.
- **No re-equip in form.** While morphed, armor cannot be put back on: inventory clicks into an armor slot and shift-clicks of armor pieces are cancelled with an action-bar line ("The shape wears no armor."), drags across the armor slots are cancelled, and dispenser equips are cancelled. Right-click equip needs no new door — morph already cancels every interaction in form. With the slots unreachable, a restore can never collide with worn gear except on the abnormal paths the DISCARD/OVERFLOW rules already judge.
- **Sun law interaction (verified):** the vampire helmet exemption reads the live helmet slot (`EffectsEngine.handleVampireSun`/`handleBloodDemonSun`), but the morphed-vampire sun resistance (Tyler's settled law, 1.4.19) lives in the shared tail `applySunDamage`, which refuses on `isMorphed` BEFORE any damage is dealt — so a stowed helmet changes nothing in form (no burn, no pool drain, exactly as with the helmet worn), and out of form the helmet is back on before the engine's next tick can judge it. Water/rain refuges and the out-of-form helmet exemption are untouched.

**Tests:** `ArmorStowLogicTest` 13 per variant (new): full/partial/empty stows, the standing-stow merge with displacement, the form-switch identity, full and partial restores, the restart-restore path (a persisted stow onto a bare player), occupied-slot overflow, the identical-twin DISCARD (no duplication), the exactly-once accounting invariant, list normalisation, and the armor type-name table. `MorphStoreTest` +1 per variant: a record without a stow writes no `morph-stowed-armor` section and reads back clean.

## 1.4.22 — The Skeleton: a feat-earned shape that does not burn, and the self-exclusion (Tyler's orders, 2026-12-07)

**The twelfth shape is nobody's birthright.** Tyler's order: "allow players to morph into a skeleton if they kill enough of them" — followed the same day by "Add the skeleton with no burn" and "Allow the bow too." The morph table gains a thirteenth row, `SKELETON`, and it is the table's first **FEAT-ONLY** form: no race is born to it (`MorphForm.forIdentity`/`baseForm` never yield it, with or without the vampire overlay), so the shape is earned by any race through a feat, or not held at all. The row carries the creature's own numbers, by the settled combat law: form-health pool **20** (a wild skeleton's vanilla HP), attack damage **3** (its melee on Normal), scale 1.0, ground gait 1.0, and `hostile` — the world (and Argutus NPCs' guards, through the same `readsHostile` seam) reads the shape as a hostile presence, exactly as it reads a wild skeleton. The 1.4.21 armor stow covers the form with no special case: the stow is form-generic in `MorphManager.morph`, so a skeleton shape wears no armor like every other shape.

- **The feat: The Hundred Bones.** Kill **100** skeletons and the shape is yours (source `FEAT`, through the same `RaceManager.grantForm` door, the same unlock message, and the same annals line as every other feat). The counter is a quiet record counter like the other feats — persisted in `morph-feats` under the key `hundred-bones`, threshold tunable at `morph.avenues.feats.thresholds.hundred-bones` (default 100). **Both bone-walkers count (Tyler's ruling): the wither skeleton IS a skeleton — one kill, one point, no bonus for the nastier brother.** The count decision is pure (`AvenueLogic.hundredBonesKill`, on the entity type name). Only kills **credited to a player** count (the death event's killer; a skeleton that falls, burns, or dies to a mob earns nobody anything), and — as with every feat, whose counters are the body's own education — only kills made **in true shape** count: morph time doesn't teach. Feat progress is exposed exactly where the other feats expose theirs, which today is nowhere in the UI: the counters are quiet, and this one is quiet in the same way.
- **NO BURN (Tyler's ruling, verbatim: "Add the skeleton with no burn").** A wild skeleton burns at dawn; the earned shape does not. Neither the proxy creature nor the morphed player may ignite or take fire damage **from daylight**. The decision is pure (`MorphLogic.daylightBurnExempt` — the Skeleton only); the hands cancel daylight combustion at its source (`MorphManager.onCombust`): sunlight combustion arrives as the *plain* `EntityCombustEvent`, while combustion by a block (standing fire, lava) or by another entity (a flaming blow) rides the event's subclasses and is **not** daylight — it burns exactly as it should. Fire from any other source is out of the ruling's scope and behaves as it does for every other shape. This is the shape's own law, not the vampire's: the settled morphed-vampire sun resistance (1.4.19, in `EffectsEngine`) is a different rule in a different engine and is untouched, as is every other form's behaviour.
- **The bow is in (Tyler: "Allow the bow too").** The Skeleton's signature is **BOWSHOT**, the second ranged signature after the Blaze's FIREBALL, wired the same way: on the attack input (left click) while morphed, the shape looses **one true arrow** at full-draw speed (cooldown `morph.combat.bowshot-cooldown-ms`, default 1000 — the volley it mirrors is three fireballs per 1500). When the arrow lands, its damage is pinned to the form's own attack damage (3): the decision of whether a projectile is the form's own signature shot is pure (`MorphLogic.signatureShot`, on the projectile's type name — `SMALL_FIREBALL` for FIREBALL, `ARROW` for BOWSHOT). The arrow is the shape's, not the player's gear: like a wild skeleton's, it cannot be picked up and reused. Every other projectile of a morphed player still dies at the standing gate — creatures do not shoot bows; the skeleton IS the bowman.
- **THE SELF-EXCLUSION (Tyler's ruling: "Let the attacks work but not hit the player ghost — same for the iron golem and other morphs with attacks").** A morphed player's attacks must work fully against every other target but must **never** land on that player's own proxy — no damage, no knockback, no launch, no sting, and no routing into the attacker's own form-health pool. This closes the logged Iron Golem bug: the proxy is glued to the player's exact position, so a swing selected the proxy as the nearest living thing, and the re-dealt blow (the golem's 15 against its own 100 pool) plus its LAUNCH rider hit the shape the player was standing in until the form broke. The exclusion is **one shared decision**, pure (`MorphLogic.ownProxyStrike` — the victim's registered proxy owner IS the attacker), consulted at every attack layer: the melee re-deal gate in `onAttack` (the blow is cancelled and simply never re-dealt, so `applySignature` never runs against the proxy — KNOCKBACK, LAUNCH, STING, and RAM all die with it), the signature-projectile branches (FIREBALL and BOWSHOT alike), and the pool-routing chokepoint in `onDamage` (every route into a form pool passes that branch, so damage sourced from the proxy's own player is refused there whatever path an attack took — the guarantee standing behind the gate). It is generic to **all forms, present and future** — no per-form cases. Another player's proxy is **not** excluded (its owner differs: striking someone else's shape, and being struck in yours, works exactly as before), and ordinary mobs and players are never excluded (they carry no registered owner).

**Tests:** 205 per variant (199 pre-existing + 6 new): `MorphFormTest` +1 (the skeleton is the feat-only row — identity/baseForm never yield it, row values verbatim, `/morph skeleton` name resolution) plus the hostile-read and combat-profile pins extended to the new row; `AvenueLogicTest` +2 (the Hundred Bones feat definition and completion at threshold; both bone-walkers count, strays/zombies/skeleton horses do not); `MorphLogicTest` +3 (the self-exclusion decision — own proxy excluded, another player's proxy NOT excluded, non-proxy victims and null inputs never excluded; the signature-shot table; the daylight-burn exemption is the Skeleton's alone).
