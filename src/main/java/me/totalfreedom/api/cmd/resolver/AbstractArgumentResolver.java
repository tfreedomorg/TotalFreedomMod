package me.totalfreedom.api.cmd.resolver;

import java.util.List;

import org.bukkit.command.CommandSender;

public interface AbstractArgumentResolver<T>
{
    String name();

    T resolve(String arg, String strategy);

    /**
     * What commands call. Override it when the result depends on who ran the command, such as on
     * which players they can see.
     */
    default T resolve(String arg, String strategy, CommandSender sender)
    {
        return resolve(arg, strategy);
    }

    /**
     * This is the fallback used when the parameter has no {@code @Completer} and its type has no
     * registered candidate list. Implement it on resolvers reached by
     * {@code @Resolve("<name>")}, since those have no parameter type to key a registration off.
     *
     * @return candidates, or an empty list when the argument has no enumerable value set
     */
    default List<String> suggestions()
    {
        return List.of();
    }
}
