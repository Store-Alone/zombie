package id.zombieapocalypse;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Kelas utama ZombieApocalypse.
 * Mengurus config, command, listener, dan scheduler (lewat manager masing-masing).
 */
public final class ZombieApocalypse extends JavaPlugin {

    private static final String PREFIX = "&8[&cZombieApoc&8] &7";
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    private ZombieTypeManager typeManager;
    private InfectionManager infectionManager;
    private CapManager capManager;
    private HordeManager hordeManager;
    private SpawnLightManager lightManager;
    private AntiZombieManager antiManager;
    private BehaviorManager behaviorManager;

    /** Nama dunia yang terpengaruh plugin (dari config). */
    private final Set<String> worldNames = new HashSet<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();

        // Urutan pembuatan: manager tidak saling memanggil di konstruktor, jadi aman.
        typeManager = new ZombieTypeManager(this);
        infectionManager = new InfectionManager(this);
        capManager = new CapManager(this);
        hordeManager = new HordeManager(this);
        lightManager = new SpawnLightManager(this);
        antiManager = new AntiZombieManager(this);
        behaviorManager = new BehaviorManager(this);
        loadAll();

        getServer().getPluginManager().registerEvents(new SpawnListener(this), this);

        // /zombieapoc dan /zombie memakai pengendali yang sama
        ApocCommand command = new ApocCommand(this);
        for (String name : new String[]{"zombieapoc", "zombie"}) {
            PluginCommand pluginCommand = getCommand(name);
            if (pluginCommand != null) {
                pluginCommand.setExecutor(command);
                pluginCommand.setTabCompleter(command);
            } else {
                getLogger().warning("Command '" + name + "' tidak ditemukan di plugin.yml.");
            }
        }

        capManager.start();
        hordeManager.start();
        behaviorManager.start();
        getLogger().info("ZombieApocalypse aktif. Dunia yang dipantau: " + worldNames);
    }

    @Override
    public void onDisable() {
        if (capManager != null) capManager.stop();
        if (hordeManager != null) hordeManager.stop();
        if (behaviorManager != null) {
            behaviorManager.stop();
            behaviorManager.unfreezeAll(); // pulihkan AI zombie yang dibekukan hujan
        }
        getServer().getScheduler().cancelTasks(this);
    }

    /** Membaca ulang semua nilai dari config yang sedang dimuat di memori. */
    public void loadAll() {
        worldNames.clear();
        for (String name : getConfig().getStringList("worlds")) {
            if (name != null && !name.isBlank()) worldNames.add(name.trim());
        }
        if (worldNames.isEmpty()) {
            getLogger().warning("Daftar 'worlds' di config kosong; plugin tidak memengaruhi dunia mana pun.");
        }

        typeManager.load();
        infectionManager.load();
        capManager.load();
        hordeManager.load();
        lightManager.load();
        antiManager.load();
        behaviorManager.load();

        // Dunia yang belum dimuat bukan error; cukup info.
        for (String name : worldNames) {
            if (Bukkit.getWorld(name) == null) {
                getLogger().info("Dunia '" + name + "' belum dimuat; akan dipantau otomatis setelah dimuat.");
            }
        }
    }

    /** Simpan perubahan config dari command ke file, lalu terapkan ke semua manager. */
    public void saveAndApply() {
        saveConfig();
        loadAll();
    }

    /** Dipakai /zombieapoc reload: baca ulang file config.yml dari disk lalu terapkan. */
    public void reloadAll() {
        reloadConfig();
        loadAll();
    }

    // ---------- Akses manager ----------
    public ZombieTypeManager types() { return typeManager; }
    public InfectionManager infection() { return infectionManager; }
    public CapManager caps() { return capManager; }
    public HordeManager horde() { return hordeManager; }
    public SpawnLightManager light() { return lightManager; }
    public AntiZombieManager anti() { return antiManager; }
    public BehaviorManager behavior() { return behaviorManager; }

    // ---------- Dunia ----------
    public boolean isActiveWorld(World world) {
        return world != null && worldNames.contains(world.getName());
    }

    /** Daftar dunia di config yang saat ini sedang dimuat (dunia tidak aktif dilewati). */
    public List<World> activeWorlds() {
        List<World> result = new ArrayList<>();
        for (String name : worldNames) {
            World world = Bukkit.getWorld(name);
            if (world != null) result.add(world);
        }
        return result;
    }

    // ---------- Pesan ----------
    /** Ubah teks berkode warna '&' menjadi Component. */
    public Component color(String text) {
        return LEGACY.deserialize(text);
    }

    /** Kirim pesan dengan prefix plugin. */
    public void send(CommandSender to, String text) {
        to.sendMessage(color(PREFIX + text));
    }

    /** Kirim pesan tanpa prefix. */
    public void raw(CommandSender to, String text) {
        to.sendMessage(color(text));
    }
}
