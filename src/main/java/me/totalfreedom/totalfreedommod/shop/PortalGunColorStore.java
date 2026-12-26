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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;

import me.totalfreedom.totalfreedommod.shop.items.PortalGunColorTheme;
import me.totalfreedom.totalfreedommod.util.JsonUtil;

final class PortalGunColorStore
{
    private static final Type SELECTED_COLORS_TYPE = new TypeToken<Map<String, String>>() {}.getType();

    private final Path file;
    private final Map<String, String> selectedColors = new TreeMap<>();

    PortalGunColorStore(Path file)
    {
        this.file = file;
    }

    synchronized void load() throws IOException
    {
        if (!Files.exists(file))
        {
            selectedColors.clear();
            return;
        }

        final Map<String, String> loaded;
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
        {
            loaded = JsonUtil.GSON.fromJson(reader, SELECTED_COLORS_TYPE);
        }
        catch (JsonParseException ex)
        {
            throw new IOException("Could not parse portal-gun-colors.json.", ex);
        }

        if (loaded == null)
            throw new IOException("Portal Gun color data is empty or invalid.");

        final Map<String, String> normalized = new TreeMap<>();
        for (Map.Entry<String, String> entry : loaded.entrySet())
        {
            final String username = entry.getKey();
            final String themeId = entry.getValue();
            final PortalGunColorTheme theme = themeId == null
                    ? null
                    : PortalGunColorTheme.find(themeId).orElse(null);
            if (username == null || username.isBlank() || theme == null || !theme.isPurchasable())
                throw new IOException("Portal Gun color data contains an invalid player or color.");

            normalized.put(normalize(username), theme.id());
        }

        selectedColors.clear();
        selectedColors.putAll(normalized);
    }

    synchronized Optional<PortalGunColorTheme> getSelected(String username)
    {
        return Optional.ofNullable(selectedColors.get(normalize(username)))
                .flatMap(PortalGunColorTheme::find);
    }

    synchronized void setSelected(String username, PortalGunColorTheme theme) throws IOException
    {
        final String key = normalize(username);
        final String previous = theme.isPurchasable()
                ? selectedColors.put(key, theme.id())
                : selectedColors.remove(key);
        if (theme.isPurchasable() ? theme.id().equals(previous) : previous == null)
            return;

        try
        {
            save();
        }
        catch (IOException ex)
        {
            if (previous == null)
                selectedColors.remove(key);
            else
                selectedColors.put(key, previous);
            throw ex;
        }
    }

    private void save() throws IOException
    {
        final Path directory = file.getParent();
        Files.createDirectories(directory);

        final Path temporary = Files.createTempFile(directory, "portal-gun-colors-", ".tmp");
        try
        {
            try (Writer writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8))
            {
                JsonUtil.GSON.toJson(selectedColors, SELECTED_COLORS_TYPE, writer);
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
