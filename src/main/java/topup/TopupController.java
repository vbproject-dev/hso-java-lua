package topup;

import client.Player;

import core.Service;
import core.Util;
import lombok.extern.slf4j.Slf4j;
import utils.SQLHelper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;


@Slf4j
public class TopupController {

    private volatile List<Topup> topups = new CopyOnWriteArrayList<>();

    /** id topup yang sudah pernah di-warn (tipe tidak valid / jumlah 0) supaya log tidak spam tiap menit. */
    private final Set<Integer> warned = ConcurrentHashMap.newKeySet();

    private TopupController() {
    }

    private static class Holder {
        private static final TopupController INSTANCE = new TopupController();
    }

    public static TopupController getInstance() {
        return Holder.INSTANCE;
    }

    public void find(Player player) {
        List<Short> items = new ArrayList<>();
        List<Integer> quantities = new ArrayList<>();
        List<Short> categories = new ArrayList<>();

        for (Topup t : topups) {
            try {
                if (t.getName() == null || !t.getName().equalsIgnoreCase(player.name)) continue;

                if (t.getStatus() != Status.PENDING) {
                    topups.remove(t);
                    continue;
                }

                // FIX 1: validasi SEBELUM status diubah ke SUCCESS.
                // Dulu status langsung di-set SUCCESS walau type tidak dikenal (ITEM / null)
                // atau jumlah <= 0 -> di DB "success" tapi player tidak menerima apa-apa.
                if ((t.getType() != TopupType.GOLD && t.getType() != TopupType.GEM) || t.getAmount() <= 0) {
                    if (warned.add(t.getId())) {
                        log.warn("Topup id={} player={} dilewati: type={} jumlah={} (hanya GOLD/GEM dengan jumlah > 0 yang didukung). Status dibiarkan PENDING.",
                                t.getId(), player.name, t.getType(), t.getAmount());
                    }
                    topups.remove(t);
                    continue;
                }

                // Klaim baris (anti double-credit antar-tick / antar-proses)
                boolean claimed = SQLHelper
                        .update("user_topup")
                        .where("id", t.getId())
                        .where("status", Status.PENDING.name())
                        .set("status", Status.SUCCESS.name())
                        .execute();

                if (!claimed) {
                    log.warn("Topup id={} sudah diproses sebelumnya, skip grant (anti double).", t.getId());
                    topups.remove(t);
                    continue;
                }

                // FIX 2: kalau pemberian gagal setelah status jadi SUCCESS, kembalikan ke PENDING
                // supaya dicoba lagi di tick berikutnya (bukan hilang diam-diam).
                try {
                    long before;
                    long after;
                    if (t.getType() == TopupType.GOLD) {
                        before = player.getGold();
                        player.updateGold(t.getAmount());
                        after = player.getGold();
                        items.add((short) -1);
                    } else {
                        before = player.getGem();
                        player.updateGem(t.getAmount());
                        after = player.getGem();
                        items.add((short) -2);
                    }
                    categories.add((short) 4);
                    quantities.add((int) Math.min(t.getAmount(), Integer.MAX_VALUE));

                    // FIX 3: log jelas buat audit, sekaligus ketahuan kalau saldo kena cap
                    log.info("Topup id={} {} +{} untuk {} (saldo {} -> {})",
                            t.getId(), t.getType(), t.getAmount(), player.name, before, after);

                    addTopupPoint(player, t.getType(), t.getAmount());

                    // FIX 5: simpan saldo ke DB sekarang juga. Sebelumnya gold/gem hanya berubah
                    // di memori dan baru tertulis saat save berkala / logout, jadi kalau player
                    // ter-disconnect, server restart, atau data ter-overwrite, topup "hilang"
                    // padahal status di user_topup sudah SUCCESS.
                    player.flush();
                } catch (Exception grantEx) {
                    log.error("Gagal memberi topup id={} ke {}, status dikembalikan ke PENDING", t.getId(), player.name, grantEx);
                    SQLHelper.update("user_topup")
                            .where("id", t.getId())
                            .where("status", Status.SUCCESS.name())
                            .set("status", Status.PENDING.name())
                            .execute();
                    continue; // jangan remove dari list, biar dicoba lagi
                }

                t.setStatus(Status.SUCCESS);
                topups.remove(t);

            } catch (Exception e) {
                log.error("Gagal memproses topup id={} untuk player={}", t.getId(), player.name, e);
            }
        }

        if (!items.isEmpty()) {
            try {
                short[] ar_id = new short[items.size()];
                int[] ar_quant = new int[quantities.size()];
                short[] ar_type = new short[categories.size()];
                for (int i = 0; i < ar_id.length; i++) {
                    ar_id[i] = items.get(i);
                    ar_quant[i] = quantities.get(i);
                    ar_type[i] = categories.get(i);
                }
                player.item.charInventory(4);
                Service.Show_open_box_notice_item(player, "Berhasil Top Up", ar_id, ar_quant, ar_type);
            } catch (Exception e) {
                log.error("Gagal menampilkan notice topup untuk player={}", player.name, e);
            }
        }
    }

    /**
     * Akumulasi poin top up player, dipisah antara emas dan permata.
     * - GOLD -> kolom `poin_isi_ulang_emas`
     * - GEM  -> kolom `poin_isi_ulang_permata`
     * Kegagalan di sini TIDAK boleh membatalkan topup (hanya poin bonus), jadi exception ditelan + dilog.
     */
    private void addTopupPoint(Player player, TopupType type, long amount) {
        if (amount <= 0) return;

        String column = (type == TopupType.GOLD) ? "poin_isi_ulang_emas" : "poin_isi_ulang_permata";

        try {
            boolean ok = SQLHelper
                    .update("player")
                    .where("id", player.objectId)
                    .increment(column, amount)
                    .execute();

            if (!ok) {
                log.warn("Gagal update kolom {} untuk player={} (amount={})", column, player.name, amount);
                return;
            }

            if (type == TopupType.GOLD) {
                player.poinIsiUlangEmas += amount;
                notifyTopupPoint(player, "emas", player.poinIsiUlangEmas);
            } else {
                player.poinIsiUlangPermata += amount;
                notifyTopupPoint(player, "permata", player.poinIsiUlangPermata);
            }
        } catch (Exception e) {
            log.error("Gagal menambah poin topup ({}) untuk player={}", type, player.name, e);
        }
    }

    private void notifyTopupPoint(Player player, String label, long total) {
        try {
            if (player.conn != null) {
                Service.send_notice_nobox_white(player.conn,
                        "Total poin isi ulang " + label + " kamu sekarang: " + Util.shortFormat(total));
            }
        } catch (Exception e) {
            log.error("Gagal kirim notice poin topup untuk player={}", player.name, e);
        }
    }

    public void loadData() {
        try {
            List<Topup> loaded = SQLHelper
                    .selectFrom("user_topup")
                    .where("status", Status.PENDING.name())
                    .get(rs -> {

                        Topup t = new Topup();
                        t.setId(rs.getInt("id"));
                        t.setName(rs.getString("name"));
                        t.setAmount(rs.getLong("jumlah"));

                        // FIX 4: satu baris dengan type aneh (mis. 'gems', 'permata', kosong) dulu
                        // melempar exception dan menggagalkan load SEMUA topup. Sekarang type = null
                        // untuk baris itu saja; find() yang melaporkannya.
                        try {
                            t.setType(TopupType.valueOf(rs.getString("type").trim().toUpperCase()));
                        } catch (Exception badType) {
                            t.setType(null);
                        }
                        t.setStatus(Status.PENDING);

                        LocalDateTime ldt = rs.getObject("created_at", LocalDateTime.class);
                        t.setDate(ldt != null ? ldt.toLocalDate() : null);

                        return t;
                    });

            if (loaded != null) {
                topups = new CopyOnWriteArrayList<>(loaded);
                log.info("Loaded {} topup data ", topups.size());
            } else {
                log.warn("loadData() mengembalikan null, list topup tidak diubah.");
            }
        } catch (Exception e) {
            log.error("Gagal load data topup", e);
        }
    }
}