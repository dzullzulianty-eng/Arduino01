# NOVAL Robot Lab — Native Android Simulator

NOVAL Robot Lab is a native Android learning simulator for assembling an ESP32-based NOVAL robot. The Android application is drawn with Kotlin and Android Canvas; it is not an HTML/browser application.

## Current development stage: 2.9.0

### Native Android app
- Detailed top-view ESP32 DevKit V1 reference artwork and interactive pin terminals.
- Native OpenGL ES 2.0 3D workbench with one-finger camera orbit, pinch zoom, draggable tray components, direct repositioning of installed components, camera presets, breadboard-hole snapping, rotation, and footprint collision rejection.
- Procedural 3x5 vector silkscreen on the breadboard and ESP32 board: row/column references, rail polarity, header pin labels, plated-pad details, and module identification markings.
- Camera-relative diffuse/specular lighting, subtle rim highlights, and added workbench trim/fastener geometry improve depth cues while keeping the renderer compatible with OpenGL ES 2.0 devices.
- Interactive 3D jumper wires, continuity checks, persistent assembly state, and responsive virtual component behavior.
- Native NOVAL Sketch IDE accepts normal Arduino C++ source. FULL C++ MCU opens the Wokwi ESP32 firmware simulator; EKSPOR PROYEK ZIP packages sketch, circuit diagram, library list, and custom chip files. The Kotlin GPIO engine remains a clearly labelled fast-preview subset, not a full C++ compiler.
- 2D module artwork: SSD1306 OLED, HC-SR04 ultrasonic sensor, SG90 micro servo, three-pin active buzzer module, regulated 5 V supply, 5 mm LED, 2N2222 NPN transistor, four-pin tactile pushbutton, and a polarized 100 µF C1 electrolytic capacitor.
- A tappable mini breadboard model with 15 numbered columns, rows A–E and F–J, upper and lower power rails, and individually selectable holes.
- Internal breadboard electrical groups: A–E holes within one numbered column are connected; F–J holes in the same column are connected separately; the center trench isolates the two banks.
- Power rails are represented as independent top/bottom positive/negative rails, each split at the midpoint (between columns 7 and 8). A rail segment is not assumed to connect through the break.
- Place R1 (1 kΩ), R2 (1.5 kΩ), R3 (1 kΩ LED current limiter), and optional R4 (1 kΩ NPN base resistor) directly across two chosen breadboard holes. The app rejects a resistor whose two legs are on the same electrical strip.
- Virtual jumper wires connect board pins, module terminals, and individual breadboard holes. The electrical checker resolves wire connections together with breadboard strip topology.
- The checker reports missing nets, shorts between separate circuit nets, and an incorrect/incomplete HC-SR04 ECHO divider arrangement. Optional LED wiring is checked only after the learner starts using the LED/R3; optional pushbutton wiring is checked only after a button terminal is connected.
- The SIMULASI tab includes a virtual LED indicator and GPIO33 pushbutton control; the virtual button uses active-low INPUT_PULLUP logic.
- SIMULASI screen with virtual distance input, OLED-like output, servo angle, buzzer state, and behavior log.

## v2.6.0 — Silkscreen PCB dan detail komponen 3D

- Breadboard kini menampilkan label baris A–J, nomor kolom 1–15, serta tanda polaritas rail positif/negatif pada permukaan papan.
- ESP32 DevKit menampilkan label pin pada kedua sisi header sesuai urutan papan 30-pin yang didokumentasikan, termasuk TX0/RX0, 3V3, GND, dan VIN/5V.
- Pad header memakai lapisan annular berwarna logam, lubang gelap, dan pin emas; model juga mendapat detail jembatan USB-UART, regulator 3.3 V, kaki SMD, dan penanda modul ESP-WROOM-32.
- OLED, HC-SR04, buzzer aktif, modul regulator 5 V, dan servo SG90 mendapat penanda identifikasi pada papan masing-masing. Buzzer memiliki detail ventilasi pada tutupnya; servo mendapat hub tanduk yang lebih jelas; tombol mendapat permukaan aktuator bulat.
- Tulisan dirender dari glyph vektor 3×5 langsung sebagai geometri OpenGL ES 2.0 sehingga tidak memerlukan aset font bitmap atau dependensi grafis tambahan.

**Batas visual v2.6.0:** penanda 3D merupakan silkscreen prosedural untuk keterbacaan dan orientasi belajar, bukan layout PCB hasil reverse-engineering atau file CAD/gerber dari satu varian ESP32 tertentu. Ukuran pad, jalur, posisi komponen SMD, serta warna material bersifat ilustratif. Detail visual ini tidak mengubah konektivitas listrik, urutan pin firmware, atau hasil pemeriksaan rangkaian. Bayangan dinamis, tekstur resolusi tinggi, ambient occlusion, serta model mekanis CAD komponen masih belum tersedia.

## v2.5.0 — Interaksi sentuh dan visualisasi meja kerja 3D

- Komponen yang dipilih dari baki dapat langsung diseret ke area kerja. Komponen yang sudah terpasang dapat disentuh untuk dipilih, lalu diseret untuk dipindahkan tanpa melepas kabel secara otomatis.
- Saat komponen dilepas, posisi diperiksa kembali terhadap batas meja/breadboard, pola kaki disnap ke kisi, dan benturan footprint diuji. Jika posisi tidak valid, komponen dikembalikan ke posisi sebelumnya.
- Gestur satu jari tetap memutar kamera ketika tidak sedang menyeret komponen; gestur dua jari mengatur zoom. Tombol **RESET KAMERA** dan **TAMPIL ATAS** menyediakan sudut pandang cepat.
- Shader OpenGL ES 2.0 memakai pencahayaan difus dan spekular yang mengikuti posisi kamera, ditambah highlight tepi ringan. Meja kerja mendapat trim, sekrup, dan area servis yang lebih jelas.
- Interaksi pemindahan memakai ray casting layar-ke-bidang meja yang sama dengan placement, sehingga gerakan jari diterjemahkan ke koordinat dunia 3D, bukan memakai perpindahan piksel perkiraan.

**Batas visual v2.5.0:** geometri komponen tetap merupakan model edukatif bergaya, bukan scan CAD dari setiap varian komponen. Pencahayaan spekular meningkatkan kedalaman visual tetapi belum merupakan PBR penuh; tekstur material, bayangan dinamis, ambient occlusion, refleksi lingkungan, dan kalibrasi warna/fotometri perangkat belum dimodelkan. Akurasi penempatan tetap bergantung pada ukuran layar, sudut kamera, dan target sentuhan.

## v2.4.0 — ESR kapasitor dan resistansi keluaran GPIO

- Solver transien kini memberi C1 node internal untuk inti dielektrik saat ESR tidak nol. ESR berada seri antara terminal positif luar dan inti kapasitor; kapasitansi dan resistansi kebocoran 1 MΩ berada paralel pada inti dielektrik.
- Model membedakan tegangan terminal Vt, tegangan inti Vc, jatuh tegangan ESR (Vt - Vc), arus kapasitif (C × ΔVc/Δt), arus bocor (Vc/Rleak), arus cabang, daya ESR (Iesr² × Resr), dan energi pada inti (½ × C × Vc²).
- Model C1 memakai ESR ilustratif 2 Ω dan resistansi bocor ilustratif 1 MΩ. Kedua angka adalah parameter latihan generik, bukan spesifikasi atau hasil pengukuran kapasitor fisik.
- Keluaran GPIO mode OUTPUT di dalam solver RC kini menggunakan sumber Thevenin 3.3 V / tegangan PWM rata-rata yang diseri dengan resistansi keluaran nominal ilustratif 40 Ω. GPIO34–39 pada ESP32 klasik ditolak sebagai keluaran karena merupakan pin input-only. Tegangan node rangkaian dapat turun saat beban menarik arus.
- Live Monitor menampilkan tegangan terminal dan inti, arus kapasitif/kebocoran/cabang, jatuh dan daya ESR, serta arus keluaran GPIO maksimum. Arus cabang di atas ambang peringatan simulasi 20 mA memunculkan GPIO_OVERCURRENT; ambang ini adalah diagnostik edukatif, bukan batas aman universal dan bukan pembatas arus fisik.
- Pengujian baru memeriksa penurunan tegangan akibat ESR, perbedaan tegangan terminal dan inti, disipasi ESR, keseimbangan arus cabang (Ibranch = Ic + Ileak), self-discharge saat terminal luar terbuka, dan pengaruh resistansi keluaran GPIO terhadap tegangan beban.

**Batas model v2.4.0:** ESR C1 2 Ω dan resistansi keluaran GPIO 40 Ω bersifat ilustratif. Model tidak mengkalibrasi tiap varian ESP32, drive-strength pin, frekuensi PWM, temperatur, arus transien cepat, current limiting perangkat nyata, ESL, dielectric absorption bertingkat, atau kurva ESR terhadap frekuensi/suhu. Ambang 20 mA hanya menandai peringatan model; arus tidak dijepit dan bukan penilaian keselamatan hardware. Solver tetap merupakan model RC linier Backward Euler, bukan SPICE penuh atau alat ukur.

## v2.3.0 — Kebocoran internal dan pelepasan muatan kapasitor

- Model C1 100 µF kini memiliki jalur kebocoran dielektrik paralel yang direpresentasikan oleh resistansi ekuivalen ilustratif 1 MΩ. Jalur ini ikut dihitung di matriks nodal, bukan hanya ditampilkan sebagai angka.
- Solver memisahkan arus pengisian/pengosongan kapasitor \\(I_C=C\\,\\Delta V/\\Delta t\\) dari arus bocor \\(I_{leak}=V/R_{leak}\\). Energi tersimpan tetap dihitung dari tegangan kapasitor.
- Ketika C1 dilepas dari sumber dan tidak ada jalur pelepasan eksternal, tegangannya sekarang turun perlahan akibat kebocoran internal, bukan tersimpan selamanya. Pada contoh 100 µF, 1 MΩ, dan langkah 1 detik, satu langkah dari 3.3 V menghasilkan sekitar 3.2673 V dengan metode Backward Euler.
- Live Monitor kini menampilkan arus kapasitor (Ic) dan arus kebocoran (Ileak) secara terpisah. Uji regresi mencakup penurunan tegangan, arah kedua arus, kondisi tanpa kebocoran, dan penolakan nilai kebocoran tidak valid.
- Nilai 1 MΩ merupakan parameter edukasi generik untuk menunjukkan self-discharge; bukan spesifikasi semua kapasitor elektrolit dan bukan hasil pengukuran C1 fisik.

**Batas model v2.3.0:** kapasitor masih memakai model kapasitansi ideal dengan satu resistansi bocor paralel. ESR/ESL, dielectric absorption bertingkat, variasi temperatur, toleransi, tegangan kerja per produk, dan kurva leakage yang bergantung pada tegangan/waktu belum dimodelkan. Langkah waktu tetap mengikuti frame Android dan bukan jam real-time.

## v2.2.0 — Solver transien RC dan kapasitor nyata pada breadboard


- Menambahkan komponen C1: kapasitor elektrolit polar 100 µF dengan terminal positif/negatif yang dapat dipasang di breadboard dan dihubungkan memakai jumper.
- Jaringan RC dihitung dari topologi kabel dan strip breadboard yang sama dengan circuit checker, bukan dari perkiraan berdasarkan posisi gambar saja. R1–R4 yang benar-benar ditempatkan menjadi cabang resistif; sumber 3.3 V, 5 V, GND, suplai eksternal yang memiliki common-ground, ECHO sensor, dan GPIO ESP32 yang berada pada mode OUTPUT diperlakukan sebagai sumber node sesuai model yang terdokumentasi.
- Solver menyelesaikan node-node yang saling terhubung bersama-sama menggunakan **Backward Euler** (companion conductance \(C/\Delta t\)). Setiap frame, kapasitor memperbarui tegangan diferensial, arus sesaat \(I=C\,\Delta V/\Delta t\), dan energi tersimpan \(E=\frac12CV^2\).
- Muatan kapasitor dipertahankan ketika kabel diubah atau sumber dilepas. C1 juga menyimpan tegangan terakhir ke penyimpanan aplikasi agar sesi yang dibuka ulang tidak selalu memulai dari nol. Reset semua menghapus kondisi awal tersimpan.
- Level `digitalWrite()` HIGH/LOW menjadi sumber GPIO 3.3 V/0 V pada rangkaian RC. `analogWrite()` dan `tone()` direduksi menjadi tegangan rata-rata duty-cycle; frekuensi PWM, ripple, dan switching edge individual belum dihitung. Jika output GPIO disingkat ke sumber dengan level berbeda, solver mendeteksi source conflict dan menonaktifkan status operasi C1.
- Live Monitor menunjukkan status OPEN/FLOATING/CHARGING/DISCHARGING/HOLDING/REVERSED/OVER_VOLTAGE/POWER_FAULT/INVALID, tegangan, arus, energi C1, dan langkah integrasi aktual per frame. Rating maksimum model C1 adalah 6.3 V; polaritas terbalik diberi peringatan.
- Ditambahkan tes untuk pengisian RC, pengosongan, retensi muatan, dua kapasitor dalam satu jaringan, node floating, kapasitor bypass, nilai tidak valid, dan batas langkah waktu.

**Batas model transien v2.2.0:** solver mendukung jaringan resistor-kapasitor linier dan sumber ideal dengan metode Backward Euler. Metode ini stabil untuk jaringan RC pasif tetapi memiliki numerical damping; resolusi waktu mengikuti frame Android yang tidak real-time dan langkah per frame dibatasi maksimum 50 ms. ESR/ESL, dielectric absorption, leakage, toleransi, temperatur, inrush parasitik, induktor, dioda/transistor nonlinear terintegrasi, dan SPICE/MNA lengkap belum ada. Kapasitor C1 merupakan model ilustratif 100 µF / 6.3 V, bukan datasheet dari komponen yang sudah diukur.

### Contoh latihan RC C1 100 µF

1. Pilih **Kapasitor C1 • 100µF** dari baki komponen, lalu letakkan pada dua kolom breadboard yang berbeda.
2. Pilih resistor **R3 1kΩ**, letakkan pada lubang/strip yang terpisah; hubungkan GPIO/rail **3V3 → R3 → C1 (+)** dengan jumper.
3. Hubungkan **C1 (-) → GND ESP32**. Pastikan kaki + dan - kapasitor berada pada node yang berbeda.
4. Untuk kontrol dari kode, gunakan GPIO25 sebagai sumber 0/3.3 V: GPIO25 → R3 → C1 (+), lalu C1 (-) → GND. Dalam mode OUTPUT, nilai HIGH/LOW dari sketch menjadi sumber listrik bagi solver RC.
5. Buka **KODE → LIVE GPIO / CIRCUIT MONITOR**. Tegangan C1 akan naik bertahap ketika GPIO25 HIGH; saat GPIO25 LOW, C1 melepaskan muatan melalui R3. Monitor menunjukkan tegangan, arus dan energi yang berubah seiring waktu.
6. Untuk contoh otomatis, sketch dapat mengganti HIGH dan LOW dengan `delay(1000)`. PWM `analogWrite()`/ `tone()` memakai tegangan rata-rata pada model RC ini; switching ripple dan edge PWM individual belum diselesaikan.
7. Untuk melihat pelepasan setelah sumber dilepas, putus jumper GPIO25. Jika resistor pelepas eksternal tidak terpasang, C1 tetap melepaskan muatan perlahan melalui resistansi kebocoran internal model 1 MΩ; jika resistor pelepas dipasang, pelepasan gabungan akan lebih cepat.

Ini adalah contoh jaringan RC sederhana. Pastikan rangkaian nyata memiliki resistor pembatas/pelepasan yang sesuai sebelum menguji kapasitor fisik.

## v2.1.0 — Respons gerak servo dan gelombang buzzer

- Perintah `Servo.write()` / `servoWrite()` kini menjadi **target posisi**, bukan rotasi instan. Tanduk SG90 bergerak bertahap berdasarkan jam monotonik Android, terpisah dari kecepatan putaran `loop()`; ketika tab 3D dilanjutkan setelah jeda, delta waktu dibatasi agar tanduk tidak melompat jauh.
- Model servo memetakan 0–180° ke pulsa generik 500–2500 µs dengan periode frame 20 ms (50 Hz). Sudut aktual, target, lebar pulsa, estimasi waktu tersisa, dan status MOVING/HOLDING/OPEN/POWER_FAULT tersedia pada Live Monitor.
- Model kecepatan gerak edukatif memakai 500°/detik (sekitar 60° dalam 120 ms). Kalibrasi SG90 nyata dapat berbeda menurut tegangan, beban, varian, deadband, batas mekanis, dan kondisi gear; angka ini tidak menggantikan datasheet atau pengukuran unit fisik.
- `tone(pin, frequency)` kini memiliki model gelombang kotak 50%: frekuensi sinyal, periode, waktu HIGH/LOW, dan pemeriksaan rentang 1–20.000 Hz. Monitor membedakan perintah TONE, digital HIGH, OFF, OPEN, POWER FAULT, dan frekuensi di luar rentang model.
- Modul pada meja kerja adalah **buzzer aktif**. Gelombang GPIO adalah karakteristik sinyal kendali; osilator internal buzzer aktif menentukan nada akustiknya. NOVAL belum menghasilkan atau mengukur suara, SPL, pitch aktual, respons piezo, atau bentuk gelombang analog di terminal fisik.
- Unit test baru mengunci pemetaan pulsa servo, pembatasan sudut, kecepatan gerak, waktu tempuh, periode frame, frekuensi buzzer, siklus HIGH/LOW, dan kondisi input yang tidak valid.

**Batas model aktuator v2.1.0:** gerak servo berupa pendekatan sudut linier dengan kecepatan nominal tetap; belum menghitung torsi, inersia, beban, arus stall, tegangan drop, backlash, jitter PWM, batas mekanis per unit, atau kontrol posisi tertutup. Gelombang buzzer adalah model logika ideal dan tidak menghasilkan audio. Hasil simulasi bukan pengukuran hardware.

## v2.0.0 — Model semikonduktor LED dan transistor NPN

- LED tidak lagi menggunakan duty PWM sebagai brightness langsung. Jalur LED langsung GPIO25 → R3 1 kΩ → LED → GND menghitung arus puncak, arus rata-rata, tegangan maju, daya LED, daya R3, dan peringatan arus berlebih.
- Jalur driver NPN memakai topologi yang benar: suplai eksternal +5 V → R3 → LED → kolektor NPN → emitor/GND, dengan basis GPIO27 melalui R4 1 kΩ. Jalur hanya aktif bila GND suplai eksternal benar-benar tersambung ke GND ESP32.
- Model LED memakai pendekatan piecewise-linear (tegangan maju dan resistansi dinamis). Model NPN menggunakan tegangan basis-emitor, beta arus, dan tegangan saturasi untuk membedakan OFF, ACTIVE, dan SATURATED.
- PWM mempertahankan arus puncak pulsa dan menurunkan arus rata-rata serta daya sesuai duty cycle. Visual LED 3D mengikuti arus rata-rata yang dihitung, bukan sekadar level GPIO.
- Live Monitor menampilkan arus/tegangan/ daya LED, arus basis dan kolektor, VCE transistor, status operasi, dan peringatan overcurrent.
- Ditambahkan unit test untuk karakteristik LED, duty PWM, tegangan maju, rating arus, bias basis, daerah aktif dan saturasi NPN, serta input listrik tidak valid.

**Batas model semikonduktor v2.0.0:** LED dan NPN merupakan model piecewise-linear edukatif, bukan kurva Shockley penuh atau transistor SPICE. Variasi warna LED, suhu junction, beta terhadap arus/suhu, storage charge, switching delay, SOA, thermal runaway, toleransi komponen, dan respons frekuensi belum dimodelkan. Perkiraan brightness dinormalisasi terhadap arus nominal model, bukan lumen/candela terukur. Jangan gunakan sebagai dasar keselamatan atau desain perangkat keras tanpa verifikasi komponen nyata.

## v1.9.0 — Runtime terpisah dan sensor HC-SR04 berbasis waktu

- Sketch `setup()` dan `loop()` kini dieksekusi pada worker thread tersendiri, bukan Android UI thread. Perintah RUN menjadwalkan setup; indikator editor mengikuti status STARTING/RUNNING/STOPPED/ERROR, dan RUNNING baru muncul setelah `setup()` berhasil. STOP membatalkan generasi runtime yang sedang berjalan agar callback lama tidak memulai loop kembali.
- `millis()`, `micros()`, `delay()`, `delayMicroseconds()`, pulsa TRIG, dan waktu ECHO menggunakan satu jam monotonik. Delay pada `setup()` juga dihormati sebelum `loop()` pertama. Waktu tunggu dalam satu putaran dijumlahkan pada presisi mikrodetik dan baru dibulatkan sekali saat worker dijadwalkan kembali.
- HC-SR04 menghitung lebar ECHO dari waktu tempuh pulang-pergi suara dengan pendekatan kecepatan bunyi udara `331.3 + 0.606 × suhu(°C)` m/s. Rentang model nominal 2–400 cm; slider suhu -10 sampai 50 °C mengubah waktu pantulan. `pulseIn()` mengembalikan 0 saat sensor tidak tersambung, trigger tidak valid, target di luar rentang, atau timeout habis.
- `pinMode(INPUT_PULLUP)` sekarang memulai pin pada HIGH, `INPUT_PULLDOWN` pada LOW, `OUTPUT` pada LOW, dan `INPUT` melepaskan level internal tersimpan. Pengujian regresi ditambahkan untuk mengunci perilaku ini.
- CI menambah uji jam monotonik, akumulasi delay, rentang sensor, variasi suhu, timeout, dan level awal GPIO.

**Batas real-time v1.9.0:** Android bukan sistem real-time; penjadwalan worker memiliki resolusi praktis minimum sekitar 1 ms dan tidak menjamin ketepatan mikrodetik. HC-SR04 adalah model akustik ideal satu-target, belum mensimulasikan pantulan multipath, sudut objek, blind zone fisik, noise, atau variasi sensor. Interpreter tetap Arduino C++ subset, bukan CPU Xtensa/FreeRTOS lengkap.

## v1.8.0 — Visualisasi PWM 8-bit

- `analogWrite()` menggunakan duty 8-bit 0–255 yang ditampilkan sebagai intensitas rata-rata pada LED di meja kerja 3D; nilai 0 mematikan LED, 255 memberi keluaran penuh, dan nilai di antaranya memberi tingkat kecerahan proporsional.
- Pemetaan intensitas mengikuti jalur rangkaian yang benar: GPIO25 untuk LED langsung atau GPIO27 untuk penggerak NPN. Output tetap diblokir saat terdeteksi power-domain fault atau jalur LED tidak tersambung.
- Pergantian dari PWM ke `digitalWrite()` atau konfigurasi ulang `pinMode()` menghapus duty PWM sebelumnya, sehingga nilai PWM lama tidak membuat LED tetap menyala.
- Unit test mencakup batas 8-bit, konversi persentase, pencampuran warna pada duty 0/parsial/255, serta audit sinkronisasi pin.

**Batas PWM v1.8.0:** visual LED memakai intensitas rata-rata dari duty cycle, bukan menampilkan switching edge PWM satu per satu. Frekuensi PWM aktual, jitter, efek transistor/LED nonlinear, arus LED transien, dan interaksi osiloskop belum dimodelkan. Nilai kecerahan bukan hasil pengukuran perangkat fisik.

## v1.7.0 — Solver jaringan DC resistif

- Resistor R1–R4 yang benar-benar ditempatkan kini menjadi cabang resistif tersendiri. Kabel, terminal dan strip breadboard menentukan node pada setiap kaki; resistor tidak diperlakukan sebagai kabel ideal.
- Solver nodal DC menghitung tegangan node, beda potensial, arus, dan disipasi daya masing-masing resistor. Sumber model meliputi ESP32 3.3 V, VIN/5 V, modul catu eksternal 5 V (hanya setelah GND eksternal disatukan ke GND ESP32), dan ECHO HIGH nominal 5 V ketika sensor diberi catu dengan benar.
- Jaringan tanpa referensi sumber ditandai FLOATING; resistor yang kedua kakinya berada pada node yang sama ditandai BYPASSED; nilai resistor yang tidak valid ditolak; dua sumber ideal yang berbeda tegangannya pada node yang sama menghasilkan SOURCE CONFLICT.
- Panel IDE memperlihatkan jumlah node/cabang, jumlah node floating, arus setiap cabang, hasil ECHO HIGH pada GPIO34, dan peringatan jika tegangan yang dihitung di GPIO34 melebihi 3.3 V.
- CI menjalankan unit test untuk pembagi ECHO berbasis topologi resistor, jaringan resistor bercabang, arus, daya, node floating, resistor bypass, input tidak valid, konflik sumber, serta kasus ECHO 5 V tanpa pembagi.

**Batas model v1.7.0:** solver menghitung jaringan resistor linear DC dengan sumber tegangan ideal. LED, dioda, kurva transistor, kapasitor, induktor, resistansi kabel, beban dinamis, suhu, toleransi, noise, dan respons transien belum dimodelkan sebagai elemen SPICE. Hasilnya adalah simulasi pembelajaran, bukan pengukuran perangkat fisik atau pengganti pemeriksaan rangkaian nyata.

## v1.6.0 — Diagnostik listrik dan sinkronisasi rangkaian

- Output 3D kini disinkronkan terhadap perubahan wiring/komponen, bukan hanya perubahan sketch. Menyambung atau melepas kabel akan dievaluasi ulang pada frame berikutnya.
- Pemeriksa rangkaian mendeteksi ketika net ESP32 3V3 disatukan langsung dengan VIN/5V atau suplai eksternal 5V. Dalam kondisi tersebut beban virtual dinonaktifkan dan status POWER FAULT ditampilkan.
- Diagnostik menghitung pembagi ECHO HC-SR04 nominal: sumber 5.0 V, R1 1 kΩ, R2 1.5 kΩ ketika ECHO HIGH menghasilkan sekitar 3.00 V pada GPIO34, arus 2.00 mA, dan disipasi R1/R2 sekitar 4/6 mW. Ini adalah kalkulasi ideal berdasarkan nilai model, bukan pengukuran sensor nyata.
- CI menjalankan unit test JVM untuk rumus pembagi tegangan, masukan tidak valid, dan deteksi pencampuran domain 3.3 V/5 V.

## v1.5.0 — Monitor GPIO dan koneksi rangkaian secara langsung

IDE kini menampilkan **LIVE GPIO / CIRCUIT MONITOR** yang diperbarui saat sketch berjalan. Panel memperlihatkan mode dan level pin penting (LED GPIO25, NPN GPIO27, TRIG GPIO26, tombol GPIO33), nilai ADC32, sudut servo GPIO18, keluaran buzzer GPIO23, status pulsa ECHO, serta apakah jalur OLED, HC-SR04, servo, buzzer, tombol, dan LED benar-benar tersambung menurut topologi meja 3D.

Panel ini membaca status runtime dan hasil pemeriksa jaringan kabel yang sama dengan meja kerja 3D. Sinyal HIGH pada GPIO tidak otomatis berarti komponen menyala: status koneksi bebannya tetap ditampilkan terpisah. Ini memudahkan diagnosis seperti kabel putus, modul belum terpasang, atau sketch belum mengatur pin.

Monitor ini adalah indikator keadaan logika virtual, bukan logic analyzer berkecepatan tinggi atau alat ukur listrik. Versi 1.7.0 memiliki solver jaringan resistor DC linear. LED/transistor nonlinear, tegangan analog dinamis, noise, toleransi komponen, dan waktu propagasi belum dihitung penuh; hasilnya tetap model pembelajaran.

## NOVAL SKETCH IDE — coding dan virtual run

### Grafis SSD1306 dan animasi millis() (versi 1.4.0)

API OLED native ditambah dengan `fillScreen()`, `drawRoundRect()/fillRoundRect()`, `drawTriangle()/fillTriangle()`, `drawXBitmap()`, `invertDisplay()`, serta `drawBitmap()` dengan warna latar opsional. Bitmap standar Adafruit_GFX menggunakan bit paling signifikan lebih dulu; XBM menggunakan bit paling rendah lebih dulu. Operasi `display.display()` mengirim satu frame ke preview LCD dan model OLED 3D. Contoh **CONTOH ANIMASI** menggeser bitmap menurut `millis()`, menggambar bingkai dan segitiga, lalu memperbarui layar setiap putaran.

Perlu diingat, NOVAL memodelkan kumpulan perintah grafis yang disebutkan ini; ini bukan eksekusi penuh semua library Adafruit atau emulasi siklus MCU. Library, font, dan API yang tidak tercantum belum tentu bisa dijalankan.

### LCD OLED grafis dan dua tab kode (versi 1.3.0)

Editor memiliki **KODE 1** dan **KODE 2**. BUILD/RUN menggabungkan keduanya sebagai satu sketch; gunakan satu fungsi `setup()` dan satu `loop()` pada keseluruhan proyek. KODE 2 cocok untuk fungsi pembantu, deklarasi, dan data gambar. Tombol **CONTOH LCD** memuat sketch utama di KODE 1 dan bitmap gambar di KODE 2.

Simulator native menyediakan framebuffer monokrom SSD1306 128×64. API grafis yang dimodelkan meliputi `display.begin()`, `clearDisplay()`, `setTextSize()`, `setTextColor()`, `setCursor()`, `print()/println()`, `drawPixel()`, `drawLine()`, `drawRect()/fillRect()`, `drawCircle()/fillCircle()`, `drawBitmap()`, dan `display.display()`. Deklarasi bitmap byte `const unsigned char name[] PROGMEM = {...}` atau `const uint8_t name[] PROGMEM = {...}` diparse sebagai gambar MSB-first. Frame hasil kode muncul pada pratinjau LCD editor dan piksel pada modul OLED 3D, hanya ketika modul ditempatkan dan wiring I²C serta dayanya benar.

Mode ini adalah implementasi terbatas API grafis terpilih, bukan seluruh library Adafruit_GFX/SSD1306. Font pihak ketiga, XBM, array bitmap dinamis, sprite kompleks, I²C low-level, dan API yang belum dicantumkan belum didukung. Untuk compiler C++ dan library penuh gunakan Wokwi atau build firmware ESP32; native interpreter tidak mengeksekusi semua C++.

Versi 1.2.0 meningkatkan editor sketch native. Buka **MEJA 3D → KODE**. Tulis atau ubah sketch, tekan **BUILD** untuk memeriksa grammar Arduino subset, lalu **RUN** untuk menjalankan setup() dan loop() pada virtual GPIO engine. **STOP** menghentikan loop dan mengembalikan output virtual ke LOW. Console menunjukkan Serial.print/println, konfigurasi pin, dan perubahan GPIO.

Kode kini mengendalikan komponen 3D berdasarkan nomor pin: GPIO25 menggerakkan LED langsung jika rangkaiannya tersambung, GPIO27 menggerakkan basis NPN jika jalur transistor tersambung, GPIO23 mengendalikan buzzer jika kabel sinyal/daya benar, dan Servo GPIO18 bergerak jika sinyal serta catu eksternal tersambung. Jika komponen atau kabel belum terpasang, komponen tersebut tidak menyala/bergerak dan status menjelaskan koneksi yang kurang.

Model HC-SR04 memerlukan pulsa TRIG GPIO26 sekurangnya 10 µs sebelum pulseIn(GPIO34, HIGH, timeout) mengembalikan waktu ECHO virtual sekitar 58 µs per cm. Tanpa sensor atau pembagi ECHO yang tersambung di papan 3D, pulseIn mengembalikan 0. Contoh sketch menganggap timeout/no-echo sebagai jalur kosong, bukan jarak 0 cm. Tombol GPIO33 memakai INPUT_PULLUP aktif-rendah. Slider **ADC32** mengatur nilai analogRead(GPIO32) dari 0 sampai 4095; slider **JARAK** mengatur input sensor ultrasonik. Tombol **API / PETUNJUK** di editor menjelaskan API yang didukung. Tombol **WOKWI MCU** menyalin sketch saat ini ke clipboard lalu membuka simulator ESP32 di browser; tempel kode ke `sketch.ino`, pilih/tambahkan library yang diperlukan, lalu tekan Run. Timer virtual `millis()` dan `micros()` memakai basis waktu yang sama; delay dan pulse ECHO ikut memajukan waktu simulasi.

Subset yang didukung: deklarasi variabel dasar, konstanta dan #define sederhana; fungsi setup/loop dan fungsi pengguna sederhana; if/else, while, for dasar, return, break; operator aritmetika/logika/perbandingan, ternary, ++/--; pinMode, digitalWrite/Read, analogWrite/Read, delay, delayMicroseconds, millis/micros, pulseIn, map, constrain, min/max/abs/sqrt; Serial.begin/print/println; dukungan terbatas untuk objek ESP32Servo melalui attach(pin) dan write(angle). API khusus NOVAL: servoWrite, tone, oledPrint.

Tombol **EKSPOR .INO** menyimpan sumber Arduino standar. Untuk firmware fisik, masukkan sketch ke folder proyek pada repo GitHub lalu jalankan Actions **Build ESP32 firmware**. Workflow memakai Arduino CLI + Arduino-ESP32 core 3.3.12, konfigurasi **FlashSize=8M** dan **PartitionScheme=default_8MB**, serta library ESP32Servo, Adafruit GFX, dan Adafruit SSD1306. ZIP hasil build berisi bootloader 8 MB, tabel partisi 8 MB, boot_app0, aplikasi, manifest offset/kapasitas, dan SHA-256. Di aplikasi, buka **FLASH ESP32**, pilih ZIP tersebut, hubungkan ESP32 klasik/WROOM-32 yang benar-benar memiliki SPI flash 8 MB melalui USB OTG + adapter USB-UART 3.3 V, lalu tekan FLASH. Kapasitas PSRAM 8 MB tidak berarti flash-nya 8 MB. Compiler Arduino yang sebenarnya memeriksa kode C++ dan library saat build.

### Mode virtual dan perangkat fisik berbeda

BUILD/RUN dalam aplikasi menggunakan interpreter subset yang berjalan di Android. Interpreter menjalankan fungsi sketch yang didukung serta memodelkan GPIO, input sensor, timer virtual, PWM, dan beberapa aktuator. Model rangkaian 3D menghubungkan sinyal keluaran ke komponen hanya jika koneksi kabel/terminal sesuai. Ini membuat latihan kode dan wiring saling terkait, tetapi tetap **bukan** emulasi listrik/CPU penuh. Pointer, template, array, struct/class kompleks, interrupt, task FreeRTOS, dan sebagian besar library pihak ketiga belum didukung.

Untuk menjalankan firmware sungguhan, workflow **Build ESP32 firmware** sekarang mengompilasi target **ESP32 klasik dengan SPI flash 8 MB** dan skema partisi **default_8MB**. Fitur **FLASH ESP32** mengirim konfigurasi ukuran 8 MB ke ROM-loader, menulis image pada offset yang tervalidasi, dan memverifikasi MD5 setiap bagian. Gunakan hanya ESP32 klasik / ESP32-WROOM-32 dengan chip SPI flash fisik 8 MB; paket 8 MB akan ditolak bila header bootloader, manifest, atau tabel partisi tidak cocok. Flasher belum mendeteksi kapasitas fisik melalui JEDEC ID, jadi cocokkan spesifikasi flash pada modul sebelum mengunggah. ESP32-C3/S2/S3/C6 belum didukung. Kode dari editor belum otomatis dikirim ke workflow: sketch harus lebih dahulu disimpan ke folder proyek GitHub.

## Kabel jumper 3D dan pemeriksaan rangkaian

Mode MEJA 3D kini memiliki jaringan kabel tersendiri. Aktifkan **MODE KABEL**, ketuk pin ESP32/kaki komponen/lubang breadboard sebagai ujung pertama, lalu ketuk titik tujuan. Kabel jumper dirender melengkung dalam 3D. Gunakan **UNDO KABEL** untuk menghapus kabel terakhir dan **PERIKSA** untuk memeriksa jaringan.

Pemeriksaan 3D menguji jaringan 3V3, 5V, GND, I²C, HC-SR04, servo, buzzer, pembagi ECHO R1 1 kΩ/R2 1.5 kΩ, cabang LED/NPN R3/R4 jika dipasang, serta tombol jika dipasang. Kaki komponen yang tertanam otomatis ditautkan ke strip breadboard berdasarkan posisi kisi. Rel daya atas/bawah memiliki pemisah di tengah. Susunan komponen dan kabel disimpan pada penyimpanan aplikasi.

**RUN DEMO** berjalan setelah jaringan wajib lolos. Slider JARAK mengubah input sensor virtual; tombol uji mengubah GPIO33. OLED menampilkan status, horn servo bergerak, buzzer dan LED merespons kondisi alarm.

### Batas realisme dan keselamatan
Ini adalah simulator pembelajaran native OpenGL ES dan logika Kotlin, bukan SPICE penuh atau emulator CPU ESP32 yang menjalankan sketch Arduino C++. Perilaku komponen mengikuti model rangkaian NOVAL; bukan pengukuran listrik fisik. Versi 1.7.0 menghitung jaringan resistor linear DC; rangkaian nonlinear, temperatur, toleransi pabrik dan timing analog belum dihitung menyeluruh. Ukuran, pitch, dan paket komponen adalah pendekatan dan harus dicocokkan dengan datasheet/barang fisik. GPIO ESP32 tidak tahan 5V; gunakan pembagi ECHO R1/R2, servo memakai 5V eksternal dengan GND bersama, dan jangan gunakan jalur LED untuk motor/relay. Urutan kaki 2N2222 berbeda menurut paket/pabrikan; B/C/E adalah nama fungsi, bukan pinout universal.

## Meja kerja 3D native

Mode **MEJA 3D** memakai OpenGL ES 2.0 langsung di aplikasi Android, bukan halaman web atau gambar statis. Adegan menampilkan papan kerja, ESP32 DevKit 30-pin, breadboard dengan lubang A–E/F–J dan rel daya, serta model 3D OLED, HC-SR04, servo SG90, buzzer, modul suplai, LED, transistor 2N2222, tombol, dan resistor R1–R4.

Cara mencoba:
1. Putar ponsel ke posisi mendatar saat membuka tab **MEJA 3D**; mode ini memakai landscape agar papan lebar terlihat utuh.
2. Geser satu jari pada papan untuk memutar sudut pandang; cubit dua jari untuk zoom.
3. Pilih komponen dari baki di bagian bawah, lalu ketuk lokasi kosong pada breadboard untuk memasangnya.
4. Komponen through-hole akan disnap ke kisi lubang. Lokasi yang keluar dari batas papan, melewati celah tengah, atau bertabrakan dengan komponen yang sudah dipasang akan ditolak.
5. **PUTAR 90°** mengubah orientasi komponen terpilih; **RESET POSISI** mengembalikan semua komponen ke baki.

Ukuran dan bentuk model 3D adalah model visual pendekatan untuk latihan tata letak, bukan model CAD dari setiap produsen. Penempatan 3D dan pemeriksaan kabel pada tab **RANGKAIAN** saat ini masih merupakan dua mode terpisah; susunan 3D belum otomatis membuat sambungan listrik pada checker 2D. Pastikan pinout, pitch, dan dimensi komponen fisik sesuai datasheet atau barang yang benar-benar digunakan.

## Breadboard electrical model

The on-screen breadboard is a deliberately compact 15-column teaching model. It is not a photo or a manufacturer-specific board. Hole positions represent the internal metal strips:

- For each number (1–15), A, B, C, D, and E belong to one upper terminal-strip node.
- For the same number, F, G, H, I, and J belong to a separate lower terminal-strip node.
- The upper and lower node are not connected through the center trench.
- Top positive, top negative, bottom positive, and bottom negative rails are four distinct rail families. Each family is split into two electrical segments (columns 1–7 and 8–15).
- A jumper joining any two holes creates an electrical path between their breadboard nodes. The checker uses connectivity groups rather than requiring a wire to touch a specific hole.

The artwork follows the common DOIT DevKit V1 reference header order, including GPIO39 above GPIO36 on the left side. The model also treats the ESP32 DevKit's two header GND pins as internally joined on the board; the learner does not need an extra jumper between those two pins. This mirrors the common solderless breadboard construction where five-hole terminal strips share a metal clip and the central trench separates the two sides. Power rails are modeled with an intentional center break for this training board. See [Adafruit's breadboard guide](https://learn.adafruit.com/breadboards-for-beginners/breadboards) and [NYU's breadboard guide](https://itp.nyu.edu/physcomp/labs/breadboard/).

### How to use the breadboard

1. On the RANGKAIAN tab, connect a component terminal to a breadboard hole by tapping the first terminal and then the chosen hole.
2. Select **R1**, **R2**, or **R3** from the breadboard controls; their resistance values are printed beside the board title.
3. Tap two holes that belong to different electrical strips to insert the resistor. The resistor appears physically on the board. Select both ends in the correct circuit nodes.
4. Connect the remaining component terminals and board pins using jumper wires.
5. Press **PERIKSA**. Green indicates the wire is in one required circuit net; red indicates a wire that merges separate required nets. Read the status text for missing networks or short warnings.

### NOVAL training circuit

The base nets are:
- 3.3 V rail: ESP32 3V3, OLED VCC, and active-buzzer VCC.
- Common ground: both ESP32 GND header pins are internally joined on the board, then OLED, buzzer, HC-SR04, and the external servo supply share that common ground.
- I²C: GPIO21 to OLED SDA; GPIO22 to OLED SCL.
- HC-SR04 supply and signals: VIN/5V to VCC, GND to common ground, GPIO26 to TRIG.
- Servo supply: regulated external +5 V and common ground; GPIO18 to servo signal.
- Active buzzer input: GPIO23 to IN.
- ECHO divider: HC-SR04 ECHO → 1 kΩ R1 → midpoint/GPIO34 → 1.5 kΩ R2 → common GND.

R1 (1 kΩ) and R2 (1.5 kΩ) can be placed on any pair of different breadboard strips, provided the jumpers connect the correct resistor leads into the ECHO, midpoint, and common-ground nets. Resistor polarity does not matter. With a nominal 5 V ECHO signal, this ratio produces approximately 3.0 V at GPIO34 and leaves more margin from the ESP32 input limit than the former 1 kΩ / 2 kΩ ratio.

### Optional direct LED, NPN driver, and pushbutton

- Direct LED mode: ESP32 GPIO25 → R3 1 kΩ → LED anode; LED cathode → common GND.
- NPN low-side LED mode: ESP32 GPIO27 → R4 1 kΩ → 2N2222 base; emitter → common GND; collector → LED cathode; regulated +5 V → R3 1 kΩ → LED anode. R3 limits LED current; R4 limits base current. Place both resistors across separate breadboard strips and connect their leads to the specified nodes. The checker switches to NPN mode when an NPN terminal is connected or R4 is placed; it then checks the resistor values and every path.
- This is a small resistive LED load only. Do not connect a motor, relay coil, or other inductive/high-current load to this training path. Such loads need a separate driver design, current calculation, and flyback diode. This stage demonstrates a common-emitter low-side switch: the collector switches the load return to ground.
- Four-pin tactile pushbutton: A1 and A2 are the internally common pair on one side; B1 and B2 are the internally common pair on the opposite side. Connect one internally common pin pair to GPIO33 and the opposite pair to common GND; the A/B sides may be swapped. Configure GPIO33 as `INPUT_PULLUP`; released reads HIGH and pressed reads LOW. Do not connect the button to 5 V.
- The checker treats the button as normally open while validating wiring. It models each duplicate pin pair as internally common, but does not short the GPIO input to GND unless the physical button is actually pressed.
- The app's virtual button is a toggle control for testing logic; it is not an electrical momentary-switch simulation.
- The native simulator's NPN output indicator follows the virtual LED state. The checker verifies the NPN LED-driver topology but does not calculate collector current, gain, saturation voltage, or junction temperature.

### Electrical safety
- ESP32 GPIOs are **not 5 V tolerant**. Do not connect HC-SR04 ECHO directly to GPIO34. Use R1 1 kΩ in series and R2 1.5 kΩ from the midpoint to GND; at nominal 5 V this gives about 3.0 V at GPIO34. This provides more margin for supply and resistor variation than the previous 1 kΩ / 2 kΩ ratio. Confirm the sensor's actual ECHO voltage and use a proper level shifter if it exceeds the design assumption.
- GPIO34, GPIO35, GPIO36, and GPIO39 are input-only on the original ESP32. Do not use them for output control. On the common DOIT 30-pin reference layout, the left header lists GPIO39 (VN) above GPIO36 (VP).
- GPIO5 is a strapping pin on the original ESP32. NOVAL uses GPIO26 for HC-SR04 TRIG to avoid relying on GPIO5 during boot.
- Power the SG90 from a suitable regulated external 5 V supply. Join its ground to ESP32 ground. Do not assume the ESP32 DevKit's 5 V rail can provide the servo's peak current.
- Always use a current-limiting resistor in series with a bare LED. This training circuit uses 1 kΩ from GPIO25 to the LED anode, with the cathode at GND.
- Use the ESP32 internal pull-up for the button input. Wire the switch between GPIO33 and GND only; pressing the switch intentionally pulls the input LOW.
- Use a three-pin active buzzer module in this native training circuit. A bare buzzer or a passive two-pin piezo is a different component.
- 2N2222/2N2222A physical pin order can vary by manufacturer and package style. Connect by the exact component datasheet's B/C/E labels; do not assume a universal left-to-right leg order. The app displays functional B, C, and E terminals, not a guaranteed physical package pinout.
- Board pin arrangements vary between ESP32 DevKit clones. The illustration follows a common 30-pin DevKit V1 reference layout; confirm the physical silkscreen and vendor pinout before wiring a real board.

## Simulation limits

There are two different run modes. **RUN DEMO** executes the built-in example behavior; **KODE → RUN** interprets the supported Arduino subset in setup()/loop() and updates virtual GPIO state. The GPIO engine models ESP32 classic pin restrictions, INPUT_PULLUP, an HC-SR04 trigger/echo pulse model, adjustable ADC GPIO32 input, 8-bit PWM, Serial output, and selected actuator APIs. The 3D renderer gates LED, NPN, buzzer, servo and OLED indicators using the saved virtual wiring graph. It is still not a cycle-accurate Xtensa processor emulator or a general SPICE simulator: it does not calculate arbitrary analog voltage, current, power, transistor gain/heat, supply droop, RF, or component tolerances. Third-party Arduino libraries are not executed by the in-app interpreter.

Untuk menjalankan firmware Arduino C++ yang dikompilasi pada MCU ESP32 virtual, gunakan Wokwi melalui tombol **WOKWI MCU** di editor atau project yang disediakan pada `wokwi/`. Wokwi membangun kode menjadi firmware lalu mengeksekusinya pada simulasi MCU, bukan interpreter Kotlin NOVAL. Lihat [panduan ESP32 Wokwi](https://docs.wokwi.com/guides/esp32) dan [FAQ cara kerja simulator](https://docs.wokwi.com/faq).
- Instructions: [wokwi/README.md](wokwi/README.md)
- Circuit: [wokwi/diagram.json](wokwi/diagram.json)
- Arduino firmware: [wokwi/sketch.ino](wokwi/sketch.ino)
- Libraries: [wokwi/libraries.txt](wokwi/libraries.txt)

The physical sample sketch is in [examples/ESP32_NOVAL_ObstacleDemo/ESP32_NOVAL_ObstacleDemo.ino](examples/ESP32_NOVAL_ObstacleDemo/ESP32_NOVAL_ObstacleDemo.ino). It reads the GPIO33 button with debouncing and drives the NPN base from GPIO27 through R4 1 kΩ; the LED load is powered through R3 1 kΩ.

## Build, simulate, and flash the same project

### Build firmware for a real ESP32

1. Put the Arduino sketch in a repository folder. The default physical example is `examples/ESP32_NOVAL_ObstacleDemo`.
2. Push the source to GitHub, then open **Actions → Build ESP32 firmware**. For another folder, use **Run workflow** and enter its sketch directory.
3. Download the `NOVAL-ESP32-Firmware` artifact ZIP from GitHub Actions. Its root contains `bootloader.bin`, `partitions.bin`, `boot_app0.bin`, `application.bin`, `flash_manifest.json`, and `README.txt`; there is no nested ZIP.
4. In NOVAL, open **FLASH ESP32 → PILIH BUILD ZIP**, choose that ZIP, connect an original ESP32 / ESP32-WROOM-32 board with an actual 8 MB SPI flash chip through USB-OTG and a supported 3.3 V USB-UART adapter, grant USB access, then use **FLASH ESP32**.
5. The app validates the 8 MB target manifest, bootloader flash-size header, 8 MB partition table, four expected image names, fixed offsets, declared sizes, and SHA-256 hashes before it starts writing. During flashing it checks the ESP32 ROM two-byte status field, verifies each image using the ROM's 32-character MD5 response, retries failed data blocks up to three times, and erases exactly each image's declared size to avoid overlapping the next flash image. A successful USB handshake is not a substitute for testing the actual board after flashing.

Do not use this bundle for a 4 MB flash board, ESP32-C3/S2/S3/C6, another partition layout, or a board whose target is not `esp32:esp32:esp32:FlashSize=8M,PartitionScheme=default_8MB`. An 8 MB PSRAM specification is not sufficient; the SPI flash itself must be 8 MB. Use a proper 3.3 V UART adapter. Some boards require manual BOOT/EN button handling. Never disconnect power or USB during a flash.

### Run compiled ESP32 firmware in a real MCU simulator

The Android 3D workbench and its Kotlin RUN engine are educational models, not ESP32 instruction emulation. To run actual compiled ESP32 firmware, use the Wokwi ESP32 simulator:

1. Open [Wokwi ESP32](https://wokwi.com/projects/new/esp32) in Chrome.
2. Copy the project files from `wokwi/`: `diagram.json`, `sketch.ino`, `libraries.txt`, `noval-npn.chip.json`, and `noval-npn.chip.c`.
3. Press **Run**. Wokwi compiles and executes the Arduino firmware on its virtual MCU; sensor and button inputs can be changed in the diagram.

The Wokwi sketch deliberately uses a passive piezo with `tone()/noTone()`. The physical sample uses a three-pin active buzzer with `digitalWrite()`; these are separate hardware adaptations. The simulation still does not model all analog transistor, power-supply, thermal, RF, or timing effects of a physical circuit. Wokwi runs outside the NOVAL APK; the native 3D workbench remains available offline.

---

## Build APK

Every push to `main` triggers the **Build NOVAL Android APK** GitHub Actions workflow.

1. Open the repository's **Actions** tab.
2. Select the latest successful **Build NOVAL Android APK** run.
3. Download artifact `NOVAL-Robot-Lab-debug-apk`.
4. Extract the ZIP on Android and install the APK. Android may ask permission to install from that source.

Repository: https://github.com/dzullzulianty-eng/Arduino01


## v2.7.0 — Papan tutorial siap pakai

Di **MEJA 3D**, tekan **PAPAN TUTORIAL** lalu pilih **PASANG PAPAN** untuk memuat rangkaian robot penghindar halangan secara otomatis. Komponen dan kabel virtual yang dipasang:

- ESP32 DevKit, HC-SR04, OLED SSD1306, buzzer aktif, servo SG90, dan modul suplai eksternal 5 V.
- Resistor pembagi ECHO R1 1 kΩ dan R2 1.5 kΩ, dengan jalur ECHO ke GPIO34.
- Semua kabel sinyal, I²C, daya, dan ground pada template sudah terhubung; pemeriksaan rangkaian dijalankan setelah pemasangan.
- Sketch pemula dimuat ke editor secara otomatis. Buka **KODE**. Untuk C++ penuh pilih **FULL C++ MCU** atau **EKSPOR PROYEK ZIP**; BUILD/RUN PREVIEW hanya untuk latihan subset.

**Catatan:** sketch tutorial sekarang memakai Arduino C++ normal dan library ESP32Servo serta Adafruit SSD1306. FULL C++ MCU menjalankannya pada MCU virtual Wokwi. BUILD/RUN PREVIEW di APK tetap memakai interpreter Kotlin terbatas. Untuk perangkat fisik, pilih sumber firmware yang cocok dengan komponen nyata, build melalui GitHub Actions, lalu flash melalui USB OTG. Jangan menganggap simulasi sebagai verifikasi keselamatan rangkaian fisik.


## v2.9.0 — Flash ESP32 Arduino 8 MB

- Workflow firmware mengompilasi ESP32 klasik dengan opsi `FlashSize=8M` dan `PartitionScheme=default_8MB`.
- Pembuat ZIP memeriksa header bootloader 8 MB, entri partisi sampai batas 8 MB, dan ukuran aplikasi terhadap partisi app0.
- Android memvalidasi manifest, bootloader, tabel partisi, offset, ukuran, dan SHA-256 sebelum mengizinkan flash.
- ROM flasher mengatur parameter SPI flash 8 MB sebelum menulis image, lalu tetap memverifikasi MD5 setiap bagian.
- Paket ini hanya untuk ESP32 klasik dengan chip SPI flash fisik 8 MB. Kapasitas PSRAM tidak dihitung sebagai kapasitas flash. Deteksi JEDEC fisik otomatis belum tersedia.

## v2.8.0 — Arduino C++ penuh dan proyek Wokwi portabel

NOVAL memisahkan dua cara menjalankan kode:

- **FULL C++ MCU** menyalin seluruh source dari KODE 1 + KODE 2 dan membuka proyek MCU ESP32 Wokwi. Source Arduino C++ dikompilasi sebagai firmware untuk virtual ESP32, bukan ditafsirkan oleh parser Kotlin.
- **EKSPOR PROYEK ZIP** membuat paket Wokwi berisi sketch.ino, diagram.json, libraries.txt, noval-npn.chip.json, noval-npn.chip.c, dan petunjuk. Ekstrak semua file ke satu proyek ESP32 Wokwi.
- **BUILD PREVIEW / RUN PREVIEW** tersedia untuk pemeriksaan cepat GPIO dan komponen NOVAL. Mode ini hanya mendukung subset bahasa/API dan tidak dapat menggantikan compiler C++.
- GitHub Actions **Build ESP32 firmware** juga mengompilasi sketch Wokwi menggunakan Arduino CLI dan Arduino-ESP32 Core sebelum mengompilasi contoh firmware fisik. Source tutorial diperiksa oleh compiler ESP32 yang sebenarnya di CI.
- Untuk firmware fisik, unggah source ke folder proyek di repositori, jalankan workflow **Build ESP32 firmware**, lalu gunakan artifact firmware pada menu **FLASH ESP32**. Dukungan 8 MB memakai konfigurasi FlashSize=8M + tabel partisi default_8MB untuk ESP32 klasik/WROOM-32.

### Batas dukungan

Tidak ada simulator yang dapat menjanjikan semua library, semua varian board, semua peripheral, dan seluruh perilaku rangkaian tanpa batas. Mode Wokwi menjalankan firmware Arduino yang dikompilasi pada virtual MCU, tetapi hanya dapat mensimulasikan hardware/peripheral yang didukung. Kode yang membutuhkan komponen khusus yang belum dimodelkan tetap dapat memerlukan custom chip atau pengujian pada board asli. Hasil simulasi tidak menggantikan uji listrik dan keselamatan pada hardware nyata.
