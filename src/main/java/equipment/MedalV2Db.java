package equipment;

import com.google.gson.*;
import core.SQL;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.*;

/** Pengaturan Medal V2 dari web admin. Dibaca ulang tiap 30 detik; kalau gagal, pakai angka bawaan kode. */
public class MedalV2Db {
    private static long waktu;
    private static List<List<int[]>> grup = new ArrayList<>(); // {opt_id, min, max, bobot}
    private static final Map<Integer, Integer> bobot = new HashMap<>();
    private static final Map<Integer, int[]> warna = new TreeMap<>(); // {peluang, jumlah, batas}

    private static synchronized void muat() {
        if (System.currentTimeMillis() - waktu < 30_000) return;
        waktu = System.currentTimeMillis();
        try (Connection c = SQL.gI().getConnection(); Statement st = c.createStatement()) {
            Map<Integer, List<int[]>> g = new TreeMap<>();
            Map<Integer, Integer> b = new HashMap<>();
            Map<Integer, int[]> w = new TreeMap<>();
            Map<String, JsonArray> data = new HashMap<>();
            try (ResultSet r = st.executeQuery("SELECT nama, data FROM medal2_config WHERE nama IN ('stat','warna')")) {
                while (r.next()) data.put(r.getString(1), JsonParser.parseString(r.getString(2)).getAsJsonArray());
            }
            for (JsonElement e : data.get("stat")) {
                JsonObject o = e.getAsJsonObject();
                int id = o.get("opt_id").getAsInt(), min = o.get("min_v").getAsInt(), max = o.get("max_v").getAsInt();
                int bbt = o.get("bobot").getAsInt();
                if (o.get("aktif").getAsInt() != 1 || bbt <= 0 || min > max || EnumOption.fromId(id) == null) continue;
                g.computeIfAbsent(o.get("grup").getAsInt(), k -> new ArrayList<>()).add(new int[]{id, min, max});
                b.put(id, bbt);
            }
            for (JsonElement e : data.get("warna")) {
                JsonObject o = e.getAsJsonObject();
                w.put(o.get("warna").getAsInt(), new int[]{o.get("peluang").getAsInt(),
                        o.get("jumlah_stat").getAsInt(), o.get("batas_upgrade").getAsInt()});
            }
            grup = new ArrayList<>(g.values());
            bobot.clear();
            bobot.putAll(b);
            warna.clear();
            warna.putAll(w);
        } catch (Exception e) {
            System.out.println("[MedalV2Db] gagal memuat: " + e.getMessage());
        }
    }

    /** null = tabel kosong, pakai pool bawaan. StatConfig selalu dibuat baru karena nilainya berubah saat diacak. */
    static synchronized List<List<StatConfig>> pool() {
        muat();
        if (grup.isEmpty()) return null;
        List<List<StatConfig>> hasil = new ArrayList<>();
        for (List<int[]> g : grup) {
            List<StatConfig> isi = new ArrayList<>();
            for (int[] s : g) isi.add(new StatConfig(EnumOption.fromId(s[0]), s[1], s[2]));
            hasil.add(isi);
        }
        return hasil;
    }

    private static synchronized int bobot(List<StatConfig> g) {
        return bobot.getOrDefault(g.get(0).getOption().getId(), 10);
    }

    /** Acak urutan grup, bobot besar cenderung di depan. */
    static void acak(List<List<StatConfig>> groups, Random random) {
        Map<List<StatConfig>, Double> kunci = new IdentityHashMap<>();
        for (List<StatConfig> g : groups) kunci.put(g, -Math.log(1 - random.nextDouble()) / bobot(g));
        groups.sort(Comparator.comparingDouble(kunci::get));
    }

    static List<StatConfig> pilih(List<List<StatConfig>> groups, Random random) {
        List<List<StatConfig>> salinan = new ArrayList<>(groups);
        acak(salinan, random);
        return salinan.get(0);
    }

    static synchronized int jumlah(int w, int bawaan) {
        muat();
        return warna.containsKey(w) ? warna.get(w)[1] : bawaan;
    }

    static synchronized int batas(int w, int bawaan) {
        muat();
        return warna.containsKey(w) ? warna.get(w)[2] : bawaan;
    }

    public static synchronized byte rollWarna() {
        muat();
        int total = warna.values().stream().mapToInt(v -> v[0]).sum();
        if (total <= 0) return 0;
        int r = new Random().nextInt(total);
        for (Map.Entry<Integer, int[]> e : warna.entrySet()) {
            r -= e.getValue()[0];
            if (r < 0) return e.getKey().byteValue();
        }
        return 0;
    }
}
