package feature.anticheat;

/** Semua angka penyetelan anti-cheat ada di sini. Ubah sesuai kondisi client/server kamu. */
public final class AntiCheatConfig {
    private AntiCheatConfig() {}

    /** Matikan seluruh modul tanpa menghapus hook. */
    public static volatile boolean ENABLED = true;

    /** Skor suspicion minimum agar player dimasukkan ke tabel anticheat_flag. */
    public static final double FLAG_THRESHOLD = 40.0;
    /** Skor turun sekian poin per detik (player normal tidak akan pernah mencapai threshold). */
    public static final double DECAY_PER_SEC = 0.5;

    /** Staff dengan ac_admin >= nilai ini tidak dipantau. */
    public static final int EXEMPT_ADMIN_LEVEL = 1;

    // ---- Gerak ----
    /** Maksimal paket gerak per detik. */
    public static final int MAX_MOVES_PER_SEC = 30;
    /** Maksimal total jarak (px, |dx|+|dy|) per detik. */
    public static final int MAX_MOVE_PX_PER_SEC = 1200;

    // ---- Paket ----
    public static final int MAX_PACKETS_PER_SEC = 100;

    // ---- Serangan ----
    /** Jarak maksimum player-mob (px per sumbu) selain range_lan skill. */
    public static final int BASE_ATTACK_RANGE = 450;

    // ---- DB ----
    /** Jeda minimum antar-tulis ke DB untuk satu player (ms). */
    public static final long DB_MIN_INTERVAL_MS = 15_000L;
    /** Jeda minimum antar-event bertipe sama untuk satu player (ms). */
    public static final long EVENT_MIN_INTERVAL_MS = 5_000L;
    /** Berapa detail terakhir yang disimpan di memori (ikut ditulis saat flag pertama). */
    public static final int RECENT_DETAILS = 10;
    /** Antrian tulis DB; jika penuh, data dibuang (game tidak boleh terhambat). */
    public static final int DB_QUEUE_SIZE = 2000;
}
