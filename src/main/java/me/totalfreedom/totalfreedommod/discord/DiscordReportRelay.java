package me.totalfreedom.totalfreedommod.discord;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;

import org.bukkit.entity.Player;

import discord4j.common.util.Snowflake;
import discord4j.core.GatewayDiscordClient;
import discord4j.core.event.domain.message.MessageDeleteEvent;
import discord4j.core.event.domain.message.MessageBulkDeleteEvent;
import discord4j.core.event.domain.message.ReactionAddEvent;
import discord4j.core.object.Embed;
import discord4j.core.object.emoji.Emoji;
import discord4j.core.object.entity.Message;
import discord4j.core.object.entity.channel.GuildMessageChannel;
import discord4j.core.retriever.EntityRetrievalStrategy;
import discord4j.core.spec.EmbedCreateSpec;
import discord4j.core.spec.MessageCreateSpec;
import discord4j.core.spec.MessageEditSpec;
import discord4j.discordjson.json.MessageReferenceData;
import discord4j.discordjson.possible.Possible;
import discord4j.rest.util.AllowedMentions;
import discord4j.rest.util.Color;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import me.totalfreedom.totalfreedommod.cmd.MessageUtils;
import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.util.FLog;

import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

public final class DiscordReportRelay
{
    private static final Emoji CHECKMARK =
            Emoji.unicode("✅");

    private static final String REPORT_TITLE = "Player Report";
    private static final String TARGET = "Reported Player";
    private static final String PENDING = "Status: Pending";
    private static final String HANDLED = "Status: Handled";

    private final FreedomPlugin plugin;
    private final DiscordBridge bridge;

    private final DiscordReportIndex index = new DiscordReportIndex();

    // Prevent simultaneous reactions from handling the same report
    private static final Set<Snowflake> processing =
            ConcurrentHashMap.newKeySet();

    public DiscordReportRelay(FreedomPlugin plugin, DiscordBridge bridge)
    {
        this.plugin = plugin;
        this.bridge = bridge;
    }

    public static List<String> openTargets(DiscordBridge bridge)
    {
        return bridge.getReportRelay()
                .map(relay -> relay.index.names())
                .orElseGet(List::of);
    }

    public Mono<Void> bind(final GatewayDiscordClient gateway)
    {
        return Mono.defer(() ->
        {
            final Optional<Snowflake> channel = bridge.currentReportsChannel();
            if (channel.isEmpty())
                return reactions(gateway);

            final Snowflake channelId = channel.get();

            final Mono<Void> load = listOpen(bridge, null)
                    .retryWhen(Retry.backoff(2, Duration.ofSeconds(2)))
                    .doOnNext(reports -> reports.forEach(report -> index.add(report.messageId(), report.target())))
                    .onErrorComplete()
                    .doFinally(_ -> index.finishLoad())
                    .then();

            return Mono.when(
                    reactions(gateway),
                    gateway.on(MessageDeleteEvent.class)
                            .filter(event -> channelId.equals(event.getChannelId()))
                            .doOnNext(event -> index.remove(event.getMessageId())).then(),
                    gateway.on(MessageBulkDeleteEvent.class)
                            .filter(event -> channelId.equals(event.getChannelId()))
                            .doOnNext(event -> event.getMessageIds().forEach(index::remove)).then(),
                    load);
        });
    }

    private Mono<Void> reactions(final GatewayDiscordClient gateway)
    {
        return gateway.on(ReactionAddEvent.class)
                .flatMap(event -> handleReaction(gateway, event)
                        .onErrorResume(thrown ->
                        {
                            FLog.warn("[Discord] Failed to handle report reaction: {}", DiscordConnection.describeFailure(thrown));
                            return Mono.empty();
                        }))
                .then();
    }

    public void sendReport(final String reporter, final String reportedPlayer, final String reason)
    {
        sendReport(reporter, reportedPlayer, reason, "Unavailable");
    }

    public void sendReport(final String reporter, final String reportedPlayer, final String reason,
                           final String location)
    {
        bridge.getSession().ifPresent(session ->
                session.reportsChannel().ifPresent(channelId ->
                {
                    final Instant openedAt = Instant.now();
                    final EmbedCreateSpec embed =
                            EmbedCreateSpec.builder()
                                    .title(REPORT_TITLE)
                                    .color(Color.of(0xF0B232))
                                    .addField("Reporter",
                                            reporter, true)
                                    .addField(TARGET,
                                            reportedPlayer, true)
                                    .addField("Opened On", "<t:" + openedAt.getEpochSecond() + ":D>", true)
                                    .addField("Reason",
                                            limitReason(reason), false)
                                    .addField("Location", location, false)
                                    .footer(PENDING, null)
                                    .timestamp(openedAt)
                                    .build();

                    session.gateway()
                            .getChannelById(channelId)
                            .ofType(GuildMessageChannel.class)
                            .filter(channel -> channel.getGuildId()
                                    .equals(session.guildId()))
                            .flatMap(channel -> channel.createMessage(
                                    MessageCreateSpec.builder()
                                            .addEmbed(embed)
                                            .allowedMentions(
                                                    AllowedMentions.suppressAll())
                                            .build()))
                            .doOnNext(message -> index.add(message.getId(), reportedPlayer))
                            .flatMap(message ->
                                    message.addReaction(CHECKMARK))
                            .subscribe(
                                    ignored -> {},
                                    thrown -> FLog.warn(
                                            "[Discord] Failed to relay report: {}",
                                            DiscordConnection.describeFailure(thrown)));
                }));
    }

    private Mono<Void> handleReaction(final GatewayDiscordClient gateway, final ReactionAddEvent event)
    {
        if (!CHECKMARK.equals(event.getEmoji())
                || gateway.getSelfId().equals(event.getUserId())
                || bridge.currentReportsChannel().filter(event.getChannelId()::equals).isEmpty()
                || event.getMember().filter(member -> !member.isBot()).isEmpty())
            return Mono.empty();

        final Snowflake user = event.getUserId();
        final String username = event.getMember().orElseThrow().getUsername();
        return claim(gateway, event.getChannelId(), event.getMessageId(), null,
                new Handler("<@" + user.asString() + ">", username + " (Discord)",
                        AllowedMentions.builder().allowUser(user).build())).then();
    }

    private record Handler(String discordLabel, String staffLabel, AllowedMentions mentions)
    {
        private static Handler minecraft(String name)
        {
            final String label = name + " (Minecraft)";
            return new Handler(label, label, AllowedMentions.suppressAll());
        }
    }

    public record OpenReport(Snowflake channelId, Snowflake messageId, String target, String reporter, String reason, Instant openedAt, String location)
    {
        private static final DateTimeFormatter DATE = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneId.systemDefault());

        public String openedDate()
        {
            return DATE.format(openedAt);
        }

        private static OpenReport from(Message message)
        {
            final Embed embed = message.getEmbeds().getFirst();
            return new OpenReport(message.getChannelId(), message.getId(), field(embed, TARGET),
                    field(embed, "Reporter"), field(embed, "Reason"),
                    embed.getTimestamp().orElseGet(message::getTimestamp), field(embed, "Location"));
        }

        private static String field(Embed embed, String name)
        {
            return embed.getFields().stream()
                    .filter(field -> name.equals(field.getName()))
                    .map(Embed.Field::getValue)
                    .findFirst().orElse("Unknown");
        }
    }

    public static Mono<List<OpenReport>> listOpen(DiscordBridge bridge, String target)
    {
        return Mono.defer(() ->
        {
            final DiscordSession session = bridge.getSession().orElseThrow();
            final Snowflake channelId = session.reportsChannel().orElseThrow();
            final GatewayDiscordClient gateway = session.gateway();
            return gateway.withRetrievalStrategy(EntityRetrievalStrategy.REST)
                    .getChannelById(channelId)
                    .ofType(GuildMessageChannel.class)
                    .filter(channel -> channel.getGuildId().equals(session.guildId()))
                    .switchIfEmpty(Mono.error(new IllegalStateException("Reports channel unavailable")))
                    .flatMapMany(channel -> channel.getMessagesBefore(Snowflake.of(Instant.now().plusSeconds(1))))
                    .take(500)
                    .filter(message -> isPendingReport(gateway, message, target))
                    .map(OpenReport::from)
                    .collectList();
        }).doOnError(thrown -> FLog.warn("[Discord] Failed to list reports: {}",
                DiscordConnection.describeFailure(thrown)));
    }

    public static Mono<Boolean> handleListed(DiscordBridge bridge, OpenReport report, String staffName)
    {
        return Mono.defer(() ->
        {
            final DiscordSession session = bridge.getSession().orElse(null);
            final DiscordReportRelay relay = bridge.getReportRelay().orElse(null);
            if (session == null || relay == null || session.reportsChannel().filter(report.channelId()::equals).isEmpty())
                return Mono.just(false);

            return relay.claim(session.gateway(), report.channelId(), report.messageId(), report.target(),
                    Handler.minecraft(staffName));
        }).onErrorResume(thrown ->
        {
            FLog.warn("[Discord] Failed to handle report: {}", DiscordConnection.describeFailure(thrown));
            return Mono.just(false);
        });
    }

    public static Mono<Boolean> handleLatest(DiscordBridge bridge, String target, String staffName)
    {
        return Mono.defer(() ->
        {
            final DiscordSession session = bridge.getSession().orElse(null);
            final DiscordReportRelay relay = bridge.getReportRelay().orElse(null);
            if (session == null || relay == null || session.reportsChannel().isEmpty())
                return Mono.just(false);

            final Snowflake channelId = session.reportsChannel().orElseThrow();
            final GatewayDiscordClient gateway = session.gateway();
            return gateway.withRetrievalStrategy(EntityRetrievalStrategy.REST)
                    .getChannelById(channelId)
                    .ofType(GuildMessageChannel.class)
                    .filter(channel -> channel.getGuildId().equals(session.guildId()))
                    .flatMap(channel -> channel.getMessagesBefore(Snowflake.of(Instant.now().plusSeconds(1)))
                            .take(500)
                            .filter(message -> isPendingReport(gateway, message, target))
                            .next()
                            .flatMap(message -> relay.claim(gateway, channelId, message.getId(), target,
                                    Handler.minecraft(staffName))))
                    .defaultIfEmpty(false);
        }).onErrorResume(thrown ->
        {
            FLog.warn("[Discord] Failed to handle report: {}", DiscordConnection.describeFailure(thrown));
            return Mono.just(false);
        });
    }

    private Mono<Boolean> claim(GatewayDiscordClient gateway, Snowflake channelId, Snowflake messageId, String target, Handler handler)
    {
        return Mono.defer(() ->
        {
            if (!processing.add(messageId))
                return Mono.just(false);

            return Mono.defer(() -> gateway.withRetrievalStrategy(EntityRetrievalStrategy.REST)
                            .getMessageById(channelId, messageId))
                    .filter(message -> isPendingReport(gateway, message, target))
                    .flatMap(message -> completeReport(message, handler))
                    .defaultIfEmpty(false)
                    .doFinally(signal -> processing.remove(messageId));
        });
    }

    private static boolean isPendingReport(final GatewayDiscordClient gateway, final Message message, String target)
    {
        if (message.getAuthor().filter(author -> author.getId().equals(gateway.getSelfId())).isEmpty() || message.getEmbeds().size() != 1)
            return false;

        final Embed embed = message.getEmbeds().getFirst();

        return embed.getTitle()
                .filter(REPORT_TITLE::equals)
                .isPresent()
                && embed.getFooter()
                .map(Embed.Footer::getText)
                .filter(PENDING::equals)
                .isPresent() && (target == null || embed.getFields().stream().anyMatch(field ->
                TARGET.equals(field.getName()) && target.equalsIgnoreCase(field.getValue())));
    }

    private static void copyClosedFields(Embed original, EmbedCreateSpec.Builder updated, Instant closedAt)
    {
        final String date = "<t:" + closedAt.getEpochSecond() + ":D>";
        boolean replaced = false;
        for (final Embed.Field field : original.getFields())
        {
            final String name = field.getName();
            if ("Opened".equalsIgnoreCase(name) || "Opened On".equalsIgnoreCase(name)
                    || "Closed On".equalsIgnoreCase(name))
            {
                if (!replaced)
                    updated.addField("Closed On", date, field.isInline());
                replaced = true;
            }
            else
                updated.addField(name, field.getValue(), field.isInline());
        }

        if (!replaced)
            updated.addField("Closed On", date, true);
    }

    private Mono<Boolean> completeReport(Message message, Handler handler)
    {
        final Embed original = message.getEmbeds().getFirst();

        final Instant closedAt = Instant.now();
        final EmbedCreateSpec.Builder updated =
                EmbedCreateSpec.builder()
                        .title(REPORT_TITLE)
                        .color(Color.of(0x57F287))
                        .footer(HANDLED, null)
                        .timestamp(closedAt);

        copyClosedFields(original, updated, closedAt);
        updated.addField("Handled By", handler.discordLabel(), false);
        final OpenReport report = OpenReport.from(message);

        return message.edit(MessageEditSpec.builder().addEmbed(updated.build()).build())
                .doOnNext(edited -> index.remove(edited.getId()))
                .flatMap(edited -> Mono.when(
                                broadcastHandled(report, handler),
                                replyHandled(edited, handler))
                        .thenReturn(true));
    }

    private Mono<Void> broadcastHandled(OpenReport report, Handler handler)
    {
        return Mono.<Void>fromRunnable(() ->
        {
            for (final Player staff : plugin.players().getOnlineStaff())
            {
                MessageUtils.send(staff,
                        "<gold><red><handler></red> handled <red><reporter></red>'s report against "
                                + "<red><target></red> (opened <red><opened></red>).</gold>",
                        Placeholder.unparsed("handler", handler.staffLabel()),
                        Placeholder.unparsed("reporter", report.reporter()),
                        Placeholder.unparsed("target", report.target()),
                        Placeholder.unparsed("opened", report.openedDate()));
            }
        }).subscribeOn(bridge.mainThread()).onErrorResume(thrown ->
        {
            FLog.warn("[Discord] Report handled but staff broadcast failed: {}",
                    DiscordConnection.describeFailure(thrown));
            return Mono.empty();
        });
    }

    private Mono<Void> replyHandled(Message edited, Handler handler)
    {
        return Mono.defer(() -> edited.getChannel()
                        .flatMap(channel -> channel.createMessage(MessageCreateSpec.builder()
                                .content("✅ Report handled by " + handler.discordLabel())
                                .messageReference(Possible.of(MessageReferenceData.builder()
                                        .messageId(edited.getId().asLong())
                                        .channelId(edited.getChannelId().asLong())
                                        .build()))
                                .allowedMentions(handler.mentions())
                                .build())))
                .then()
                .onErrorResume(thrown ->
                {
                    FLog.warn("[Discord] Report handled but reply failed: {}",
                            DiscordConnection.describeFailure(thrown));
                    return Mono.empty();
                });
    }

    private static String limitReason(final String reason)
    {
        if (reason == null || reason.isBlank())
            return "No reason provided.";

        if (reason.length() > 1024)
            return reason.substring(0, 1021) + "...";

        return reason;
    }
}