package me.totalfreedom.totalfreedommod.vault;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.TotalFreedomMod;
import me.totalfreedom.totalfreedommod.util.FLog;

public final class VaultProviderRegistry
{

    private static final String PERMISSION_API = "net.milkbowl.vault.permission.Permission";
    private static final String CHAT_API = "net.milkbowl.vault.chat.Chat";
    private static final String PERMISSION_SERVICE = "me.totalfreedom.totalfreedommod.vault.PermissionService";
    private static final String CHAT_SERVICE = "me.totalfreedom.totalfreedommod.vault.ChatService";

    private final FreedomPlugin plugin;
    private Object chatProvider;
    private Object permissionProvider;

    private VaultProviderRegistry(FreedomPlugin plugin)
    {
        this.plugin = plugin;
    }

    public static boolean isVaultPresent(FreedomPlugin plugin)
    {
        Plugin vault = plugin.getServer().getPluginManager().getPlugin("Vault");
        if (vault == null || !vault.isEnabled())
        {
            return false;
        }
        try
        {
            Class.forName(PERMISSION_API);
            Class.forName(CHAT_API);
            return true;
        }
        catch (ClassNotFoundException ignored)
        {
            return false;
        }
    }

    public static VaultProviderRegistry create(FreedomPlugin plugin)
    {
        return isVaultPresent(plugin) ? new VaultProviderRegistry(plugin) : null;
    }

    private <T> void registerProvider(Class<T> api, Object provider, ServicePriority priority)
    {
        plugin.getServer().getServicesManager().register(api, api.cast(provider), plugin, priority);
    }

    public boolean register(boolean shouldOverride, boolean essentialsChatInstalled)
    {
        if (!isVaultPresent(plugin))
        {
            return false;
        }

        try
        {
            final Class<?> chatApi = Class.forName(CHAT_API);
            final RegisteredServiceProvider<?> existingProvider =
                    plugin.getServer().getServicesManager().getRegistration(chatApi);

            if (existingProvider != null && !shouldOverride && !essentialsChatInstalled)
            {
                if (chatProvider == null)
                {
                    FLog.info("Using a registered chat provider ({}). To avoid this, set 'override_existing' to 'true' in config.yml.",
                            providerName(existingProvider.getProvider()));
                }
                return false;
            }

            if (!essentialsChatInstalled && existingProvider != null)
            {
                FLog.info("Overriding existing chat provider ({}).", providerName(existingProvider.getProvider()));
            }

            final TotalFreedomMod tfm = (TotalFreedomMod) plugin;

            final Class<?> permissionServiceClass = Class.forName(PERMISSION_SERVICE);
            permissionProvider = permissionServiceClass.getConstructor(TotalFreedomMod.class)
                    .newInstance(tfm);

            final Class<?> permissionApi = Class.forName(PERMISSION_API);
            final ServicePriority priority = ServicePriority.High;

            registerProvider(permissionApi, permissionProvider, priority);

            final Class<?> chatServiceClass = Class.forName(CHAT_SERVICE);

            //noinspection JavaReflectionInvocation
            chatProvider = chatServiceClass.getConstructor(TotalFreedomMod.class, permissionApi)
                    .newInstance(tfm, permissionApi.cast(permissionProvider));

            registerProvider(chatApi, chatProvider, priority);

            triggerEssentialsPermissionRecheck();
            return true;
        }
        catch (Throwable ex)
        {
            FLog.warn("Failed to register Vault chat provider", ex);
            unregister();
            return false;
        }
    }

    public void unregister()
    {
        if (chatProvider != null)
        {
            try
            {
                Class<?> chatApi = Class.forName(CHAT_API);
                plugin.getServer().getServicesManager().unregister(chatApi, chatProvider);
            }
            catch (Throwable ex)
            {
                FLog.warn("Failed to unregister Vault chat provider", ex);
            }
            chatProvider = null;
        }
        if (permissionProvider != null)
        {
            try
            {
                Class<?> permissionApi = Class.forName(PERMISSION_API);
                plugin.getServer().getServicesManager().unregister(permissionApi, permissionProvider);
            }
            catch (Throwable ex)
            {
                FLog.warn("Failed to unregister Vault permission provider", ex);
            }
            permissionProvider = null;
        }
    }

    private static String providerName(Object provider)
    {
        if (provider == null)
        {
            return "?";
        }
        try
        {
            Object result = provider.getClass().getMethod("getName").invoke(provider);
            return result instanceof String string ? string : provider.getClass().getSimpleName();
        }
        catch (Throwable ignored)
        {
            return provider.getClass().getSimpleName();
        }
    }

    private void triggerEssentialsPermissionRecheck()
    {
        Plugin essentials = plugin.getServer().getPluginManager().getPlugin("Essentials");
        if (essentials == null || !essentials.isEnabled())
        {
            return;
        }

        try
        {
            Object permissionsHandler = essentials.getClass().getMethod("getPermissionsHandler").invoke(essentials);
            if (permissionsHandler != null)
            {
                permissionsHandler.getClass().getMethod("checkPermissions").invoke(permissionsHandler);
            }
        }
        catch (Throwable ex)
        {
            FLog.info("Could not trigger Essentials to re-check permissions. Server restart may be required for prefixes to work.");
        }
    }
}
