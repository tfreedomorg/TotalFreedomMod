package me.totalfreedom.totalfreedommod.eco;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Optional;

import com.google.gson.JsonParseException;

import me.totalfreedom.totalfreedommod.util.JsonUtil;

final class EcoJsonStore
{
    private final Path playerDirectory;
    private final Path bankFile;

    EcoJsonStore(Path directory)
    {
        this.playerDirectory = directory.resolve("players");
        this.bankFile = directory.resolve("bank.json");
    }

    synchronized Optional<EcoPlayerData> loadPlayer(String username) throws IOException
    {
        final Path file = playerFile(username);
        if (!Files.exists(file))
            return Optional.empty();

        final EcoPlayerData data;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
        {
            data = JsonUtil.GSON.fromJson(reader, EcoPlayerData.class);
        }
        catch (JsonParseException ex)
        {
            throw new IOException("Could not parse economy data for " + username + ".", ex);
        }

        if (data == null || data.username() == null || data.username().isBlank()
                || !username.equalsIgnoreCase(data.username()))
            throw new IOException("Economy data for " + username + " is invalid.");

        return Optional.of(data);
    }

    synchronized boolean hasPlayer(String username)
    {
        return Files.exists(playerFile(username));
    }

    synchronized boolean hasBank()
    {
        return Files.exists(bankFile);
    }

    synchronized Optional<EcoBankData> loadBank() throws IOException
    {
        if (!Files.exists(bankFile))
            return Optional.empty();

        final EcoBankData data;
        try (Reader reader = Files.newBufferedReader(bankFile, StandardCharsets.UTF_8))
        {
            data = JsonUtil.GSON.fromJson(reader, EcoBankData.class);
        }
        catch (JsonParseException ex)
        {
            throw new IOException("Could not parse economy bank data.", ex);
        }

        if (data == null)
            throw new IOException("Economy bank data is invalid.");

        return Optional.of(data);
    }

    synchronized void savePlayer(EcoPlayerData data) throws IOException
    {
        write(playerFile(data.username()), data, EcoPlayerData.class);
    }

    synchronized void saveBank(EcoBankData data) throws IOException
    {
        write(bankFile, data, EcoBankData.class);
    }

    synchronized void deletePlayer(String username) throws IOException
    {
        Files.deleteIfExists(playerFile(username));
    }

    synchronized void deleteBank() throws IOException
    {
        Files.deleteIfExists(bankFile);
    }

    private Path playerFile(String username)
    {
        return playerDirectory.resolve(username.toLowerCase(Locale.ROOT) + ".json");
    }

    private static <T> void write(Path file, T data, Class<T> dataType) throws IOException
    {
        final Path directory = file.getParent();
        Files.createDirectories(directory);
        final Path temporary = Files.createTempFile(directory, "economy-", ".tmp");
        try
        {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8))
            {
                JsonUtil.GSON.toJson(data, dataType, writer);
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
}
