package com.argutus.races;

import org.bukkit.plugin.java.JavaPlugin;

public class ArgutusRaces extends JavaPlugin {

    private RaceManager raceManager;
    private SpellManager spellManager;
    private MenuManager menuManager;
    private EffectsEngine engine;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        raceManager = new RaceManager(this);
        spellManager = new SpellManager(this);
        menuManager = new MenuManager(this);
        engine = new EffectsEngine(this);

        getServer().getPluginManager().registerEvents(new RaceListener(this), this);
        getServer().getPluginManager().registerEvents(spellManager, this);
        getServer().getPluginManager().registerEvents(menuManager, this);

        RaceCommand command = new RaceCommand(this);
        if (getCommand("race") != null) {
            getCommand("race").setExecutor(command);
            getCommand("race").setTabCompleter(command);
        }

        long period = Math.max(1L, getConfig().getLong("engine.tick-period-ticks", 40L));
        getServer().getScheduler().runTaskTimer(this, engine, period, period);

        raceManager.refreshAllOnline();

        getLogger().info("ArgutusRaces enabled: 11 races loaded.");
    }

    @Override
    public void onDisable() {
        if (raceManager != null) raceManager.save();
        if (spellManager != null) spellManager.removeAllThralls();
    }

    public RaceManager getRaceManager() { return raceManager; }
    public SpellManager getSpellManager() { return spellManager; }
    public MenuManager getMenuManager() { return menuManager; }
    public EffectsEngine getEngine() { return engine; }
}
