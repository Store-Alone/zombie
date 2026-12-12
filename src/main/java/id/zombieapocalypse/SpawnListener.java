package id.zombieapocalypse;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Boss;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityCombustEvent;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Menangkap CreatureSpawnEvent (dibiarkan / dibatalkan / ditambah zombie)
 * dan EntityCombustEvent (kekebalan zombie terhadap matahari).
 *
 * Event dijaga seringan mungkin: tidak ada pemindaian entitas di sini, hanya membaca cache.
 */
public final class SpawnListener implements Listener {

    /** Jarak maksimum mencari pemain terdekat sebagai "jangkar" zombie tambahan. */
    private static final double ANCHOR_RANGE = 128.0;

    private final ZombieApocalypse plugin;

    public SpawnListener(ZombieApocalypse plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        LivingEntity entity = event.getEntity();
        World world = entity.getWorld();
        if (!plugin.isActiveWorld(world)) return;

        if (entity.getType() == EntityType.ZOMBIE && entity instanceof Zombie zombie) {
            handleZombie(event, zombie, world);
        } else {
            handleOtherMob(event, entity, world);
        }
    }

    /** Zombie biasa (bukan husk/drowned/dll). */
    private void handleZombie(CreatureSpawnEvent event, Zombie zombie, World world) {
        // Sudah bertanda = zombie tambahan buatan plugin sendiri -> jangan diproses ulang
        if (plugin.types().isPluginZombie(zombie)) return;

        SpawnReason reason = event.getSpawnReason();
        boolean natural = reason == SpawnReason.NATURAL;
        if (!natural && !plugin.types().shouldType(reason)) return;

        Location where = event.getLocation();
        CapManager caps = plugin.caps();

        // Zombie TIDAK boleh spawn di tempat bercahaya (obor, lampu, matahari)
        if (plugin.light().checkEventSpawns()
                && !plugin.light().isDarkEnough(world, where.getBlockX(), where.getBlockY(), where.getBlockZ())) {
            event.setCancelled(true);
            return;
        }

        // Cap penuh -> batalkan spawn natural ini (tanpa pemindaian, hanya cache)
        if (natural && caps.isFull(world, where)) {
            event.setCancelled(true);
            return;
        }

        InfectionManager infection = plugin.infection();
        boolean night = infection.isNight(world);
        int level = infection.getEffectiveLevel(world, night);
        boolean bloodMoon = plugin.horde().isBloodMoon(world);

        // Undi tipe SEKALI lalu tetapkan permanen
        plugin.types().apply(zombie, plugin.types().roll(), level, night, bloodMoon);

        if (!natural) return;

        Player anchor = caps.nearestPlayer(world, where, ANCHOR_RANGE);
        caps.registerSpawn(world, anchor);

        // Zombie tambahan masuk antrean (tidak di-spawn langsung di event ini)
        int extras = plugin.horde().extrasFor(world);
        if (anchor != null && extras > 0) {
            plugin.horde().enqueueExtras(world, anchor, extras);
        }
    }

    /** Mob hostile selain zombie/boss: spawn natural-nya dibatalkan dengan peluang sesuai level. */
    private void handleOtherMob(CreatureSpawnEvent event, LivingEntity entity, World world) {
        if (event.getSpawnReason() != SpawnReason.NATURAL) return; // spawner, egg, command, plugin lain: biarkan
        if (!(entity instanceof Enemy)) return;                    // hanya mob hostile
        if (entity instanceof Zombie || entity instanceof Boss) return;

        double chance;
        if (plugin.horde().isBloodMoon(world)) {
            chance = 1.0; // Blood Moon: semua dibatalkan
        } else {
            chance = plugin.infection().getCancelChance(plugin.infection().getEffectiveLevel(world));
        }
        if (chance >= 1.0 || (chance > 0.0 && ThreadLocalRandom.current().nextDouble() < chance)) {
            event.setCancelled(true);
        }
    }

    /** Anti zombie: zombie tidak boleh menargetkan pemain yang dilindungi. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (!(event.getEntity() instanceof Zombie)) return;
        if (event.getTarget() instanceof Player player && plugin.anti().isProtected(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /** Anti zombie: serangan zombie ke pemain yang dilindungi dibatalkan (jaga-jaga). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onZombieHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Zombie)) return;
        if (event.getEntity() instanceof Player player && plugin.anti().isProtected(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /**
     * Kekebalan matahari. Hanya EntityCombustEvent "polos" yang dianggap api matahari;
     * api dari blok (lava, api), dari entitas (flame arrow, fire aspect, petir) TIDAK dibatalkan.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombust(EntityCombustEvent event) {
        if (event instanceof EntityCombustByBlockEvent || event instanceof EntityCombustByEntityEvent) return;
        if (!(event.getEntity() instanceof Zombie zombie)) return;

        ZombieTypeManager.ZombieType type = plugin.types().getType(zombie);
        if (type == null || !type.sunImmune()) return;

        // Matahari hanya ada di siang hari (jaga-jaga agar sumber api lain tidak ikut dibatalkan)
        if (plugin.infection().isNight(zombie.getWorld())) return;

        event.setCancelled(true);
    }
}
