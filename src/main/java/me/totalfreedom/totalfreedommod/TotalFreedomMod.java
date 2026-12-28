package me.totalfreedom.totalfreedommod;

import java.io.File;
import java.util.Optional;

import me.totalfreedom.api.*;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.slf4j.LoggerFactory;

import me.totalfreedom.api.blocking.item.IItemValidator;
import me.totalfreedom.api.blocking.sweep.ISweepScheduler;
import me.totalfreedom.totalfreedommod.cmd.Messenger;
import me.totalfreedom.totalfreedommod.cmd.CommandLoader;
import me.totalfreedom.api.economy.IBank;
import me.totalfreedom.api.economy.IEcoManager;
import me.totalfreedom.api.rank.IConsoleSenderRegistry;
import me.totalfreedom.api.vanish.IVanishService;
import me.totalfreedom.api.afk.IAfkService;
import me.totalfreedom.api.player.IJoinLeaveMessages;
import me.totalfreedom.totalfreedommod.banning.BanManager;
import me.totalfreedom.totalfreedommod.banning.PermbanList;
import me.totalfreedom.totalfreedommod.config.MainConfig;
import me.totalfreedom.totalfreedommod.framework.ServiceManager;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.player.PlayerList;
import me.totalfreedom.totalfreedommod.rank.RankManager;
import me.totalfreedom.totalfreedommod.sql.FreedomDatabase;
import me.totalfreedom.totalfreedommod.shop.ShopManager;
import me.totalfreedom.totalfreedommod.title.TitleManager;
import me.totalfreedom.totalfreedommod.util.FLog;
import me.totalfreedom.totalfreedommod.util.FUtil;
import me.totalfreedom.totalfreedommod.util.MethodTimer;
import me.totalfreedom.totalfreedommod.world.GenerationService;
import me.totalfreedom.totalfreedommod.world.WorldManager;

/**
 * Connects {@link FreedomAggregate}, the composition root that owns every service and its
 * lifecycle, to Bukkit's plugin lifecycle. Implements {@link FreedomPlugin} by delegating to the
 * aggregate; holds no service state of its own.
 */
public class TotalFreedomMod extends JavaPlugin implements FreedomPlugin
{

    public static final String CONFIG_FILENAME = "config.yml";

    private final Messenger messenger = new Messenger(this);

    private FreedomAggregate aggregate;

    @Override
    public void onLoad()
    {
        FLog.setLoggers(getSLF4JLogger(), getComponentLogger());

        // Register here; PluginProvider#get() then calls from the services manager itself rather than storing its own atomic reference.
        Bukkit.getServicesManager().register(FreedomAPI.class, this, this, ServicePriority.Highest);

        aggregate = new FreedomAggregate(this);
        aggregate.load();
    }

    @Override
    public void onEnable()
    {
        FLog.info("Created by Madgeek1450 and Prozza");
        FLog.info("Version {}", aggregate.buildInfo().formattedVersion());
        FLog.info("Compiled {} by {}", aggregate.buildInfo().date(), aggregate.buildInfo().author());

        final MethodTimer timer = new MethodTimer();
        timer.start();

        // Delete unused files
        FUtil.deleteCoreDumps();
        FUtil.deleteFolder(new File("./_deleteme"));

        BackupManager backups = new BackupManager(this);
        backups.createBackups(TotalFreedomMod.CONFIG_FILENAME, true);
        backups.createBackups(PermbanList.CONFIG_FILENAME);

        aggregate.enable();

        timer.update();
        FLog.info("Version {} enabled in {}ms", getPluginMeta().getVersion(), timer.getTotal());
    }

    @Override
    public ChunkGenerator getDefaultWorldGenerator(String worldName, String id)
    {
        if (aggregate != null && aggregate.generation() != null)
        {
            final Optional<ChunkGenerator> generator = aggregate.generation().generatorFor(worldName);

            if (generator.isPresent())
                return generator.get();
        }

        return super.getDefaultWorldGenerator(worldName, id);
    }

    @Override
    public void onDisable()
    {
        if (aggregate != null)
        {
            aggregate.disable();
        }

        getServer().getScheduler().cancelTasks(this);

        FLog.info("Plugin disabled");

        // The services manager unregisters us on disable; only the cached read needs clearing.
        PluginProvider.release();
    }

    @Override
    public ServiceManager services()
    {
        return aggregate.services();
    }

    @Override
    public ServiceManager bridges()
    {
        return aggregate.bridges();
    }

    @Override
    public CommandLoader commands()
    {
        return aggregate.commands();
    }

    @Override
    public MainConfig config()
    {
        return aggregate.config();
    }

    @Override
    public BuildInfo buildInfo()
    {
        return aggregate.buildInfo();
    }

    @Override
    public FreedomDatabase database()
    {
        return aggregate.database();
    }

    @Override
    public ShopManager shop()
    {
        return aggregate.shop();
    }

    @Override
    public PlayerList players()
    {
        return aggregate.players();
    }

    @Override
    public IBank bank()
    {
        return aggregate.bank();
    }

    @Override
    public IEcoManager economy()
    {
        return aggregate.economy();
    }

    @Override
    public RankManager ranks()
    {
        return aggregate.ranks();
    }

    @Override
    public TitleManager titles()
    {
        return aggregate.titles();
    }

    @Override
    public WorldManager worlds()
    {
        return aggregate.worlds();
    }

    @Override
    public GenerationService generation()
    {
        return aggregate.generation();
    }

    @Override
    public IVanishService vanish()
    {
        return aggregate.vanish();
    }

    @Override
    public IAfkService afk()
    {
        return aggregate.afk();
    }

    @Override
    public IJoinLeaveMessages joinLeaveMessages()
    {
        return aggregate.joinLeaveMessages();
    }

    @Override
    public IItemValidator itemValidator()
    {
        return aggregate.itemValidator();
    }

    @Override
    public IConsoleSenderRegistry consoleSenders()
    {
        return aggregate.consoleSenders();
    }

    @Override
    public BanManager bans()
    {
        return aggregate.bans();
    }

    @Override
    public IAutoEject autoEject()
    {
        return aggregate.autoEject();
    }

    @Override
    public ISweepScheduler sweepScheduler()
    {
        return aggregate.sweepScheduler();
    }

    @Override
    public IGameRuleHandler gameRules()
    {
        return aggregate.gameRules();
    }

    @Override
    public IMessenger messages()
    {
        return messenger;
    }

    @Override
    public PlayerData getPlayerData(Player target)
    {
        return players().getData(target);
    }

    @Override
    public boolean isAdmin(CommandSender sender)
    {
        return ranks().isAdmin(sender);
    }
}
