package me.totalfreedom.totalfreedommod.discord;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import discord4j.common.util.Snowflake;

public final class DiscordReportIndex
{
    private final Map<Snowflake, String> pending = new HashMap<>();
    private final Set<Snowflake> removedDuringLoad = new HashSet<>();
    private boolean loading = true;

    synchronized void add(Snowflake id, String name)
    {
        if (!removedDuringLoad.contains(id) && name != null && !name.isBlank())
            pending.put(id, name);
    }

    synchronized void remove(Snowflake id)
    {
        pending.remove(id);

        if (loading)
            removedDuringLoad.add(id);
    }

    synchronized void finishLoad()
    {
        loading = false;
        removedDuringLoad.clear();
    }

    synchronized List<String> names()
    {
        final Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(pending.values());
        return List.copyOf(names);
    }
}