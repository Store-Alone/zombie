package id.zombieapocalypse;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Daftar pemain "anti zombie": zombie tidak akan menargetkan atau menyerang pemain tersebut.
 * Disimpan di config.yml (anti-zombie.players, berisi UUID) sehingga bertahan setelah restart.
 */
public final class AntiZombieManager {

    private final ZombieApocalypse plugin;
    private final Set<UUID> protectedPlayers = new HashSet<>();

    public AntiZombieManager(ZombieApocalypse plugin) {
        this.plugin = plugin;
    }

    public void load() {
        protectedPlayers.clear();
        for (String text : plugin.getConfig().getStringList("anti-zombie.players")) {
            try {
                protectedPlayers.add(UUID.fromString(text.trim()));
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("UUID '" + text + "' di anti-zombie.players tidak valid; diabaikan.");
            }
        }
    }

    public boolean isProtected(UUID playerId) {
        return protectedPlayers.contains(playerId);
    }

    public int size() {
        return protectedPlayers.size();
    }

    /** Aktifkan / nonaktifkan perlindungan lalu simpan ke config. */
    public void set(UUID playerId, boolean on) {
        if (on) {
            protectedPlayers.add(playerId);
        } else {
            protectedPlayers.remove(playerId);
        }
        List<String> list = new ArrayList<>();
        for (UUID id : protectedPlayers) list.add(id.toString());
        plugin.getConfig().set("anti-zombie.players", list);
        plugin.saveConfig();
    }
}
