package id.zombieapocalypse;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Cap zombie per pemain dan per dunia, despawn zombie yang jauh, dan penghapusan bertahap
 * jika jumlah zombie melebihi cap (mis. saat level turun).
 *
 * Hitungan di-cache dan diperbarui 1x per detik (bukan per spawn) agar hemat CPU.
 */
public final class CapManager {

    private static final long REFRESH_TICKS = 20L;
    private static final double NEAREST_PLAYER_RANGE = 128.0;

    private final ZombieApocalypse plugin;

    private int perPlayerCap = 60;
    private int radius = 48;
    private int globalCap = 400;
    private int despawnDistance = 128;
    private boolean scaleWithLevel = true;
    private int trimPerSecond = 5;

    /** Cache hitungan terakhir (diganti utuh tiap refresh). */
    private Map<UUID, Integer> worldCounts = new HashMap<>();
    private Map<UUID, Integer> playerCounts = new HashMap<>();

    private BukkitTask task;

    /** Satu zombie plugin hasil pemindaian + jarak kuadrat ke pemain terdekat. */
    private static final class Entry {
        final Zombie zombie;
        final double nearestSq;
        boolean removed;

        Entry(Zombie zombie, double nearestSq) {
            this.zombie = zombie;
            this.nearestSq = nearestSq;
        }
    }

    public CapManager(ZombieApocalypse plugin) {
        this.plugin = plugin;
    }

    public void load() {
        var c = plugin.getConfig();
        perPlayerCap = Math.max(1, c.getInt("caps.per-player", 60));
        radius = Math.max(1, c.getInt("caps.radius", 48));
        globalCap = Math.max(1, c.getInt("caps.global", 400));
        despawnDistance = Math.max(radius, c.getInt("caps.despawn-distance", 128));
        scaleWithLevel = c.getBoolean("caps.scale-with-level", true);
        trimPerSecond = Math.max(0, c.getInt("caps.trim-per-second", 5));
    }

    public void start() {
        stop();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::refresh, REFRESH_TICKS, REFRESH_TICKS);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    // ------------------------------------------------------------------
    // Pertanyaan cap (murah: hanya membaca cache)
    // ------------------------------------------------------------------

    public int getWorldCount(World world) {
        return worldCounts.getOrDefault(world.getUID(), 0);
    }

    public int getPlayerCount(Player player) {
        return playerCounts.getOrDefault(player.getUniqueId(), 0);
    }

    public int effectivePlayerCap(World world) {
        return scaled(perPlayerCap, world);
    }

    public int effectiveGlobalCap(World world) {
        return scaled(globalCap, world);
    }

    /** Cap diskalakan level (level 10 = 100%). Level 0 (siang mode 'none') = cap penuh. */
    private int scaled(int cap, World world) {
        if (!scaleWithLevel) return cap;
        int level = plugin.infection().getEffectiveLevel(world);
        if (level <= 0) return cap;
        double fraction = Math.min(level, InfectionManager.MAX_LEVEL) / (double) InfectionManager.MAX_LEVEL;
        return Math.max(1, (int) Math.round(cap * fraction));
    }

    /** True jika cap global dunia atau cap pemain terdekat dari lokasi sudah penuh. */
    public boolean isFull(World world, Location where) {
        if (getWorldCount(world) >= effectiveGlobalCap(world)) return true;
        Player nearest = nearestPlayer(world, where, NEAREST_PLAYER_RANGE);
        return nearest != null && getPlayerCount(nearest) >= effectivePlayerCap(world);
    }

    /** True jika masih boleh menambah zombie di sekitar pemain ini. */
    public boolean canSpawnFor(World world, Player player) {
        if (getWorldCount(world) >= effectiveGlobalCap(world)) return false;
        return getPlayerCount(player) < effectivePlayerCap(world);
    }

    /** Catat spawn baru ke cache (sampai refresh berikutnya). Pemain boleh null. */
    public void registerSpawn(World world, Player player) {
        worldCounts.merge(world.getUID(), 1, Integer::sum);
        if (player != null) {
            playerCounts.merge(player.getUniqueId(), 1, Integer::sum);
        }
    }

    // ------------------------------------------------------------------
    // Utilitas pemain
    // ------------------------------------------------------------------

    /** Pemain yang dianggap "ada": bukan spectator dan masih hidup. */
    public static boolean isTargetable(Player player) {
        return player.isOnline() && !player.isDead() && player.getGameMode() != GameMode.SPECTATOR;
    }

    /** Pemain terdekat dalam jarak maksimum, atau null. */
    public Player nearestPlayer(World world, Location where, double maxDistance) {
        Player best = null;
        double bestSq = maxDistance * maxDistance;
        for (Player p : world.getPlayers()) {
            if (!isTargetable(p)) continue;
            double dx = p.getX() - where.getX();
            double dy = p.getY() - where.getY();
            double dz = p.getZ() - where.getZ();
            double d = dx * dx + dy * dy + dz * dz;
            if (d <= bestSq) {
                bestSq = d;
                best = p;
            }
        }
        return best;
    }

    /** Pemain acak di dunia (untuk antrean spawn yang pemiliknya sudah pergi), atau null. */
    public Player randomPlayer(World world) {
        List<Player> list = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (isTargetable(p)) list.add(p);
        }
        if (list.isEmpty()) return null;
        return list.get((int) (Math.random() * list.size()));
    }

    // ------------------------------------------------------------------
    // Pemindaian berkala (1x per detik)
    // ------------------------------------------------------------------

    private void refresh() {
        Map<UUID, Integer> newWorldCounts = new HashMap<>();
        Map<UUID, Integer> newPlayerCounts = new HashMap<>();
        for (World world : plugin.activeWorlds()) {
            scanWorld(world, newWorldCounts, newPlayerCounts);
        }
        worldCounts = newWorldCounts;
        playerCounts = newPlayerCounts;
    }

    private void scanWorld(World world, Map<UUID, Integer> outWorld, Map<UUID, Integer> outPlayer) {
        List<Player> players = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (isTargetable(p)) players.add(p);
        }
        int n = players.size();
        double[] px = new double[n];
        double[] py = new double[n];
        double[] pz = new double[n];
        for (int i = 0; i < n; i++) {
            px[i] = players.get(i).getX();
            py[i] = players.get(i).getY();
            pz[i] = players.get(i).getZ();
        }

        double radSq = (double) radius * radius;
        double despawnSq = (double) despawnDistance * despawnDistance;
        int[] near = new int[n];
        List<Entry> alive = new ArrayList<>();

        // 1 putaran: hitung per pemain + despawn yang jauh
        Collection<Zombie> zombies = world.getEntitiesByClass(Zombie.class);
        for (Zombie z : zombies) {
            if (!z.isValid() || !plugin.types().isPluginZombie(z)) continue;
            double best = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                double dx = z.getX() - px[i];
                double dy = z.getY() - py[i];
                double dz = z.getZ() - pz[i];
                double d = dx * dx + dy * dy + dz * dz;
                if (d < best) best = d;
                if (d <= radSq) near[i]++;
            }
            // Jauh dari semua pemain -> hapus. Zombie yang tidak boleh despawn (mis. diberi name tag) dilewati.
            if (best > despawnSq && z.getRemoveWhenFarAway()) {
                z.remove();
                continue;
            }
            alive.add(new Entry(z, best));
        }

        int total = alive.size();

        // Penghapusan BERTAHAP bila melebihi cap (mis. level turun saat fajar)
        if (trimPerSecond > 0 && n > 0) {
            int budget = trimPerSecond;
            int globalEff = effectiveGlobalCap(world);
            int playerEff = effectivePlayerCap(world);

            // a) Kelebihan global: hapus yang terjauh dari pemain lebih dulu
            if (total > globalEff) {
                alive.sort((a, b) -> Double.compare(b.nearestSq, a.nearestSq));
                for (Entry e : alive) {
                    if (budget <= 0 || total <= globalEff) break;
                    if (removeEntry(e, px, py, pz, near, radSq)) {
                        budget--;
                        total--;
                    }
                }
            }

            // b) Kelebihan per pemain: hapus yang terjauh dari pemain tsb dulu
            for (int i = 0; i < n && budget > 0; i++) {
                if (near[i] <= playerEff) continue;
                final double cx = px[i];
                final double cy = py[i];
                final double cz = pz[i];
                List<Entry> candidates = new ArrayList<>();
                for (Entry e : alive) {
                    if (!e.removed && distSq(e, cx, cy, cz) <= radSq) candidates.add(e);
                }
                candidates.sort((a, b) -> Double.compare(distSq(b, cx, cy, cz), distSq(a, cx, cy, cz)));
                for (Entry e : candidates) {
                    if (budget <= 0 || near[i] <= playerEff) break;
                    if (removeEntry(e, px, py, pz, near, radSq)) {
                        budget--;
                        total--;
                    }
                }
            }
        }

        outWorld.put(world.getUID(), total);
        for (int i = 0; i < n; i++) {
            outPlayer.put(players.get(i).getUniqueId(), near[i]);
        }
    }

    private static double distSq(Entry e, double x, double y, double z) {
        double dx = e.zombie.getX() - x;
        double dy = e.zombie.getY() - y;
        double dz = e.zombie.getZ() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /** Hapus satu zombie dan kurangi hitungan semua pemain yang ada di radiusnya. */
    private boolean removeEntry(Entry e, double[] px, double[] py, double[] pz, int[] near, double radSq) {
        if (e.removed || !e.zombie.getRemoveWhenFarAway()) return false;
        for (int i = 0; i < near.length; i++) {
            if (distSq(e, px[i], py[i], pz[i]) <= radSq && near[i] > 0) near[i]--;
        }
        e.zombie.remove();
        e.removed = true;
        return true;
    }
}
