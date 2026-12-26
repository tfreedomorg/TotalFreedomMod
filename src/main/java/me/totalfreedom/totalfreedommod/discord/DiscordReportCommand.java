package me.totalfreedom.totalfreedommod.discord;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import discord4j.common.util.Snowflake;
import discord4j.core.GatewayDiscordClient;
import discord4j.core.event.domain.interaction.ButtonInteractionEvent;
import discord4j.core.event.domain.interaction.ChatInputAutoCompleteEvent;
import discord4j.core.event.domain.interaction.ChatInputInteractionEvent;
import discord4j.core.event.domain.interaction.DeferrableInteractionEvent;
import discord4j.core.object.command.ApplicationCommandInteractionOption;
import discord4j.core.object.command.ApplicationCommandInteractionOptionValue;
import discord4j.core.object.component.ActionRow;
import discord4j.core.object.component.Button;
import discord4j.core.spec.EmbedCreateSpec;
import discord4j.core.spec.InteractionReplyEditSpec;
import discord4j.discordjson.json.ApplicationCommandOptionChoiceData;
import discord4j.rest.util.Color;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.discord.DiscordReportRelay.OpenReport;
import me.totalfreedom.totalfreedommod.player.PlayerData;
import me.totalfreedom.totalfreedommod.util.FLog;

import reactor.core.publisher.Mono;

public final class DiscordReportCommand
{
    private static final int PAGE_SIZE = 5;
    private static final String PREFIX = "tfm:reports:";
    private static final Pattern PLAYER = Pattern.compile("[a-zA-Z0-9_]{1,16}");

    private final FreedomPlugin plugin;
    private final DiscordBridge bridge;

    public DiscordReportCommand(FreedomPlugin plugin, DiscordBridge bridge)
    {
        this.plugin = plugin;
        this.bridge = bridge;
    }

    Mono<Void> bind(GatewayDiscordClient gateway)
    {
        return Mono.when(
                gateway.on(ChatInputAutoCompleteEvent.class)
                        .filter(event -> "report".equals(event.getCommandName()))
                        .flatMap(event -> Mono.defer(() -> suggest(event))
                                .onErrorResume(this::logFailure)).then(),
                gateway.on(ButtonInteractionEvent.class)
                        .filter(event -> event.getCustomId().startsWith(PREFIX))
                        .flatMap(event -> Mono.defer(() -> navigate(event))
                                .onErrorResume(this::logFailure)).then());
    }

    private Mono<Void> logFailure(Throwable thrown)
    {
        FLog.warn("[Discord] Report interaction failed: {}", DiscordConnection.describeFailure(thrown));
        return Mono.empty();
    }

    private Mono<Boolean> allowed(Optional<Snowflake> guild, String userId)
    {
        if (guild.isEmpty() || bridge.getSession().filter(s -> guild.get().equals(s.guildId())).isEmpty())
            return Mono.just(false);

        return Mono.fromCallable(() -> plugin.players().getStaffByDiscordId(userId)
                        .filter(PlayerData::isActiveStaff).isPresent())
                .subscribeOn(bridge.mainThread());
    }

    private Mono<Void> suggest(ChatInputAutoCompleteEvent event)
    {
        final String partial = event.getFocusedOption().getValue()
                .map(ApplicationCommandInteractionOptionValue::asString).orElse("");
        return allowed(event.getInteraction().getGuildId(), event.getInteraction().getUser().getId().asString())
                .flatMap(access ->
                {
                    if (!access)
                        return event.respondWithSuggestions(List.of());

                    final List<ApplicationCommandOptionChoiceData> choices = DiscordReportRelay.openTargets(bridge)
                            .stream()
                            .filter(name -> PLAYER.matcher(name).matches())
                            .filter(name -> name.regionMatches(true, 0, partial, 0, partial.length()))
                            .limit(25)
                            .<ApplicationCommandOptionChoiceData>map(name -> ApplicationCommandOptionChoiceData.builder().name(name).value(name).build())
                            .toList();
                    return event.respondWithSuggestions(choices);
                });
    }

    Mono<Void> handle(ChatInputInteractionEvent event)
    {
        return authorized(event).flatMap(access ->
        {
            if (!access)
                return event.reply("Only linked, active admins can run /report list.").withEphemeral(true);

            final ApplicationCommandInteractionOption list = event.getOption("list").orElseThrow();

            final String target = list.getOption("player").flatMap(ApplicationCommandInteractionOption::getValue)
                    .map(ApplicationCommandInteractionOptionValue::asString).orElse("").trim();

            final long page = list.getOption("page").flatMap(ApplicationCommandInteractionOption::getValue)
                    .map(ApplicationCommandInteractionOptionValue::asLong).orElse(1L);

            if (!target.isEmpty() && !PLAYER.matcher(target).matches())
                return event.reply("Enter a Minecraft player name.").withEphemeral(true);

            if (page < 1)
                return event.reply("Page numbers start at 1.").withEphemeral(true);

            return event.deferReply().then(Mono.defer(() -> show(event, target, page))
                    .onErrorResume(thrown -> failed(event, thrown)));
        });
    }

    private Mono<Boolean> authorized(DeferrableInteractionEvent event)
    {
        return allowed(event.getInteraction().getGuildId(), event.getInteraction().getUser().getId().asString());
    }

    private Mono<Void> navigate(ButtonInteractionEvent event)
    {
        return authorized(event).flatMap(access ->
        {
            if (!access)
                return event.reply("Only linked, active admins can change report pages.").withEphemeral(true);

            final String[] args = event.getCustomId().substring(PREFIX.length()).split(":", -1);
            if (args.length != 2 || !args[0].matches("[1-9][0-9]{0,2}")
                    || (!args[1].isEmpty() && !PLAYER.matcher(args[1]).matches()))
                return event.reply("Run /report list again to refresh these buttons.").withEphemeral(true);

            return event.deferEdit().then(Mono.defer(() -> show(event, args[1], Long.parseLong(args[0])))
                    .onErrorResume(thrown -> failed(event, thrown)));
        });
    }

    private Mono<Void> failed(DeferrableInteractionEvent event, Throwable thrown)
    {
        FLog.warn("[Discord] /report list failed: {}", DiscordConnection.describeFailure(thrown));
        return notice(event, "Could not load reports. Please try again.");
    }

    private Mono<Void> notice(DeferrableInteractionEvent event, String text)
    {
        return event.editReply(InteractionReplyEditSpec.builder()
                .addEmbed(EmbedCreateSpec.builder()
                        .description(text)
                        .color(Color.of(0xF0B232))
                        .build())
                .addAllComponents(List.of())
                .build()).then();
    }

    private Mono<Void> show(DeferrableInteractionEvent event, String target, long page)
    {
        final String guild = event.getInteraction().getGuildId().orElseThrow().asString();
        if (bridge.currentReportsChannel().isEmpty())
            return notice(event, "The reports channel is unavailable.");

        return DiscordReportRelay.listOpen(bridge, target.isEmpty() ? null : target)
                .flatMap(reports ->
                {
                    if (reports.isEmpty())
                        return notice(event, "No matching open reports in the latest 500 channel messages.");

                    final int pages = 1 + (reports.size() - 1) / PAGE_SIZE;
                    if (page > pages)
                        return notice(event, "Choose a page from 1 to " + pages + ". Run /report list again.");

                    return event.editReply(render(reports, guild,
                            target, (int) page, pages)).then();
                });
    }

    private static InteractionReplyEditSpec render(List<OpenReport> reports, String guild, String target, int page, int pages)
    {
        final int start = (page - 1) * PAGE_SIZE;
        final int end = Math.min(start + PAGE_SIZE, reports.size());
        final EmbedCreateSpec.Builder embed = EmbedCreateSpec.builder()
                .title("Open reports" + (target.isEmpty() ? "" : " for " + target) + " (" + reports.size() + ")")
                .color(Color.of(0xF0B232))
                .footer("Page " + page + "/" + pages + " • Latest 500 channel messages", null);

        for (int i = start; i < end; i++)
        {
            final OpenReport report = reports.get(i);
            final String link = "https://discord.com/channels/" + guild + "/"
                    + report.channelId().asString() + "/" + report.messageId().asString();
            embed.addField((i + 1) + ". " + report.target() + " • Reported by " + report.reporter(),
                    "**Reason** " + literal(report.reason(), 540)
                            + "\n**Location** " + literal(report.location(), 180)
                            + "\n**Opened** <t:" + report.openedAt().getEpochSecond() + ":D>"
                            + " • [View original report](" + link + ")", false);
        }

        final ActionRow controls = ActionRow.of(
                Button.secondary(PREFIX + (page - 1) + ":" + target, "Previous").disabled(page == 1),
                Button.secondary(PREFIX + (page + 1) + ":" + target, "Next").disabled(page == pages));

        return InteractionReplyEditSpec.builder()
                .addEmbed(embed.build())
                .addAllComponents(pages == 1 ? List.of() : List.of(controls))
                .build();
    }

    private static String literal(String input, int limit)
    {
        String text = input.replace('`', 'ˋ').replace('\n', ' ').replace('\r', ' ');
        if (text.length() > limit)
        {
            final int cut = Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
            text = text.substring(0, cut) + "…";
        }
        return "`" + text + "`";
    }
}