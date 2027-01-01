package me.totalfreedom.totalfreedommod.shop;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import me.totalfreedom.totalfreedommod.FreedomPlugin;
import me.totalfreedom.totalfreedommod.FreedomService;
import me.totalfreedom.totalfreedommod.util.FLog;

public final class ParticleEffectService extends FreedomService
{
    private static final int UPDATE_TICKS = 3;
    private static final double VISIBILITY_SQUARED = 48.0 * 48.0;
    private static final double MIN_MOVE_SQUARED = 0.15 * 0.15;

    private final ParticleEffectStore store;
    private final Map<String, Location> lastLocations = new HashMap<>();
    private final Map<String, Boolean> moving = new HashMap<>();
    private Optional<BukkitTask> updateTask = Optional.empty();
    private long frame;

    public ParticleEffectService(FreedomPlugin plugin)
    {
        super(plugin);
        store = new ParticleEffectStore(new File(plugin.getDataFolder(), "particle-effects.json").toPath());
    }

    @Override
    public void onStart()
    {
        try
        {
            store.load();
        }
        catch (IOException ex)
        {
            FLog.error("Could not load particle effect data", ex);
        }
        updateTask = Optional.of(server.getScheduler().runTaskTimer(plugin, this::update,
                UPDATE_TICKS, UPDATE_TICKS));
    }

    @Override
    public void onStop()
    {
        updateTask.ifPresent(BukkitTask::cancel);
        updateTask = Optional.empty();
        lastLocations.clear();
        moving.clear();
    }

    public Optional<ParticleEffect> selected(String username)
    {
        return ParticleEffect.fromId(store.selected(username));
    }

    public boolean hidden(String username)
    {
        return store.hidden(username);
    }

    public boolean toggleHidden(Player player) throws IOException
    {
        final boolean hidden = !store.hidden(player.getName());
        store.setHidden(player.getName(), hidden);
        return hidden;
    }

    public void setHidden(Player player, boolean hidden) throws IOException
    {
        store.setHidden(player.getName(), hidden);
    }

    public void select(Player player, ParticleEffect effect) throws IOException
    {
        store.setSelected(player.getName(), effect.id());
    }

    public void clear(Player player) throws IOException
    {
        store.setSelected(player.getName(), null);
    }

    public boolean hasPurchased(Player player, ParticleEffect effect)
    {
        return plugin.services().require(ShopManager.class)
                .hasPurchasedParticleEffect(player.getName(), effect.purchaseId());
    }

    public ShopManager.PurchaseResult buy(Player player, ParticleEffect effect) throws IOException
    {
        return plugin.services().require(ShopManager.class)
                .purchaseParticleEffect(player, effect.purchaseId(), effect.price());
    }

    private void update()
    {
        frame++;
        for (Player player : server.getOnlinePlayers())
        {
            final Optional<ParticleEffect> selected = selected(player.getName());
            if (selected.isEmpty())
            {
                lastLocations.remove(player.getName().toLowerCase(Locale.ROOT));
                moving.remove(player.getName().toLowerCase(Locale.ROOT));
                continue;
            }

            final Location current = player.getLocation();
            final String username = player.getName().toLowerCase(Locale.ROOT);
            final Location previous = lastLocations.put(username, current.clone());
            final boolean moved = previous != null
                    && previous.getWorld().equals(current.getWorld())
                    && previous.distanceSquared(current) >= MIN_MOVE_SQUARED;
            moving.put(username, moved);

            for (Player viewer : server.getOnlinePlayers())
            {
                final World currentWorld = current.getWorld();
                final World viewerWorld = viewer.getWorld();
                if (hidden(viewer.getName())
                        || currentWorld == null
                        || viewerWorld == null
                        || Bukkit.getWorld(currentWorld.getUID()) == null
                        || Bukkit.getWorld(viewerWorld.getUID()) == null
                        || !currentWorld.equals(viewerWorld)
                        || current.distanceSquared(viewer.getLocation()) > VISIBILITY_SQUARED
                        || Math.abs(current.getChunk().getX() - viewer.getLocation().getChunk().getX()) > 3
                        || Math.abs(current.getChunk().getZ() - viewer.getLocation().getChunk().getZ()) > 3)
                    continue;

                render(viewer, player, selected.get(), previous);
            }
        }
    }

    private void render(Player viewer, Player player, ParticleEffect effect, Location previous)
    {
        final Location current = player.getLocation();
        switch (effect.shape())
        {
            case TRAIL ->
            {
                if (!moving.getOrDefault(player.getName().toLowerCase(Locale.ROOT), false)
                        || previous == null)
                    return;
                trail(viewer, previous, effect);
            }
            case AURA -> aura(viewer, current, effect);
            case HALO -> halo(viewer, current, effect);
            case SHOOTING_STAR -> shootingStar(viewer, current);
            case SLOW_BUBBLES -> slowBubbles(viewer, current);
        }
    }

    private void trail(Player viewer, Location location, ParticleEffect effect)
    {
        final Location point = location.clone().add(0, effect.height(), 0);
        final Object data = dustData(effect, frame);
        viewer.spawnParticle(effect.particle(), point,
                effect.count(), effect.spread(), effect.spread() * 0.5,
                effect.spread(), effect.speed(), data);
    }

    private void aura(Player viewer, Location location, ParticleEffect effect)
    {
        for (int point = 0; point < effect.points(); point++)
        {
            final double angle = frame * 0.35 + point * Math.TAU / effect.points();
            final double vertical = ((frame * 0.06 + point / (double) effect.points()) % 1) * 2;
            final Location particleLocation = location.clone().add(
                    Math.cos(angle) * effect.radius(),
                    effect.height() + vertical,
                    Math.sin(angle) * effect.radius());
            viewer.spawnParticle(effect.particle(), particleLocation,
                    effect.count(), 0, 0, 0, effect.speed(), dustData(effect, frame));
        }
    }

    private void halo(Player viewer, Location location, ParticleEffect effect)
    {
        final double phase = frame * 0.12;
        for (int point = 0; point < effect.points(); point++)
        {
            final double angle = phase + point * Math.TAU / effect.points();
            final Location particleLocation = location.clone().add(
                    Math.cos(angle) * effect.radius(),
                    effect.height(),
                    Math.sin(angle) * effect.radius());
            viewer.spawnParticle(effect.particle(), particleLocation,
                    effect.count(), 0, 0, 0, effect.speed(), dustData(effect, frame));
        }
    }

    private void shootingStar(Player viewer, Location location)
    {
        final double phase = frame * 0.10;
        final double radius = 1.0;
        final double height = 1.1 + Math.sin(frame * 0.05) * 0.25;
        for (int trail = 4; trail >= 1; trail--)
        {
            final double angle = phase - trail * 0.12;
            final Location point = location.clone().add(
                    Math.cos(angle) * radius,
                    height - trail * 0.035,
                    Math.sin(angle) * radius);
            viewer.spawnParticle(Particle.END_ROD, point, 1, 0, 0, 0, 0);
        }
        final Location star = location.clone().add(
                Math.cos(phase) * radius,
                height,
                Math.sin(phase) * radius);
        viewer.spawnParticle(Particle.END_ROD, star, 2, 0.03, 0.03, 0.03, 0.01);
    }

    private void slowBubbles(Player viewer, Location location)
    {
        if (frame % 8 != 0)
            return;
        final ThreadLocalRandom random = ThreadLocalRandom.current();
        final int count = random.nextInt(1, 3);
        for (int i = 0; i < count; i++)
        {
            final double angle = random.nextDouble(Math.TAU);
            final double radius = 0.3 + random.nextDouble() * 0.9;
            final Location bubble = location.clone().add(
                    Math.cos(angle) * radius,
                    random.nextDouble(-0.2, 1.8),
                    Math.sin(angle) * radius);
            viewer.spawnParticle(Particle.BUBBLE, bubble, 1, 0, 0, 0, 0);
        }
    }

    private static Object dustData(ParticleEffect effect, long frame)
    {
        if (effect.particle() != Particle.DUST)
            return null;
        final Color color = effect.colors()[Math.floorMod(frame, effect.colors().length)];
        return new Particle.DustOptions(color, effect.size());
    }

    public enum Shape
    {
        TRAIL,
        AURA,
        HALO,
        SHOOTING_STAR,
        SLOW_BUBBLES
    }

    public enum ParticleEffect
    {
        HEARTS("hearts", "Hearts", Material.POPPY, Particle.HEART, Shape.TRAIL, 1, 0.2, 0, 0.4,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 0),
        FLAMES("flames", "Flames", Material.BLAZE_POWDER, Particle.FLAME, Shape.TRAIL, 3, 0.1, 0.01, 0.15,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 1),
        NOTES("notes", "Music Notes", Material.NOTE_BLOCK, Particle.NOTE, Shape.TRAIL, 1, 0.3, 0, 0.5,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 2),
        STAR_DUST("star_dust", "Star Dust", Material.END_ROD, Particle.END_ROD, Shape.TRAIL, 2, 0.1, 0.01, 0.15,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 3),
        SOUL_FIRE("soul_fire", "Soul Fire", Material.SOUL_LANTERN, Particle.SOUL_FIRE_FLAME, Shape.TRAIL,
                2, 0.1, 0.01, 0.15,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 4),
        CHERRY_BLOSSOM("cherry_blossom", "Cherry Blossom", Material.CHERRY_SAPLING,
                Particle.CHERRY_LEAVES, Shape.TRAIL,
                3, 0.3, 0, 0.8, 0.7, 2, new Color[]{Color.WHITE}, 1.0f, 5),
        TOTEM("totem", "Totem", Material.TOTEM_OF_UNDYING, Particle.TOTEM_OF_UNDYING, Shape.TRAIL,
                4, 0.2, 0.05, 0.15,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 6),
        SNOWFALL("snowfall", "Snowfall", Material.SNOWBALL, Particle.SNOWFLAKE, Shape.TRAIL,
                3, 0.25, 0.01, 0.15,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 7),
        ENCHANTED("enchanted", "Enchanted", Material.ENCHANTED_BOOK, Particle.ENCHANT, Shape.TRAIL,
                6, 0.3, 0.3, 0.8,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 8),
        SMOKE("smoke", "Smoke", Material.CAMPFIRE, Particle.SMOKE, Shape.TRAIL, 3, 0.1, 0.01, 0.15,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 9),
        RAINBOW("rainbow", "Rainbow", Material.AMETHYST_SHARD, Particle.DUST, Shape.TRAIL,
                2, 0.15, 0, 0.15,
                0.7, 2,
                new Color[]{
                        Color.fromRGB(255, 33, 33), Color.fromRGB(255, 134, 0),
                        Color.fromRGB(255, 217, 0), Color.fromRGB(113, 245, 33),
                        Color.fromRGB(0, 181, 255), Color.fromRGB(124, 98, 240),
                        Color.fromRGB(255, 121, 245)
                }, 1.2f, 10),
        FIRE_AURA("fire_aura", "Fire Aura", Material.FIRE_CHARGE, Particle.FLAME, Shape.AURA,
                1, 0, 0, 0.1,
                0.7, 2, new Color[]{Color.WHITE}, 1.0f, 11),
        MAGIC_AURA("magic_aura", "Magic Aura", Material.DRAGON_BREATH, Particle.WITCH, Shape.AURA,
                1, 0, 0, 0.1,
                0.7, 3, new Color[]{Color.WHITE}, 1.0f, 12),
        ANGEL_HALO("angel_halo", "Angel Halo", Material.GOLDEN_HELMET, Particle.DUST, Shape.HALO,
                1, 0, 0, 2.15,
                0.35, 6, new Color[]{Color.WHITE}, 0.8f, 13),
        SHOOTING_STAR("shooting_star", "Shooting Star", Material.NETHER_STAR, Particle.END_ROD,
                Shape.SHOOTING_STAR, 1, 0, 0, 0,
                1.0, 1, new Color[]{Color.WHITE}, 1.0f, 14),
        SLOW_BUBBLES("slow_bubbles", "Slow Bubbles", Material.HEART_OF_THE_SEA, Particle.BUBBLE,
                Shape.SLOW_BUBBLES, 1, 0, 0, 0,
                1.0, 1, new Color[]{Color.WHITE}, 1.0f, 15);

        private final String id;
        private final String displayName;
        private final Material icon;
        private final Particle particle;
        private final Shape shape;
        private final int count;
        private final double spread;
        private final double speed;
        private final double height;
        private final double radius;
        private final int points;
        private final Color[] colors;
        private final float size;
        private final int slot;

        ParticleEffect(String id, String displayName, Material icon, Particle particle, Shape shape, int count,
                double spread, double speed, double height, double radius, int points,
                Color[] colors, float size, int slot)
        {
            this.id = id;
            this.displayName = displayName;
            this.icon = icon;
            this.particle = particle;
            this.shape = shape;
            this.count = count;
            this.spread = spread;
            this.speed = speed;
            this.height = height;
            this.radius = radius;
            this.points = points;
            this.colors = colors;
            this.size = size;
            this.slot = slot;
        }

        public String id()
        {
            return id;
        }

        public String displayName()
        {
            return displayName;
        }

        public Material icon()
        {
            return icon;
        }

        public Particle particle()
        {
            return particle;
        }

        public Shape shape()
        {
            return shape;
        }

        public int count()
        {
            return count;
        }

        public double spread()
        {
            return spread;
        }

        public double speed()
        {
            return speed;
        }

        public double height()
        {
            return height;
        }

        public double radius()
        {
            return radius;
        }

        public int points()
        {
            return points;
        }

        public Color[] colors()
        {
            return colors;
        }

        public float size()
        {
            return size;
        }

        public int slot()
        {
            return slot;
        }

        public int price()
        {
            return switch (this)
            {
                case HEARTS -> 350;
                case FLAMES -> 500;
                case NOTES -> 450;
                case STAR_DUST -> 300;
                case SOUL_FIRE -> 550;
                case CHERRY_BLOSSOM -> 400;
                case TOTEM -> 600;
                case SNOWFALL -> 500;
                case ENCHANTED -> 600;
                case SMOKE -> 400;
                case RAINBOW -> 450;
                case FIRE_AURA -> 800;
                case MAGIC_AURA -> 900;
                case ANGEL_HALO -> 750;
                case SHOOTING_STAR -> 850;
                case SLOW_BUBBLES -> 800;
            };
        }

        public String purchaseId()
        {
            return "particle_" + id;
        }

        public static Optional<ParticleEffect> fromId(String id)
        {
            if (id == null)
                return Optional.empty();
            for (ParticleEffect effect : values())
                if (effect.id.equalsIgnoreCase(id))
                    return Optional.of(effect);
            return Optional.empty();
        }
    }
}
