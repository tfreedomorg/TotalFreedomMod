package me.totalfreedom.totalfreedommod;

import me.totalfreedom.api.FreedomAPI;
import me.totalfreedom.totalfreedommod.banning.BanManager;
import me.totalfreedom.totalfreedommod.config.MainConfig;
import me.totalfreedom.totalfreedommod.cmd.CommandLoader;
import me.totalfreedom.totalfreedommod.framework.ServiceManager;
import me.totalfreedom.totalfreedommod.player.PlayerList;
import me.totalfreedom.totalfreedommod.rank.RankManager;
import me.totalfreedom.totalfreedommod.sql.FreedomDatabase;
import me.totalfreedom.totalfreedommod.shop.ShopManager;
import me.totalfreedom.totalfreedommod.title.TitleManager;
import me.totalfreedom.totalfreedommod.world.GenerationService;
import me.totalfreedom.totalfreedommod.world.WorldManager;

/**
 * The plugin as TFM's own code sees it: {@link FreedomAPI} with the accessors narrowed to their
 * implementations, so internal callers can reach methods the public API leaves out.
 */
public interface FreedomPlugin extends FreedomAPI
{
    @Override
    ServiceManager services();

    @Override
    ServiceManager bridges();

    @Override
    CommandLoader commands();

    MainConfig config();

    @Override
    FreedomDatabase database();

    ShopManager shop();

    @Override
    PlayerList players();

    @Override
    RankManager ranks();

    @Override
    TitleManager titles();

    @Override
    WorldManager worlds();

    @Override
    GenerationService generation();

    @Override
    BanManager bans();
}
