# ArgutusRaces

Fantasy races plugin for the Argutus Gaming Minecraft servers. On first join
a player picks one of **11 races** (menu-driven); the pick is permanent —
changes only via admin command (`/race set`). The race tag shows in chat and
the tab list, and an effects engine ticks every 2 seconds applying each
race's conditional perks and drawbacks. All numbers live in `config.yml`.

Highlights:

- **Vampire** — night Strength/Speed, permanent Night Vision, lifesteal,
  blood-feeding instead of food, sun damage; drinking enderman blood blinks
  the drinker a few blocks away.
- **Halfling, Dwarf, Human** and seven more, each with its own perk/drawback
  pair and one active spell on sneak + right-click.
- Race picks are stored in a single `players.yml` shared between the hybrid
  and vanilla servers — one pick rules both.

## Versions

- **1.4.0** — Paper 26.3 build (`plugin/`): Door 3 accidental transmission
- **1.4.0-hybrid1** — hybrid 1.21.1 build (`plugin-hybrid-1.21.1/`), for the
  Youer (NeoForge + Bukkit) server.

## Building

Maven. JDK 25 for the Paper build, JDK 21 for the hybrid build:

```sh
cd plugin && mvn package                # Paper 26.3
cd plugin-hybrid-1.21.1 && mvn package  # hybrid 1.21.1
```

Full design in `SPEC.md`.
