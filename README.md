# NOVAL Robot Lab

Simulator belajar merakit rangkaian robot NOVAL menggunakan ESP32-WROOM-32, langsung melalui browser HP Android.

## Membuka simulator

Setelah GitHub Pages diaktifkan, buka:
https://dzullzulianty-eng.github.io/Arduino01/

## Fitur tahap awal

- Tampilan meja rangkaian ESP32 dan modul sensor/aktuator.
- Pasang kabel virtual dengan mengetuk terminal awal lalu terminal tujuan.
- Daftar kabel dan tombol hapus per kabel.
- Pemeriksaan 13 koneksi dasar dengan indikator hijau/merah.
- Antarmuka responsif untuk layar ponsel.

## Rangkaian latihan

- OLED I2C: SDA ke GPIO21, SCL ke GPIO22, VCC ke 3V3, GND ke GND.
- HC-SR04: TRIG ke GPIO5, ECHO melalui pembagi tegangan ke GPIO34, VCC ke 5V, GND bersama.
- Servo SG90: SIGNAL ke GPIO18, catu 5V eksternal, GND bersama.
- Buzzer aktif: positif ke GPIO23, negatif ke GND.

## Catatan keselamatan dan batasan

Ini adalah simulator koneksi pembelajaran, bukan emulator firmware ESP32. HC-SR04 menghasilkan sinyal ECHO 5V; jangan sambungkan langsung ke GPIO ESP32. Gunakan pembagi tegangan atau level shifter agar turun ke 3.3V. Servo sebaiknya memakai catu 5V eksternal yang memadai dan ground catu disatukan dengan ground ESP32. Jangan menganggap pemeriksaan virtual sebagai verifikasi rangkaian fisik.

## GitHub Pages

Di repository, buka **Settings → Pages**. Pada **Build and deployment**, pilih **Deploy from a branch**, branch **main**, folder **/(root)**, lalu **Save**. Tunggu proses publikasi selesai.
