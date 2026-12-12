# ZombieApocalypse

Plugin Paper (Java 25, Paper 26.3) yang mengubah dunia menjadi apocalypse zombie:
zombie sangat banyak, sebagian besar berlari, mengejar dari jauh, dan tidak terbakar matahari.

## Build

Syarat: **JDK 25** (JAVA_HOME menunjuk ke JDK 25).

```bash
# Sekali saja (butuh Gradle terpasang) untuk membuat gradle-wrapper.jar:
gradle wrapper --gradle-version 9.1.0

# Build
./gradlew build            # Windows: gradlew.bat build
```

Hasil: `build/libs/ZombieApocalypse-1.0.0.jar`

Tanpa Gradle lokal: push ke GitHub, workflow `.github/workflows/build.yml` akan membangun jar otomatis
(lihat tab Actions -> Artifacts).

## Pasang

1. Salin jar ke folder `plugins/` server Paper 26.3.
2. Restart server (jangan `/reload`).
3. Edit `plugins/ZombieApocalypse/config.yml`, lalu `/zombieapoc reload`.

## Command

`/zombie` (alias `/zb`) dan `/zombieapoc` (alias `/zapoc`) sama persis.

| Command | Fungsi |
|---|---|
| `/zombie status` | level, mode, hari, jumlah zombie, Blood Moon, status hujan |
| `/zombie size <tipe> <angka>` | ukuran zombie (1.0 = normal) |
| `/zombie run <tipe> <pengali>` | kecepatan zombie (1.0 = kecepatan dasar) |
| `/zombie spawn <tipe> <persen>` | peluang tipe muncul; tipe lain otomatis menyesuaikan sampai total 100% |
| `/zombie damage <tipe> <angka>` | damage zombie |
| `/zombie anti <on\|off> <pemain>` | zombie tidak akan menyerang pemain itu |
| `/zombie distance <min> <max>` | jarak spawn zombie dari semua pemain (blok) |
| `/zombie rain <on\|off>` | on: zombie bergerak walau hujan; off: zombie yang terkena hujan membeku |
| `/zombie level <1-10>` | manual: level tetap; auto: level awal |
| `/zombie mode <manual\|auto>` | ganti mode level |
| `/zombie horde [start\|stop]` | paksa / hentikan Blood Moon |
| `/zombie speed <pengali>` | pengali kecepatan SEMUA tipe |
| `/zombie types` | distribusi dan stat tipe |
| `/zombie clear` | hapus semua zombie milik plugin |
| `/zombie reload` | muat ulang config |

Tipe: `normal`, `berlari`, `runner`, `tank`.

Permission: `zombieapoc.admin` (semua, default op), `zombieapoc.status` (hanya status, default semua pemain).

## Perilaku

- **Siang** (pagi sampai sore): zombie mencari tempat teduh dari matahari. Jika ada pemain dalam 15 blok, zombie menyerang.
- **Cahaya**: zombie hanya muncul di tempat gelap (tanpa obor/lampu/matahari).
- **Hujan**: zombie tetap muncul. Jika `zombie rain off`, zombie yang terkena hujan (langit terbuka, bukan air) tidak bisa bergerak sama sekali; yang berteduh bergerak normal.
