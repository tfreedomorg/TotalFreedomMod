package me.totalfreedom.totalfreedommod.cmd;

import java.util.UUID;

import org.bukkit.command.CommandSender;

import net.kyori.adventure.text.minimessage.tag.resolver.Formatter;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;

import me.totalfreedom.api.cmd.SourceType;
import me.totalfreedom.api.cmd.annotation.*;
import me.totalfreedom.totalfreedommod.config.ConfigEntry;
import me.totalfreedom.totalfreedommod.ssh.SshDaemon;
import me.totalfreedom.totalfreedommod.ssh.SshIdentity;
import me.totalfreedom.totalfreedommod.ssh.SshQrServer;
import me.totalfreedom.totalfreedommod.ssh.TotpUtil;

@Permission(source = SourceType.ONLY_CONSOLE, permission = "tfm.ssh.totp")
@Command(
        name = "sshtotp",
        description = "Generate a TOTP secret for an SSH identity and serve a one-time QR setup page.",
        usage = "/sshtotp <identity>"
)
public class Command_sshtotp extends TFCommand
{
    /** 
     * It's important to note that identity is the username identity of the player as their file name is set. 
     */
    @Callback
    public void sshtotp(CommandSender sender, String identity)
    {
        if (plugin().services().require(SshDaemon.class) == null || plugin().services().require(SshDaemon.class).getIdentityStore() == null)
        {
            msg(sender, "<gray>SSH daemon is not running.");
            return;
        }

        final SshIdentity sshIdentity = plugin().services().require(SshDaemon.class).getIdentityStore().get(identity);
        if (sshIdentity == null)
        {
            msg(sender, "<gray>No SSH identity found for: <identity>", Placeholder.unparsed("identity", identity));
            return;
        }

        final String secret = TotpUtil.generateSecret();
        final String uri = TotpUtil.buildUri("TotalFreedomMod", identity, secret);
        final String token = UUID.randomUUID().toString().replace("-", "");

        plugin().services().require(SshDaemon.class).getIdentityStore().setTotpSecret(identity, secret);

        msg(
            sender,
            """
                TOTP secret generated for identity: <identity>
                Secret (keep private): <secret>
                Setup URI: <uri>
                QR page (5 min, one-time): http://<address>:<port>+/qr?t=<token>
            """,
            Placeholder.unparsed("identity", identity),
            Placeholder.unparsed("secret", secret),
            Placeholder.unparsed("uri", uri),
            Placeholder.unparsed("address", ConfigEntry.SERVER_ADDRESS.getString()),
            Formatter.number("port", ConfigEntry.SSH_QR_PORT.getInteger()),
            Placeholder.unparsed("token", token)
        );

        SshQrServer.enqueue(uri, identity, token);
    }
}
