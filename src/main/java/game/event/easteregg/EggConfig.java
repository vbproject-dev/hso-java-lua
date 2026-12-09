package game.event.easteregg;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Satu egg: baris `easter_egg` + hadiah, langkah tambahan, petunjuk, dan teks dari tabel pendampingnya. */
final class EggConfig {

    /** Hadiah item. category 3 = equipment, 4 = potion, 7 = material. */
    record Reward(int category, int itemId, int quantity, int expireDays, boolean lock) {}

    /** Langkah tambahan setelah sandi 2. type: PHRASE | KILL | ITEM. */
    record Step(int seq, String type, String phrase, Integer mapId, Integer mobId,
                int itemCategory, int itemId, int quantity, boolean consume,
                String hintText, String doneText) {}

    /** Petunjuk samar yang muncul saat pemain mengklik NPC biasa (npcId). */
    record Hint(int id, String eggCode, int npcId, int chancePercent, int minStage, int maxStage,
                int cooldownSec, String text) {}

    int id;
    String code;
    boolean enabled = true;

    int npcId;
    String npcName = "Si Misterius";
    int npcTemplateId = -132;
    String menuTalk = "Ngobrol";
    String menuClaim = "Tunjukkan Bukti";
    String menuTop = "Papan Penemu";

    String phrase1;               // sudah di-trim + lowercase
    String phrase2;
    Integer triggerMapId;         // null = sandi 1 boleh di map mana saja
    Integer spawnMapId;           // null = NPC muncul di map & posisi pemain
    Integer spawnX, spawnY;
    Integer phrase2MapId;         // null = lihat phrase2OtherMap
    boolean phrase2OtherMap = true;

    int lifetimeSec = 180;
    int requiredTalks = 3;
    long rewardGold;
    int rewardGem;
    boolean announceFirst = true;
    Timestamp startTime, endTime; // null = tanpa batas

    final List<Reward> rewards = new ArrayList<>();
    final List<Step> steps = new ArrayList<>();
    final List<Hint> hints = new ArrayList<>();
    final Map<String, List<String>> texts = new HashMap<>();

    boolean hasKillStep() {
        for (Step s : steps) if ("KILL".equals(s.type())) return true;
        return false;
    }

    boolean inWindow() {
        long now = System.currentTimeMillis();
        if (startTime != null && now < startTime.getTime()) return false;
        return endTime == null || now < endTime.getTime();
    }

    // ── Teks default (di-seed ke DB; kalau baris DB dihapus, dipakai lagi) ──────────────
    static final Map<String, String[]> DEFAULTS = new LinkedHashMap<>();
    static {
        DEFAULTS.put("SPAWN", new String[]{
                "Tanah bergetar... sebuah sosok misterius muncul di dekatmu!\nDia hanya akan bertahan beberapa menit saja."});
        DEFAULTS.put("SPAWN_HERE", new String[]{"{npc} sudah ada di dekatmu...\nBerbicaralah dengannya."});
        DEFAULTS.put("SPAWN_ELSEWHERE", new String[]{"Udara bergetar pelan...\nSeseorang menunggumu di {map}."});
        DEFAULTS.put("TALK", new String[]{
                "Hm? Kamu bisa melihatku...\nSudah lama tidak ada yang mengucapkan sandi itu.",
                "Aku cuma bayangan dari kode lama yang tersisa di server ini.\nTapi aku suka ditemani."});
        DEFAULTS.put("REVEAL", new String[]{
                "Baiklah, kamu sabar juga. Kamu layak tahu sandi keduanya.\n\nUcapkan ini di map LAIN:\n\"{phrase2}\"\nLalu kembali padaku."});
        DEFAULTS.put("HINT", new String[]{"Ucapkan di map lain:\n\"{phrase2}\"\nLalu kembali padaku."});
        DEFAULTS.put("TALK_DONE", new String[]{"Kamu sudah menyelesaikan semua ujianku.\nTunjukkan buktimu lewat menu."});
        DEFAULTS.put("PHRASE2_OK", new String[]{
                "Sandi bergema ke seluruh penjuru...\nKembalilah menemui {npc} untuk menerima hadiahmu!\n(Kalau dia sudah pergi, ucapkan sandi pertama lagi.)"});
        DEFAULTS.put("PHRASE2_OK_MORE", new String[]{
                "Sandi bergema ke seluruh penjuru...\nTapi masih ada ujian berikutnya. Temui {npc} untuk petunjuk!\n(Kalau dia sudah pergi, ucapkan sandi pertama lagi.)"});
        DEFAULTS.put("PHRASE2_WRONG_MAP", new String[]{
                "Sandi ini terasa kurang 'bergema' di sini...\nCoba ucapkan di tempat lain."});
        DEFAULTS.put("STEP_DONE", new String[]{"Satu ujian terlewati! Temui {npc} untuk petunjuk berikutnya."});
        DEFAULTS.put("ALL_STEPS_DONE", new String[]{"Semua ujian selesai!\nTemui {npc} untuk menerima hadiahmu."});
        DEFAULTS.put("STEP_HINT_PHRASE", new String[]{"Masih ada sandi lain yang harus kamu ucapkan...\nCari tahu sendiri, Ksatria."});
        DEFAULTS.put("STEP_HINT_KILL", new String[]{"Kalahkan monster yang kuminta: {done}/{need}."});
        DEFAULTS.put("STEP_HINT_ITEM", new String[]{"Bawakan aku barang yang kuminta ({need}),\nlalu pilih '{claim}'."});
        DEFAULTS.put("STEP_ITEM_MISSING", new String[]{"Kamu belum membawa barang yang kuminta."});
        DEFAULTS.put("NO_PROGRESS", new String[]{"Aku tidak mengenalmu...\nPergilah."});
        DEFAULTS.put("CLAIM_EARLY", new String[]{"Kamu belum membuktikan apa-apa, Nak."});
        DEFAULTS.put("ALREADY_DONE", new String[]{"Kamu sudah menemukan semua rahasiaku.\nSimpan baik-baik rahasia ini, Ksatria."});
        DEFAULTS.put("NPC_GONE", new String[]{"Tidak ada siapa-siapa di sini."});
        DEFAULTS.put("BAG_FULL", new String[]{"Tasmu penuh! Kosongkan beberapa slot lalu coba lagi."});
        DEFAULTS.put("ERROR", new String[]{"Terjadi kesalahan, coba lagi sebentar lagi."});
        DEFAULTS.put("REWARD", new String[]{"Selamat, kamu menemukan Easter Egg rahasia!"});
        DEFAULTS.put("TOP_HEADER", new String[]{"Papan Penemu Easter Egg"});
        DEFAULTS.put("TOP_EMPTY", new String[]{"Belum ada yang menemukan rahasia ini."});
        DEFAULTS.put("ANNOUNCE", new String[]{"@System : {player} adalah penemu pertama Easter Egg rahasia Vibe Project!"});
    }

    /**
     * Ambil teks `kind` (seq pertama). Placeholder otomatis: {npc} {phrase1} {phrase2} {claim};
     * tambahan lewat pasangan kv: text("X", "map", "Hutan", "n", "2").
     */
    String text(String kind, String... kv) {
        List<String> list = texts.get(kind);
        String t = (list != null && !list.isEmpty()) ? list.get(0)
                : DEFAULTS.getOrDefault(kind, new String[]{""})[0];
        return fillText(t, kv);
    }

    /** Teks urutan ke-`n` (mulai 1) untuk kind berseri seperti TALK; kalau kurang, pakai yang terakhir. */
    String textAt(String kind, int n, String... kv) {
        List<String> list = texts.get(kind);
        String t;
        if (list != null && !list.isEmpty()) {
            t = list.get(Math.min(Math.max(n, 1) - 1, list.size() - 1));
        } else {
            String[] d = DEFAULTS.getOrDefault(kind, new String[]{""});
            t = d[Math.min(Math.max(n, 1) - 1, d.length - 1)];
        }
        return fillText(t, kv);
    }

    /** Isi placeholder pada teks mentah (mis. hint_text/done_text langkah, atau teks petunjuk). */
    String fillText(String t, String... kv) {
        t = t.replace("{npc}", npcName)
             .replace("{phrase1}", phrase1)
             .replace("{phrase2}", phrase2)
             .replace("{claim}", menuClaim);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            t = t.replace("{" + kv[i] + "}", kv[i + 1]);
        }
        return t;
    }
}
