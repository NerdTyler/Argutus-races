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
        npcsHook = new NpcsHook(getLogger());
        faithHook = new FaithHook(getLogger());
        annalsHook = new AnnalsHook(getLogger());
        factionsHook = new FactionsHook(getLogger());

        getServer().getPluginManager().registerEvents(new RaceListener(this), this);
        getServer().getPluginManager().registerEvents(spellManager, this);
        getServer().getPluginManager().registerEvents(menuManager, this);

        raceCommand = new RaceCommand(this);
        if (getCommand("race") != null) {
            getCommand("race").setExecutor(raceCommand);
            getCommand("race").setTabCompleter(raceCommand);
        }

        long period = Math.max(1L, getConfig().getLong("engine.tick-period-ticks", 40L));
        getServer().getScheduler().runTaskTimer(this, engine, period, period);

        raceManager.refreshAllOnline();

        getLogger().info("ArgutusRaces enabled: 10 races + the Vampire subrace loaded"
                + " (citizen turning: " + (npcsHook.available() ? "on" : "off")
                + ", faith hook: " + (faithHook.available() ? "on" : "off")
                // The factions hook resolves lazily and retries, so "pending"
                // at enable time (Factions not up yet) is normal, not a failure.
                + ", thrall faction guard: " + (factionsHook.available() ? "on" : "pending") + ").");
    }

    @Override
    public void onDisable() {
        if (raceManager != null) raceManager.saveAll();
        if (spellManager != null) spellManager.removeAllThralls();
    }

    public RaceManager getRaceManager() { return raceManager; }
    public RaceCommand getRaceCommand() { return raceCommand; }
    public SpellManager getSpellManager() { return spellManager; }
    public MenuManager getMenuManager() { return menuManager; }
    public EffectsEngine getEngine() { return engine; }
    public NpcsHook getNpcsHook() { return npcsHook; }
    public FaithHook getFaithHook() { return faithHook; }
    public AnnalsHook getAnnalsHook() { return annalsHook; }
    public FactionsHook getFactionsHook() { return factionsHook; }
}
