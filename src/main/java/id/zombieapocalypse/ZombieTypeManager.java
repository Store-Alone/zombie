package id.zombieapocalypse;

import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Definisi tipe zombie, undian tipe, penerapan atribut, dan penandaan lewat PersistentDataContainer (PDC).
 */
public final class ZombieTypeManager {

    /** Satu tipe zombie (data tetap dari config). */
    public record ZombieType(String id, String name, double chance, double speed, double health,
                             double damage, double knockback, double scale, boolean sunImmune) {
        ZombieType withChance(double newChance) {
            return new ZombieType(id, name, newChance, speed, health, damage, knockback, scale, sunImmune);
        }
    }

    private final ZombieApocalypse plugin;

    /** Kunci PDC: menyimpan id tipe. Ada = zombie milik plugin. */
    private final NamespacedKey typeKey;
    /** Kunci AttributeModifier kecepatan (supaya bisa diganti tanpa menumpuk). */
    private final NamespacedKey speedModifierKey;

    private final List<ZombieType> types = new ArrayList<>();
    private final Map<String, ZombieType> byId = new HashMap<>();
    private final Set<SpawnReason> typedReasons = EnumSet.noneOf(SpawnReason.class);

    private double followDay = 15.0;
    private double followNight = 40.0;
    private double globalMultiplier = 1.0;
    private boolean randomize = true;
    private double randomizePercent = 10.0;
    private double nightBonus = 0.2;
    private double bloodMoonBonus = 0.4;
    private double perLevelBonus = 0.05;
    private double maxMultiplier = 2.2;
    private boolean showNameTags = false;

    public ZombieTypeManager(ZombieApocalypse plugin) {
        this.plugin = plugin;
        this.typeKey = new NamespacedKey(plugin, "zombie_type");
        this.speedModifierKey = new NamespacedKey(plugin, "speed_multiplier");
    }

    // ------------------------------------------------------------------
    // Memuat config
    // ------------------------------------------------------------------
    public void load() {
        FileConfiguration c = plugin.getConfig();

        // follow-range bisa berupa angka tunggal (config lama) atau bagian day/night
        if (c.isConfigurationSection("follow-range")) {
            followDay = Math.max(1.0, c.getDouble("follow-range.day", 15.0));
            followNight = Math.max(1.0, c.getDouble("follow-range.night", 40.0));
        } else {
            double single = Math.max(1.0, c.getDouble("follow-range", 40.0));
            followDay = single;
            followNight = single;
        }
        showNameTags = c.getBoolean("show-name-tags", false);

        globalMultiplier = Math.max(0.1, c.getDouble("speed.global-multiplier", 1.0));
        randomize = c.getBoolean("speed.randomize", true);
        randomizePercent = Math.max(0.0, c.getDouble("speed.randomize-percent", 10.0));
        nightBonus = c.getDouble("speed.night-bonus", 0.2);
        bloodMoonBonus = c.getDouble("speed.blood-moon-bonus", 0.4);
        perLevelBonus = c.getDouble("speed.per-level-bonus", 0.05);
        maxMultiplier = Math.max(0.1, c.getDouble("speed.max-multiplier", 2.2));

        // Alasan spawn yang diberi tipe
        typedReasons.clear();
        for (String name : c.getStringList("type-spawn-reasons")) {
            try {
                typedReasons.add(SpawnReason.valueOf(name.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("SpawnReason '" + name + "' tidak dikenal; diabaikan.");
            }
        }
        if (typedReasons.isEmpty()) {
            typedReasons.add(SpawnReason.NATURAL);
        }

        // Baca empat tipe (nilai default = tabel spesifikasi)
        List<ZombieType> raw = new ArrayList<>();
        raw.add(read(c, "normal", "Normal", 5, 1.0, 20, 3, 0.0, 1.0, false));
        raw.add(read(c, "berlari", "Berlari", 40, 1.4, 20, 3, 0.0, 1.0, true));
        raw.add(read(c, "runner", "Runner", 40, 1.8, 16, 2, 0.0, 0.9, true));
        raw.add(read(c, "tank", "Tank", 15, 0.9, 80, 6, 0.8, 1.3, true));

        // Validasi: total peluang harus 100, jika tidak -> normalisasi + peringatan
        double sum = 0;
        for (ZombieType t : raw) sum += t.chance();
        types.clear();
        byId.clear();
        if (sum <= 0.0) {
            plugin.getLogger().warning("Total peluang tipe zombie 0; memakai peluang bawaan 5/40/40/15.");
            double[] fallback = {5, 40, 40, 15};
            for (int i = 0; i < raw.size(); i++) types.add(raw.get(i).withChance(fallback[i]));
        } else {
            if (Math.abs(sum - 100.0) > 0.05) {
                plugin.getLogger().warning("Total peluang tipe zombie = " + sum
                        + " (seharusnya 100). Dinormalisasi otomatis ke 100.");
            }
            for (ZombieType t : raw) types.add(t.withChance(t.chance() / sum * 100.0));
        }
        for (ZombieType t : types) byId.put(t.id(), t);
    }

    private ZombieType read(FileConfiguration c, String id, String defName, double chance, double speed,
                            double health, double damage, double knockback, double scale, boolean sun) {
        String p = "types." + id + ".";
        return new ZombieType(
                id,
                c.getString(p + "name", defName),
                Math.max(0.0, c.getDouble(p + "chance", chance)),
                Math.max(0.1, c.getDouble(p + "speed", speed)),
                Math.max(1.0, c.getDouble(p + "health", health)),
                Math.max(0.0, c.getDouble(p + "damage", damage)),
                Math.max(0.0, Math.min(1.0, c.getDouble(p + "knockback", knockback))),
                Math.max(0.1, c.getDouble(p + "scale", scale)),
                c.getBoolean(p + "sun-immune", sun));
    }

    // ------------------------------------------------------------------
    // Undian & pengenalan tipe
    // ------------------------------------------------------------------

    public List<ZombieType> all() {
        return Collections.unmodifiableList(types);
    }

    /** Undi satu tipe berdasarkan peluang (sudah dinormalisasi ke total 100). */
    public ZombieType roll() {
        double r = ThreadLocalRandom.current().nextDouble() * 100.0;
        double acc = 0.0;
        for (ZombieType t : types) {
            acc += t.chance();
            if (r < acc) return t;
        }
        return types.get(types.size() - 1);
    }

    /** True jika entitas ini zombie milik plugin (punya tanda di PDC). */
    public boolean isPluginZombie(Entity entity) {
        return entity.getPersistentDataContainer().has(typeKey, PersistentDataType.STRING);
    }

    /** Tipe zombie dari PDC, atau null jika bukan milik plugin / id tipe sudah dihapus dari config. */
    public ZombieType getType(Entity entity) {
        String id = entity.getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
        return id == null ? null : byId.get(id);
    }

    /** Apakah alasan spawn ini ikut diberi tipe zombie plugin. */
    public boolean shouldType(SpawnReason reason) {
        return typedReasons.contains(reason);
    }

    // ------------------------------------------------------------------
    // Kecepatan akhir
    // ------------------------------------------------------------------

    /** Hitung pengali kecepatan akhir sesuai urutan di config. */
    public double computeSpeedMultiplier(ZombieType type, int level, boolean night, boolean bloodMoon) {
        // 1. kecepatan dasar tipe (x pengali global dari /zombieapoc speed)
        double m = type.speed() * globalMultiplier;
        // 2. variasi acak +-X%
        if (randomize && randomizePercent > 0.0) {
            double variation = (ThreadLocalRandom.current().nextDouble() * 2.0 - 1.0) * (randomizePercent / 100.0);
            m *= 1.0 + variation;
        }
        // 3. bonus level wabah (tiap level di atas 1)
        m += perLevelBonus * Math.max(0, level - 1);
        // 4/5. bonus malam; Blood Moon menggantikan (tidak ditumpuk)
        if (bloodMoon) {
            m += bloodMoonBonus;
        } else if (night) {
            m += nightBonus;
        }
        // 6. batas maksimum
        return Math.max(0.1, Math.min(maxMultiplier, m));
    }

    // ------------------------------------------------------------------
    // Menerapkan tipe ke zombie
    // ------------------------------------------------------------------

    /**
     * Menandai zombie (PDC) dan menerapkan atribut sesuai tipe.
     * Boleh dipanggil dari CreatureSpawnEvent maupun dari consumer World#spawn (sebelum entitas ditambahkan).
     */
    public void apply(Zombie zombie, ZombieType type, int level, boolean night, boolean bloodMoon) {
        // Tandai permanen (tersimpan bersama chunk, tetap dikenali setelah reload)
        zombie.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, type.id());
        applyStats(zombie, type, level, night, bloodMoon, true);
    }

    /** Terapkan ulang stat tipe ke zombie yang SUDAH ada (HP tidak diisi ulang). Mengembalikan jumlah zombie. */
    public int refreshExisting(String onlyTypeId) {
        int count = 0;
        for (World world : plugin.activeWorlds()) {
            boolean night = plugin.infection().isNight(world);
            int level = plugin.infection().getEffectiveLevel(world, night);
            boolean bloodMoon = plugin.horde().isBloodMoon(world);
            for (Zombie zombie : world.getEntitiesByClass(Zombie.class)) {
                ZombieType type = getType(zombie);
                if (type == null) continue;
                if (onlyTypeId != null && !type.id().equals(onlyTypeId)) continue;
                applyStats(zombie, type, level, night, bloodMoon, false);
                count++;
            }
        }
        return count;
    }

    private void applyStats(Zombie zombie, ZombieType type, int level, boolean night, boolean bloodMoon,
                            boolean fullHeal) {
        // [RISIKO API] Nama atribut gaya baru (tanpa awalan GENERIC_). Jika compile gagal di baris
        // Attribute.XXX, cek nama konstanta di Javadoc Paper 26.3.

        // HP: atur batas maksimum lalu isi penuh (zombie baru) atau pertahankan sisa HP (zombie lama)
        AttributeInstance maxHealth = zombie.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth != null) {
            maxHealth.setBaseValue(type.health());
            double max = maxHealth.getValue();
            zombie.setHealth(fullHeal ? max : Math.max(0.1, Math.min(zombie.getHealth(), max)));
        }
        setBase(zombie, Attribute.ATTACK_DAMAGE, type.damage());
        setBase(zombie, Attribute.KNOCKBACK_RESISTANCE, type.knockback());
        setBase(zombie, Attribute.FOLLOW_RANGE, night ? followNight : followDay);
        // [RISIKO API] Attribute.SCALE ada sejak 1.20.5; jika null (tidak tersedia) dilewati otomatis.
        setBase(zombie, Attribute.SCALE, type.scale());

        // Kecepatan lewat AttributeModifier (bukan efek potion)
        double multiplier = computeSpeedMultiplier(type, level, night, bloodMoon);
        AttributeInstance speed = zombie.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed != null) {
            // Buang modifier lama milik plugin (jika zombie diberi tipe/stat ulang)
            for (AttributeModifier old : new ArrayList<>(speed.getModifiers())) {
                if (speedModifierKey.equals(old.getKey())) {
                    speed.removeModifier(old);
                }
            }
            // [RISIKO API] Konstruktor AttributeModifier(NamespacedKey, double, Operation) dan
            // Operation.MULTIPLY_SCALAR_1 (hasil = dasar x (1 + amount)). Jika berbeda di 26.3, sesuaikan.
            speed.addModifier(new AttributeModifier(
                    speedModifierKey, multiplier - 1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }

        // Nama di atas kepala (opsional, default mati)
        if (showNameTags) {
            zombie.customName(Component.text(type.name()));
            zombie.setCustomNameVisible(true);
        }
    }

    /** Ganti jarak pandang zombie sesuai siang/malam (dipanggil berkala oleh BehaviorManager). */
    public void updateFollowRange(Zombie zombie, boolean night) {
        AttributeInstance instance = zombie.getAttribute(Attribute.FOLLOW_RANGE);
        double target = night ? followNight : followDay;
        if (instance != null && instance.getBaseValue() != target) {
            instance.setBaseValue(target);
        }
    }

    // ------------------------------------------------------------------
    // Dipakai command
    // ------------------------------------------------------------------

    /** Cari tipe berdasarkan id atau nama (tanpa peduli huruf besar/kecil), atau null. */
    public ZombieType find(String text) {
        if (text == null) return null;
        String key = text.trim().toLowerCase(Locale.ROOT);
        for (ZombieType t : types) {
            if (t.id().equals(key) || t.name().toLowerCase(Locale.ROOT).equals(key)) return t;
        }
        return null;
    }

    public List<String> ids() {
        List<String> ids = new ArrayList<>();
        for (ZombieType t : types) ids.add(t.id());
        return ids;
    }

    /**
     * Atur peluang satu tipe ke persen tertentu; tipe lain diskalakan proporsional agar total tetap 100.
     * Hanya mengubah config (panggil plugin.saveAndApply() sesudahnya).
     */
    public void setChancePercent(String typeId, double percent) {
        percent = Math.max(0.0, Math.min(100.0, percent));
        double othersSum = 0.0;
        for (ZombieType t : types) {
            if (!t.id().equals(typeId)) othersSum += t.chance();
        }
        double remaining = 100.0 - percent;
        int others = types.size() - 1;
        for (ZombieType t : types) {
            double value;
            if (t.id().equals(typeId)) {
                value = percent;
            } else if (othersSum <= 0.0) {
                value = remaining / others;
            } else {
                value = t.chance() / othersSum * remaining;
            }
            value = Math.round(value * 100.0) / 100.0;
            plugin.getConfig().set("types." + t.id() + ".chance", value);
        }
    }

    private void setBase(Zombie zombie, Attribute attribute, double value) {
        AttributeInstance instance = zombie.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }
}
