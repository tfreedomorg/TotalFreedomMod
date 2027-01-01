package me.totalfreedom.totalfreedommod;

import java.io.InputStream;
import java.util.Optional;
import java.util.Properties;

import me.totalfreedom.api.BuildInfo;
import me.totalfreedom.api.IAutoEject;
import me.totalfreedom.api.IGameRuleHandler;
import me.totalfreedom.api.blocking.item.IItemValidator;
import me.totalfreedom.api.blocking.sweep.ISweepScheduler;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEconomy;
import me.totalfreedom.api.player.IJoinLeaveMessages;
import me.totalfreedom.api.rank.IConsoleSenderRegistry;
import me.totalfreedom.api.vanish.IVanishService;
import me.totalfreedom.api.afk.IAfkService;
import me.totalfreedom.totalfreedommod.afk.NoAfkService;
import me.totalfreedom.totalfreedommod.banning.BanManager;
import me.totalfreedom.totalfreedommod.banning.PermbanList;
import me.totalfreedom.totalfreedommod.banning.StrikeList;
import me.totalfreedom.totalfreedommod.banish.BanishManager;
import me.totalfreedom.totalfreedommod.blocking.*;
import me.totalfreedom.totalfreedommod.blocking.command.CommandBlocker;
import me.totalfreedom.totalfreedommod.blocking.entity.*;
import me.totalfreedom.totalfreedommod.blocking.item.ConsoleSpamFilter;
import me.totalfreedom.totalfreedommod.blocking.item.ItemValidator;
import me.totalfreedom.totalfreedommod.blocking.packet.CrashPacketService;
import me.totalfreedom.totalfreedommod.blocking.sign.SignValidator;
import me.totalfreedom.totalfreedommod.blocking.spawner.SpawnerValidator;
import me.totalfreedom.totalfreedommod.blocking.sweep.SweepScheduler;
import me.totalfreedom.totalfreedommod.bridge.CoreProtectBridge;
import me.totalfreedom.totalfreedommod.bridge.EssentialsBridge;
import me.totalfreedom.totalfreedommod.bridge.LibsDisguisesBridge;
import me.totalfreedom.totalfreedommod.bridge.EaglerBridge;
import me.totalfreedom.totalfreedommod.bridge.WorldEditBridge;
import me.totalfreedom.totalfreedommod.caging.Cager;
import me.totalfreedom.totalfreedommod.cmd.CommandLoader;
import me.totalfreedom.totalfreedommod.config.MainConfig;
import me.totalfreedom.totalfreedommod.discord.DiscordBridge;
import me.totalfreedom.totalfreedommod.disguise.DisallowedDisguises;
import me.totalfreedom.totalfreedommod.eco.EcoManager;
import me.totalfreedom.totalfreedommod.framework.ServiceManager;
import me.totalfreedom.totalfreedommod.freeze.Freezer;
import me.totalfreedom.totalfreedommod.lockup.LockupManager;
import me.totalfreedom.totalfreedommod.fun.*;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.player.PlayerList;
import me.totalfreedom.totalfreedommod.player.PlaytimeService;
import me.totalfreedom.totalfreedommod.rank.ConsoleSenderRegistry;
import me.totalfreedom.totalfreedommod.rank.RankManager;
import me.totalfreedom.totalfreedommod.sql.FreedomDatabase;
import me.totalfreedom.totalfreedommod.ssh.SshDaemon;
import me.totalfreedom.totalfreedommod.shop.ShopManager;
import me.totalfreedom.totalfreedommod.shop.ParticleEffectService;
import me.totalfreedom.totalfreedommod.tablist.TabList;
import me.totalfreedom.totalfreedommod.title.TitleManager;
import me.totalfreedom.totalfreedommod.util.FLog;
import me.totalfreedom.totalfreedommod.vanish.NoVanishService;
import me.totalfreedom.totalfreedommod.world.GenerationService;
import me.totalfreedom.totalfreedommod.world.WorldManager;

/**
 * Composition root for the plugin. Loads configuration, registers every service and bridge in
 * dependency order, and exposes the curated {@code FreedomAPI} view over them.
 * {@link TotalFreedomMod} only connects this to Bukkit's plugin lifecycle.
 */
public class FreedomAggregate
{

    private final TotalFreedomMod plugin;
    private final ServiceManager services;
    private final ServiceManager bridges;
    private final IVanishService noVanish;
    private final IAfkService noAfk;

    private BuildInfo buildInfo;
    private MainConfig config;
    private ConsoleSenderRegistry consoleSenderRegistry;

    public FreedomAggregate(TotalFreedomMod plugin)
    {
        this.plugin = plugin;
        this.services = new ServiceManager(plugin);
        this.bridges = new ServiceManager(plugin);
        this.noVanish = new NoVanishService(plugin.getServer());
        this.noAfk = new NoAfkService();
    }

    /**
     * Loads build metadata. Called from {@code onLoad()}, before any service exists.
     */
    public void load()
    {
        buildInfo = loadBuildInfo();
    }

    /**
     * Loads configuration, runs one-time migrations, and registers/starts every service and
     * bridge in dependency order. Called from {@code onEnable()}.
     */
    public void enable()
    {
        config = new MainConfig(plugin);
        config.load();
        PlayerData.refreshConfig();

        ConfigConverter configConverter = new ConfigConverter(plugin);
        configConverter.convertRanksYaml();
        config.load();
        PlayerData.refreshConfig();

        services.register(FreedomDatabase.class, FreedomDatabase::new);
        services.register(SavedFlags.class, SavedFlags::new);
        services.register(WorldManager.class, WorldManager::new);
        services.register(GenerationService.class, GenerationService::new);
        services.register(RankManager.class, RankManager::new);
        services.register(TitleManager.class, TitleManager::new);
        services.register(PlayerList.class, PlayerList::new);
        services.register(PlaytimeService.class, PlaytimeService::new);

        // Both run over staff records, which the player list loads when it starts.
        configConverter.convertAdminConsoleRanks();
        configConverter.convertCosmeticRankHolders();

        consoleSenderRegistry = new ConsoleSenderRegistry(plugin);
        consoleSenderRegistry.load();

        services.register(CommandLoader.class, CommandLoader::new);
        services.register(CommandBlocker.class, CommandBlocker::new);
        services.register(SweepScheduler.class, SweepScheduler::new);
        services.register(ItemValidator.class, ItemValidator::new);
        services.register(ConsoleSpamFilter.class, ConsoleSpamFilter::new);
        services.register(SignValidator.class, SignValidator::new);
        services.register(CrashPacketService.class, CrashPacketService::new);
        services.register(EventBlocker.class, EventBlocker::new);
        services.register(BlockBlocker.class, BlockBlocker::new);
        services.register(MobBlocker.class, MobBlocker::new);
        services.register(EntityNameValidator.class, EntityNameValidator::new);
        services.register(EntitySizeGuard.class, EntitySizeGuard::new);
        services.register(SpawnerValidator.class, SpawnerValidator::new);
        services.register(ProjectileGuard.class, ProjectileGuard::new);
        services.register(TextDisplayGuard.class, TextDisplayGuard::new);
        services.register(WaypointGuard.class, WaypointGuard::new);
        services.register(InteractBlocker.class, InteractBlocker::new);
        services.register(PotionBlocker.class, PotionBlocker::new);
        services.register(LoginProcess.class, LoginProcess::new);
        services.register(AntiNuke.class, AntiNuke::new);
        services.register(AntiDrop.class, AntiDrop::new);
        services.register(AntiSpam.class, AntiSpam::new);

        services.register(EcoManager.class, EcoManager::new);
        services.register(ShopManager.class, ShopManager::new);
        services.register(ParticleEffectService.class, ParticleEffectService::new);
        services.register(JoinLeaveMessages.class, JoinLeaveMessages::new);
        services.register(Announcer.class, Announcer::new);
        services.register(ChatReaction.class, ChatReaction::new);
        services.register(ChatManager.class, ChatManager::new);
        services.register(TextFilterService.class, TextFilterService::new);
        services.register(BanManager.class, BanManager::new);
        services.register(PermbanList.class, PermbanList::new);
        services.register(StrikeList.class, StrikeList::new);
        services.register(ProtectArea.class, ProtectArea::new);
        services.register(SpawnManager.class, SpawnManager::new);
        services.register(GameRuleHandler.class, GameRuleHandler::new);
        services.register(GameModeGuard.class, GameModeGuard::new);
        services.register(DisallowedDisguises.class, DisallowedDisguises::new);

        // Single admin utils
        services.register(CommandSpy.class, CommandSpy::new);
        services.register(PotionSpy.class, PotionSpy::new);
        services.register(SignSpy.class, SignSpy::new);
        services.register(BookSpy.class, BookSpy::new);
        services.register(Cager.class, Cager::new);
        services.register(Freezer.class, Freezer::new);
        services.register(Orbiter.class, Orbiter::new);
        services.register(Muter.class, Muter::new);
        services.register(LockupManager.class, LockupManager::new);
        services.register(BanishManager.class, BanishManager::new);
        services.register(SpectatorBlocker.class, SpectatorBlocker::new);
        services.register(Fuckoff.class, Fuckoff::new);
        services.register(AutoEject.class, AutoEject::new);

        services.register(MovementValidator.class, MovementValidator::new);
        services.register(EntityWiper.class, EntityWiper::new);
        services.register(ServerPing.class, ServerPing::new);

        // Fun
        services.register(Landminer.class, Landminer::new);
        services.register(MP44.class, MP44::new);
        services.register(Jumppads.class, Jumppads::new);
        services.register(Trailer.class, Trailer::new);
        services.register(Clownfish.class, Clownfish::new);
        services.register(Explosives.class, Explosives::new);

        // SSH
        services.register(SshDaemon.class, SshDaemon::new);

        // Discord
        services.register(DiscordBridge.class, DiscordBridge::new);

        // Tab list
        services.register(TabList.class, TabList::new);

        // Start All Services
        services.start();

        // Start bridges
        bridges.register(CoreProtectBridge.class, CoreProtectBridge::new);
        bridges.register(EssentialsBridge.class, EssentialsBridge::new);
        bridges.register(LibsDisguisesBridge.class, LibsDisguisesBridge::new);
        bridges.register(EaglerBridge.class, EaglerBridge::new);
        bridges.register(WorldEditBridge.class, WorldEditBridge::new);
        bridges.start();
    }

    /**
     * Stops bridges, then services, in that order. Called from {@code onDisable()}.
     */
    public void disable()
    {
        bridges.stop();
        services.stop();
    }

    public ServiceManager services()
    {
        return services;
    }

    public ServiceManager bridges()
    {
        return bridges;
    }

    public CommandLoader commands()
    {
        return services.require(CommandLoader.class);
    }

    public MainConfig config()
    {
        return config;
    }

    public BuildInfo buildInfo()
    {
        return buildInfo;
    }

    public IConsoleSenderRegistry consoleSenders()
    {
        return consoleSenderRegistry;
    }

    public FreedomDatabase database()
    {
        return services.require(FreedomDatabase.class);
    }

    public PlayerList players()
    {
        return services.require(PlayerList.class);
    }

    public IBank bank()
    {
        return economy().serverBank();
    }

    public IEconomy economy()
    {
        return services.require(EcoManager.class);
    }

    public ShopManager shop()
    {
        return services.require(ShopManager.class);
    }

    public RankManager ranks()
    {
        return services.require(RankManager.class);
    }

    public TitleManager titles()
    {
        return services.require(TitleManager.class);
    }

    public WorldManager worlds()
    {
        return services.require(WorldManager.class);
    }

    public GenerationService generation()
    {
        return services.require(GenerationService.class);
    }

    public IVanishService vanish()
    {
        return Optional.ofNullable(plugin.getServer().getServicesManager().load(IVanishService.class))
                       .orElse(noVanish);
    }

    public IAfkService afk()
    {
        return Optional.ofNullable(plugin.getServer().getServicesManager().load(IAfkService.class))
                       .orElse(noAfk);
    }

    public IJoinLeaveMessages joinLeaveMessages()
    {
        return services.require(JoinLeaveMessages.class);
    }

    public IItemValidator itemValidator()
    {
        return services.require(ItemValidator.class);
    }

    public BanManager bans()
    {
        return services.require(BanManager.class);
    }

    public IAutoEject autoEject()
    {
        return services.require(AutoEject.class);
    }

    public ISweepScheduler sweepScheduler()
    {
        return services.require(SweepScheduler.class);
    }

    public IGameRuleHandler gameRules()
    {
        return services.require(GameRuleHandler.class);
    }

    private BuildInfo loadBuildInfo()
    {
        final Properties props = readResource("build.properties");
        final Properties gitprops = readResource("git.properties");

        final String author = props.getProperty("buildAuthor", "unknown");
        final String codename = props.getProperty("buildCodeName", "unknown");
        final String version = props.getProperty("buildVersion", plugin.getPluginMeta().getVersion());
        final String date = gitprops.getProperty("git.build.time", "unknown");
        final String head = gitprops.getProperty("git.commit.id.abbrev", "unknown");

        return new BuildInfo(author, codename, version, date, head);
    }

    private Properties readResource(String name)
    {
        final Properties properties = new Properties();
        try (InputStream in = plugin.getResource(name))
        {
            if (in != null)
            {
                properties.load(in);
            }
            else
            {
                FLog.warn("Build resource '{}' not found in plugin jar; using defaults.", name);
            }
        }
        catch (Exception ex)
        {
            FLog.warn("Could not read build resource '{}'", name, ex);
        }
        return properties;
    }
}
