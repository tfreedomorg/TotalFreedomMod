package me.totalfreedom.totalfreedommod.cmd.resolver;

import me.totalfreedom.api.cmd.resolver.AbstractArgumentResolver;
import me.totalfreedom.api.cmd.resolver.ArgumentResolutionException;
import me.totalfreedom.totalfreedommod.ProtectArea;

import me.totalfreedom.totalfreedommod.ProtectArea.ProtectedRegion;
import me.totalfreedom.totalfreedommod.FreedomPlugin;

public class ProtectedRegionArgumentResolver implements AbstractArgumentResolver<ProtectedRegion>
{
    private final FreedomPlugin plugin;

    public ProtectedRegionArgumentResolver(final FreedomPlugin plugin)
    {
        this.plugin = plugin;
    }

    @Override
    public String name()
    {
        return "ProtectedRegion";
    }

    @Override
    public ProtectedRegion resolve(final String arg, final String strategy)
    {
        final ProtectedRegion region = plugin.services().require(ProtectArea.class).getProtectedRegion(arg);

        if (region == null)
        {
            throw new ArgumentResolutionException(String.format("No protected region exists with the name '%s'.", arg));
        }

        return region;
    }
}
