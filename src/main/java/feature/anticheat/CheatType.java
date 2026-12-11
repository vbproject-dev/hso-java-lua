package feature.anticheat;

/**
 * Jenis pelanggaran yang dipantau. {@code weight} = poin suspicion per kejadian.
 * Poin berkurang sendiri seiring waktu (lihat {@link AntiCheatConfig#DECAY_PER_SEC}),
 * jadi lag sesekali tidak membuat player legit ter-flag; hanya pola yang berulang.
 */
public enum CheatType {
    TELEPORT(10, "Gerak loncat > batas jarak per paket"),
    SPEED_HACK(4, "Jumlah/jarak gerak per detik di atas batas normal"),
    PACKET_FLOOD(6, "Paket per detik terlalu banyak"),
    SKILL_SPAM(2, "Pakai skill sebelum cooldown selesai"),
    SKILL_INVALID(8, "Pakai skill yang tidak valid / belum dipelajari"),
    ITEM_SPAM(3, "Pakai item lebih cepat dari batas server"),
    OUT_OF_RANGE(3, "Menyerang target di luar jangkauan wajar");

    public final int weight;
    public final String description;

    CheatType(int weight, String description) {
        this.weight = weight;
        this.description = description;
    }
}
