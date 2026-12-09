package game.event.easteregg;

/** Progres satu pemain pada satu egg (disimpan permanen di tabel easter_egg_progress). */
final class EggProgress {
    static final int NONE = 0;    // belum mulai
    static final int TALK = 1;    // sandi 1 sudah, sedang ngobrol dengan NPC
    static final int PHRASE2 = 2; // sandi 2 sudah dibocorkan, menunggu diucapkan
    static final int EXTRA = 3;   // sedang mengerjakan langkah tambahan (tabel easter_egg_step)
    static final int READY = 4;   // semua syarat selesai, tinggal klaim hadiah
    static final int DONE = 5;    // hadiah sudah diklaim

    int stage = NONE;
    int talks = 0;
    int stepIdx = 0;   // indeks langkah tambahan yang sedang dikerjakan (stage EXTRA)
    int stepCount = 0; // hitungan langkah KILL yang sedang berjalan
}
