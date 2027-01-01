package me.totalfreedom.totalfreedommod;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import io.papermc.paper.event.player.AsyncChatEvent;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.ansi.ANSIComponentSerializer;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import me.totalfreedom.api.display.Displayable;
import me.totalfreedom.totalfreedommod.bridge.EssentialsBridge;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.discord.DiscordBridge;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.fun.ChatReaction;
import me.totalfreedom.totalfreedommod.rank.CustomRank;
import me.totalfreedom.totalfreedommod.title.Title;
import me.totalfreedom.totalfreedommod.cmd.MessageUtils;
import me.totalfreedom.totalfreedommod.util.*;
import me.totalfreedom.totalfreedommod.vault.VaultProviderRegistry;

import static me.totalfreedom.totalfreedommod.util.FUtil.playerMsg;

public class ChatManager extends FreedomService
{
    // The maximum message length that the Java Minecraft client can currently handle.
    private static final int MAX_MESSAGE_LENGTH_HARD_LIMIT = 32767;
    private static final Pattern PLACEHOLDER =
            Pattern.compile("\\{(PREFIX|SUFFIX|WORLD|GROUP|DISPLAYNAME|STRIKES|MESSAGE|TAG)}");

    private VaultProviderRegistry vaultRegistry = null;
    private boolean essentialsChatInstalled = false;

    private String cachedRawFormat = null;
    private String cachedTemplate = null;

    public ChatManager(FreedomPlugin plugin)
    {
        super(plugin);
    }

    @Override
    public void onStart()
    {
        // Check for the EssentialsChat plugin
        Plugin essentialsChat = server.getPluginManager().getPlugin("EssentialsChat");
        if (essentialsChat != null && essentialsChat.isEnabled())
            essentialsChatInstalled = true;

        // Try to register the Vault chat provider using a delayed task
        server.getScheduler().runTask(plugin, FTask.guard("ChatManager/registerVaultChatProvider", this::registerVaultChatProvider));
    }

    private void registerVaultChatProvider()
    {
        if (!ConfigEntry.VAULT_CHAT_PROVIDER_ENABLED.getBoolean())
            return;

        VaultProviderRegistry registry = VaultProviderRegistry.create(plugin);
        if (registry == null)
            return;

        boolean shouldOverride = ConfigEntry.VAULT_CHAT_PROVIDER_OVERRIDE_EXISTING.getBoolean();
        if (registry.register(shouldOverride, essentialsChatInstalled))
            vaultRegistry = registry;
    }

    /**
     * Handles PluginEnableEvent to re-register Vault Chat Provider when Vault
     * loads.
     * This ensures we register even if Vault loads after TotalFreedomMod.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPluginEnable(PluginEnableEvent event)
    {
        if (event.getPlugin().getName().equals("Vault"))
            server.getScheduler().runTaskLater(plugin, FTask.guard("ChatManager/registerVaultChatProvider", this::registerVaultChatProvider), 5L);
    }

    @Override
    public void onStop()
    {
        if (vaultRegistry != null)
        {
            vaultRegistry.unregister();
            vaultRegistry = null;
        }
        cachedRawFormat = null;
        cachedTemplate = null;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = false)
    public void onPlayerChatFormat(AsyncChatEvent event)
    {
        try
        {
            handleChatEvent(event);
        }
        catch (Exception ex)
        {
            FLog.error("Failed to handle AsyncChatEvent", ex);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerChatMentionPing(AsyncChatEvent event)
    {
        final Player player = event.getPlayer();

        if (plugin.players().getData(player).isShushed() && !plugin.ranks().isAdmin(player))
            return;

        // Only players who can see the message, so an ignored player can't ping whoever ignores them
        final List<Player> viewers = event.viewers()
                                          .stream()
                                          .filter(Player.class::isInstance)
                                          .map(Player.class::cast)
                                          .toList();

        ChatMentionUtil.pingMentions(plugin, event.message(), plugin.ranks().isAdmin(player), viewers);
    }

    private void handleChatEvent(AsyncChatEvent event)
    {
        final Player player = event.getPlayer();
        String message = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        final boolean correctReactionAnswer = plugin.services()
                .require(ChatReaction.class)
                .isCorrectReactionAnswer(message);

        // Handle color and formatting codes based on config
        boolean allowColors = ConfigEntry.VAULT_CHAT_ALLOW_COLOR_FORMATTING.getBoolean();
        boolean allowSpecial = ConfigEntry.VAULT_CHAT_ALLOW_SPECIAL_FORMATTING.getBoolean();

        // Truncate messages that are too long
        Integer maxLengthConfig = ConfigEntry.VAULT_CHAT_MAX_MESSAGE_LENGTH.getInteger();

        int maxLength = 256; // Default fallback
        if (maxLengthConfig != null && maxLengthConfig >= 1)
            maxLength = maxLengthConfig;

        maxLength = Math.min(maxLength, MAX_MESSAGE_LENGTH_HARD_LIMIT);
        maxLength = Math.max(1, maxLength); // Ensure at least 1

        if (message.length() > maxLength)
        {
            message = message.substring(0, maxLength);
            if (ConfigEntry.VAULT_CHAT_NOTIFY_TRUNCATED.getBoolean())
                FSync.playerMsg(player, "Message was shortened because it was too long to send.");
        }

        // Check for caps (if enabled)
        if (ConfigEntry.VAULT_CHAT_NO_CAPS.getBoolean() && message.length() >= 6)
        {
            int caps = 0;
            for (char c : message.toCharArray())
            {
                if (Character.isUpperCase(c))
                    caps++;
            }

            Integer capsRatioConfig = ConfigEntry.VAULT_CHAT_CAPS_RATIO.getInteger();
            double capsRatio = 0.65; // integer fallback
            if (capsRatioConfig != null && capsRatioConfig >= 0 && capsRatioConfig <= 100)
                capsRatio = capsRatioConfig / 100.0;

            if (((float) caps / (float) message.length()) > capsRatio)
                message = message.toLowerCase();
        }

        // Check for adminchat
        final PlayerData playerData = plugin.players().getData(player);
        if (playerData.inAdminChat())
        {
            if (plugin.ranks().isAdmin(player))
            {
                FSync.adminChatMessage(player, message);
                event.setCancelled(true);
                return;
            }

            // Demoted while toggled in; drop the stale flag so chat goes out publicly again.
            playerData.setAdminChat(false);
        }

        // Finally, set message
        Component messageComponent = MessageUtils.formatChat(message, allowColors, allowSpecial);
        messageComponent = ChatMentionUtil.highlight(plugin, messageComponent, plugin.ranks().isAdmin(player));
        event.message(messageComponent);

        // The prefix comes from the shared builder so chat, the tab list, and
        // the Vault Chat export all render identically, with or without Vault.
        final String template = getChatTemplate();
        final TagResolver shared = TagResolver.resolver(
                MessageUtils.component("prefix", buildPrefix(player, false)),
                MessageUtils.unparsed("suffix", ""),
                MessageUtils.unparsed("world", player.getWorld().getName()),
                MessageUtils.unparsed("group", ""));
        final String strikes = "*".repeat(playerData.getStrikes());

        event.renderer((source, sourceDisplayName, msg, viewer) ->
        {
            final Component displayName = playerData.hasCustomNickname() ?
                    playerData.getDisplayedNickname().hoverEvent(HoverEvent.showText(
                            Component.text(source.getName())
                                    .append(Component.newline())
                                    .append(Component.text("Click to copy username", NamedTextColor.GRAY))))
                            .clickEvent(ClickEvent.copyToClipboard(source.getName())) :
                    sourceDisplayName;

            final boolean showStrikes = viewer instanceof final CommandSender sender && plugin.ranks().isAdmin(sender);
            final boolean showShushed = playerData.isShushed() && !plugin.ranks().isAdmin(source) && showStrikes && !source.equals(viewer);
            final Component rendered = MessageUtils.formatWithPlaceholders(template,
                    shared,
                    MessageUtils.component("displayname", displayName),
                    MessageUtils.unparsed("strikes", showStrikes ? strikes : ""),
                    MessageUtils.component("message", msg));
            final ChatReaction chatReaction = plugin.services().require(ChatReaction.class);
            final boolean showBlacklisted = chatReaction.isBlacklisted(source)
                    && correctReactionAnswer
                    && !source.equals(viewer)
                    && viewer instanceof CommandSender sender
                    && plugin.ranks().isAdmin(sender);
            final Component withBlacklistedTag = showBlacklisted
                    ? rendered.append(MessageUtils.parse("<red> [BLACKLISTED]"))
                    : rendered;

            if (showShushed)
                return Component.empty()
                        .append(Component.text("[SHUSHED]", NamedTextColor.GRAY)
                                .hoverEvent(HoverEvent.showText(Component.text(
                                        "This player is currently shushed. Click to unshush them",
                                        NamedTextColor.GRAY)))
                                .clickEvent(ClickEvent.runCommand(String.format("/shush %s", source.getName()))))
                        .append(Component.space())
                        .append(withBlacklistedTag);

            return withBlacklistedTag;
        });
    }

    private String getChatTemplate()
    {
        String raw = ConfigEntry.VAULT_CHAT_FORMAT.getString();
        if (raw == null || raw.isEmpty())
            raw = "{PREFIX}<{DISPLAYNAME}> {MESSAGE}";

        if (raw.equals(cachedRawFormat))
            return cachedTemplate;

        cachedTemplate = toTemplate(raw.contains("{MESSAGE}") ? raw : String.format("%s{MESSAGE}", raw));
        cachedRawFormat = raw;
        return cachedTemplate;
    }

    /**
     * Turns a config format such as {@code &7{TAG}} into MiniMessage, with each placeholder as a
     * tag. Filling those in with resolvers keeps a player's own text from being read as a
     * placeholder or a color code.
     */
    private static String toTemplate(String format)
    {
        final String miniMessage = MiniMessage.miniMessage().serialize(MessageUtils.legacyToComponent(format));

        return PLACEHOLDER.matcher(miniMessage)
                          .replaceAll(match -> String.format("<%s>", match.group(1).toLowerCase(Locale.ROOT)));
    }

    public void adminChat(CommandSender sender, String message)
    {
        Component tag = sender instanceof Player
                ? plugin.ranks().getDisplay(sender).getColoredTag()
                : Component.text("[", NamedTextColor.DARK_GRAY)
                .append(Component.text("CONSOLE", NamedTextColor.DARK_PURPLE))
                .append(Component.text("]", NamedTextColor.DARK_GRAY));
        Component formattedMessage = FUtil.colorizeWithLinks(message, NamedTextColor.GOLD);

        Component nameComponent = Component.text(sender.getName() + " ")
                .append(tag)
                .append(Component.text("").color(NamedTextColor.WHITE));

        Component adminMsg = Component.text("[")
                .color(NamedTextColor.WHITE)
                .append(Component.text("ADMIN").color(NamedTextColor.AQUA))
                .append(Component.text("] ").color(NamedTextColor.WHITE))
                .append(nameComponent.color(NamedTextColor.DARK_RED))
                .append(Component.text(": ").color(NamedTextColor.DARK_RED))
                .append(formattedMessage);

        // Serialize console message to ANSI for terminal colors
        Component consoleMsg = Component.text("[ADMIN] ")
                .color(NamedTextColor.AQUA)
                .append(nameComponent)
                .append(Component.text(": ").color(NamedTextColor.WHITE))
                .append(formattedMessage);
        String ansiMessage = ANSIComponentSerializer.ansi().serialize(consoleMsg);
        Bukkit.getConsoleSender().sendMessage(ansiMessage);

        for (Player player : plugin.players().getOnlineStaff())
        {
            player.sendMessage(adminMsg);
        }

        plugin.services().require(DiscordBridge.class).relayAdminchatMessage(sender, tag, formattedMessage);
    }

    public void reportAction(Player reporter, OfflinePlayer reported, String report)
    {
        Component reportMsg = Component.text("[REPORTS] ")
                .color(NamedTextColor.RED)
                .append(Component.text(reporter.getName() + " has reported " + reported.getName() + " for ", NamedTextColor.GOLD))
                .append(FUtil.colorizeWithLinks(report, NamedTextColor.GOLD))
                .append(Component.text(" (", NamedTextColor.YELLOW))
                .append(Component.text("click to teleport", NamedTextColor.YELLOW)
                        .clickEvent(ClickEvent.runCommand(String.format("%s %s",
                                plugin.bridges().require(EssentialsBridge.class).isEssentialsEnabled() ? "tpo" : "tp",
                                reported.getName()))))
                .append(Component.text(")", NamedTextColor.YELLOW));

        for (Player player : plugin.players().getOnlineStaff())
        {
            playerMsg(player, reportMsg);
        }
    }

    /**
     * Gets the player's custom tag (from /tag command).
     */
    private Component getPlayerCustomTag(Player player)
    {
        PlayerData playerData = plugin.players().getData(player);
        if (playerData == null)
            return Component.empty();

        Component tag = playerData.getTag();
        return tag != null ? tag : Component.empty();
    }

    /**
     * Gets the configured prefix for a display rank/title.
     * Returns null if not configured (will use default).
     */
    private String getConfigPrefix(Displayable display)
    {
        if (display instanceof CustomRank custom)
        {
            if (custom.getPrefix() != null && !custom.getPrefix().isEmpty())
            {
                return custom.getPrefix();
            }
        }
        return null;
    }

    /**
     * Used by TabList so the same logic and config settings apply in chat and in the tab list.
     */
    public enum PrefixFormat
    {
        SECTION,
        AMPERSAND
    }

    /**
     * @param omitTitleTag leave out the tag of a displayed title, for callers whose output already
     *                     carries it through the player's scoreboard team prefix
     */
    public String buildPlayerPrefix(Player player, PrefixFormat format, boolean omitTitleTag)
    {
        final String prefix = MessageUtils.componentToLegacySection(buildPrefix(player, omitTitleTag));
        return format == PrefixFormat.AMPERSAND ? prefix.replace('§', '&') : prefix;
    }

    private Component buildPrefix(Player player, boolean omitTitleTag)
    {
        if (player == null)
            return Component.empty();

        final Component rankPrefix = buildRankPrefix(player, omitTitleTag);
        final Component customTag = getPlayerCustomTag(player);

        if (MessageUtils.toPlainText(customTag).isEmpty())
            return rankPrefix;

        String tagFormat = ConfigEntry.VAULT_CHAT_TAG.getString();
        if (tagFormat == null || tagFormat.isEmpty())
            tagFormat = "&7{TAG} ";

        final Component tag = MessageUtils.formatWithPlaceholders(toTemplate(tagFormat), MessageUtils.component("tag", customTag));

        return Boolean.TRUE.equals(ConfigEntry.VAULT_CHAT_ENFORCE_PREFIX.getBoolean())
                ? Component.empty().append(rankPrefix).append(tag)
                : tag;
    }

    private Component buildRankPrefix(Player player, boolean omitTitleTag)
    {
        final Displayable display = plugin.ranks().getDisplay(player);

        if (display == null || (omitTitleTag && display instanceof Title))
            return Component.empty();

        final String configPrefix = getConfigPrefix(display);
        final Component prefix = configPrefix != null ? FUtil.colorize(configPrefix) : display.getColoredTag();
        final String plain = MessageUtils.toPlainText(prefix);

        if (plain.isEmpty())
            return Component.empty();

        return plain.endsWith(" ") ? prefix : Component.empty().append(prefix).append(Component.space());
    }

}
