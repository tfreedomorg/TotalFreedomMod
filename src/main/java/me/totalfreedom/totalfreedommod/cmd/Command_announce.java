package me.totalfreedom.totalfreedommod.cmd;

import me.totalfreedom.totalfreedommod.Announcer;

import java.util.List;

import org.bukkit.command.CommandSender;

import me.totalfreedom.api.cmd.FCommand;
import me.totalfreedom.api.cmd.annotation.*;

@Command(name = "announce", description = "Make an announcement", usage = "/announce <message>")
@Permission(permission = "tfm.admin.announce")
public class Command_announce extends FCommand 
{
    @Completer(value = "", position = 0)
    public List<String> completeContent(CommandSender sender, String partial)
    {
        return NameCandidates.onlineTyped(server(), partial);
    }

    @Callback
    public void broadcast(CommandSender sender, @Greedy String content)
    {
        plugin().services().require(Announcer.class).announce(content);
    }
}