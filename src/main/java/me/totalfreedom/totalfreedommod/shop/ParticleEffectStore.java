package me.totalfreedom.totalfreedommod.shop;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import me.totalfreedom.totalfreedommod.util.JsonUtil;

final class ParticleEffectStore
{
    private static final Type STATES_TYPE = new TypeToken<Map<String, State>>() {}.getType();

    private final Path file;
    private final Map<String, State> states = new TreeMap<>();

    ParticleEffectStore(Path file)
    {
        this.file = file;
    }

    synchronized void load() throws IOException
    {
        if (!Files.exists(file))
        {
            states.clear();
            return;
        }

        final Map<String, State> loaded;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
        {
            loaded = JsonUtil.GSON.fromJson(reader, STATES_TYPE);
        }
        catch (JsonParseException ex)
        {
            throw new IOException("Could not parse particle-effects.json.", ex);
        }

        if (loaded == null)
            throw new IOException("Particle effect data is empty or invalid.");

        states.clear();
        for (Map.Entry<String, State> entry : loaded.entrySet())
        {
            if (entry.getKey() == null || entry.getValue() == null)
                throw new IOException("Particle effect data contains an invalid player.");
            if (entry.getKey().isBlank())
                throw new IOException("Particle effect data contains an invalid username.");
            states.put(normalize(entry.getKey()), entry.getValue());
        }
    }

    synchronized String selected(String username)
    {
        return states.getOrDefault(normalize(username), State.EMPTY).selected();
    }

    synchronized boolean hidden(String username)
    {
        return states.getOrDefault(normalize(username), State.EMPTY).hidden();
    }

    synchronized void setSelected(String username, String effectId) throws IOException
    {
        final String key = normalize(username);
        final State current = states.getOrDefault(key, State.EMPTY);
        final State updated = new State(effectId, current.hidden());
        states.put(key, updated);
        try
        {
            save();
        }
        catch (IOException ex)
        {
            states.put(key, current);
            throw ex;
        }
    }

    synchronized void setHidden(String username, boolean hidden) throws IOException
    {
        final String key = normalize(username);
        final State current = states.getOrDefault(key, State.EMPTY);
        final State updated = new State(current.selected(), hidden);
        states.put(key, updated);
        try
        {
            save();
        }
        catch (IOException ex)
        {
            states.put(key, current);
            throw ex;
        }
    }

    private void save() throws IOException
    {
        final Path directory = file.getParent();
        Files.createDirectories(directory);
        final Path temporary = Files.createTempFile(directory, "particle-effects-", ".tmp");
        try
        {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8))
            {
                JsonUtil.GSON.toJson(states, STATES_TYPE, writer);
            }
            try
            {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            catch (AtomicMoveNotSupportedException ex)
            {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        finally
        {
            Files.deleteIfExists(temporary);
        }
    }

    private record State(String selected, boolean hidden)
    {
        private static final State EMPTY = new State(null, false);
    }

    private static String normalize(String username)
    {
        return username.toLowerCase(Locale.ROOT);
    }
}
