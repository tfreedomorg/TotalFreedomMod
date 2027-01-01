package me.totalfreedom.totalfreedommod.fun;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import io.papermc.paper.event.player.AsyncChatEvent;
import me.totalfreedom.totalfreedommod.FreedomPlugin;

import me.totalfreedom.api.economy.IEcoPlayer;
import me.totalfreedom.api.economy.TStatus;
import me.totalfreedom.api.economy.TransferResult;
import me.totalfreedom.totalfreedommod.FreedomService;
import me.totalfreedom.totalfreedommod.cmd.MessageUtils;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.util.FLog;
import me.totalfreedom.totalfreedommod.util.FTask;
import me.totalfreedom.totalfreedommod.util.FUtil;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

public class ChatReaction extends FreedomService
{
    private static final String LETTER_POOL = "abcdefghijklmnopqrstuvwxyz";
    private static final String NUMBER_POOL = "0123456789";
    private static final String SYMBOL_POOL = "!@#$%^*";
    private static final String CHARACTER_POOL = LETTER_POOL + NUMBER_POOL + SYMBOL_POOL;
    private static final long MINIMUM_REACTION_NANOS = TimeUnit.SECONDS.toNanos(1);
    private static final int DEFAULT_MINIMUM_REWARD = 30;
    private static final int DEFAULT_MAXIMUM_REWARD = 65;
    private static final int MINIMUM_PHRASE_LENGTH = 3;
    private static final Sound APPEAR_SOUND = Sound.ENTITY_EXPERIENCE_ORB_PICKUP;
    private static final Sound WIN_SOUND = Sound.UI_TOAST_CHALLENGE_COMPLETE;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<UUID, PlayerSettings> playerSettings = new HashMap<>();
    private final EnumMap<MathDifficulty, RewardRange> mathRewardRanges = new EnumMap<>(MathDifficulty.class);
    private final AtomicReference<ActiveReaction> activeReaction = new AtomicReference<>(null);
    private final Set<UUID> pendingFakeWins = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> fakeWalletBalances = new ConcurrentHashMap<>();
    private final Map<String, String> linkedRecipients = new ConcurrentHashMap<>();
    private final Map<String, String> linkedBots = new ConcurrentHashMap<>();
    private volatile Set<String> blacklistedUsernames = Set.of();

    private boolean enabled;
    private long intervalTicks;
    private long answerDurationMillis;
    private int phraseLength;
    private int minimumReward;
    private int maximumReward;
    private String reactionMode;
    private MathDifficulty configuredMathDifficulty;
    private ChatReactionType lastReactionType = ChatReactionType.MATH;

    private BukkitTask reactionTask;
    private BukkitTask barTask;
    private BossBar bossBar;
    private volatile long roundStartNanos;

    public ChatReaction(FreedomPlugin plugin)
    {
        super(plugin);
    }

    @Override
    public void onStart()
    {
        blacklistedUsernames = ConfigEntry.CHATREACTION_BLACKLIST.getStringList()
                .stream()
                .map(String::trim)
                .filter(ChatReaction::isValidUsername)
                .map(username -> username.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
        linkedRecipients.clear();
        linkedBots.clear();
        ConfigEntry.CHATREACTION_LINKS.getStringList()
                .stream()
                .map(String::trim)
                .filter(value -> value.contains(":"))
                .forEach(value ->
                {
                    final String[] parts = value.split(":", 2);
                    final String bot = parts[0].trim().toLowerCase(Locale.ROOT);
                    final String recipient = parts[1].trim().toLowerCase(Locale.ROOT);
                    if (isValidUsername(bot) && isValidUsername(recipient))
                    {
                        linkedRecipients.put(bot, recipient);
                        linkedBots.put(recipient, bot);
                    }
                });
        enabled = ConfigEntry.CHATREACTION_ENABLED.getBoolean();
        final int intervalSeconds = ConfigEntry.CHATREACTION_INTERVAL.getInteger();
        final int answerSeconds = ConfigEntry.CHATREACTION_DURATION.getInteger();
        intervalTicks = intervalSeconds * 20L;
        answerDurationMillis = answerSeconds * 1000L;
        phraseLength = ConfigEntry.CHATREACTION_LENGTH.getInteger();
        minimumReward = ConfigEntry.CHATREACTION_MIN_REWARD.getInteger(DEFAULT_MINIMUM_REWARD);
        maximumReward = ConfigEntry.CHATREACTION_MAX_REWARD.getInteger(DEFAULT_MAXIMUM_REWARD);
        reactionMode = ConfigEntry.CHATREACTION_MODE.getString().trim().toLowerCase(Locale.ROOT);
        configuredMathDifficulty = parseMathDifficulty(ConfigEntry.CHATREACTION_MATH_DIFFICULTY.getString());

        if (phraseLength < MINIMUM_PHRASE_LENGTH)
        {
            FLog.warn("Chat reaction phrase length must be at least {}. Using {} characters.",
                    MINIMUM_PHRASE_LENGTH, MINIMUM_PHRASE_LENGTH);
            phraseLength = MINIMUM_PHRASE_LENGTH;
        }

        if (minimumReward < 0 || maximumReward < minimumReward)
        {
            FLog.warn("Invalid chat reaction reward range. Using the default range of {} to {} coins.",
                    DEFAULT_MINIMUM_REWARD, DEFAULT_MAXIMUM_REWARD);
            minimumReward = DEFAULT_MINIMUM_REWARD;
            maximumReward = DEFAULT_MAXIMUM_REWARD;
        }

        if (!List.of("random", "alternating", "typing", "math").contains(reactionMode))
        {
            FLog.warn("Invalid chat reaction mode '{}'. Using random mode.", reactionMode);
            reactionMode = "random";
        }

        loadMathRewardRanges();

        if (!enabled)
            return;

        reactionTask = new BukkitRunnable()
        {
            @Override
            public void run()
            {
                FTask.run("ChatReaction/round", ChatReaction.this::startRound);
            }
        }.runTaskTimer(plugin, intervalTicks, intervalTicks);
    }

    @Override
    public void onStop()
    {
        if (reactionTask != null)
        {
            FUtil.cancel(reactionTask);
            reactionTask = null;
        }
        clearRoundVisuals();
        activeReaction.set(null);
        playerSettings.clear();
    }

    public boolean toggleSound(Player player)
    {
        final PlayerSettings settings = getPlayerSettings(player);
        settings.soundEnabled = !settings.soundEnabled;
        return settings.soundEnabled;
    }

    public boolean toggleTitleBar(Player player)
    {
        final PlayerSettings settings = getPlayerSettings(player);
        settings.titleBarEnabled = !settings.titleBarEnabled;

        if (bossBar != null)
        {
            if (settings.titleBarEnabled)
                player.showBossBar(bossBar);
            else
                player.hideBossBar(bossBar);
        }

        return settings.titleBarEnabled;
    }

    public synchronized boolean addBlacklistedUsername(String username)
    {
        final String normalized = normalizeUsername(username);
        if (blacklistedUsernames.contains(normalized))
            return false;

        final Set<String> updated = new HashSet<>(blacklistedUsernames);
        updated.add(normalized);
        saveBlacklist(updated);
        blacklistedUsernames = Set.copyOf(updated);
        server.getOnlinePlayers()
                .stream()
                .filter(player -> player.getName().equalsIgnoreCase(username))
                .forEach(this::captureFakeBalance);
        return true;
    }

    public synchronized boolean removeBlacklistedUsername(String username)
    {
        final String normalized = normalizeUsername(username);
        if (!blacklistedUsernames.contains(normalized))
            return false;

        final Set<String> updated = new HashSet<>(blacklistedUsernames);
        updated.remove(normalized);
        saveBlacklist(updated);
        blacklistedUsernames = Set.copyOf(updated);
        server.getOnlinePlayers()
                .stream()
                .filter(player -> player.getName().equalsIgnoreCase(username))
                .forEach(player -> fakeWalletBalances.remove(player.getUniqueId()));
        removeFakeBalance(normalized);
        return true;
    }

    public List<String> getBlacklistedUsernames()
    {
        return blacklistedUsernames.stream()
                .sorted()
                .toList();
    }

    public synchronized boolean linkPlayers(String bot, String recipient)
    {
        final String normalizedBot = normalizeUsername(bot);
        final String normalizedRecipient = normalizeUsername(recipient);
        if (normalizedBot.equals(normalizedRecipient))
            return false;
        if (linkedRecipients.containsKey(normalizedBot)
                || linkedBots.containsKey(normalizedRecipient))
            return false;

        linkedRecipients.put(normalizedBot, normalizedRecipient);
        linkedBots.put(normalizedRecipient, normalizedBot);
        saveLinks();
        captureFakeBalance(normalizedBot);
        captureFakeBalance(normalizedRecipient);
        return true;
    }

    public synchronized boolean unlinkPlayer(String bot)
    {
        final String normalizedBot = normalizeUsername(bot);
        final String recipient = linkedRecipients.remove(normalizedBot);
        if (recipient == null)
            return false;
        linkedBots.remove(recipient);
        saveLinks();
        if (!isBlacklistedUsername(recipient))
            removeFakeBalance(recipient);
        return true;
    }

    public List<String> getLinks()
    {
        return linkedRecipients.entrySet()
                .stream()
                .map(entry -> String.format("%s:%s", entry.getKey(), entry.getValue()))
                .sorted()
                .toList();
    }

    public Optional<FakePayResult> fakePay(Player sender, Player recipient, long amount)
    {
        if (!isBlacklisted(sender))
            return Optional.empty();
        final String linkedRecipient = linkedRecipients.get(
                sender.getName().toLowerCase(Locale.ROOT));
        if (linkedRecipient == null
                || !linkedRecipient.equalsIgnoreCase(recipient.getName()))
            return Optional.empty();

        final long senderBalance = fakeWalletBalance(sender);
        if (senderBalance < amount)
            return Optional.of(new FakePayResult(FakePayStatus.INSUFFICIENT_FUNDS,
                senderBalance, fakeWalletBalance(recipient)));

        final long recipientBalance = fakeWalletBalance(recipient);
        if (amount > Long.MAX_VALUE - recipientBalance)
            return Optional.of(new FakePayResult(FakePayStatus.BALANCE_LIMIT,
                senderBalance, recipientBalance));
        fakeWalletBalances.put(sender.getUniqueId(), senderBalance - amount);
        fakeWalletBalances.put(recipient.getUniqueId(), recipientBalance + amount);
        return Optional.of(new FakePayResult(FakePayStatus.SUCCESS,
            senderBalance - amount, recipientBalance + amount));
    }

    public record FakePayResult(FakePayStatus status, long senderBalance, long recipientBalance)
    {
    }

    public enum FakePayStatus
    {
        SUCCESS,
        INSUFFICIENT_FUNDS,
        BALANCE_LIMIT
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event)
    {
        final Player player = event.getPlayer();
        if (isBlacklisted(player) || isLinkedRecipient(player))
            captureFakeBalance(player);
        if (bossBar != null && activeReaction.get() != null && getPlayerSettings(player).titleBarEnabled)
            player.showBossBar(bossBar);
    }

    private void startRound()
    {
        if (Bukkit.getOnlinePlayers().isEmpty())
            return;

        clearRoundVisuals();

        final ChatReactionType type = nextReactionType();
        if (type == ChatReactionType.TYPING)
            startTypingRound();
        else
            startMathRound();
    }

    private void startTypingRound()
    {
        final String phrase = generatePhrase(phraseLength);
        final Component phraseComponent = Component.text(phrase, NamedTextColor.AQUA);
        final Component announcement = MessageUtils.parse(ConfigEntry.CHATREACTION_MESSAGE.getString(),
                MessageUtils.component("phrase", phraseComponent));
        final Component barTitle = MessageUtils.parse(ConfigEntry.CHATREACTION_BAR_MESSAGE.getString(),
                MessageUtils.component("phrase", phraseComponent));

        beginRound(new ActiveReaction(ChatReactionType.TYPING, phrase, null), announcement, barTitle);
    }

    private void startMathRound()
    {
        final MathQuestion question = generateMathQuestion(selectMathDifficulty());
        final Component questionComponent = Component.text(question.expression(), NamedTextColor.AQUA);
        final Component difficultyComponent = Component.text(
                question.difficulty().displayName(), question.difficulty().color());
        final Component announcement = MessageUtils.parse(ConfigEntry.CHATREACTION_MATH_MESSAGE.getString(),
                MessageUtils.component("question", questionComponent),
                MessageUtils.component("difficulty", difficultyComponent));
        final Component barTitle = MessageUtils.parse(ConfigEntry.CHATREACTION_MATH_BAR_MESSAGE.getString(),
                MessageUtils.component("question", questionComponent),
                MessageUtils.component("difficulty", difficultyComponent));

        beginRound(new ActiveReaction(ChatReactionType.MATH, String.valueOf(question.answer()),
                question.difficulty()), announcement, barTitle);
    }

    private void beginRound(ActiveReaction reaction, Component announcement, Component barTitle)
    {
        bossBar = BossBar.bossBar(barTitle, 1.0f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        roundStartNanos = System.nanoTime();
        activeReaction.set(reaction);
        pendingFakeWins.clear();
        Bukkit.getServer().sendMessage(announcement);

        server.getOnlinePlayers().forEach(online ->
        {
            final PlayerSettings settings = getPlayerSettings(online);
            if (settings.titleBarEnabled)
                online.showBossBar(bossBar);
            if (settings.soundEnabled)
                online.playSound(online.getLocation(), APPEAR_SOUND, 1f, 1f);
        });

        barTask = new BukkitRunnable()
        {
            @Override
            public void run()
            {
                FTask.run("ChatReaction/bar", ChatReaction.this::updateBar);
            }
        }.runTaskTimer(plugin, 2L, 2L);
    }

    private void updateBar()
    {
        if (bossBar == null)
            return;

        final long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - roundStartNanos);
        final float progress = Math.max(0f, 1f - ((float) elapsedMillis / answerDurationMillis));
        bossBar.progress(progress);

        if (progress <= 0f)
        {
            final boolean roundExpired = activeReaction.getAndSet(null) != null;
            clearRoundVisuals();
            if (roundExpired)
                broadcastNoWinMessage();
        }
    }

    private void clearRoundVisuals()
    {
        if (barTask != null)
        {
            FUtil.cancel(barTask);
            barTask = null;
        }
        if (bossBar != null)
        {
            server.getOnlinePlayers().forEach(online -> online.hideBossBar(bossBar));
            bossBar = null;
        }
    }

    private static String generatePhrase(int length)
    {
        final List<Character> characters = new ArrayList<>(length);
        characters.add(randomCharacter(LETTER_POOL));
        characters.add(randomCharacter(NUMBER_POOL));
        characters.add(randomCharacter(SYMBOL_POOL));
        IntStream.range(MINIMUM_PHRASE_LENGTH, length)
                .forEach(index -> characters.add(randomCharacter(CHARACTER_POOL)));
        Collections.shuffle(characters, RANDOM);
        return characters.stream()
                .map(String::valueOf)
                .collect(Collectors.joining());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAsyncPlayerChat(AsyncChatEvent event)
    {
        if (plugin.players().getData(event.getPlayer()).isShushed())
            return;

        final ActiveReaction reaction = activeReaction.get();
        if (reaction == null)
            return;

        final boolean blacklisted = blacklistedUsernames.contains(
                event.getPlayer().getName().toLowerCase(Locale.ROOT));

        final String message = PlainTextComponentSerializer.plainText()
                .serialize(event.message())
                .trim()
                .toLowerCase(Locale.ROOT);
        if (!message.equals(reaction.answer()))
            return;

        final long elapsedNanos = System.nanoTime() - roundStartNanos;
        if (elapsedNanos < MINIMUM_REACTION_NANOS
                || elapsedNanos > TimeUnit.MILLISECONDS.toNanos(answerDurationMillis))
            return;

        if (blacklisted)
        {
            final Player player = event.getPlayer();
            if (!pendingFakeWins.add(player.getUniqueId()))
                return;
            Bukkit.getScheduler().runTask(plugin, () ->
                    FTask.run("ChatReaction/fake-win", () ->
                            finishFakeWin(player, reaction, elapsedNanos)));
            return;
        }

        if (activeReaction.compareAndSet(reaction, null))
        {
            final Player winner = event.getPlayer();
            Bukkit.getScheduler().runTask(plugin, () ->
                    FTask.run("ChatReaction/win", () -> finishRound(winner, reaction, elapsedNanos)));
        }
    }

    private void finishRound(Player winner, ActiveReaction reaction, long elapsedNanos)
    {
        clearRoundVisuals();

        server.getOnlinePlayers()
                .stream()
                .filter(online -> getPlayerSettings(online).soundEnabled)
                .forEach(online -> online.playSound(online.getLocation(), WIN_SOUND, 1f, 1f));

        final int reward = calculateReward(reaction, elapsedNanos);
        final IEcoPlayer ecoWinner = plugin.economy().player(winner);
        final TransferResult payout = plugin.economy().transfer(plugin.bank().reserve(), ecoWinner.wallet(), reward, 0);
        final long paidReward = payout.succeeded() ? reward : 0;

        final String time = String.format(Locale.ROOT, "%.2f", elapsedNanos / 1_000_000_000.0);
        final Component difficulty = reaction.difficulty() == null
                ? Component.empty()
                : Component.text(reaction.difficulty().displayName(), reaction.difficulty().color());
        final Component winMessage = MessageUtils.parse(ConfigEntry.CHATREACTION_WIN_MESSAGE.getString(),
                MessageUtils.component("player", Component.text(winner.getName(), NamedTextColor.AQUA)),
                MessageUtils.component("time", Component.text(time, NamedTextColor.AQUA)),
                MessageUtils.component("reward", Component.text(String.valueOf(paidReward), NamedTextColor.AQUA)),
                MessageUtils.component("type", Component.text(reaction.type().name().toLowerCase(Locale.ROOT), NamedTextColor.AQUA)),
                MessageUtils.component("difficulty", difficulty));
        broadcastWinMessage(winMessage);

        if (payout.status() == TStatus.INSUFFICIENT_FUNDS)
            broadcastWinMessage(MessageUtils.parse("<yellow>The server bank does not have enough coins to pay the <reward> coin reward, so nothing was paid out. An admin can add coins with /economy mint.",
                    MessageUtils.component("reward", Component.text(String.valueOf(reward), NamedTextColor.AQUA))));
    }

    private void finishFakeWin(Player player, ActiveReaction reaction, long elapsedNanos)
    {
        if (!player.isOnline())
            return;

        final int reward = calculateReward(reaction, elapsedNanos);
        fakeWalletBalances.compute(player.getUniqueId(),
                (uuid, balance) ->
                {
                    final long startingBalance = balance == null
                        ? plugin.economy().player(player).wallet().balance()
                        : balance;
                    return startingBalance + reward;
                });
        final String time = String.format(Locale.ROOT, "%.2f", elapsedNanos / 1_000_000_000.0);
        final Component fakeWinMessage = buildFakeWinMessage(player, reaction, time, reward);
        player.sendMessage(fakeWinMessage);
        final Player linkedRecipient = linkedRecipient(player);
        if (linkedRecipient != null)
            linkedRecipient.sendMessage(fakeWinMessage);
    }

    private Component buildFakeWinMessage(Player player, ActiveReaction reaction,
        String time, int reward)
    {
        return MessageUtils.parse(ConfigEntry.CHATREACTION_WIN_MESSAGE.getString(),
                MessageUtils.component("player", MessageUtils.parse("<aqua><value>",
                    MessageUtils.unparsed("value", player.getName()))),
                MessageUtils.component("time", MessageUtils.parse("<aqua><value>",
                    MessageUtils.unparsed("value", time))),
                MessageUtils.component("reward", MessageUtils.parse("<aqua><value>",
                    MessageUtils.unparsed("value", String.valueOf(reward)))),
                MessageUtils.component("type", MessageUtils.parse("<aqua><value>",
                    MessageUtils.unparsed("value", reaction.type().name().toLowerCase(Locale.ROOT)))),
                MessageUtils.unparsed("difficulty", reaction.difficulty() == null
                    ? ""
                    : reaction.difficulty().displayName()));
    }

    private Player linkedRecipient(Player bot)
    {
        final String recipientName = linkedRecipients.get(
            bot.getName().toLowerCase(Locale.ROOT));
        return recipientName == null ? null : server.getPlayerExact(recipientName);
    }

    public boolean isBlacklisted(Player player)
    {
        return isBlacklistedUsername(player.getName());
    }

    private boolean isBlacklistedUsername(String username)
    {
        return blacklistedUsernames.contains(username.toLowerCase(Locale.ROOT));
    }

    public boolean isLinkedRecipient(Player player)
    {
        return linkedBots.containsKey(player.getName().toLowerCase(Locale.ROOT));
    }

    public String linkedBot(Player recipient)
    {
        return linkedBots.get(recipient.getName().toLowerCase(Locale.ROOT));
    }

    public boolean isCorrectReactionAnswer(String message)
    {
        final ActiveReaction reaction = activeReaction.get();
        if (reaction == null || message == null)
            return false;
        return message.trim().toLowerCase(Locale.ROOT).equals(reaction.answer());
    }

    public long fakeWalletBalance(Player player)
    {
        return fakeWalletBalances.computeIfAbsent(player.getUniqueId(),
            uuid -> plugin.economy().player(player).wallet().balance());
    }

    public boolean usesFakeBalance(Player player)
    {
        return isBlacklisted(player) || fakeWalletBalances.containsKey(player.getUniqueId());
    }

    private void captureFakeBalance(Player player)
    {
        fakeWalletBalances.putIfAbsent(player.getUniqueId(),
            plugin.economy().player(player).wallet().balance());
    }

    private void captureFakeBalance(String username)
    {
        final Player online = server.getPlayerExact(username);
        if (online != null)
        {
            captureFakeBalance(online);
            return;
        }
        final UUID uuid = Bukkit.getOfflinePlayer(username).getUniqueId();
        plugin.economy().player(uuid)
                .ifPresent(economy -> fakeWalletBalances.putIfAbsent(uuid, economy.wallet().balance()));
    }

    private void removeFakeBalance(String username)
    {
        final UUID offlineUuid = Bukkit.getOfflinePlayer(username).getUniqueId();
        fakeWalletBalances.remove(offlineUuid);
        server.getOnlinePlayers()
                .stream()
                .filter(player -> player.getName().equalsIgnoreCase(username))
                .forEach(player -> fakeWalletBalances.remove(player.getUniqueId()));
    }

    private void saveLinks()
    {
        ConfigEntry.CHATREACTION_LINKS.setList(getLinks());
        plugin.config().save();
    }

    private void broadcastWinMessage(Component message)
    {
        Bukkit.getConsoleSender().sendMessage(message);
        server.getOnlinePlayers()
                .stream()
                .filter(online -> !blacklistedUsernames.contains(
                        online.getName().toLowerCase(Locale.ROOT)))
                .forEach(online -> online.sendMessage(message));
    }

    private void broadcastNoWinMessage()
    {
        final Component message = MessageUtils.parse(ConfigEntry.CHATREACTION_NO_WIN_MESSAGE.getString());
        Bukkit.getConsoleSender().sendMessage(message);
        server.getOnlinePlayers()
                .stream()
                .filter(online -> !pendingFakeWins.contains(online.getUniqueId()))
                .filter(online -> !isLinkedRecipient(online)
                    || !isPendingFakeBotForRecipient(online))
                .forEach(online -> online.sendMessage(message));
    }

    private boolean isPendingFakeBotForRecipient(Player recipient)
    {
        final String linkedBotName = linkedBot(recipient);
        if (linkedBotName == null)
            return false;
        return pendingFakeWins.stream()
            .map(uuid -> Bukkit.getPlayer(uuid))
            .filter(player -> player != null)
            .map(Player::getName)
            .anyMatch(linkedBotName::equalsIgnoreCase);
    }

    private int calculateReward(ActiveReaction reaction, long elapsedNanos)
    {
        final RewardRange rewardRange = reaction.type() == ChatReactionType.TYPING
                ? new RewardRange(minimumReward, maximumReward)
                : mathRewardRanges.get(reaction.difficulty());
        return calculateReward(elapsedNanos, rewardRange);
    }

    private int calculateReward(long elapsedNanos, RewardRange rewardRange)
    {
        final long roundDurationNanos = TimeUnit.MILLISECONDS.toNanos(answerDurationMillis);
        if (roundDurationNanos <= MINIMUM_REACTION_NANOS || rewardRange.maximum() == rewardRange.minimum())
            return rewardRange.maximum();

        final double progress = (double) (elapsedNanos - MINIMUM_REACTION_NANOS)
                / (roundDurationNanos - MINIMUM_REACTION_NANOS);
        final double clampedProgress = Math.max(0.0, Math.min(1.0, progress));
        return (int) Math.round(rewardRange.maximum()
                - (rewardRange.maximum() - rewardRange.minimum()) * clampedProgress);
    }

    private void loadMathRewardRanges()
    {
        final RewardRange easy = new RewardRange(
                ConfigEntry.CHATREACTION_MATH_EASY_MIN_REWARD.getInteger(30),
                ConfigEntry.CHATREACTION_MATH_EASY_MAX_REWARD.getInteger(41));
        final RewardRange medium = new RewardRange(
                ConfigEntry.CHATREACTION_MATH_MEDIUM_MIN_REWARD.getInteger(42),
                ConfigEntry.CHATREACTION_MATH_MEDIUM_MAX_REWARD.getInteger(53));
        final RewardRange hard = new RewardRange(
                ConfigEntry.CHATREACTION_MATH_HARD_MIN_REWARD.getInteger(54),
                ConfigEntry.CHATREACTION_MATH_HARD_MAX_REWARD.getInteger(65));

        if (!easy.isValid() || !medium.isValid() || !hard.isValid()
                || easy.maximum() >= medium.minimum() || medium.maximum() >= hard.minimum())
        {
            FLog.warn("Invalid chat reaction math rewards. Using default difficulty reward ranges.");
            mathRewardRanges.put(MathDifficulty.EASY, new RewardRange(30, 41));
            mathRewardRanges.put(MathDifficulty.MEDIUM, new RewardRange(42, 53));
            mathRewardRanges.put(MathDifficulty.HARD, new RewardRange(54, 65));
            return;
        }

        mathRewardRanges.put(MathDifficulty.EASY, easy);
        mathRewardRanges.put(MathDifficulty.MEDIUM, medium);
        mathRewardRanges.put(MathDifficulty.HARD, hard);
    }

    private void saveBlacklist(Set<String> usernames)
    {
        ConfigEntry.CHATREACTION_BLACKLIST.setList(usernames.stream().sorted().toList());
        plugin.config().save();
    }

    private static String normalizeUsername(String username)
    {
        final String normalized = username == null ? "" : username.trim();
        if (!isValidUsername(normalized))
            throw new IllegalArgumentException("Invalid Minecraft username.");
        return normalized.toLowerCase(Locale.ROOT);
    }

    private static boolean isValidUsername(String username)
    {
        return username.matches("[A-Za-z0-9_]{1,16}");
    }

    private ChatReactionType nextReactionType()
    {
        final ChatReactionType type = switch (reactionMode)
        {
            case "typing" -> ChatReactionType.TYPING;
            case "math" -> ChatReactionType.MATH;
            case "alternating" -> lastReactionType == ChatReactionType.TYPING
                    ? ChatReactionType.MATH
                    : ChatReactionType.TYPING;
            default -> RANDOM.nextBoolean() ? ChatReactionType.TYPING : ChatReactionType.MATH;
        };
        lastReactionType = type;
        return type;
    }

    private MathDifficulty selectMathDifficulty()
    {
        if (configuredMathDifficulty != null)
            return configuredMathDifficulty;

        final MathDifficulty[] difficulties = MathDifficulty.values();
        return difficulties[RANDOM.nextInt(difficulties.length)];
    }

    private MathQuestion generateMathQuestion(MathDifficulty difficulty)
    {
        return switch (difficulty)
        {
            case EASY -> generateEasyQuestion();
            case MEDIUM -> generateMediumQuestion();
            case HARD -> generateHardQuestion();
        };
    }

    private MathQuestion generateEasyQuestion()
    {
        final int left = RANDOM.nextInt(20) + 1;
        final int right = RANDOM.nextInt(20) + 1;
        if (RANDOM.nextBoolean())
            return new MathQuestion(left + " + " + right, left + right, MathDifficulty.EASY);
        return new MathQuestion(left + " - " + right, left - right, MathDifficulty.EASY);
    }

    private MathQuestion generateMediumQuestion()
    {
        final int left = RANDOM.nextInt(11) + 2;
        final int right = RANDOM.nextInt(11) + 2;
        if (RANDOM.nextBoolean())
            return new MathQuestion(left + " * " + right, left * right, MathDifficulty.MEDIUM);
        return new MathQuestion((left * right) + " / " + left, right, MathDifficulty.MEDIUM);
    }

    private MathQuestion generateHardQuestion()
    {
        final int left = RANDOM.nextInt(9) + 2;
        final int middle = RANDOM.nextInt(9) + 2;
        final int right = RANDOM.nextInt(9) + 2;
        if (RANDOM.nextBoolean())
            return new MathQuestion("(" + left + " + " + middle + ") * " + right,
                    (left + middle) * right, MathDifficulty.HARD);
        return new MathQuestion(left + " * " + middle + " + " + right,
                left * middle + right, MathDifficulty.HARD);
    }

    private static MathDifficulty parseMathDifficulty(String value)
    {
        return switch (value.trim().toLowerCase(Locale.ROOT))
        {
            case "easy" -> MathDifficulty.EASY;
            case "medium" -> MathDifficulty.MEDIUM;
            case "hard" -> MathDifficulty.HARD;
            case "random" -> null;
            default ->
            {
                FLog.warn("Invalid chat reaction math difficulty '{}'. Using random difficulty.", value);
                yield null;
            }
        };
    }

    private static char randomCharacter(String pool)
    {
        return pool.charAt(RANDOM.nextInt(pool.length()));
    }

    private PlayerSettings getPlayerSettings(Player player)
    {
        return playerSettings.computeIfAbsent(player.getUniqueId(), ignored -> new PlayerSettings());
    }

    private record ActiveReaction(ChatReactionType type, String answer, MathDifficulty difficulty)
    {
    }

    private record MathQuestion(String expression, int answer, MathDifficulty difficulty)
    {
    }

    private record RewardRange(int minimum, int maximum)
    {
        private boolean isValid()
        {
            return minimum >= 0 && maximum >= minimum;
        }
    }

    private enum MathDifficulty
    {
        EASY("Easy", NamedTextColor.GREEN),
        MEDIUM("Medium", NamedTextColor.YELLOW),
        HARD("Hard", NamedTextColor.RED);

        private final String displayName;
        private final NamedTextColor color;

        MathDifficulty(String displayName, NamedTextColor color)
        {
            this.displayName = displayName;
            this.color = color;
        }

        private String displayName()
        {
            return displayName;
        }

        private NamedTextColor color()
        {
            return color;
        }
    }

    private static final class PlayerSettings
    {
        private boolean soundEnabled = true;
        private boolean titleBarEnabled = true;
    }

}
