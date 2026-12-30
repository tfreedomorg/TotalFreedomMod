package me.totalfreedom.totalfreedommod.eco;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.stream.Stream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import me.totalfreedom.totalfreedommod.util.JsonUtil;

final class EcoJsonStore
{
    private final Path playerDirectory;
    private final Path bankDirectory;
    private final Path serverBankFile;
    private final Path loanDirectory;

    EcoJsonStore(Path directory)
    {
        this.playerDirectory = directory.resolve("players");
        this.bankDirectory = directory.resolve("banks");
        this.serverBankFile = directory.resolve("bank.json");
        this.loanDirectory = directory.resolve("loans");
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

    synchronized void savePlayer(EcoPlayerData data) throws IOException
    {
        write(playerFile(data.username()), data, EcoPlayerData.class);
    }

    synchronized void deletePlayer(String username) throws IOException
    {
        Files.deleteIfExists(playerFile(username));
    }

    synchronized boolean hasBank(String id)
    {
        return Files.exists(bankFile(id));
    }

    /**
     * @return Every bank saved here, the server bank included.
     */
    synchronized List<EcoBankData> loadBanks() throws IOException
    {
        final List<EcoBankData> banks = new ArrayList<>();
        loadBank(EcoManager.SERVER_BANK_ID).ifPresent(banks::add);

        if (!Files.isDirectory(bankDirectory))
            return banks;

        try (Stream<Path> files = Files.list(bankDirectory))
        {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".json")).toList())
            {
                final String fileName = file.getFileName().toString();
                loadBank(fileName.substring(0, fileName.length() - ".json".length())).ifPresent(banks::add);
            }
        }

        return banks;
    }

    synchronized Optional<EcoBankData> loadBank(String id) throws IOException
    {
        final Path file = bankFile(id);
        if (!Files.exists(file))
            return Optional.empty();

        final JsonObject json;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
        {
            json = JsonUtil.GSON.fromJson(reader, JsonObject.class);
        }
        catch (JsonParseException ex)
        {
            throw new IOException("Could not parse economy bank data for " + id + ".", ex);
        }

        if (json == null)
            throw new IOException("Economy bank data for " + id + " is invalid.");

        final long reserve = json.has("reserve")
                ? json.get("reserve").getAsLong()
                : optionalLong(json, "checkingBalance") + optionalLong(json, "savingsBalance");

        return Optional.of(new EcoBankData(id,
                json.has("name") ? json.get("name").getAsString() : "",
                reserve,
                (int) optionalLong(json, "apyBasisPoints"),
                optionalLong(json, "mintWindowStart"),
                optionalLong(json, "mintedInWindow"),
                (int) optionalLong(json, "previousApyBasisPoints"),
                optionalLong(json, "apyChangedAt")));
    }

    synchronized void saveBank(EcoBankData data) throws IOException
    {
        write(bankFile(data.id()), data, EcoBankData.class);
    }

    synchronized void deleteBank(String id) throws IOException
    {
        Files.deleteIfExists(bankFile(id));
    }

    synchronized boolean hasLoan(String id)
    {
        return Files.exists(loanFile(id));
    }

    /**
     * @return Every loan saved here.
     */
    synchronized List<LoanData> loadLoans() throws IOException
    {
        final List<LoanData> loans = new ArrayList<>();

        if (!Files.isDirectory(loanDirectory))
            return loans;

        try (Stream<Path> files = Files.list(loanDirectory))
        {
            for (Path file : files.filter(path -> path.getFileName().toString().endsWith(".json")).toList())
            {
                try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
                {
                    final LoanData data = JsonUtil.GSON.fromJson(reader, LoanData.class);
                    if (data == null || data.id() == null)
                        throw new IOException("Economy loan data in " + file.getFileName() + " is invalid.");

                    loans.add(data);
                }
                catch (JsonParseException ex)
                {
                    throw new IOException("Could not parse economy loan data in " + file.getFileName() + ".", ex);
                }
            }
        }

        return loans;
    }

    synchronized void saveLoan(LoanData data) throws IOException
    {
        write(loanFile(data.id()), data, LoanData.class);
    }

    synchronized void deleteLoan(String id) throws IOException
    {
        Files.deleteIfExists(loanFile(id));
    }

    private Path loanFile(String id)
    {
        return loanDirectory.resolve(id + ".json");
    }

    private Path bankFile(String id)
    {
        return id.equals(EcoManager.SERVER_BANK_ID) ? serverBankFile : bankDirectory.resolve(id + ".json");
    }

    private static long optionalLong(JsonObject json, String field)
    {
        return json.has(field) ? json.get(field).getAsLong() : 0L;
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
