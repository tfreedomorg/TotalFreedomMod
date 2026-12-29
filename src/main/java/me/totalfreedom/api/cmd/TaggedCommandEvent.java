package me.totalfreedom.api.cmd;

import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import net.kyori.adventure.text.Component;

/**
 * A command a plugin sends for a player, such as a powertool's. Every listener for typed commands
 * hears it too, and {@code /cmdspy} puts {@link #tag()} in front of it, or hides it if it isn't spied.
 */
public class TaggedCommandEvent extends PlayerCommandPreprocessEvent
{
    private final Component tag;
    private final boolean spied;

    public TaggedCommandEvent(Player player, String message, Component tag, boolean spied)
    {
        super(player, message);
        this.tag = tag;
        this.spied = spied;
    }

    public Component tag()
    {
        return tag;
    }

    public boolean isSpied()
    {
        return spied;
    }
}
