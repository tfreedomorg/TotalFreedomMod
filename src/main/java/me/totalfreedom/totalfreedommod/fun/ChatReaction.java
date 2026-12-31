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
    private static final int DEFAULT_MINIMUM_REWARD = 90;
    private static final int DEFAULT_MAXIMUM_REWARD = 150;
    private static final int MINIMUM_PHRASE_LENGTH = 3;
    private static final Sound APPEAR_SOUND = Sound.ENTITY_EXPERIENCE_ORB_PICKUP;
    private static final Sound WIN_SOUND = Sound.UI_TOAST_CHALLENGE_COMPLETE;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Map<UUID, PlayerSettings> playerSettings = new HashMap<>();
    private final EnumMap<MathDifficulty, RewardRange> mathRewardRanges = new EnumMap<>(MathDifficulty.class);
    private final EnumMap<ChatReactionType, RewardRange> modeRewardRanges =
            new EnumMap<>(ChatReactionType.class);
    private final AtomicReference<ActiveReaction> activeReaction = new AtomicReference<>(null);
    private volatile Set<String> blacklistedUsernames = Set.of();

    private boolean enabled;
    private long intervalTicks;
    private long answerDurationMillis;
    private int phraseLength;
    private int minimumReward;
    private int maximumReward;
    private String reactionMode;
    private MathDifficulty configuredMathDifficulty;
    private ChatReactionType lastReactionType = ChatReactionType.MISSING_LETTERS;
    private List<ChallengeQuestion> unscrambleWords = List.of();
    private List<ChallengeQuestion> oddOneOutQuestions = List.of();
    private List<ChallengeQuestion> missingLettersQuestions = List.of();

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
        unscrambleWords = loadChallengeQuestions(ConfigEntry.CHATREACTION_UNSCRAMBLE_WORDS,
                "unscramble words", true);
        oddOneOutQuestions = loadChallengeQuestions(ConfigEntry.CHATREACTION_ODD_ONE_OUT_QUESTIONS,
                "odd one out questions", false);
        missingLettersQuestions = loadChallengeQuestions(
                ConfigEntry.CHATREACTION_MISSING_LETTERS_QUESTIONS,
                "missing letters questions", false);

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

        if (!List.of("random", "alternating", "typing", "math", "unscramble",
                "odd_one_out", "missing_letters").contains(reactionMode))
        {
            FLog.warn("Invalid chat reaction mode '{}'. Using random mode.", reactionMode);
            reactionMode = "random";
        }

        loadMathRewardRanges();
        loadModeRewardRanges();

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
        return true;
    }

    public List<String> getBlacklistedUsernames()
    {
        return blacklistedUsernames.stream()
                .sorted()
                .toList();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event)
    {
        final Player player = event.getPlayer();
        if (bossBar != null && activeReaction.get() != null && getPlayerSettings(player).titleBarEnabled)
            player.showBossBar(bossBar);
    }

    private void startRound()
    {
        if (Bukkit.getOnlinePlayers().isEmpty())
            return;

        clearRoundVisuals();

        final ChatReactionType type = nextReactionType();
        switch (type)
        {
            case TYPING -> startTypingRound();
            case MATH -> startMathRound();
            case UNSCRAMBLE -> startUnscrambleRound();
            case ODD_ONE_OUT -> startOddOneOutRound();
            case MISSING_LETTERS -> startMissingLettersRound();
        }
    }

    private void startTypingRound()
    {
        final String phrase = generatePhrase(phraseLength);
        final Component phraseComponent = Component.text(phrase, NamedTextColor.AQUA);
        final Component announcement = MessageUtils.parse(ConfigEntry.CHATREACTION_MESSAGE.getString(),
                MessageUtils.component("phrase", phraseComponent));
        final Component barTitle = MessageUtils.parse(ConfigEntry.CHATREACTION_BAR_MESSAGE.getString(),
                MessageUtils.component("phrase", phraseComponent));

        beginRound(new ActiveReaction(ChatReactionType.TYPING, phrase, Set.of(phrase), null),
                announcement, barTitle);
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

        final String answer = String.valueOf(question.answer());
        beginRound(new ActiveReaction(ChatReactionType.MATH, answer, Set.of(answer),
                question.difficulty()), announcement, barTitle);
    }

    private void startUnscrambleRound()
    {
        if (unscrambleWords.isEmpty())
        {
            FLog.warn("Cannot start unscramble reaction: no valid words configured.");
            return;
        }
        final ChallengeQuestion question = randomElement(unscrambleWords);
        startChallengeRound(ChatReactionType.UNSCRAMBLE, question.answer(), question.answers(),
                scramble(question.challenge()),
                ConfigEntry.CHATREACTION_UNSCRAMBLE_MESSAGE,
                ConfigEntry.CHATREACTION_UNSCRAMBLE_BAR_MESSAGE);
    }

    private void startOddOneOutRound()
    {
        if (oddOneOutQuestions.isEmpty())
        {
            FLog.warn("Cannot start odd one out reaction: no valid questions configured.");
            return;
        }
        final ChallengeQuestion question = randomElement(oddOneOutQuestions);
        startChallengeRound(ChatReactionType.ODD_ONE_OUT, question.answer(), question.answers(),
                question.challenge(),
                ConfigEntry.CHATREACTION_ODD_ONE_OUT_MESSAGE,
                ConfigEntry.CHATREACTION_ODD_ONE_OUT_BAR_MESSAGE);
    }

    private void startMissingLettersRound()
    {
        if (missingLettersQuestions.isEmpty())
        {
            FLog.warn("Cannot start missing letters reaction: no valid questions configured.");
            return;
        }
        final ChallengeQuestion question = randomElement(missingLettersQuestions);
        startChallengeRound(ChatReactionType.MISSING_LETTERS, question.answer(), question.answers(),
                question.challenge(),
                ConfigEntry.CHATREACTION_MISSING_LETTERS_MESSAGE,
                ConfigEntry.CHATREACTION_MISSING_LETTERS_BAR_MESSAGE);
    }

    private void startChallengeRound(ChatReactionType type, String answer, Set<String> answers,
            String challenge, ConfigEntry messageEntry, ConfigEntry barEntry)
    {
        final Component challengeComponent = Component.text(challenge, NamedTextColor.AQUA);
        final Component announcement = MessageUtils.parse(messageEntry.getString(),
                MessageUtils.component("challenge", challengeComponent));
        final Component barTitle = MessageUtils.parse(barEntry.getString(),
                MessageUtils.component("challenge", challengeComponent));
        beginRound(new ActiveReaction(type, answer, answers, null), announcement, barTitle);
    }

    private void beginRound(ActiveReaction reaction, Component announcement, Component barTitle)
    {
        bossBar = BossBar.bossBar(barTitle, 1.0f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
        roundStartNanos = System.nanoTime();
        activeReaction.set(reaction);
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
            final ActiveReaction reaction = activeReaction.getAndSet(null);
            clearRoundVisuals();
            if (reaction != null)
            {
                final Component answer = Component.text(reaction.answer(), NamedTextColor.AQUA);
                server.sendMessage(MessageUtils.parse(ConfigEntry.CHATREACTION_NO_WIN_MESSAGE.getString(),
                        MessageUtils.component("answer", answer)));
            }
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

        if (blacklistedUsernames.contains(event.getPlayer().getName().toLowerCase(Locale.ROOT)))
            return;

        final String message = PlainTextComponentSerializer.plainText()
                .serialize(event.message())
                .trim()
                .toLowerCase(Locale.ROOT);
        if (!reaction.answers().contains(message))
            return;

        final long elapsedNanos = System.nanoTime() - roundStartNanos;
        if (elapsedNanos < MINIMUM_REACTION_NANOS
                || elapsedNanos > TimeUnit.MILLISECONDS.toNanos(answerDurationMillis))
            return;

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
        Bukkit.getServer().sendMessage(winMessage);

        if (payout.status() == TStatus.INSUFFICIENT_FUNDS)
            Bukkit.getServer().sendMessage(MessageUtils.parse("<yellow>The server bank does not have enough coins to pay the <reward> coin reward, so nothing was paid out. An admin can add coins with /economy mint.",
                    MessageUtils.component("reward", Component.text(String.valueOf(reward), NamedTextColor.AQUA))));
    }

    private int calculateReward(ActiveReaction reaction, long elapsedNanos)
    {
        final RewardRange rewardRange = reaction.type() == ChatReactionType.MATH
                ? mathRewardRanges.get(reaction.difficulty())
                : modeRewardRanges.get(reaction.type());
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
                ConfigEntry.CHATREACTION_MATH_EASY_MIN_REWARD.getInteger(90),
                ConfigEntry.CHATREACTION_MATH_EASY_MAX_REWARD.getInteger(119));
        final RewardRange medium = new RewardRange(
                ConfigEntry.CHATREACTION_MATH_MEDIUM_MIN_REWARD.getInteger(120),
                ConfigEntry.CHATREACTION_MATH_MEDIUM_MAX_REWARD.getInteger(149));
        final RewardRange hard = new RewardRange(
                ConfigEntry.CHATREACTION_MATH_HARD_MIN_REWARD.getInteger(150),
                ConfigEntry.CHATREACTION_MATH_HARD_MAX_REWARD.getInteger(180));

        if (!easy.isValid() || !medium.isValid() || !hard.isValid()
                || easy.maximum() >= medium.minimum() || medium.maximum() >= hard.minimum())
        {
            FLog.warn("Invalid chat reaction math rewards. Using default difficulty reward ranges.");
            mathRewardRanges.put(MathDifficulty.EASY, new RewardRange(90, 119));
            mathRewardRanges.put(MathDifficulty.MEDIUM, new RewardRange(120, 149));
            mathRewardRanges.put(MathDifficulty.HARD, new RewardRange(150, 180));
            return;
        }

        mathRewardRanges.put(MathDifficulty.EASY, easy);
        mathRewardRanges.put(MathDifficulty.MEDIUM, medium);
        mathRewardRanges.put(MathDifficulty.HARD, hard);
    }

    private void loadModeRewardRanges()
    {
        final RewardRange typing = new RewardRange(minimumReward, maximumReward);
        modeRewardRanges.put(ChatReactionType.TYPING, typing);
        modeRewardRanges.put(ChatReactionType.UNSCRAMBLE, loadModeRewardRange(
                ConfigEntry.CHATREACTION_UNSCRAMBLE_MIN_REWARD,
                ConfigEntry.CHATREACTION_UNSCRAMBLE_MAX_REWARD,
                typing, "unscramble"));
        modeRewardRanges.put(ChatReactionType.ODD_ONE_OUT, loadModeRewardRange(
                ConfigEntry.CHATREACTION_ODD_ONE_OUT_MIN_REWARD,
                ConfigEntry.CHATREACTION_ODD_ONE_OUT_MAX_REWARD,
                typing, "odd one out"));
        modeRewardRanges.put(ChatReactionType.MISSING_LETTERS, loadModeRewardRange(
                ConfigEntry.CHATREACTION_MISSING_LETTERS_MIN_REWARD,
                ConfigEntry.CHATREACTION_MISSING_LETTERS_MAX_REWARD,
                typing, "missing letters"));
    }

    private RewardRange loadModeRewardRange(ConfigEntry minimumEntry, ConfigEntry maximumEntry,
            RewardRange fallback, String label)
    {
        final RewardRange range = new RewardRange(
                minimumEntry.getInteger(fallback.minimum()),
                maximumEntry.getInteger(fallback.maximum()));
        if (range.isValid())
            return range;

        FLog.warn("Invalid chat reaction {} reward range. Using the typing reward range.", label);
        return fallback;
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
            case "unscramble" -> ChatReactionType.UNSCRAMBLE;
            case "odd_one_out" -> ChatReactionType.ODD_ONE_OUT;
            case "missing_letters" -> ChatReactionType.MISSING_LETTERS;
            case "alternating" ->
            {
                final ChatReactionType[] types = ChatReactionType.values();
                yield types[(lastReactionType.ordinal() + 1) % types.length];
            }
            default ->
            {
                final ChatReactionType[] types = ChatReactionType.values();
                yield types[RANDOM.nextInt(types.length)];
            }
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

    private static <T> T randomElement(List<T> values)
    {
        return values.get(RANDOM.nextInt(values.size()));
    }

    private static List<ChallengeQuestion> loadChallengeQuestions(ConfigEntry entry,
            String label, boolean includeChallengeAnswer)
    {
        final List<String> entries = entry.getStringList();
        final List<ChallengeQuestion> questions = entries.stream()
                .map(value -> parseChallengeQuestion(value, includeChallengeAnswer))
                .flatMap(Optional::stream)
                .toList();
        if (questions.size() == entries.size())
            return questions;

        FLog.warn("Ignoring invalid chat reaction {} entries.", label);
        if (!questions.isEmpty())
            return questions;

        FLog.warn("No valid chat reaction {} entries found.", label);
        return List.of();
    }

    private static Optional<ChallengeQuestion> parseChallengeQuestion(String value,
            boolean includeChallengeAnswer)
    {
        final String[] parts = value.split("\\|");
        final String challenge = parts[0].trim();
        if (challenge.isEmpty() || parts.length == 1 && !includeChallengeAnswer)
            return Optional.empty();

        final String answer = includeChallengeAnswer
                ? challenge.toLowerCase(Locale.ROOT)
                : parts[1].trim().toLowerCase(Locale.ROOT);
        final Set<String> answers = new HashSet<>();
        answers.add(answer);
        IntStream.range(includeChallengeAnswer ? 1 : 2, parts.length)
                .mapToObj(index -> parts[index].trim().toLowerCase(Locale.ROOT))
                .filter(alias -> !alias.isEmpty())
                .forEach(answers::add);
        if (answers.isEmpty())
            return Optional.empty();

        return Optional.of(new ChallengeQuestion(challenge, answer, Set.copyOf(answers)));
    }

    private static String scramble(String word)
    {
        final List<Character> characters = word.chars()
                .mapToObj(character -> (char) character)
                .collect(Collectors.toCollection(ArrayList::new));
        do
        {
            Collections.shuffle(characters, RANDOM);
        }
        while (characters.stream()
                .map(String::valueOf)
                .collect(Collectors.joining())
                .equals(word));
        return characters.stream()
                .map(String::valueOf)
                .collect(Collectors.joining());
    }

    private PlayerSettings getPlayerSettings(Player player)
    {
        return playerSettings.computeIfAbsent(player.getUniqueId(), ignored -> new PlayerSettings());
    }

    private record ActiveReaction(ChatReactionType type, String answer, Set<String> answers,
            MathDifficulty difficulty)
    {
    }

    private record MathQuestion(String expression, int answer, MathDifficulty difficulty)
    {
    }

    private record ChallengeQuestion(String challenge, String answer, Set<String> answers)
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
