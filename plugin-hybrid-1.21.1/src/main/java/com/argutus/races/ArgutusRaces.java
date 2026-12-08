package com.argutus.races;

import com.argutus.races.hook.AnnalsHook;
import com.argutus.races.hook.FactionsHook;
import com.argutus.races.hook.FaithHook;
import com.argutus.races.hook.NpcsHook;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Plugin entry point. Wiring order on enable: RaceManager (state) →
 * SpellManager / MenuManager / hooks → listeners → the /race command →
 * the EffectsEngine tick timer. On disable, all loaded records settle
 * to their per-player files and live thralls are removed.
 * See ARCHITECTURE.md for the full map.
 */
public class ArgutusRaces extends JavaPlugin {

    private RaceManager raceManager;
    private SpellManager spellManager;
    private MenuManager menuManager;
    private EffectsEngine engine;
    private MorphManager morphManager;
    private RaceCommand raceCommand;
    private NpcsHook npcsHook;
    private FaithHook faithHook;
    private AnnalsHook annalsHook;
    private FactionsHook factionsHook;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        raceManager = new RaceManager(this);
        spellManager = new SpellManager(this);
        menuManager = new MenuManager(this);
        engine = new EffectsEngine(this);
        morphManager = new MorphManager(this);
        npcsHook = new NpcsHook(getLogger());
        faithHook = new FaithHook(getLogger());
        annalsHook = new AnnalsHook(getLogger());
        factionsHook = new FactionsHook(getLogger());

        getServer().getPluginManager().registerEvents(new RaceListener(this), this);
        getServer().getPluginManager().registerEvents(spellManager, this);
        getServer().getPluginManager().registerEvents(menuManager, this);
        getServer().getPluginManager().registerEvents(morphManager, this);

        raceCommand = new RaceCommand(this);
        if (getCommand("race") != null) {
            getCommand("race").setExecutor(raceCommand);
            getCommand("race").setTabCompleter(raceCommand);
        }
        // 1.4.17: /morph is a standalone command (Tyler's ruling) — its
        // own executor shell over the race command's morph family.
        MorphCommand morphCommand = new MorphCommand(this);
        if (getCommand("morph") != null) {
            getCommand("morph").setExecutor(morphCommand);
            getCommand("morph").setTabCompleter(morphCommand);
        }

        long period = Math.max(1L, getConfig().getLong("engine.tick-period-ticks", 40L));
        getServer().getScheduler().runTaskTimer(this, engine, period, period);
        // The morph runtime ticks every tick: the proxy creature is glued
        // to its player per-tick, and its slow work (burn, omens, beacons)
        // is cadence-gated inside.
        getServer().getScheduler().runTaskTimer(this, morphManager, 1L, 1L);

        raceManager.refreshAllOnline();

        getLogger().info("ArgutusRaces enabled: 10 races + the Vampire and Werewolf subraces loaded"
                + " (citizen turning: " + (npcsHook.available() ? "on" : "off")
                + ", faith hook: " + (faithHook.available() ? "on" : "off")
                // The factions hook resolves lazily and retries, so "pending"
                // at enable time (Factions not up yet) is normal, not a failure.
                + ", thrall faction guard: " + (factionsHook.available() ? "on" : "pending") + ").");
    }

    @Override
    public void onDisable() {
        if (morphManager != null) morphManager.shutdown();
        if (raceManager != null) raceManager.saveAll();
        if (spellManager != null) spellManager.removeAllThralls();
    }

    public RaceManager getRaceManager() { return raceManager; }
    public RaceCommand getRaceCommand() { return raceCommand; }
    public SpellManager getSpellManager() { return spellManager; }
    public MenuManager getMenuManager() { return menuManager; }
    public EffectsEngine getEngine() { return engine; }
    public MorphManager getMorphManager() { return morphManager; }
    public NpcsHook getNpcsHook() { return npcsHook; }
    public FaithHook getFaithHook() { return faithHook; }
    public AnnalsHook getAnnalsHook() { return annalsHook; }
    public FactionsHook getFactionsHook() { return factionsHook; }
}
