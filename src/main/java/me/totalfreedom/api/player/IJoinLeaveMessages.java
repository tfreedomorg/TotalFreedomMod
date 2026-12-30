package me.totalfreedom.api.player;

import java.util.Collection;

import org.bukkit.entity.Player;

import net.kyori.adventure.text.Component;

/**
 * Sends a player's join and quit messages on demand, for plugins that announce players at times
 * other than a real join or quit event, such as vanish.
 */
public interface IJoinLeaveMessages
{
    /**
     * Sends {@code subject}'s join message to {@code viewers}, followed by their login message if
     * they are staff or hold an announced title. Every line starts with {@code tag}; pass
     * {@link Component#empty()} for none. With {@code logToConsole}, the console gets the same
     * lines, so a caller sending one notice to several groups should only ask for it once.
     */
    void announceJoin(Player subject, Collection<? extends Player> viewers, Component tag, boolean logToConsole);

    /**
     * Sends {@code subject}'s quit message to {@code viewers}, starting with {@code tag}, and to
     * the console as well with {@code logToConsole}.
     */
    void announceQuit(Player subject, Collection<? extends Player> viewers, Component tag, boolean logToConsole);

    /**
     * Posts {@code subject}'s join message to Discord, plus their login message like a real join.
     */
    void relayJoinToDiscord(Player subject);

    /**
     * Posts {@code subject}'s quit message to Discord.
     */
    void relayQuitToDiscord(Player subject);
}
