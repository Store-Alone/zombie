package id.zombieapocalypse;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Blood Moon (Horde Night), jumlah spawn tambahan, dan antrean spawn.
 *
 * Zombie tambahan TIDAK di-spawn langsung di event; mereka masuk antrean lalu diproses
 * oleh scheduler dengan batas "spawns-per-second" supaya tidak ada lonjakan dalam satu tick.
 */
public final class HordeManager {

    /** Satu permintaan spawn zombie tambahan (lokasi dipilih saat diproses). */
    private record SpawnRequest(UUID worldId, UUID playerId) {}

    private final ZombieApocalypse plugin;

    // ---- config ----
    private boolean bloodMoonEnabled = true;
    private int everyNNights = 5;
    private int bloodMoonMultiplier = 3;
    private double bloodMoonMinDist = 6;
    private double bloodMoonMaxDist = 16;
    private boolean announce = true;
    private List<String> startSounds = new ArrayList<>();

    private double normalMinDist = 8;
    private double normalMaxDist = 24;

    private int spawnBase = 1;
    private int spawnPerLevel = 1;
    private int maxPerEvent = 40;
    private int spawnsPerSecond = 10;

    // ---- state (tidak perlu disimpan; dihitung ulang dari waktu dunia) ----
    private final Map<UUID, Boolean> active = new HashMap<>();
    private final Map<UUID, Boolean> forced = new HashMap<>();
    private final Map<UUID, Boolean> wasNight = new HashMap<>();

    private final ArrayDeque<SpawnRequest> queue = new ArrayDeque<>();
    private double tokens = 0.0;

    private BukkitTask stateTask;
    private BukkitTask spawnTask;

    public HordeManager(ZombieApocalypse plugin) {
        this.plugin = plugin;
    }

    public void load() {
        var c = plugin.getConfig();
        bloodMoonEnabled = c.getBoolean("blood-moon.enabled", true);
        everyNNights = Math.max(1, c.getInt("blood-moon.every-n-nights", 5));
        bloodMoonMultiplier = Math.max(1, c.getInt("blood-moon.multiplier", 3));
        bloodMoonMinDist = Math.max(1.0, c.getDouble("blood-moon.spawn-distance.min", 6));
        bloodMoonMaxDist = Math.max(bloodMoonMinDist + 1.0, c.getDouble("blood-moon.spawn-distance.max", 16));
        announce = c.getBoolean("blood-moon.announce", true);
        startSounds = c.getStringList("blood-moon.start-sounds");

        normalMinDist = Math.max(1.0, c.getDouble("spawn-distance.min", 8));
        normalMaxDist = Math.max(normalMinDist + 1.0, c.getDouble("spawn-distance.max", 24));

        spawnBase = Math.max(0, c.getInt("spawn-multiplier.base", 1));
        spawnPerLevel = Math.max(0, c.getInt("spawn-multiplier.per-level", 1));
        maxPerEvent = Math.max(1, c.getInt("spawn-multiplier.max-per-event", 40));
        spawnsPerSecond = Math.max(1, c.getInt("caps.spawns-per-second", 10));
    }

    public void start() {
        stop();
        // Cek status Blood Moon tiap detik
        stateTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickState, 20L, 20L);
        // Proses antrean spawn tiap 2 tick (10x per detik) dengan sistem token
        spawnTask = Bukkit.getScheduler().runTaskTimer(plugin, this::processQueue, 10L, 2L);
    }

    public void stop() {
        if (stateTask != null) { stateTask.cancel(); stateTask = null; }
        if (spawnTask != null) { spawnTask.cancel(); spawnTask = null; }
        queue.clear();
    }

    // ------------------------------------------------------------------
    // Blood Moon
    // ------------------------------------------------------------------

    public boolean isBloodMoon(World world) {
        return active.getOrDefault(world.getUID(), false);
    }

    /** Paksa Blood Moon mulai (sampai fajar). False jika sudah aktif. */
    public boolean forceStart(World world) {
        if (isBloodMoon(world)) return false;
        forced.put(world.getUID(), Boolean.TRUE);
        updateWorld(world);
        return true;
    }

    /** Hentikan Blood Moon yang sedang berjalan (sampai fajar). False jika tidak aktif. */
    public boolean forceStop(World world) {
        if (!isBloodMoon(world)) return false;
        forced.put(world.getUID(), Boolean.FALSE);
        updateWorld(world);
        return true;
    }

    private void tickState() {
        for (World world : plugin.activeWorlds()) {
            updateWorld(world);
        }
    }

    private void updateWorld(World world) {
        UUID id = world.getUID();
        boolean night = plugin.infection().isNight(world);

        // Fajar tiba (malam -> siang): paksaan dari command berakhir
        Boolean previousNight = wasNight.put(id, night);
        if (Boolean.TRUE.equals(previousNight) && !night) {
            forced.remove(id);
        }

        boolean wanted = computeWanted(world, night);
        Boolean previous = active.put(id, wanted);
        if (previous == null) return; // pengamatan pertama: set status tanpa pengumuman

        if (wanted && !previous) {
            announceStart(world);
        } else if (!wanted && previous) {
            announceEnd(world);
        }
    }

    private boolean computeWanted(World world, boolean night) {
        Boolean f = forced.get(world.getUID());
        if (f != null) return f;
        if (!bloodMoonEnabled) return false;
        // Malam ke-N = hari dunia (mulai 0) + 1
        long nightNumber = plugin.infection().getDay(world) + 1;
        return night && nightNumber % everyNNights == 0;
    }

    private void announceStart(World world) {
        if (!announce) return;
        Title title = Title.title(
                Component.text("Blood Moon", NamedTextColor.DARK_RED).decorate(TextDecoration.BOLD),
                Component.text("Horde zombie datang! Bertahanlah sampai fajar.", NamedTextColor.RED),
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(4), Duration.ofSeconds(1)));
        for (Player p : world.getPlayers()) {
            p.showTitle(title);
            for (String soundName : startSounds) {
                try {
                    p.playSound(Sound.sound(Key.key(soundName), Sound.Source.MASTER, 1.0f, 0.8f));
                } catch (RuntimeException ignored) {
                    // ID suara salah di config -> abaikan saja
                }
            }
            plugin.send(p, "&4&lBlood Moon dimulai! &cZombie jauh lebih banyak dan lebih cepat.");
        }
    }

    private void announceEnd(World world) {
        if (!announce) return;
        Title title = Title.title(
                Component.text("Fajar tiba", NamedTextColor.GREEN),
                Component.text("Blood Moon telah berakhir.", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofSeconds(1)));
        for (Player p : world.getPlayers()) {
            p.showTitle(title);
            plugin.send(p, "&aFajar tiba. Blood Moon berakhir.");
        }
    }

    // ------------------------------------------------------------------
    // Jumlah spawn & antrean
    // ------------------------------------------------------------------

    /**
     * Jumlah zombie TAMBAHAN untuk satu kejadian spawn natural.
     * Total = base + per-level x level (level N -> N+1), dikali pengali Blood Moon; dikurangi 1 zombie aslinya.
     */
    public int extrasFor(World world) {
        int level = plugin.infection().getEffectiveLevel(world);
        if (level <= 0) return 0;
        long total = (long) spawnBase + (long) spawnPerLevel * level;
        if (isBloodMoon(world)) total *= bloodMoonMultiplier;
        total = Math.min(total, maxPerEvent);
        return (int) Math.max(0L, total - 1L);
    }

    public void enqueueExtras(World world, Player anchor, int count) {
        // Batas antrean agar tidak menumpuk saat server sibuk
        int maxQueue = Math.max(200, spawnsPerSecond * 30);
        for (int i = 0; i < count && queue.size() < maxQueue; i++) {
            queue.add(new SpawnRequest(world.getUID(), anchor.getUniqueId()));
        }
    }

    public int queueSize() {
        return queue.size();
    }

    public void clearQueue() {
        queue.clear();
    }

    private void processQueue() {
        if (queue.isEmpty()) {
            tokens = 0.0;
            return;
        }
        // Method ini jalan 10x per detik -> tambah spawnsPerSecond/10 token tiap panggilan
        tokens = Math.min(tokens + spawnsPerSecond / 10.0, spawnsPerSecond);
        int budget = (int) tokens;
        if (budget <= 0) return;

        int spawned = 0;
        int tries = 0;
        int maxTries = budget * 3; // batasi kerja saat banyak lokasi gagal
        while (spawned < budget && tries < maxTries && !queue.isEmpty()) {
            tries++;
            SpawnRequest request = queue.poll();

            World world = Bukkit.getWorld(request.worldId());
            if (world == null || !plugin.isActiveWorld(world)) continue;

            Player player = Bukkit.getPlayer(request.playerId());
            if (player == null || !player.isOnline() || !player.getWorld().equals(world)
                    || !CapManager.isTargetable(player)) {
                player = plugin.caps().randomPlayer(world);
                if (player == null) continue; // tidak ada pemain di dunia ini
            }

            // Cap bisa penuh setelah permintaan masuk antrean -> permintaan dibuang
            if (!plugin.caps().canSpawnFor(world, player)) continue;

            Location location = findSpawnLocation(world, player);
            if (location == null) continue;

            if (spawnZombie(world, location)) {
                plugin.caps().registerSpawn(world, player);
                spawned++;
            }
        }
        tokens -= spawned;
    }

    private boolean spawnZombie(World world, Location location) {
        InfectionManager infection = plugin.infection();
        int level = infection.getEffectiveLevel(world);
        boolean night = infection.isNight(world);
        boolean bloodMoon = isBloodMoon(world);
        ZombieTypeManager.ZombieType type = plugin.types().roll();
        try {
            // Consumer berjalan SEBELUM entitas ditambahkan -> tanda PDC sudah ada saat
            // CreatureSpawnEvent dipanggil, sehingga SpawnListener mengabaikannya (tidak spawn berantai).
            // Tipe Consumer dibuat eksplisit (java.util.function) agar tidak ambigu dengan overload lama.
            java.util.function.Consumer<Zombie> init = z -> plugin.types().apply(z, type, level, night, bloodMoon);
            world.spawn(location, Zombie.class, init);
            return true;
        } catch (RuntimeException ex) {
            plugin.getLogger().fine("Gagal spawn zombie tambahan: " + ex.getMessage());
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Mencari titik spawn valid
    // ------------------------------------------------------------------

    private Location findSpawnLocation(World world, Player player) {
        boolean bloodMoon = isBloodMoon(world);
        double min = bloodMoon ? bloodMoonMinDist : normalMinDist;
        double max = bloodMoon ? bloodMoonMaxDist : normalMaxDist;
        ThreadLocalRandom random = ThreadLocalRandom.current();

        double px = player.getX();
        double pz = player.getZ();
        int py = player.getLocation().getBlockY();

        for (int attempt = 0; attempt < 12; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2.0;
            double distance = min + random.nextDouble() * (max - min);
            int x = (int) Math.floor(px + Math.cos(angle) * distance);
            int z = (int) Math.floor(pz + Math.sin(angle) * distance);

            // Jangan memuat chunk baru hanya untuk spawn
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;

            int y = findGroundY(world, x, z, py);
            if (y == Integer.MIN_VALUE) continue;

            // Zombie HANYA boleh muncul di tempat gelap (tidak ada cahaya obor/lampu/matahari)
            if (!plugin.light().isDarkEnough(world, x, y, z)) continue;

            Location location = new Location(world, x + 0.5, y, z + 0.5, random.nextFloat() * 360f, 0f);
            if (!world.getWorldBorder().isInside(location)) continue;
            return location;
        }
        return null;
    }

    /**
     * Cari y sehingga: blok di bawah padat, 2 blok di atasnya kosong (bukan cairan/api).
     * Memindai +-8 blok dari tinggi pemain -> cocok untuk permukaan, area terbuka, dan gua.
     */
    private int findGroundY(World world, int x, int z, int aroundY) {
        int top = Math.min(world.getMaxHeight() - 3, aroundY + 8);
        int bottom = Math.max(world.getMinHeight() + 1, aroundY - 8);
        for (int y = top; y >= bottom; y--) {
            Block below = world.getBlockAt(x, y - 1, z);
            if (!below.isSolid() || below.isLiquid()) continue;
            if (!isFreeSpace(world.getBlockAt(x, y, z))) continue;
            if (!isFreeSpace(world.getBlockAt(x, y + 1, z))) continue;
            return y;
        }
        return Integer.MIN_VALUE;
    }

    private boolean isFreeSpace(Block block) {
        if (!block.isPassable() || block.isLiquid()) return false;
        Material type = block.getType();
        return type != Material.FIRE && type != Material.SOUL_FIRE;
    }
}
