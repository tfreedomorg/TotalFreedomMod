package me.totalfreedom.api.cmd;

/**
 * Lets plugins that depend on TFM register their own commands.
 */
public interface ICommandLoader
{
    /**
     * Discovers and registers every {@code Command_*} class in {@code anchor}'s package, using
     * {@code anchor}'s own classloader. Classes must follow the {@code Command_<identifier>}
     * naming convention to be picked up.
     *
     * @param anchor A command class from the package to scan.
     * @return The number of commands registered.
     */
    int load(Class<? extends FCommand> anchor);
}
