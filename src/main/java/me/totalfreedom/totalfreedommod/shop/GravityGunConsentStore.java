package me.totalfreedom.totalfreedommod.shop;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import me.totalfreedom.totalfreedommod.util.JsonUtil;

final class GravityGunConsentStore
{
    private static final Type OPTED_IN_TYPE = new TypeToken<Set<String>>() {}.getType();

    private final Path file;
    private final Set<String> optedInPlayers = new HashSet<>();

    GravityGunConsentStore(Path file)
    {
        this.file = file;
    }

    synchronized void load() throws IOException
    {
        if (!Files.exists(file))
        {
            optedInPlayers.clear();
            return;
        }

        final Set<String> loaded;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
        {
            loaded = JsonUtil.GSON.fromJson(reader, OPTED_IN_TYPE);
        }
        catch (JsonParseException ex)
        {
            throw new IOException("Could not parse gravity-gun-consent.json.", ex);
        }

        if (loaded == null || loaded.stream().anyMatch(username -> username == null || username.isBlank()))
            throw new IOException("Gravity Gun consent data is empty or invalid.");

        final Set<String> normalized = loaded.stream()
                .map(GravityGunConsentStore::normalize)
                .collect(Collectors.toSet());
        optedInPlayers.clear();
        optedInPlayers.addAll(normalized);
    }

    synchronized boolean isOptedIn(String username)
    {
        return optedInPlayers.contains(normalize(username));
    }

    synchronized boolean setOptedIn(String username, boolean optedIn) throws IOException
    {
        final String key = normalize(username);
        final boolean wasOptedIn = optedInPlayers.contains(key);
        if (wasOptedIn == optedIn)
            return false;

        if (optedIn)
            optedInPlayers.add(key);
        else
            optedInPlayers.remove(key);

        try
        {
            save();
            return true;
        }
        catch (IOException ex)
        {
            if (wasOptedIn)
                optedInPlayers.add(key);
            else
                optedInPlayers.remove(key);
            throw ex;
        }
    }

    private void save() throws IOException
    {
        final Path directory = file.getParent();
        Files.createDirectories(directory);

        final Path temporary = Files.createTempFile(directory, "gravity-gun-consent-", ".tmp");
        try
        {
            final Set<String> serialized = optedInPlayers.stream()
                    .collect(Collectors.toCollection(TreeSet::new));
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8))
            {
                JsonUtil.GSON.toJson(serialized, OPTED_IN_TYPE, writer);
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

    private static String normalize(String username)
    {
        return username.toLowerCase(Locale.ROOT);
    }
}
