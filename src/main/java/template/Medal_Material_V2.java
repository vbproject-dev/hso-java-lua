package template;

/**
 * Material untuk pembuatan & upgrade Medal V2 — TERPISAH TOTAL dari
 * Medal_Material.java (dipakai Medal V1). Semua ID di sini adalah item
 * baru khusus Medal V2 (bukan re-use item lv1/lv3 lama), jadi tidak akan
 * bentrok / berebut stok dengan sistem medal lama.
 *
 * ID 482-531 = baris item7 yang dibuat oleh ancient_city_v2.sql.
 * ID item7 harus berurutan tanpa celah, karena server mengaksesnya lewat indeks list.
 */
public class Medal_Material_V2 {

    // 2 grup "putih" x 10 item (grup dipilih acak beda supaya nama material slot 0 & 1 tidak sama)
    public static short[][] m_white = new short[][]{
            new short[]{482, 483, 484, 485, 486, 487, 488, 489, 490, 491},
            new short[]{492, 493, 494, 495, 496, 497, 498, 499, 500, 501},
    };

    public static short[] m_blue = new short[]{502, 503, 504, 505, 506, 507, 508, 509, 510, 511};

    public static short[] m_yellow = new short[]{512, 513, 514, 515, 516, 517, 518, 519, 520, 521};

    public static short[] m_violet = new short[]{522, 523, 524, 525, 526, 527, 528, 529, 530, 531};

    /**
     * Semua ID material Medal V2 digabung jadi satu array — dipakai untuk
     * menampilkan isi "Toko Material" Medal V2 (lihat Service.send_box_UI
     * case khusus Medal V2 & MenuManager.openMedalV2Menu).
     */
    public static short[] getAllMaterialIds() {
        java.util.List<Short> ids = new java.util.ArrayList<>();
        for (short[] group : m_white) {
            for (short id : group) ids.add(id);
        }
        for (short id : m_blue) ids.add(id);
        for (short id : m_yellow) ids.add(id);
        for (short id : m_violet) ids.add(id);

        short[] result = new short[ids.size()];
        for (int i = 0; i < result.length; i++) result[i] = ids.get(i);
        return result;
    }

    // 740 fix = cek apakah ID termasuk material Medal V2
    public static boolean isMaterial(short id) {
        for (short m : getAllMaterialIds()) {
            if (m == id) return true;
        }
        return false;
    }
}