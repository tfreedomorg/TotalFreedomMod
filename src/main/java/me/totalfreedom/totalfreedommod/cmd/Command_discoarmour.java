package me.totalfreedom.totalfreedommod.cmd;

import org.bukkit.entity.Player;

import me.totalfreedom.api.cmd.annotation.Callback;
import me.totalfreedom.api.cmd.annotation.Command;

@Command(name = "discoarmour", description = "Apply your Disco Armour.", usage = "/discoarmour")
public class Command_discoarmour extends ShopAbilityCommand
{
    @Callback
    public void discoArmour(Player player)
    {
        if (requireOwnedItem(player, "discoarmour").isEmpty())
            return;

        if (!plugin().shop().applyDiscoArmour(player))
            msg(player, "<red>Remove all armour before applying Disco Armour.");
    }
}
