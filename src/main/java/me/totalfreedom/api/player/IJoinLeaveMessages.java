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
     * {@link Component#empty()} for none.
     */
    void announceJoin(Player subject, Collection<? extends Player> viewers, Component tag);

    /**
     * Sends {@code subject}'s quit message to {@code viewers}, starting with {@code tag}.
     */
    void announceQuit(Player subject, Collection<? extends Player> viewers, Component tag);

    /**
     * Posts {@code subject}'s join message to Discord, plus their login message like a real join.
     */
    void relayJoinToDiscord(Player subject);

    /**
     * Posts {@code subject}'s quit message to Discord.
     */
    void relayQuitToDiscord(Player subject);
}
