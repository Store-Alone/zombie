package id.zombieapocalypse;

import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Perilaku zombie yang dicek berkala (tiap 0,5 detik), semuanya dalam SATU putaran per dunia:
 *
 *  1. HUJAN  : zombie yang TERKENA HUJAN (langit terbuka, bukan sekadar terkena air) membeku total
 *              jika "zombie rain" OFF. Zombie yang tidak terkena hujan bergerak normal.
 *  2. JARAK PANDANG : follow-range siang / malam.
 *  3. ANTI ZOMBIE   : target pemain yang dilindungi dilepas.
 *  4. SIANG HARI    : zombie bersembunyi dari matahari; jika ada pemain dalam attack-range
 *                     (bawaan 15 blok) zombie dipaksa menyerang.
 */
public final class BehaviorManager {

    private static final long TICK_INTERVAL = 10L;

    private final ZombieApocalypse plugin;
    /** Penanda PDC: zombie ini dibekukan oleh plugin karena hujan (agar AI hanya dipulihkan oleh plugin). */
    private final NamespacedKey frozenKey;

    private boolean shelterEnabled = true;
    private double attackRange = 15;
    private int searchRadius = 16;
    private int maxSearches = 40;
    private boolean zombiesMoveInRain = false;

    private BukkitTask task;

    public BehaviorManager(ZombieApocalypse plugin) {
        this.plugin = plugin;
        this.frozenKey = new NamespacedKey(plugin, "rain_frozen");
    }

    public void load() {
        var c = plugin.getConfig();
        shelterEnabled = c.getBoolean("sun-shelter.enabled", true);
        attackRange = Math.max(1.0, c.getDouble("sun-shelter.attack-range", 15));
        searchRadius = Math.max(6, c.getInt("sun-shelter.search-radius", 16));
        maxSearches = Math.max(1, c.getInt("sun-shelter.max-searches-per-second", 40));
        zombiesMoveInRain = c.getBoolean("zombie-rain.move-in-rain", false);
    }

    public boolean isZombiesMoveInRain() {
        return zombiesMoveInRain;
    }

    public void start() {
        stop();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, TICK_INTERVAL);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    /** Dipanggil saat plugin dimatikan: pulihkan AI semua zombie yang masih dibekukan plugin. */
    public void unfreezeAll() {
        for (World world : Bukkit.getWorlds()) {
            for (Zombie zombie : world.getEntitiesByClass(Zombie.class)) {
                if (isFrozen(zombie)) unfreeze(zombie);
            }
        }
    }

    // ------------------------------------------------------------------
    // Putaran utama
    // ------------------------------------------------------------------

    private void tick() {
        for (World world : plugin.activeWorlds()) {
            tickWorld(world);
        }
    }

    private void tickWorld(World world) {
        boolean night = plugin.infection().isNight(world);
        boolean storm = world.hasStorm();
        boolean freezeInRain = storm && !zombiesMoveInRain;
        boolean dayBehavior = shelterEnabled && !night;
        double rangeSq = attackRange * attackRange;

        // Batas pencarian tempat teduh per putaran (hemat CPU)
        int searches = Math.max(1, (int) Math.ceil(maxSearches * TICK_INTERVAL / 20.0));

        // Pemain yang bisa jadi target paksa (tanpa pemain anti-zombie)
        List<Player> players = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (CapManager.isTargetable(p) && !plugin.anti().isProtected(p.getUniqueId())) players.add(p);
        }

        for (Zombie zombie : world.getEntitiesByClass(Zombie.class)) {
            if (!zombie.isValid() || !plugin.types().isPluginZombie(zombie)) continue;

            boolean frozen = isFrozen(zombie);

            // 1. Hujan: terkena hujan -> beku total; tidak terkena -> bergerak normal
            if (freezeInRain && isRainedOn(zombie)) {
                if (!frozen) freeze(zombie);
                continue;
            }
            if (frozen) unfreeze(zombie);

            // 2. Jarak pandang siang / malam
            plugin.types().updateFollowRange(zombie, night);

            // 3. Anti zombie: lepaskan target jika pemain dilindungi
            LivingEntity target = zombie.getTarget();
            if (target instanceof Player targetPlayer && plugin.anti().isProtected(targetPlayer.getUniqueId())) {
                zombie.setTarget(null);
                target = null;
            }

            // 4. Siang hari: serang pemain dekat, selain itu sembunyi dari matahari
            if (!dayBehavior) continue;

            Player near = nearest(players, zombie, rangeSq);
            if (near != null) {
                if (target != near) zombie.setTarget(near);
                continue;
            }

            if (storm || searches <= 0 || target != null) continue; // hujan = tidak ada matahari
            if (!isOpenSky(zombie.getLocation())) continue;          // sudah di tempat teduh

            searches--;
            Location shade = findShade(zombie);
            if (shade != null) {
                // [RISIKO API] Mob#getPathfinder().moveTo(Location, double) milik Paper
                zombie.getPathfinder().moveTo(shade, 1.0);
            }
        }
    }

    // ------------------------------------------------------------------
    // Beku karena hujan
    // ------------------------------------------------------------------

    private boolean isFrozen(Zombie zombie) {
        return zombie.getPersistentDataContainer().has(frozenKey, PersistentDataType.BYTE);
    }

    private void freeze(Zombie zombie) {
        zombie.setAI(false); // tidak bergerak dan tidak menyerang sama sekali, walau pemain 1 blok
        zombie.getPersistentDataContainer().set(frozenKey, PersistentDataType.BYTE, (byte) 1);
    }

    private void unfreeze(Zombie zombie) {
        zombie.setAI(true);
        zombie.getPersistentDataContainer().remove(frozenKey);
    }

    /**
     * Terkena HUJAN = ada hujan di dunia + posisi zombie langsung di bawah langit terbuka + biomnya
     * memang berhujan. Air (sungai, laut, kolam) TIDAK dihitung.
     */
    private boolean isRainedOn(Zombie zombie) {
        Location loc = zombie.getLocation();
        if (!isOpenSky(loc)) return false;
        return isRainBiome(loc.getBlock());
    }

    /** [RISIKO API] Block#getHumidity()/getTemperature(). Jika compile gagal, ganti isi method ini dengan: return true; */
    private boolean isRainBiome(Block block) {
        // Gurun (kelembapan 0) tidak berhujan; biom dingin menurunkan salju, bukan hujan.
        return block.getHumidity() > 0.0 && block.getTemperature() >= 0.15;
    }

    /** Langit terbuka = kaki berada di atas blok tertinggi yang menghalangi (atap, daun, dll). */
    private boolean isOpenSky(Location loc) {
        World world = loc.getWorld();
        return loc.getBlockY() > world.getHighestBlockYAt(loc.getBlockX(), loc.getBlockZ(), HeightMap.MOTION_BLOCKING);
    }

    // ------------------------------------------------------------------
    // Sembunyi dari matahari
    // ------------------------------------------------------------------

    private Player nearest(List<Player> players, Zombie zombie, double rangeSq) {
        Player best = null;
        double bestSq = rangeSq;
        for (Player p : players) {
            double dx = p.getX() - zombie.getX();
            double dy = p.getY() - zombie.getY();
            double dz = p.getZ() - zombie.getZ();
            double d = dx * dx + dy * dy + dz * dz;
            if (d <= bestSq) {
                bestSq = d;
                best = p;
            }
        }
        return best;
    }

    /** Cari titik di bawah atap/pohon/gua dalam radius pencarian. */
    private Location findShade(Zombie zombie) {
        World world = zombie.getWorld();
        Location origin = zombie.getLocation();
        ThreadLocalRandom random = ThreadLocalRandom.current();

        for (int attempt = 0; attempt < 6; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double distance = 4.0 + random.nextDouble() * (searchRadius - 4.0);
            int x = (int) Math.floor(origin.getX() + Math.cos(angle) * distance);
            int z = (int) Math.floor(origin.getZ() + Math.sin(angle) * distance);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;

            int top = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING);
            int startY = Math.min(top - 1, origin.getBlockY() + 5);
            int endY = Math.max(world.getMinHeight() + 1, origin.getBlockY() - 5);

            for (int y = startY; y >= endY; y--) {
                Block below = world.getBlockAt(x, y - 1, z);
                if (!below.isSolid() || below.isLiquid()) continue;
                if (!isFree(world.getBlockAt(x, y, z)) || !isFree(world.getBlockAt(x, y + 1, z))) continue;
                return new Location(world, x + 0.5, y, z + 0.5);
            }
        }
        return null;
    }

    private boolean isFree(Block block) {
        return block.isPassable() && !block.isLiquid();
    }
}
