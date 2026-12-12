package id.zombieapocalypse;

import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Mengatur mode (manual/auto), level wabah 1-10, dan hitungan hari.
 * Perubahan lewat command disimpan ke config.yml sehingga bertahan setelah restart.
 */
public final class InfectionManager {

    public enum Mode { MANUAL, AUTO }

    public enum DayLevelMode { HALF, FULL, NONE }

    public static final int MAX_LEVEL = 10;
    public static final long DAY_TICKS = 24000L;

    private final ZombieApocalypse plugin;

    private Mode mode = Mode.MANUAL;
    private int manualLevel = 3;
    private int autoStartLevel = 1;
    private int daysPerLevel = 4;
    private int autoMaxLevel = 10;
    private long autoStartDay = 0L;
    private DayLevelMode dayMode = DayLevelMode.HALF;

    /** Titik (level -> peluang 0..1) pembatalan mob hostile lain. */
    private final TreeMap<Integer, Double> cancelPoints = new TreeMap<>();

    public InfectionManager(ZombieApocalypse plugin) {
        this.plugin = plugin;
    }

    public void load() {
        FileConfiguration c = plugin.getConfig();

        String modeText = c.getString("mode", "manual").toUpperCase(Locale.ROOT);
        mode = modeText.equals("AUTO") ? Mode.AUTO : Mode.MANUAL;

        manualLevel = clampLevel(c.getInt("manual-level", 3));
        autoStartLevel = clampLevel(c.getInt("auto.start-level", 1));
        daysPerLevel = Math.max(1, c.getInt("auto.days-per-level", 4));
        autoMaxLevel = clampLevel(c.getInt("auto.max-level", 10));
        autoStartDay = c.getLong("auto.start-day", 0L);

        String dm = c.getString("day-level-mode", "half").toUpperCase(Locale.ROOT);
        try {
            dayMode = DayLevelMode.valueOf(dm);
        } catch (IllegalArgumentException ex) {
            plugin.getLogger().warning("day-level-mode '" + dm + "' tidak dikenal (half/full/none); memakai 'half'.");
            dayMode = DayLevelMode.HALF;
        }

        // Titik pembatalan mob hostile lain (persen -> 0..1)
        cancelPoints.clear();
        ConfigurationSection sec = c.getConfigurationSection("cancel-other-hostiles");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                try {
                    int level = Integer.parseInt(key.trim());
                    double percent = Math.max(0.0, Math.min(100.0, sec.getDouble(key)));
                    cancelPoints.put(level, percent / 100.0);
                } catch (NumberFormatException ex) {
                    plugin.getLogger().warning("Kunci cancel-other-hostiles '" + key + "' bukan angka level; diabaikan.");
                }
            }
        }
        if (cancelPoints.isEmpty()) {
            cancelPoints.put(1, 0.50);
            cancelPoints.put(3, 0.70);
            cancelPoints.put(5, 0.85);
            cancelPoints.put(10, 1.00);
        }
    }

    // ---------- Waktu ----------

    /** Malam = tick dunia 13000..22999 (saat mob hostile biasa muncul). */
    public boolean isNight(World world) {
        long t = world.getTime();
        return t >= 13000L && t < 23000L;
    }

    /** Hari dunia, mulai dari 0 (fullTime / 24000). */
    public long getDay(World world) {
        return world.getFullTime() / DAY_TICKS;
    }

    // ---------- Level ----------

    /** Level "dasar" (level malam) sebuah dunia, 1..10. */
    public int getBaseLevel(World world) {
        if (mode == Mode.MANUAL) {
            return manualLevel;
        }
        long elapsedDays = Math.max(0L, getDay(world) - autoStartDay);
        long level = autoStartLevel + elapsedDays / daysPerLevel;
        return (int) Math.max(1L, Math.min(autoMaxLevel, level));
    }

    /** Level yang berlaku SEKARANG (malam = dasar, siang mengikuti day-level-mode). 0 = tanpa efek. */
    public int getEffectiveLevel(World world) {
        return getEffectiveLevel(world, isNight(world));
    }

    public int getEffectiveLevel(World world, boolean night) {
        int base = getBaseLevel(world);
        if (night) return base;
        return switch (dayMode) {
            case FULL -> base;
            case HALF -> Math.max(1, (base + 1) / 2); // dibulatkan ke atas, minimal 1
            case NONE -> 0;
        };
    }

    /** Peluang (0..1) membatalkan spawn natural mob hostile lain pada level tertentu. */
    public double getCancelChance(int level) {
        if (level <= 0) return 0.0;
        Map.Entry<Integer, Double> low = cancelPoints.floorEntry(level);
        Map.Entry<Integer, Double> high = cancelPoints.ceilingEntry(level);
        if (low == null) return high.getValue();   // di bawah titik terendah
        if (high == null) return low.getValue();   // di atas titik tertinggi
        if (low.getKey().equals(high.getKey())) return low.getValue();
        double ratio = (double) (level - low.getKey()) / (double) (high.getKey() - low.getKey());
        return low.getValue() + (high.getValue() - low.getValue()) * ratio;
    }

    // ---------- Pengaturan lewat command ----------

    public Mode getMode() { return mode; }
    public DayLevelMode getDayMode() { return dayMode; }
    public int getManualLevel() { return manualLevel; }
    public int getAutoStartLevel() { return autoStartLevel; }
    public int getDaysPerLevel() { return daysPerLevel; }
    public int getAutoMaxLevel() { return autoMaxLevel; }

    /** manual: level tetap; auto: level awal (hitungan hari dimulai ulang dari sekarang). */
    public void setLevel(int level) {
        level = clampLevel(level);
        FileConfiguration c = plugin.getConfig();
        if (mode == Mode.MANUAL) {
            manualLevel = level;
            c.set("manual-level", level);
        } else {
            autoStartLevel = level;
            c.set("auto.start-level", level);
            resetAutoStartDay();
        }
        plugin.saveConfig();
    }

    public void setMode(Mode newMode) {
        mode = newMode;
        plugin.getConfig().set("mode", newMode.name().toLowerCase(Locale.ROOT));
        if (newMode == Mode.AUTO) {
            resetAutoStartDay();
        }
        plugin.saveConfig();
    }

    /** Hitungan hari mode auto dimulai dari hari dunia acuan (dunia aktif pertama) saat ini. */
    private void resetAutoStartDay() {
        List<World> worlds = plugin.activeWorlds();
        if (worlds.isEmpty()) return;
        autoStartDay = getDay(worlds.get(0));
        plugin.getConfig().set("auto.start-day", autoStartDay);
    }

    private static int clampLevel(int level) {
        return Math.max(1, Math.min(MAX_LEVEL, level));
    }
}
