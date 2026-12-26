# Anima

**Launcher untuk head unit Android, untuk mobil apa saja.** Mobilmu sendiri dalam 3D, peta dengan panduan belok, musik, aplikasi berdampingan, dan isi sensor mobil dalam satu layar yang pas di semua ukuran.

[English](README.md) · [Petakan mobilmu](docs/SENSORS.md) · [Semua dokumentasi](#dokumentasi)

![Layar utama malam hari](docs/images/home.webp)

| Saat jalan | Kondisi mobil |
|---|---|
| ![Peta di samping jalan 3D](docs/images/drive.webp) | ![Tekanan ban, suhu, dan bensin di sekeliling mobil 3D](docs/images/car.webp) |
| **Parkir dan 360** | **Setelan di samping peta** |
| ![Kamera belakang, tampilan dari atas, dan jarak](docs/images/parking.webp) | ![Memilih mobil, model, dan warnanya](docs/images/settings.webp) |

## Yang bisa dilakukan

- **Mobilmu dalam 3D.** Ada enam model bawaan, atau pakai `.glb` sendiri. Pintu, lampu, roda, dan setir bergerak mengikuti mobil aslinya.
- **Membaca mobil.** Lewat CAN box, Android Automotive, OBD-II, broadcast head unit, atau komputer kecil di CAN bus. Anima hanya membaca dan tidak pernah menulis ke CAN bus.
- **Navigasi** tanpa akun, bisa juga tanpa internet: jalan di 236 negara lengkap dengan lajur, flyover, dan underpass, serta suara. Rambu dan gerbang tol berupa paket per negara; milik Indonesia sudah ada di dalamnya.
- **Sampai lima tampilan berdampingan**: peta, musik, AC, dan aplikasi lain, juga di Android 12 ke atas.
- **Kartu, dock, tombol setir, satuan, tema, dan logo pembuka** bisa diatur sendiri. Transmisi otomatis atau manual, setir kiri atau kanan.
- **Tetap jalan di head unit lambat.** Grafis dari *Hemat* sampai *Tinggi*, dipilih otomatis. Android 6 ke atas, ARM dan x86, 32 dan 64 bit, layar lebar, kotak, maupun tegak.
- **Mundur dengan mobil 3D yang sama.** Mobil berputar sampai terlihat dari atas, dengan jarak sensor dan gambar 360 di sekelilingnya serta kamera belakang di sampingnya. Saat sein menyala, kamera samping muncul di atas mobil, di sisi pengemudi. Ada juga dashcam.

## Memasang

1. Unduh APK dari [Releases](../../releases/latest). `universal` jalan di semua head unit; yang lebih kecil untuk `arm64-v8a` (kebanyakan unit sejak 2019), `armeabi-v7a`, `x86_64`, dan `x86`.
2. Salin ke stik USB lalu buka dari pengelola berkas head unit, atau pasang dari komputer: `adb install -r anima-universal.apk`
3. Buka Anima. Ia menanyakan mobil, sisi setir, dan negaramu.
4. Kalau cocok, jadikan layar utama di *Setelan → Aplikasi*. Bila suatu saat Anima gagal terbuka tiga kali berturut-turut, launcher bawaan head unit kembali dengan sendirinya.
5. Versi baru datang dari rilis yang sama: *Setelan → Tentang* memberi tahu kalau ada, menampilkan yang berubah, lalu memasangnya.

Untuk melihat-lihat tanpa mobil, nyalakan *Mode demo* di *Setelan → Mobil*.

### Nyalakan debugging ADB

**Lakukan ini dulu kalau mau memakai sensor atau aplikasi berdampingan.** ADB adalah cara termudah untuk mendengar semua yang diketahui head unit tentang mobil, dan Android yang lebih baru hanya mengizinkan aplikasi lain tampil di dalam launcher lewat ADB.

1. Di head unit: *Setelan → Tentang → ketuk **Nomor build** tujuh kali*. Sebagian merek meminta kode; penjualnya tahu.
2. *Opsi pengembang → **Debugging USB***, dan *Debugging nirkabel* atau *ADB lewat jaringan* bila ada.
3. Di komputer dengan Wi-Fi yang sama dan [platform-tools](https://developer.android.com/tools/releases/platform-tools):
   ```
   adb connect 192.168.1.50:5555
   adb shell pm grant id.anima android.permission.READ_LOGS
   ```
   dengan alamat head unit-mu. Baris kedua mengizinkan Anima membaca CAN box di log sistem.

Anima juga menuntun ke sana: *Setelan → Sensor → Petakan dengan AI lewat ADB*. Pemetaan butuh komputer; di launcher sendiri tidak ada layar pemetaan.

> Biarkan debugging jaringan menyala hanya di jaringan milikmu sendiri. Siapa pun di jaringan itu bisa menjangkau head unit.

## Memetakan mobilmu

Lihat dulu apakah sudah ada yang mengerjakannya: *Setelan → Mobil → Ganti*. Di situ juga ada mobil yang didaftar aplikasi CAN bawaan head unit NWD dan FYT, dibaca seperti cara aplikasi itu membacanya dan [belum dicoba di mobil](docs/SENSORS.md#cars-from-the-head-units-own-list). Kalau belum, butuh sekitar satu malam:

```
python tools/probe.py doctor        # semuanya tersambung?
python tools/probe.py scan          # siapa yang bicara saat pintu dibuka?
python tools/probe.py record door_fl off
python tools/probe.py record door_fl on
python tools/probe.py find door_fl
```

[docs/SENSORS.md](docs/SENSORS.md) menjelaskan setiap langkahnya. **Bersama asisten AI** seperti Claude Code, buka folder ini lalu bilang *"petakan mobilku"*. Ia mengikuti [docs/AI_MAPPING.md](docs/AI_MAPPING.md): memintamu membuka pintu atau memindah gigi, menunjukkan hasilnya, dan tidak menyimpan apa pun sebelum kamu setuju.

Yang tidak ada di mobilmu dimatikan, bukan dihapus. Yang belum punya tempat di Anima mendapat kartunya sendiri.

## Dokumentasi

Panduannya ditulis dalam bahasa Inggris supaya bisa dipakai semua orang.

| | |
|---|---|
| [SENSORS](docs/SENSORS.md) | membaca log, sensor, dan CAN bus |
| [AI_MAPPING](docs/AI_MAPPING.md) | hal yang sama bersama AI |
| [PROFILES](docs/PROFILES.md) | berkas yang menggambarkan sebuah mobil |
| [MODELS](docs/MODELS.md) | model 3D sendiri |
| [CAMERAS](docs/CAMERAS.md) | kamera, 360, sensor parkir |
| [STEERING_KEYS](docs/STEERING_KEYS.md) | tombol setir |
| [COUNTRIES](docs/COUNTRIES.md) | jalan dan rambu tanpa internet |
| [DASHCAM](docs/DASHCAM.md) | rekaman dan insiden |
| [PERFORMANCE](docs/PERFORMANCE.md) | head unit lambat |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | susunan kodenya |
| [RELEASING](docs/RELEASING.md) | kunci tanda tangan dan rilis |
| [Katalog](catalog/README.md) | membagikan mobilmu |

## Membangun dari sumber

JDK 17 atau lebih baru dan Android SDK (platform 36):

```
git clone https://github.com/nazrielnr/anima.git
cd anima
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-universal-debug.apk
adb shell am start -n id.anima/.HomeActivity --ez demo true
```

Di Windows, `gradlew.bat`. Tes: `./gradlew testDebugUnitTest lintDebug`.

## Yang sudah dan belum dicoba

Anima berawal dari launcher untuk Chevrolet Trax (head unit NWD, Android 10) dan Geely EX2 (head unit pabrik); sensor keduanya sudah dibandingkan dengan panel instrumen. Versi universalnya sudah dicoba di emulator Android 14 dalam banyak ukuran layar, dengan mobil tiruan. Laporan dari head unit asli sangat ditunggu, terutama soal kamera, tombol setir, dan Android 6 sampai 9.

## Keselamatan

Atur dan petakan hanya saat mobil berhenti. Kecepatan, jarak, dan peringatan di Anima hanya alat bantu; yang berlaku tetap panel instrumen mobil dan matamu sendiri.

## Privasi

Tanpa akun, tanpa iklan, tanpa statistik. Pencarian tempat bertanya ke [Photon](https://photon.komoot.io), cuaca ke [Open-Meteo](https://open-meteo.com), peta ke [OpenFreeMap](https://openfreemap.org), data jalan ke [BRouter](https://brouter.de). Mereka menerima yang diperlukan untuk menjawab, misalnya tempat di peta. Selebihnya tetap di head unit.

## Ikut membantu

Mobil yang sudah dipetakan, terjemahan, model, dan kode: [CONTRIBUTING.md](CONTRIBUTING.md).

## Lisensi

[Apache License 2.0](LICENSE). Pemetaan di katalog berlisensi [CC0](https://creativecommons.org/publicdomain/zero/1.0/). Data peta © kontributor OpenStreetMap (ODbL). Semua yang dibuat orang lain tercantum di [THIRD_PARTY.md](THIRD_PARTY.md). Nama dan logo merek mobil milik pemiliknya masing-masing; Anima tidak berhubungan dengan mereka.
