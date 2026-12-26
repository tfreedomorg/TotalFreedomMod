package me.totalfreedom.totalfreedommod.shop;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.lang.reflect.Type;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import me.totalfreedom.totalfreedommod.util.JsonUtil;

final class ShopPurchaseStore
{
    private static final Type PURCHASES_TYPE =
            new TypeToken<Map<String, Set<String>>>() {}.getType();

    private final Path file;
    private final Map<String, Set<String>> purchases = new TreeMap<>();

    ShopPurchaseStore(Path file)
    {
        this.file = file;
    }

    synchronized void load() throws IOException
    {
        if (!Files.exists(file))
        {
            purchases.clear();
            return;
        }

        final Map<String, Set<String>> loaded;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
        {
            loaded = JsonUtil.GSON.fromJson(reader, PURCHASES_TYPE);
        }
        catch (JsonParseException ex)
        {
            throw new IOException("Could not parse shop-purchases.json.", ex);
        }

        if (loaded == null)
            throw new IOException("Shop purchase data is empty or invalid.");

        final Map<String, Set<String>> normalized = new TreeMap<>();
        for (Map.Entry<String, Set<String>> entry : loaded.entrySet())
        {
            final String username = entry.getKey();
            final Set<String> itemIds = entry.getValue();
            if (username == null || username.isBlank() || itemIds == null
                    || itemIds.stream().anyMatch(itemId -> itemId == null || itemId.isBlank()))
                throw new IOException("Shop purchase data contains an invalid player or item list.");

            normalized.computeIfAbsent(normalize(username), ignored -> new TreeSet<>()).addAll(itemIds);
        }

        purchases.clear();
        purchases.putAll(normalized);
    }

    synchronized boolean hasPurchased(String username, String itemId)
    {
        return purchases.getOrDefault(normalize(username), Set.of()).contains(normalize(itemId));
    }

    synchronized boolean addPurchase(String username, String itemId) throws IOException
    {
        final String key = normalize(username);
        final Set<String> itemIds = purchases.computeIfAbsent(key, ignored -> new TreeSet<>());
        final String normalizedItemId = normalize(itemId);
        if (!itemIds.add(normalizedItemId))
            return false;

        try
        {
            save();
            return true;
        }
        catch (IOException ex)
        {
            itemIds.remove(normalizedItemId);
            if (itemIds.isEmpty())
                purchases.remove(key);
            throw ex;
        }
    }

    private void save() throws IOException
    {
        final Path directory = file.getParent();
        Files.createDirectories(directory);

        final Path temporary = Files.createTempFile(directory, "shop-purchases-", ".tmp");
        try
        {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8))
            {
                JsonUtil.GSON.toJson(purchases, PURCHASES_TYPE, writer);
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
