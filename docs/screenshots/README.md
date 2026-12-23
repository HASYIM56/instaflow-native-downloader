# InstaFlow — Screenshot Preview Gallery

Galeri dokumentasi visual aplikasi yang dibuat dan diperbarui **secara otomatis** berdasarkan seluruh file gambar valid di direktori ini (`docs/screenshots/`), tanpa pencocokan nama file maupun konfigurasi manual.

> **Catatan Otomatisasi:** Halaman ini dikelola oleh [`generate_gallery.py`](./generate_gallery.py) dan workflow GitHub Actions [`update-screenshot-gallery.yml`](../../.github/workflows/update-screenshot-gallery.yml). Menambah, mengganti, menghapus, atau mengganti nama file gambar akan otomatis memperbarui daftar galeri ini.

## Ringkasan

- **Total screenshot terdeteksi:** **0** gambar
- **Format yang didukung:** `.png`, `.jpg`, `.jpeg`, `.webp`, `.gif`
- **Validasi deteksi:** ekstensi file dan tanda tangan biner (*magic bytes*)
- **Referensi jalur:** *relative path* URL-encoded (`./...`) kompatibel dengan GitHub Markdown Preview

---

## Indeks Screenshot

_Belum ada file gambar valid di direktori `docs/screenshots/` saat ini._

Tambahkan file gambar aplikasi (`.png`, `.jpg`, `.jpeg`, `.webp`, atau `.gif`) langsung ke folder `docs/screenshots/`, lalu jalankan:

```bash
python3 docs/screenshots/generate_gallery.py
```

Atau push gambar ke branch `main` agar GitHub Actions memperbarui galeri ini secara otomatis.

---
