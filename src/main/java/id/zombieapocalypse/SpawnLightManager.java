package id.zombieapocalypse;

import org.bukkit.World;
import org.bukkit.block.Block;

/**
 * Aturan cahaya spawn: zombie HANYA boleh muncul di tempat gelap.
 *
 * - Cahaya blok (obor, lampu, lava, dll) harus <= max-block-light (bawaan 0 = harus gelap total).
 * - Cahaya langit efektif harus <= max-sky-light. Cahaya langit mentah bernilai 15 di tempat terbuka;
 *   saat malam dikurangi 11 (seperti Minecraft asli), jadi siang hari di tempat terbuka SELALU ditolak.
 */
public final class SpawnLightManager {

    private static final int NIGHT_SKY_DARKEN = 11;

    private final ZombieApocalypse plugin;

    private int maxBlockLight = 0;
    private int maxSkyLight = 7;
    private boolean checkEventSpawns = true;

    public SpawnLightManager(ZombieApocalypse plugin) {
        this.plugin = plugin;
    }

    public void load() {
        var c = plugin.getConfig();
        maxBlockLight = Math.max(0, Math.min(15, c.getInt("spawn-light.max-block-light", 0)));
        maxSkyLight = Math.max(0, Math.min(15, c.getInt("spawn-light.max-sky-light", 7)));
        checkEventSpawns = c.getBoolean("spawn-light.check-event-spawns", true);
    }

    /** Apakah spawn dari event (natural, bala bantuan, dll) juga diperiksa cahayanya. */
    public boolean checkEventSpawns() {
        return checkEventSpawns;
    }

    /** True jika titik (blok tempat kaki zombie) cukup gelap untuk spawn. */
    public boolean isDarkEnough(World world, int x, int y, int z) {
        Block feet = world.getBlockAt(x, y, z);
        if (feet.getLightFromBlocks() > maxBlockLight) return false;

        int sky = feet.getLightFromSky();
        if (plugin.infection().isNight(world)) {
            sky = Math.max(0, sky - NIGHT_SKY_DARKEN);
        }
        return sky <= maxSkyLight;
    }
}
