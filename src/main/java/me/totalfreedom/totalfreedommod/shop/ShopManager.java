package me.totalfreedom.totalfreedommod.shop;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Fireball;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.SmallFireball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerEggThrowEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.TStatus;
import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.FreedomService;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.shop.items.FireBall;
import me.totalfreedom.totalfreedommod.shop.items.GrapplingHook;
import me.totalfreedom.totalfreedommod.shop.items.ChickenLauncher;
import me.totalfreedom.totalfreedommod.shop.items.ArchitectsRuler;
import me.totalfreedom.totalfreedommod.shop.items.DiscoArmour;
import me.totalfreedom.totalfreedommod.shop.items.GravityGun;
import me.totalfreedom.totalfreedommod.shop.items.LoginMessages;
import me.totalfreedom.totalfreedommod.shop.items.PaintBomb;
import me.totalfreedom.totalfreedommod.shop.items.PortalGun;
import me.totalfreedom.totalfreedommod.shop.items.RideablePearl;
import me.totalfreedom.totalfreedommod.shop.items.TorrentWhistle;
import me.totalfreedom.totalfreedommod.shop.loginmessages.LoginMessagePreset;
import me.totalfreedom.totalfreedommod.shop.loginmessages.LoginMessagePresets;
import me.totalfreedom.totalfreedommod.shop.menu.LoginMessageMenu;
import me.totalfreedom.totalfreedommod.shop.menu.ShopMenu;
import me.totalfreedom.totalfreedommod.shop.menu.ShopMenuHolder;
import me.totalfreedom.totalfreedommod.util.FLog;
import me.totalfreedom.totalfreedommod.util.FTask;

public class ShopManager extends FreedomService
{
    private static final Map<String, ConfigEntry> ABILITY_COOLDOWNS = Map.ofEntries(
            Map.entry("fireball", ConfigEntry.SHOP_COOLDOWN_FIREBALL),
            Map.entry("grapplinghook", ConfigEntry.SHOP_COOLDOWN_GRAPPLINGHOOK),
            Map.entry("rideablepearl", ConfigEntry.SHOP_COOLDOWN_RIDEABLEPEARL),
            Map.entry("chickenlauncher", ConfigEntry.SHOP_COOLDOWN_CHICKENLAUNCHER),
            Map.entry("paintbomb", ConfigEntry.SHOP_COOLDOWN_PAINTBOMB),
            Map.entry("torrentwhistle", ConfigEntry.SHOP_COOLDOWN_TORRENTWHISTLE),
            Map.entry("portalstick", ConfigEntry.SHOP_COOLDOWN_PORTALSTICK));

    private final List<ShopItem> items = List.of(
            FireBall.ITEM,
            GrapplingHook.ITEM,
            RideablePearl.ITEM,
            ArchitectsRuler.ITEM,
            ChickenLauncher.ITEM,
            DiscoArmour.ITEM,
            PaintBomb.ITEM,
            TorrentWhistle.ITEM,
            PortalGun.ITEM,
            GravityGun.ITEM,
            LoginMessages.ITEM);
    private final Map<String, ShopItem> itemsById = items.stream()
            .collect(Collectors.toUnmodifiableMap(item -> item.id().toLowerCase(Locale.ROOT), Function.identity()));
    private final ShopPurchaseStore purchaseStore;
    private final NamespacedKey abilityItemKey;
    private final NamespacedKey chickenKey;
    private final NamespacedKey discoArmourKey;
    private final PaintBomb paintBomb;
    private final TorrentWhistle torrentWhistle;
    private final PortalGun portalGun;
    private final GravityGun gravityGun;
    private final ArchitectsRuler architectsRuler;
    private final Map<UUID, Map<String, Long>> abilityCooldowns = new HashMap<>();
    private final Set<UUID> pendingFireballLaunches = new HashSet<>();
    private final Set<UUID> shopFireballs = new HashSet<>();
    private BukkitTask maintenanceTask;
    private BukkitTask gravityGunTask;
    private int discoColorIndex;
    private int discoCycleCounter;
    private int maintenanceCycles;
    private boolean loaded;
    private IOException loadFailure;

    public ShopManager(FreedomPlugin plugin)
    {
        super(plugin);
        this.purchaseStore = new ShopPurchaseStore(new File(plugin.getDataFolder(), "shop-purchases.json").toPath());
        this.abilityItemKey = new NamespacedKey(plugin, "shop_item");
        this.chickenKey = new NamespacedKey(plugin, "shop_chicken");
        this.discoArmourKey = DiscoArmour.key(plugin);
        this.paintBomb = new PaintBomb(plugin);
        this.torrentWhistle = new TorrentWhistle(plugin);
        this.portalGun = new PortalGun(plugin);
        this.gravityGun = new GravityGun();
        this.architectsRuler = new ArchitectsRuler();
    }

    @Override
    public void onStart()
    {
        loaded = false;
        try
        {
            paintBomb.loadAndRestore();
        }
        catch (IOException ex)
        {
            FLog.error("Could not recover temporary Paint Bomb blocks", ex);
        }

        try
        {
            purchaseStore.load();
            loadFailure = null;
            loaded = true;
        }
        catch (IOException ex)
        {
            loadFailure = ex;
            FLog.error("Could not load shop purchases. The shop is unavailable", ex);
        }

        maintenanceTask = plugin.getServer().getScheduler().runTaskTimer(plugin,
                FTask.guard("ShopManager/maintenance", this::tickShopEffects), 1L, 4L);
        gravityGunTask = plugin.getServer().getScheduler().runTaskTimer(plugin,
                FTask.guard("ShopManager/gravityGun", () -> gravityGun.tick(this::isGravityGunInMainHand)), 1L, 1L);
    }

    @Override
    public void onStop()
    {
        if (maintenanceTask != null)
        {
            maintenanceTask.cancel();
            maintenanceTask = null;
        }
        if (gravityGunTask != null)
        {
            gravityGunTask.cancel();
            gravityGunTask = null;
        }

        paintBomb.restoreAll();
        ChickenLauncher.removeAll(plugin, chickenKey);
        torrentWhistle.removeAll();
        portalGun.clearAll();
        gravityGun.clearAll();
        architectsRuler.clearAll();
        abilityCooldowns.clear();
        pendingFireballLaunches.clear();
        shopFireballs.clear();
    }

    public void openMenu(Player player)
    {
        requireLoaded();
        final ShopMenu menu = new ShopMenu(this);
        menu.refresh(player.getName());
        player.openInventory(menu.getInventory());
    }

    public void openLoginMessageMenu(Player player)
    {
        requireLoaded();
        if (!canManageLoginMessages(player))
            return;

        final LoginMessageMenu menu = new LoginMessageMenu(this);
        menu.refresh(player);
        player.openInventory(menu.getInventory());
    }

    public List<ShopItem> getItems()
    {
        return items;
    }

    public Optional<ShopItem> findItem(String itemId)
    {
        return Optional.ofNullable(itemsById.get(itemId.toLowerCase(Locale.ROOT)));
    }

    public int cooldownSeconds(String itemId)
    {
        final ConfigEntry configEntry = ABILITY_COOLDOWNS.get(itemId.toLowerCase(Locale.ROOT));
        return configEntry == null ? 0 : Math.max(0, configEntry.getInteger(0));
    }

    public synchronized boolean givePurchasedItem(Player player, ShopItem item)
    {
        requireLoaded();
        if (item.type() != ShopItem.Type.ABILITY || !purchaseStore.hasPurchased(player.getName(), item.id()))
            return false;

        final ItemStack itemStack = createAbilityItem(item);
        player.getInventory().addItem(itemStack)
                .values()
                .forEach(leftover -> player.getWorld().dropItemNaturally(player.getLocation(), leftover));
        return true;
    }

    public synchronized boolean hasPurchased(String username, String itemId)
    {
        requireLoaded();
        return purchaseStore.hasPurchased(username, itemId);
    }

    public boolean applyDiscoArmour(Player player)
    {
        return DiscoArmour.apply(player, discoArmourKey, discoColorIndex);
    }

    public synchronized PurchaseResult purchase(Player player, ShopItem item) throws IOException
    {
        if (item.type() != ShopItem.Type.ABILITY)
            throw new IllegalArgumentException("Menu entries cannot be purchased.");

        return purchaseEntry(player, item.id(), item.price());
    }

    private synchronized PurchaseResult purchaseEntry(Player player, String purchaseId, int price) throws IOException
    {
        requireLoaded();

        final IEcoPlayer ecoPlayer = plugin.economy().getEcoPlayer(player);
        if (purchaseStore.hasPurchased(player.getName(), purchaseId))
            return PurchaseResult.ALREADY_OWNED;

        if (ecoPlayer.getWallet().balance() < price)
            return PurchaseResult.INSUFFICIENT_FUNDS;

        final var transaction = ecoPlayer.withdraw(plugin.bank(), price, 0);
        if (transaction.status() != TStatus.SUCCESS)
            return PurchaseResult.INSUFFICIENT_FUNDS;

        try
        {
            if (!purchaseStore.addPurchase(player.getName(), purchaseId))
            {
                refund(ecoPlayer, price, player.getName());
                return PurchaseResult.ALREADY_OWNED;
            }
        }
        catch (IOException ex)
        {
            refund(ecoPlayer, price, player.getName(), ex);
            throw ex;
        }

        plugin.economy().save();
        return PurchaseResult.PURCHASED;
    }

    public boolean hasPurchasedLoginMessage(String username, LoginMessagePreset preset)
    {
        requireLoaded();
        return purchaseStore.hasPurchased(username, preset.purchaseId());
    }

    public boolean ownsLoginMessage(String username, String message)
    {
        return loaded && LoginMessagePresets.ALL.stream()
                .filter(preset -> preset.message().equals(message))
                .anyMatch(preset -> purchaseStore.hasPurchased(username, preset.purchaseId()));
    }

    public boolean isShopFireball(Fireball fireball)
    {
        if (shopFireballs.contains(fireball.getUniqueId()))
            return true;

        final ProjectileSource shooter = fireball.getShooter();
        final boolean shopLaunchInProgress = shooter instanceof Player player
                ? pendingFireballLaunches.contains(player.getUniqueId())
                : shooter == null && pendingFireballLaunches.size() == 1;
        if (!shopLaunchInProgress)
            return false;

        shopFireballs.add(fireball.getUniqueId());
        return true;
    }

    public boolean isLoginMessageSelected(Player player, LoginMessagePreset preset)
    {
        return plugin.players().getData(player).getLoginMessage()
                .filter(preset.message()::equals)
                .isPresent();
    }

    public Component previewLoginMessage(Player player, LoginMessagePreset preset)
    {
        return plugin.ranks().formatLoginMessage(player, preset.message());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onShopItemUse(PlayerInteractEvent event)
    {
        final boolean rightClick = event.getAction() == Action.RIGHT_CLICK_AIR
                || event.getAction() == Action.RIGHT_CLICK_BLOCK;
        final boolean leftClick = event.getAction() == Action.LEFT_CLICK_AIR
                || event.getAction() == Action.LEFT_CLICK_BLOCK;
        if (!rightClick && !leftClick)
            return;

        final ShopItem item = findTaggedItem(event.getItem()).orElse(null);
        if (item == null)
            return;
        if (leftClick && !item.id().equals(PortalGun.ITEM.id())
                && !item.id().equals(GravityGun.ITEM.id()))
            return;
        if (event.useItemInHand() == Event.Result.DENY)
            return;

        final Player player = event.getPlayer();

        if (event.getHand() == EquipmentSlot.OFF_HAND)
        {
            event.setCancelled(true);
            plugin.messages().send(player, "<yellow>Hold shop items in your main hand to use them.");
            return;
        }

        try
        {
            if (!hasPurchased(player.getName(), item.id()))
            {
                event.setCancelled(true);
                plugin.messages().send(player, "<red>You do not own <item>. This item cannot be used.",
                        Placeholder.unparsed("item", item.name()));
                return;
            }

            if (item.id().equals(GrapplingHook.ITEM.id()))
            {
                event.setUseItemInHand(Event.Result.ALLOW);
                return;
            }

            event.setCancelled(true);
            if (isOnCooldown(player, item.id()))
                return;

            if (item.id().equals(ArchitectsRuler.ITEM.id()))
            {
                if (event.getClickedBlock() == null)
                    player.sendActionBar(Component.text("Right-click two blocks to measure them.", NamedTextColor.YELLOW));
                else
                    architectsRuler.select(player, event.getClickedBlock().getLocation());
                return;
            }

            if (item.id().equals(PortalGun.ITEM.id()))
            {
                final PortalGun.PortalColor color = leftClick
                        ? PortalGun.PortalColor.ORANGE
                        : PortalGun.PortalColor.BLUE;
                if (portalGun.shoot(player, color).isPresent())
                    startCooldown(player, item.id());
                return;
            }

            if (item.id().equals(GravityGun.ITEM.id()))
            {
                if (rightClick)
                {
                    if (gravityGun.launch(player))
                        return;

                    plugin.messages().send(player, "<yellow>Left-click a mob to pick it up first.");
                }
                return;
            }

            if (item.id().equals(FireBall.ITEM.id()))
            {
                pendingFireballLaunches.add(player.getUniqueId());
                final boolean launched;
                try
                {
                    final Optional<SmallFireball> fireball = FireBall.use(player);
                    fireball.ifPresent(projectile -> shopFireballs.add(projectile.getUniqueId()));
                    launched = fireball.isPresent();
                }
                finally
                {
                    pendingFireballLaunches.remove(player.getUniqueId());
                }
                if (launched)
                    startCooldown(player, item.id());
                return;
            }

            if (item.id().equals(RideablePearl.ITEM.id()))
            {
                if (!RideablePearl.use(plugin, player))
                {
                    plugin.messages().send(player, "<red>The pearl could not carry you.");
                    return;
                }

                startCooldown(player, item.id());
                return;
            }

            if (item.id().equals(ChickenLauncher.ITEM.id()))
            {
                if (ChickenLauncher.launch(plugin, player, chickenKey))
                    startCooldown(player, item.id());
                return;
            }

            if (item.id().equals(PaintBomb.ITEM.id()))
            {
                if (paintBomb.launch(player))
                    startCooldown(player, item.id());
                return;
            }

            if (item.id().equals(TorrentWhistle.ITEM.id()))
            {
                if (torrentWhistle.summon(player))
                    startCooldown(player, item.id());
                return;
            }

            plugin.messages().send(player, "<yellow><item>'s ability is not implemented yet.",
                    Placeholder.unparsed("item", item.name()));
        }
        catch (IllegalStateException ex)
        {
            event.setCancelled(true);
            FLog.error("Could not verify shop item use for {}", player.getName(), ex);
            plugin.messages().send(player, "<red>The shop could not verify your ownership.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGrapplingHookUse(PlayerFishEvent event)
    {
        final PlayerFishEvent.State state = event.getState();
        if (state != PlayerFishEvent.State.IN_GROUND
                && state != PlayerFishEvent.State.CAUGHT_ENTITY
                && state != PlayerFishEvent.State.REEL_IN
                && state != PlayerFishEvent.State.CAUGHT_FISH)
            return;

        final Player player = event.getPlayer();
        final ShopItem item = findTaggedItem(player.getInventory().getItemInMainHand()).orElse(null);
        if (item == null || !item.id().equals(GrapplingHook.ITEM.id()))
            return;

        event.setCancelled(true);
        final var hook = event.getHook();
        if (state == PlayerFishEvent.State.CAUGHT_FISH)
        {
            hook.remove();
            return;
        }

        try
        {
            if (!hasPurchased(player.getName(), item.id()))
            {
                hook.remove();
                plugin.messages().send(player, "<red>You do not own <item>. This item cannot be used.",
                        Placeholder.unparsed("item", item.name()));
                return;
            }

            if (isOnCooldown(player, item.id()))
            {
                hook.remove();
                return;
            }

            if (GrapplingHook.use(player, hook))
                startCooldown(player, item.id());
        }
        catch (IllegalStateException ex)
        {
            hook.remove();
            FLog.error("Could not verify Grappling Hook use for {}", player.getName(), ex);
            plugin.messages().send(player, "<red>The shop could not verify your ownership.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGrapplingHookDamage(PlayerItemDamageEvent event)
    {
        final ShopItem item = findTaggedItem(event.getItem()).orElse(null);
        if (item != null && item.id().equals(GrapplingHook.ITEM.id()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPaintBombHit(ProjectileHitEvent event)
    {
        if (!(event.getEntity() instanceof Egg egg) || !paintBomb.isPaintBomb(egg))
            return;

        try
        {
            paintBomb.impact(egg);
        }
        catch (IOException ex)
        {
            FLog.error("Could not persist temporary Paint Bomb blocks", ex);
        }
        egg.remove();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPaintedBlockBreak(BlockBreakEvent event)
    {
        if (paintBomb.isProtected(event.getBlock()))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPaintedBlockPistonExtend(BlockPistonExtendEvent event)
    {
        if (event.getBlocks().stream().anyMatch(paintBomb::isProtected))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPaintedBlockPistonRetract(BlockPistonRetractEvent event)
    {
        if (event.getBlocks().stream().anyMatch(paintBomb::isProtected))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPaintBombThrow(PlayerEggThrowEvent event)
    {
        if (paintBomb.isPaintBomb(event.getEgg()))
            event.setHatching(false);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTorrentDismount(EntityDismountEvent event)
    {
        torrentWhistle.onDismount(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTorrentInput(PlayerInputEvent event)
    {
        torrentWhistle.onInput(event.getPlayer(), event.getInput().isJump());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGravityGunSwing(PlayerAnimationEvent event)
    {
        if (event.getAnimationType() != PlayerAnimationType.ARM_SWING)
            return;

        final Player player = event.getPlayer();
        if (!isGravityGunInMainHand(player) || !ownsGravityGun(player))
            return;

        gravityGun.acquire(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGravityGunAttack(EntityDamageByEntityEvent event)
    {
        if (!(event.getDamager() instanceof Player player)
                || !(event.getEntity() instanceof Mob mob)
                || !isGravityGunInMainHand(player)
                || !ownsGravityGun(player))
            return;

        if (gravityGun.acquire(player, mob))
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onTorrentQuit(PlayerQuitEvent event)
    {
        torrentWhistle.onQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPortalGunQuit(PlayerQuitEvent event)
    {
        portalGun.clear(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onGravityGunQuit(PlayerQuitEvent event)
    {
        gravityGun.clear(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPortalGunDeath(PlayerDeathEvent event)
    {
        portalGun.clear(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGravityGunDeath(PlayerDeathEvent event)
    {
        gravityGun.clear(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShopItemDrop(PlayerDropItemEvent event)
    {
        if (findTaggedItem(event.getItemDrop().getItemStack())
                .filter(item -> item.id().equals(PortalGun.ITEM.id()))
                .isPresent())
            portalGun.clear(event.getPlayer());

        if (findTaggedItem(event.getItemDrop().getItemStack())
                .filter(item -> item.id().equals(GravityGun.ITEM.id()))
                .isPresent())
            gravityGun.clear(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortalGunHit(ProjectileHitEvent event)
    {
        if (portalGun.impact(event))
            event.getEntity().remove();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortalGunMove(PlayerMoveEvent event)
    {
        portalGun.onPlayerMove(event);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onArchitectsRulerQuit(PlayerQuitEvent event)
    {
        architectsRuler.clear(event.getPlayer());
    }

    private void tickShopEffects()
    {
        if (++discoCycleCounter >= 2)
        {
            discoColorIndex++;
            discoCycleCounter = 0;
            if (loaded)
            {
                Bukkit.getOnlinePlayers()
                        .stream()
                        .filter(player -> purchaseStore.hasPurchased(player.getName(), DiscoArmour.ITEM.id()))
                        .forEach(player -> DiscoArmour.cycle(player, discoArmourKey, discoColorIndex));
            }
        }
        torrentWhistle.tick();
        portalGun.tick();
        Bukkit.getOnlinePlayers()
                .stream()
                .filter(player -> findTaggedItem(player.getInventory().getItemInMainHand())
                        .filter(item -> item.id().equals(PortalGun.ITEM.id()))
                        .isPresent())
                .forEach(portalGun::showIndicators);
        architectsRuler.tick();

        if (++maintenanceCycles >= 1500)
        {
            pruneCooldowns();
            shopFireballs.removeIf(uuid -> Bukkit.getEntity(uuid) == null);
            maintenanceCycles = 0;
        }
    }

    private boolean isGravityGunInMainHand(Player player)
    {
        return findTaggedItem(player.getInventory().getItemInMainHand())
                .filter(item -> item.id().equals(GravityGun.ITEM.id()))
                .isPresent();
    }

    private boolean ownsGravityGun(Player player)
    {
        try
        {
            if (hasPurchased(player.getName(), GravityGun.ITEM.id()))
                return true;

            plugin.messages().send(player, "<red>You do not own <item>. This item cannot be used.",
                    Placeholder.unparsed("item", GravityGun.ITEM.name()));
            return false;
        }
        catch (IllegalStateException ex)
        {
            FLog.error("Could not verify shop item use for {}", player.getName(), ex);
            plugin.messages().send(player, "<red>The shop could not verify your ownership.");
            return false;
        }
    }

    private boolean isOnCooldown(Player player, String itemId)
    {
        final Map<String, Long> playerCooldowns = abilityCooldowns.get(player.getUniqueId());
        if (playerCooldowns == null)
            return false;

        final Long cooldownEndsAt = playerCooldowns.get(itemId);
        if (cooldownEndsAt == null)
            return false;
        final long remainingNanos = cooldownEndsAt - System.nanoTime();
        if (remainingNanos > 0L)
        {
            final long remainingSeconds = Math.max(1L, (remainingNanos + 999_999_999L) / 1_000_000_000L);
            final String itemName = findItem(itemId).map(ShopItem::name).orElse("Ability");
            plugin.messages().send(player, "<yellow><item> is on cooldown for <seconds> seconds.",
                    Placeholder.unparsed("item", itemName),
                    Formatter.number("seconds", remainingSeconds));
            return true;
        }

        playerCooldowns.remove(itemId);
        if (playerCooldowns.isEmpty())
            abilityCooldowns.remove(player.getUniqueId());
        return false;
    }

    private void startCooldown(Player player, String itemId)
    {
        final int cooldownSeconds = cooldownSeconds(itemId);
        if (cooldownSeconds == 0)
            return;

        abilityCooldowns.computeIfAbsent(player.getUniqueId(), ignored -> new HashMap<>())
                .put(itemId, System.nanoTime() + cooldownSeconds * 1_000_000_000L);
    }

    private void pruneCooldowns()
    {
        final long now = System.nanoTime();
        abilityCooldowns.values().forEach(playerCooldowns ->
                playerCooldowns.values().removeIf(cooldownEndsAt -> cooldownEndsAt <= now));
        abilityCooldowns.values().removeIf(Map::isEmpty);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryClick(InventoryClickEvent event)
    {
        if (event.getView().getTopInventory().getHolder() instanceof LoginMessageMenu menu)
        {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof Player player
                    && event.getClickedInventory() == event.getView().getTopInventory())
            {
                handleLoginMessageClick(player, menu, event.getSlot());
            }
            return;
        }

        if (!(event.getView().getTopInventory().getHolder() instanceof ShopMenu menu))
            return;

        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || event.getClickedInventory() != event.getView().getTopInventory())
            return;

        final ShopItem item = menu.itemAt(event.getSlot()).orElse(null);
        if (item == null)
            return;

        if (item.type() == ShopItem.Type.MENU)
        {
            openLoginMessageMenu(player);
            return;
        }

        try
        {
            if (hasPurchased(player.getName(), item.id()))
            {
                executeAbility(player, item);
                return;
            }

            final PurchaseResult result = purchase(player, item);
            if (result == PurchaseResult.ALREADY_OWNED)
            {
                executeAbility(player, item);
                return;
            }

            menu.refresh(player.getName());

            switch (result)
            {
                case PURCHASED -> plugin.messages().send(player,
                        "<green>Purchased <item> for <price> coins. Click it again to receive the item.",
                        Placeholder.unparsed("item", item.name()),
                        Formatter.number("price", item.price()));
                case ALREADY_OWNED -> plugin.messages().send(player,
                        "<yellow>You already own <item>.",
                        Placeholder.unparsed("item", item.name()));
                case INSUFFICIENT_FUNDS -> plugin.messages().send(player,
                        "<red>You need <price> coins to buy <item>.",
                        Formatter.number("price", item.price()),
                        Placeholder.unparsed("item", item.name()));
            }
        }
        catch (IOException | IllegalStateException ex)
        {
            FLog.error("Could not complete shop purchase for {}", player.getName(), ex);
            plugin.messages().send(player,
                    "<red>The shop could not complete your purchase. If your balance was charged, please contact staff.");
        }
    }

    private void executeAbility(Player player, ShopItem item)
    {
        player.closeInventory();
        if (!player.performCommand(item.abilityCommand().substring(1)))
            plugin.messages().send(player, "<red>That ability command is currently unavailable.");
    }

    private ItemStack createAbilityItem(ShopItem item)
    {
        final ItemStack itemStack = new ItemStack(item.icon());
        final ItemMeta meta = itemStack.getItemMeta();
        final List<Component> lore = new ArrayList<>(List.of(
                Component.text(item.description(), NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty().decoration(TextDecoration.ITALIC, false),
                Component.text("Right-click to use", NamedTextColor.YELLOW)
                        .decoration(TextDecoration.ITALIC, false)));
        final int cooldownSeconds = cooldownSeconds(item.id());
        if (cooldownSeconds > 0)
        {
            lore.add(Component.text("Cooldown  ", NamedTextColor.DARK_GRAY)
                    .append(Component.text(cooldownSeconds + " seconds", NamedTextColor.GRAY))
                    .decoration(TextDecoration.ITALIC, false));
        }

        meta.displayName(Component.text(item.name(), NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        meta.getPersistentDataContainer().set(abilityItemKey, PersistentDataType.STRING, item.id());
        itemStack.setItemMeta(meta);
        return itemStack;
    }

    private Optional<ShopItem> findTaggedItem(ItemStack itemStack)
    {
        if (itemStack == null || itemStack.getType().isAir() || !itemStack.hasItemMeta())
            return Optional.empty();

        final String itemId = itemStack.getItemMeta()
                .getPersistentDataContainer()
                .get(abilityItemKey, PersistentDataType.STRING);
        return itemId == null ? Optional.empty() : findItem(itemId);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInventoryDrag(InventoryDragEvent event)
    {
        if (event.getView().getTopInventory().getHolder() instanceof ShopMenuHolder)
            event.setCancelled(true);
    }

    private void handleLoginMessageClick(Player player, LoginMessageMenu menu, int slot)
    {
        if (!canManageLoginMessages(player))
            return;

        final LoginMessagePreset preset = menu.presetAt(slot).orElse(null);
        if (preset == null)
        {
            if (menu.isClearSlot(slot))
            {
                final var data = plugin.players().getData(player);
                data.setLoginMessage(null);
                plugin.players().saveData(data);
                player.closeInventory();
                plugin.messages().send(player, "<green>Your custom login message has been cleared.");
            }
            return;
        }

        try
        {
            if (hasPurchasedLoginMessage(player.getName(), preset))
            {
                selectLoginMessage(player, preset);
                return;
            }

            final PurchaseResult result = purchaseEntry(player, preset.purchaseId(), preset.price());
            if (result == PurchaseResult.ALREADY_OWNED)
            {
                selectLoginMessage(player, preset);
                return;
            }

            if (result == PurchaseResult.PURCHASED)
            {
                menu.refresh(player);
                plugin.messages().send(player,
                        "<green>Purchased this login message for <price> coins. Click it again to select it.",
                        Formatter.number("price", preset.price()));
                return;
            }

            plugin.messages().send(player, "<red>You need <price> coins to buy this login message.",
                    Formatter.number("price", preset.price()));
        }
        catch (IOException | IllegalStateException ex)
        {
            FLog.error("Could not complete login message purchase for {}", player.getName(), ex);
            plugin.messages().send(player,
                    "<red>The shop could not complete your purchase. If your balance was charged, please contact staff.");
        }
    }

    private void selectLoginMessage(Player player, LoginMessagePreset preset)
    {
        final var data = plugin.players().getData(player);
        data.setLoginMessage(preset.message());
        plugin.players().saveData(data);
        player.closeInventory();
        plugin.messages().send(player, "<green>Your login message is now: <message>",
                Placeholder.component("message", previewLoginMessage(player, preset)));
    }

    private boolean canManageLoginMessages(Player player)
    {
        if (!plugin.players().getData(player).isActiveStaff()
                || plugin.players().getVerifiedStaff(player).isPresent())
            return true;

        plugin.messages().send(player, "<red>Your login message cannot be changed until your staff identity is verified.");
        return false;
    }

    private void requireLoaded()
    {
        if (!loaded)
            throw new IllegalStateException("Shop purchase data is not available.", loadFailure);
    }

    private void refund(IEcoPlayer ecoPlayer, int amount, String playerName)
    {
        refund(ecoPlayer, amount, playerName, null);
    }

    private void refund(IEcoPlayer ecoPlayer, int amount, String playerName, IOException cause)
    {
        if (ecoPlayer.getWallet().deposit(ecoPlayer, amount, 0).status() == TStatus.SUCCESS)
            return;

        if (cause == null)
            FLog.error("Could not refund {} after a failed shop purchase for {}", amount, playerName);
        else
            FLog.error("Could not refund {} after a failed shop purchase for {}", amount, playerName, cause);

        throw new IllegalStateException("The purchase failed and the refund could not be applied.", cause);
    }

    public enum PurchaseResult
    {
        PURCHASED,
        ALREADY_OWNED,
        INSUFFICIENT_FUNDS
    }
}
