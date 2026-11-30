# ArgutusRaces — Architecture

Eleven base races plus the Vampire subrace overlay, for Paper 26.3
(`plugin/`) and the 1.21.1 hybrid (`plugin-hybrid-1.21.1/`). The two
trees are the same code; they differ only in Bukkit attribute enum
names (`Attribute.MAX_HEALTH` vs `Attribute.GENERIC_MAX_HEALTH`, etc.)
and the `plugin.yml` version line. Design law lives in `SPEC.md`;
this file is the map of where things live.

## Entry points

- **`ArgutusRaces`** (plugin main) — wires everything on enable:
  `RaceManager` → `SpellManager` / `MenuManager` / hooks → listeners
  (`RaceListener`, `SpellManager`, `MenuManager`) → the `/race`
  command (`RaceCommand`) → the `EffectsEngine` tick timer
  (`engine.tick-period-ticks`, default 40 ticks / 2s). On disable:
  records settle, thralls are removed.
- **`/race`** — `RaceCommand` (text leg) and `MenuManager` (GUI leg)
  are the two player surfaces. Interface Law: same data, same rules —
  every gate lives in `RaceManager`, the surfaces only render/parse.

## Manager map

| Class | Job |
|---|---|
| `RaceManager` | The state hub. All per-player state (race, subrace, lineage, turnings, onsets, exposures, wards), the grant door (`grantSubrace`), the permanence rule, the sire gate, attributes, managed potion effects, kits. |
| `EffectsEngine` | The 2s tick: conditional effect reconciliation, sun/water/dry-out/flight/photosynthesis mechanics, turning + onset completion, relapse polling. |
| `SpellManager` | Signature actives (one cast slot; Vampire subrace wins it with Summon Thrall) and the thrall lifecycle. |
| `RaceListener` | Events: join/quit lifecycle, feeding (Door 3 accidental turning), combat, hunger drain, XP, bed/phantom gates, death rules. |
| `MenuManager` | GUI surfaces: picker, hub, turning prompt, turn pickers. Pure render/dispatch helpers are static and unit-tested. |
| `RaceStore` | Persistence only — per-player/per-citizen YAML files, legacy migration. No live Bukkit state. |
| `SubraceLogic` | Pure decisions for the subrace system (migration, onset/turning timing, relapse ladder, variants, display names). Bukkit-free, fully unit-tested. |
| `FactionLogic`, `SpeedCap`, `WorldState` | Small pure helpers: faction reads, the movement-speed cap, world/weather queries. |
| `Race`, `Subrace` | Data enums: display names, spell names, perk/weakness lines. |

## Seams (hooks, all reflective + fail-closed)

- **`hook/FaithHook`** → ArgutusFaith: blessing gate (a blessed target
  cannot be turned), cure state, and the relapse stage clock
  (FAITH-SPEC §F13.7). Faith also calls back into
  `RaceManager.restoreVampire(UUID)` reflectively at relapse stage 4.
  The future Faith §F14 bestowal seam (`RaceManager.bestowVampire`)
  is designed but **not built** — no stub exists.
- **`hook/NpcsHook`** → ArgutusNPCs: citizen subrace reads/writes
  (citizen onsets complete through it).
- **`hook/FactionsHook`** → ArgutusFactions: same-faction reads
  (thrall target guard, ethnostate composition via
  `RaceManager.getEffectiveRace`).
- **`hook/AnnalsHook`** → the shared annals: turnings, onsets,
  relapses are recorded as server history.
- **`SubraceGrantedEvent`** — fired by the grant door for every grant,
  tagged with its `SubraceLogic.GrantSource`.

## Where state lives

- **Persisted** (`RaceStore`): `players/<uuid>.yml` and
  `citizens/<uuid>.yml` in the plugin data folder (the hybrid folder
  is the shared master across both servers). A record is read fresh
  on join/first touch and written back only by the server holding it,
  only when dirty — offline players' files are never rewritten.
- **Runtime only** (`RaceManager`/`SpellManager`/`EffectsEngine`):
  turning offers, sire cooldowns, staged selections, managed-effect
  bookkeeping, hunger-drain debt, provoked-mob marks, thralls,
  cooldowns, and the engine's per-race timers. None of it survives a
  restart, by design.
- **Config**: `config.yml` in each tree's resources — every balance
  number is read from it at use time; no locked number is hard-coded.
