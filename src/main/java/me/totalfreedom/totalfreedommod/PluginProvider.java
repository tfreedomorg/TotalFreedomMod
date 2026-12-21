package me.totalfreedom.totalfreedommod;

import java.util.concurrent.atomic.AtomicReference;

import org.bukkit.Bukkit;

import me.totalfreedom.api.FreedomAPI;

/**
 * Supplier for TotalFreedomMod that replaces the static singleton.
 * Preferably, use a constructor-injected plugin reference over calling this directly when possible.
 * <p>
 * The instance is resolved from Bukkit's services manager on the first call and cached, so every
 * later call is a single atomic read. {@link #release()} must be called when the plugin disables,
 * otherwise a reload would keep handing out the previous instance.
 */
public final class PluginProvider
{
    private static final AtomicReference<FreedomPlugin> CACHED = new AtomicReference<>();

    private PluginProvider() {}

    /**
     * @return the live plugin instance.
     * @throws IllegalStateException if the plugin is not currently registered as a service.
     */
    public static FreedomPlugin get()
    {
        final FreedomPlugin cached = CACHED.get();

        if (cached != null)
            return cached;

        if (!(Bukkit.getServicesManager().load(FreedomAPI.class) instanceof FreedomPlugin plugin))
            throw new IllegalStateException("TotalFreedomMod is not currently initialized.");

        CACHED.compareAndSet(null, plugin);
        return CACHED.get();
    }

    /**
     * Drops the cached instance. Call from the plugin's {@code onDisable}.
     */
    public static void release()
    {
        CACHED.set(null);
    }
}
