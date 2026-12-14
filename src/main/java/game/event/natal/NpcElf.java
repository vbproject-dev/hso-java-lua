package game.event.natal;

import client.Player;
import client.io.Session;
import core.Service;
import core.Util;
import game.event.EventTop;
import game.event.GameEventManager;
import game.items.ExchangeService;
import game.items.models.ExchangeItem;
import game.items.models.RequiredItem;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** NPC Elf: tukar bahan -> hadiah acak item4 (padanan Dukun). */
public class NpcElf {

    public static final int NPC_ID = -139;
    private static final String KEY_RITUAL = "natal_elf";

    // Pool hadiah acak (item4) untuk setiap pembungkusan hadiah. Format: {itemId, weight, minQty, maxQty}.
    private static final int[][] POOL_ITEM4 = {
            {345, 80, 1, 1},
            {346, 19, 1, 1},
            {347, 1, 1, 1},
    };

    private static final byte CAT_ITEM4 = 4;
    private static final int MAX_STACK = 32000;

    public static void catatNarikSapi(String playerName) {
        ChristmasEvent event = GameEventManager.gI().getEvent(ChristmasEvent.class);
        if (event == null || event.shouldBeRemoved()) return;
        EventTop.add(EventTop.NATAL_SAPI, playerName, 1);
    }

    public static void onReceivedMenu(Session s, int index) throws IOException {
        ChristmasEvent event = GameEventManager.gI().getEvent(ChristmasEvent.class);

        if (event == null || event.shouldBeRemoved()) {
            s.p.sendNoticeBox("Bengkel mainan belum buka, Nak.\nDatang kembali saat Natal tiba.");
            return;
        }

        switch (index) {
            case 0 -> {
                ExchangeItem item = ExchangeService.gI().getItem(NPC_ID, KEY_RITUAL);
                if (item == null) {
                    s.p.sendNoticeBox("Pembuatan hadiah belum bisa dilakukan sekarang. Hubungi Admin!");
                    return;
                }
                if (event.isHadiahDikunci()) {
                    s.p.sendNoticeBox("Pohon Natal hancur malam ini...\nHadiah tidak bisa dibuat. Coba lagi besok.");
                    return;
                }

                int jumlah = ExchangeService.gI().getMaxExchangeCount(s.p, item.getRequirements());
                if (ExchangeService.gI().exchange(s.p, item) && jumlah > 0) {
                    EventTop.add(EventTop.NATAL_ELF, s.p.name, jumlah);
                    beriHadiahAcak(s.p, jumlah);
                }
            }

            case 2 -> s.p.sendNoticeBox(EventTop.buildText(EventTop.NATAL_ELF,
                    "TOP PEMBUAT HADIAH", "x", s.p.name));

            case 3 -> s.p.sendNoticeBox(EventTop.buildText(EventTop.NATAL_SAPI,
                    "TOP NARIK SAPI", "x", s.p.name));

            default -> {
                StringBuilder info = new StringBuilder();
                info.append("Aku Yuki Onna pembantu Santa.\n\n");
                info.append("Bantu aku membungkus hadiah supaya semua anak desa kebagian!\n\n");

                ExchangeItem ritual = ExchangeService.gI().getItem(NPC_ID, KEY_RITUAL);
                if (ritual != null && ritual.getRequirements() != null) {
                    info.append("Bahan yang dibutuhkan:\n");
                    for (RequiredItem it : ritual.getRequirements()) {
                        info.append(" - ")
                            .append(ExchangeService.resolveItemName(it))
                            .append(" ").append(it.getQuantity()).append(" pcs\n");
                    }
                } else {
                    info.append("Bahan belum diatur. Hubungi Admin!\n");
                }
                info.append("\nSetiap pembungkusan berhasil, kamu akan mendapat hadiah acak.");
                s.p.sendNoticeBox(info.toString());
            }
        }
    }

    private static void beriHadiahAcak(Player p, int jumlah) throws IOException {
        int total = 0;
        for (int[] r : POOL_ITEM4) total += r[1];
        if (total <= 0) return;

        Map<Integer, Integer> hasil = new LinkedHashMap<>();
        for (int i = 0; i < jumlah; i++) {
            int roll = Util.nextInt(total);
            for (int[] r : POOL_ITEM4) {
                roll -= r[1];
                if (roll < 0) {
                    hasil.merge(r[0], Util.nextInt(r[2], r[3]), Integer::sum);
                    break;
                }
            }
        }
        if (hasil.isEmpty()) return;

        short[] id = new short[hasil.size()];
        int[] qty = new int[hasil.size()];
        short[] type = new short[hasil.size()];
        int n = 0;
        for (Map.Entry<Integer, Integer> e : hasil.entrySet()) {
            int q = Math.min(e.getValue(), MAX_STACK);
            p.item.add_item_bag47(e.getKey().shortValue(), (short) q, CAT_ITEM4);
            id[n] = e.getKey().shortValue();
            qty[n] = q;
            type[n] = CAT_ITEM4;
            n++;
        }
        // add_item_bag47() cuma update data server; charInventory() kirim ke client
        p.item.charInventory(4);
        Service.Show_open_box_notice_item(p, "Hadiah Acak Natal", id, qty, type);
    }
}