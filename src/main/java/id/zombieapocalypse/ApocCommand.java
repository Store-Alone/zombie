package id.zombieapocalypse;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * /zombie dan /zombieapoc (sama persis) -> status, level, mode, horde, speed, types, clear, reload,
 * size, run, spawn, damage, anti, distance, rain  (+ tab completion).
 */
public final class ApocCommand implements CommandExecutor, TabCompleter {

    private static final String PERM_ADMIN = "zombieapoc.admin";
    private static final String PERM_STATUS = "zombieapoc.status";
    private static final List<String> SUBCOMMANDS = List.of(
            "status", "level", "mode", "horde", "speed", "types", "clear", "reload",
            "size", "run", "spawn", "damage", "anti", "distance", "rain");

    private final ZombieApocalypse plugin;

    public ApocCommand(ZombieApocalypse plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            showHelp(sender, label);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);

        // zombieapoc.status hanya boleh status; selebihnya wajib zombieapoc.admin
        boolean allowed = sender.hasPermission(PERM_ADMIN)
                || (sub.equals("status") && sender.hasPermission(PERM_STATUS));
        if (!allowed) {
            plugin.send(sender, "&cKamu tidak punya izin untuk command ini.");
            return true;
        }

        switch (sub) {
            case "status" -> showStatus(sender);
            case "level" -> setLevel(sender, args);
            case "mode" -> setMode(sender, args);
            case "horde" -> horde(sender, args);
            case "speed" -> setSpeed(sender, args);
            case "types" -> showTypes(sender);
            case "clear" -> clearZombies(sender);
            case "reload" -> {
                plugin.reloadAll();
                plugin.send(sender, "&aConfig dimuat ulang.");
            }
            case "size" -> setTypeStat(sender, args, "size", "scale", 0.1, 5.0, "x ukuran normal");
            case "run" -> setTypeStat(sender, args, "run", "speed", 0.1, 5.0, "x kecepatan dasar");
            case "damage" -> setTypeStat(sender, args, "damage", "damage", 0.0, 100.0, " damage");
            case "spawn" -> setSpawnChance(sender, args);
            case "anti" -> setAnti(sender, args);
            case "distance" -> setDistance(sender, args);
            case "rain" -> setRain(sender, args);
            default -> showHelp(sender, label);
        }
        return true;
    }

    // ------------------------------------------------------------------
    // Bantuan & status
    // ------------------------------------------------------------------

    private void showHelp(CommandSender sender, String label) {
        String l = "/" + label.toLowerCase(Locale.ROOT);
        plugin.raw(sender, "&8==== &cZombieApocalypse &8====");
        plugin.raw(sender, "&e" + l + " status &7- lihat status wabah");
        if (!sender.hasPermission(PERM_ADMIN)) return;
        plugin.raw(sender, "&e" + l + " level <1-10> &7- manual: level tetap; auto: level awal");
        plugin.raw(sender, "&e" + l + " mode <manual|auto> &7- ganti mode level");
        plugin.raw(sender, "&e" + l + " horde [start|stop] &7- paksa/hentikan Blood Moon");
        plugin.raw(sender, "&e" + l + " size <tipe> <angka> &7- ukuran zombie (1.0 = normal)");
        plugin.raw(sender, "&e" + l + " run <tipe> <pengali> &7- kecepatan zombie (1.0 = dasar)");
        plugin.raw(sender, "&e" + l + " spawn <tipe> <persen> &7- peluang tipe muncul (tipe lain menyesuaikan)");
        plugin.raw(sender, "&e" + l + " damage <tipe> <angka> &7- damage zombie");
        plugin.raw(sender, "&e" + l + " anti <on|off> <pemain> &7- zombie tidak menyerang pemain itu");
        plugin.raw(sender, "&e" + l + " distance <min> <max> &7- jarak spawn dari semua pemain");
        plugin.raw(sender, "&e" + l + " rain <on|off> &7- on: zombie bergerak saat hujan; off: beku jika kena hujan");
        plugin.raw(sender, "&e" + l + " speed <pengali> &7- pengali kecepatan SEMUA tipe");
        plugin.raw(sender, "&e" + l + " types &7- distribusi dan stat tipe");
        plugin.raw(sender, "&e" + l + " clear &7- hapus semua zombie milik plugin");
        plugin.raw(sender, "&e" + l + " reload &7- muat ulang config");
        plugin.raw(sender, "&7Tipe: &fnormal, berlari, runner, tank");
    }

    private void showStatus(CommandSender sender) {
        InfectionManager infection = plugin.infection();
        plugin.raw(sender, "&8==== &cStatus Wabah Zombie &8====");
        String modeText = infection.getMode() == InfectionManager.Mode.MANUAL ? "Manual" : "Auto";
        plugin.raw(sender, "&7Mode: &f" + modeText + " &7| Level siang: &f"
                + infection.getDayMode().name().toLowerCase(Locale.ROOT));
        plugin.raw(sender, "&7Zombie rain: " + (plugin.behavior().isZombiesMoveInRain()
                ? "&aON &7(zombie bergerak saat hujan)" : "&cOFF &7(zombie beku jika kena hujan)")
                + " &7| Pemain anti-zombie: &f" + plugin.anti().size());

        List<World> worlds = plugin.activeWorlds();
        if (worlds.isEmpty()) {
            plugin.raw(sender, "&7Tidak ada dunia aktif yang sedang dimuat.");
            return;
        }
        for (World world : worlds) {
            boolean night = infection.isNight(world);
            boolean bloodMoon = plugin.horde().isBloodMoon(world);
            plugin.raw(sender, "&6" + world.getName() + "&7: hari ke-&f" + (infection.getDay(world) + 1)
                    + " &7(" + (night ? "malam" : "siang") + (world.hasStorm() ? ", hujan" : "") + ")");
            plugin.raw(sender, "  &7Level dasar: &f" + infection.getBaseLevel(world)
                    + " &7| Level sekarang: &f" + infection.getEffectiveLevel(world, night));
            plugin.raw(sender, "  &7Zombie plugin: &f" + plugin.caps().getWorldCount(world)
                    + "&7/&f" + plugin.caps().effectiveGlobalCap(world)
                    + " &7| Antrean spawn: &f" + plugin.horde().queueSize());
            plugin.raw(sender, "  &7Blood Moon: " + (bloodMoon ? "&c&lAKTIF" : "&atidak aktif"));
        }
    }

    // ------------------------------------------------------------------
    // Level, mode, horde, speed global
    // ------------------------------------------------------------------

    private void setLevel(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.send(sender, "&cPemakaian: /zombie level <1-10>");
            return;
        }
        int level;
        try {
            level = Integer.parseInt(args[1]);
        } catch (NumberFormatException ex) {
            plugin.send(sender, "&cLevel harus berupa angka 1-10.");
            return;
        }
        if (level < 1 || level > InfectionManager.MAX_LEVEL) {
            plugin.send(sender, "&cLevel harus antara 1 dan " + InfectionManager.MAX_LEVEL + ".");
            return;
        }
        plugin.infection().setLevel(level);
        if (plugin.infection().getMode() == InfectionManager.Mode.MANUAL) {
            plugin.send(sender, "&aLevel tetap (manual) diatur ke &f" + level + "&a.");
        } else {
            plugin.send(sender, "&aLevel awal (auto) diatur ke &f" + level
                    + "&a; hitungan hari dimulai dari sekarang.");
        }
    }

    private void setMode(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.send(sender, "&cPemakaian: /zombie mode <manual|auto>");
            return;
        }
        String value = args[1].toLowerCase(Locale.ROOT);
        switch (value) {
            case "manual" -> {
                plugin.infection().setMode(InfectionManager.Mode.MANUAL);
                plugin.send(sender, "&aMode diganti ke &fmanual&a (level tetap "
                        + plugin.infection().getManualLevel() + ").");
            }
            case "auto" -> {
                plugin.infection().setMode(InfectionManager.Mode.AUTO);
                plugin.send(sender, "&aMode diganti ke &fauto&a (mulai level "
                        + plugin.infection().getAutoStartLevel() + ", naik 1 level tiap "
                        + plugin.infection().getDaysPerLevel() + " hari).");
            }
            default -> plugin.send(sender, "&cPemakaian: /zombie mode <manual|auto>");
        }
    }

    private void horde(CommandSender sender, String[] args) {
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!action.isEmpty() && !action.equals("start") && !action.equals("stop")) {
            plugin.send(sender, "&cPemakaian: /zombie horde [start|stop]");
            return;
        }

        // Pemain di dunia aktif -> dunianya saja; selain itu -> semua dunia aktif
        List<World> targets = new ArrayList<>();
        if (sender instanceof Player player && plugin.isActiveWorld(player.getWorld())) {
            targets.add(player.getWorld());
        } else {
            targets.addAll(plugin.activeWorlds());
        }
        if (targets.isEmpty()) {
            plugin.send(sender, "&cTidak ada dunia aktif yang sedang dimuat.");
            return;
        }

        for (World world : targets) {
            boolean on = plugin.horde().isBloodMoon(world);
            // Tanpa argumen = bolak-balik (toggle)
            boolean wantStart = action.equals("start") || (action.isEmpty() && !on);
            if (wantStart) {
                if (plugin.horde().forceStart(world)) {
                    plugin.send(sender, "&cBlood Moon dimulai di &f" + world.getName() + "&c (sampai fajar).");
                } else {
                    plugin.send(sender, "&eBlood Moon sudah aktif di &f" + world.getName() + "&e.");
                }
            } else {
                if (plugin.horde().forceStop(world)) {
                    plugin.send(sender, "&aBlood Moon dihentikan di &f" + world.getName() + "&a.");
                } else {
                    plugin.send(sender, "&eBlood Moon tidak sedang aktif di &f" + world.getName() + "&e.");
                }
            }
        }
    }

    private void setSpeed(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.send(sender, "&cPemakaian: /zombie speed <pengali>  (contoh: 1.0, 1.2, 1.5)");
            return;
        }
        Double value = parseNumber(args[1]);
        if (value == null || value < 0.1 || value > 5.0) {
            plugin.send(sender, "&cPengali harus angka antara 0.1 dan 5.0.");
            return;
        }
        plugin.getConfig().set("speed.global-multiplier", value);
        plugin.saveAndApply();
        int n = plugin.types().refreshExisting(null);
        plugin.send(sender, "&aPengali kecepatan semua tipe diatur ke &f" + format(value)
                + "&a (" + n + " zombie yang ada ikut diperbarui).");
    }

    // ------------------------------------------------------------------
    // Pengaturan per tipe: size, run, damage, spawn
    // ------------------------------------------------------------------

    /** /zombie <size|run|damage> <tipe> <angka> */
    private void setTypeStat(CommandSender sender, String[] args, String label, String configKey,
                             double min, double max, String unit) {
        if (args.length < 3) {
            plugin.send(sender, "&cPemakaian: /zombie " + label + " <tipe> <angka>   &7Tipe: "
                    + String.join(", ", plugin.types().ids()));
            return;
        }
        ZombieTypeManager.ZombieType type = plugin.types().find(args[1]);
        if (type == null) {
            plugin.send(sender, "&cTipe '" + args[1] + "' tidak dikenal. Pilihan: "
                    + String.join(", ", plugin.types().ids()));
            return;
        }
        Double value = parseNumber(args[2]);
        if (value == null || value < min || value > max) {
            plugin.send(sender, "&cNilai harus angka antara " + format(min) + " dan " + format(max) + ".");
            return;
        }
        plugin.getConfig().set("types." + type.id() + "." + configKey, value);
        plugin.saveAndApply();
        int n = plugin.types().refreshExisting(type.id());
        plugin.send(sender, "&aZombie &f" + type.name() + "&a: " + label + " diatur ke &f" + format(value)
                + unit + "&a (" + n + " zombie yang ada ikut diperbarui).");
    }

    /** /zombie spawn <tipe> <persen> */
    private void setSpawnChance(CommandSender sender, String[] args) {
        if (args.length < 3) {
            plugin.send(sender, "&cPemakaian: /zombie spawn <tipe> <persen>   &7Tipe: "
                    + String.join(", ", plugin.types().ids()));
            return;
        }
        ZombieTypeManager.ZombieType type = plugin.types().find(args[1]);
        if (type == null) {
            plugin.send(sender, "&cTipe '" + args[1] + "' tidak dikenal. Pilihan: "
                    + String.join(", ", plugin.types().ids()));
            return;
        }
        Double percent = parseNumber(args[2]);
        if (percent == null || percent < 0.0 || percent > 100.0) {
            plugin.send(sender, "&cPersen harus angka antara 0 dan 100.");
            return;
        }
        plugin.types().setChancePercent(type.id(), percent);
        plugin.saveAndApply();

        StringBuilder sb = new StringBuilder();
        for (ZombieTypeManager.ZombieType t : plugin.types().all()) {
            if (sb.length() > 0) sb.append("&7, ");
            sb.append("&f").append(t.name()).append(" &e").append(format(t.chance())).append("%");
        }
        plugin.send(sender, "&aPeluang &f" + type.name() + "&a diatur ke &f" + format(percent)
                + "%&a; tipe lain menyesuaikan. Distribusi sekarang: " + sb);
    }

    private void showTypes(CommandSender sender) {
        plugin.raw(sender, "&8==== &cTipe Zombie &8====");
        for (ZombieTypeManager.ZombieType t : plugin.types().all()) {
            plugin.raw(sender, "&6" + t.name() + " &7- peluang &f" + format(t.chance()) + "%"
                    + "&7, kecepatan &f" + format(t.speed()) + "x"
                    + "&7, HP &f" + format(t.health())
                    + "&7, damage &f" + format(t.damage())
                    + "&7, KB resist &f" + format(t.knockback())
                    + "&7, ukuran &f" + format(t.scale())
                    + "&7, siang hari: " + (t.sunImmune() ? "&aKEBAL" : "&cTERBAKAR"));
        }
    }

    // ------------------------------------------------------------------
    // anti, distance, rain
    // ------------------------------------------------------------------

    /** /zombie anti <on|off> <pemain> */
    private void setAnti(CommandSender sender, String[] args) {
        if (args.length < 3) {
            plugin.send(sender, "&cPemakaian: /zombie anti <on|off> <pemain>");
            return;
        }
        Boolean on = parseOnOff(args[1]);
        if (on == null) {
            plugin.send(sender, "&cGunakan 'on' atau 'off'. Pemakaian: /zombie anti <on|off> <pemain>");
            return;
        }

        UUID id;
        String name;
        Player online = Bukkit.getPlayerExact(args[2]);
        if (online != null) {
            id = online.getUniqueId();
            name = online.getName();
        } else {
            // [RISIKO API] Bukkit#getOfflinePlayerIfCached (Paper). Hanya menemukan pemain yang pernah login.
            OfflinePlayer offline = Bukkit.getOfflinePlayerIfCached(args[2]);
            if (offline == null) {
                plugin.send(sender, "&cPemain '" + args[2] + "' tidak ditemukan (belum pernah masuk server?).");
                return;
            }
            id = offline.getUniqueId();
            name = offline.getName() != null ? offline.getName() : args[2];
        }

        plugin.anti().set(id, on);
        if (on) {
            plugin.send(sender, "&aAnti zombie &2ON&a untuk &f" + name + "&a: zombie tidak akan menyerangnya.");
        } else {
            plugin.send(sender, "&aAnti zombie &cOFF&a untuk &f" + name + "&a: zombie bisa menyerangnya lagi.");
        }
    }

    /** /zombie distance <min> <max>  -> jarak spawn zombie tambahan dari SEMUA pemain */
    private void setDistance(CommandSender sender, String[] args) {
        if (args.length < 3) {
            plugin.send(sender, "&cPemakaian: /zombie distance <min> <max>   (contoh: /zombie distance 40 50)");
            return;
        }
        Double min = parseNumber(args[1]);
        Double max = parseNumber(args[2]);
        if (min == null || max == null || min < 1.0 || max <= min || max > 128.0) {
            plugin.send(sender, "&cAngka harus valid: min >= 1, max > min, max <= 128.");
            return;
        }
        // Berlaku untuk spawn biasa dan Blood Moon
        plugin.getConfig().set("spawn-distance.min", min);
        plugin.getConfig().set("spawn-distance.max", max);
        plugin.getConfig().set("blood-moon.spawn-distance.min", min);
        plugin.getConfig().set("blood-moon.spawn-distance.max", max);
        plugin.saveAndApply();
        plugin.send(sender, "&aJarak spawn zombie diatur ke &f" + format(min) + " - " + format(max)
                + " blok&a dari semua pemain (termasuk saat Blood Moon).");
    }

    /** /zombie rain <on|off> */
    private void setRain(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.send(sender, "&cPemakaian: /zombie rain <on|off>");
            return;
        }
        Boolean on = parseOnOff(args[1]);
        if (on == null) {
            plugin.send(sender, "&cGunakan 'on' atau 'off'. Pemakaian: /zombie rain <on|off>");
            return;
        }
        plugin.getConfig().set("zombie-rain.move-in-rain", on);
        plugin.saveAndApply();
        if (on) {
            plugin.send(sender, "&aZombie rain &2ON&a: zombie tetap bergerak walau terkena hujan.");
        } else {
            plugin.send(sender, "&aZombie rain &cOFF&a: zombie yang terkena hujan (langit terbuka, bukan air) "
                    + "tidak bisa bergerak sama sekali.");
        }
    }

    // ------------------------------------------------------------------
    // clear
    // ------------------------------------------------------------------

    private void clearZombies(CommandSender sender) {
        int removed = 0;
        for (World world : Bukkit.getWorlds()) {
            for (Zombie zombie : world.getEntitiesByClass(Zombie.class)) {
                if (plugin.types().isPluginZombie(zombie)) {
                    zombie.remove();
                    removed++;
                }
            }
        }
        plugin.horde().clearQueue();
        plugin.send(sender, "&aMenghapus &f" + removed + "&a zombie milik plugin dan mengosongkan antrean spawn.");
    }

    // ------------------------------------------------------------------
    // Utilitas
    // ------------------------------------------------------------------

    /** Angka desimal; menerima koma, dan tanda % di belakang. Null jika tidak valid. */
    private static Double parseNumber(String text) {
        try {
            String cleaned = text.trim().replace(',', '.');
            if (cleaned.endsWith("%")) cleaned = cleaned.substring(0, cleaned.length() - 1);
            double value = Double.parseDouble(cleaned);
            return Double.isNaN(value) || Double.isInfinite(value) ? null : value;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** on/off (juga true/false, 1/0). Null jika tidak valid. */
    private static Boolean parseOnOff(String text) {
        return switch (text.toLowerCase(Locale.ROOT)) {
            case "on", "true", "1", "aktif" -> Boolean.TRUE;
            case "off", "false", "0", "mati" -> Boolean.FALSE;
            default -> null;
        };
    }

    private static String format(double value) {
        if (value == Math.rint(value)) return String.valueOf((long) value);
        return String.format(Locale.ROOT, "%.2f", value);
    }

    // ------------------------------------------------------------------
    // Tab completion
    // ------------------------------------------------------------------

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission(PERM_ADMIN);
        boolean status = sender.hasPermission(PERM_STATUS);

        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (admin || (sub.equals("status") && status)) options.add(sub);
            }
            return filter(options, args[0]);
        }
        if (!admin) return List.of();

        String sub = args[0].toLowerCase(Locale.ROOT);

        if (args.length == 2) {
            return switch (sub) {
                case "level" -> filter(List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10"), args[1]);
                case "mode" -> filter(List.of("manual", "auto"), args[1]);
                case "horde" -> filter(List.of("start", "stop"), args[1]);
                case "speed" -> filter(List.of("0.8", "1.0", "1.2", "1.5", "2.0"), args[1]);
                case "size", "run", "spawn", "damage" -> filter(plugin.types().ids(), args[1]);
                case "anti", "rain" -> filter(List.of("on", "off"), args[1]);
                case "distance" -> filter(List.of("30", "40", "50"), args[1]);
                default -> List.of();
            };
        }
        if (args.length == 3) {
            return switch (sub) {
                case "size" -> filter(List.of("0.8", "1.0", "1.3", "1.5", "2.0"), args[2]);
                case "run" -> filter(List.of("0.9", "1.0", "1.4", "1.8", "2.0"), args[2]);
                case "spawn" -> filter(List.of("5", "10", "25", "40", "50"), args[2]);
                case "damage" -> filter(List.of("2", "3", "6", "10"), args[2]);
                case "distance" -> filter(List.of("50", "60", "80"), args[2]);
                case "anti" -> {
                    List<String> names = new ArrayList<>();
                    for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
                    yield filter(names, args[2]);
                }
                default -> List.of();
            };
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(lower)) result.add(option);
        }
        return result;
    }
}
