package game.event.natal;

import client.io.Session;
import game.event.EventTop;
import game.event.GameEventManager;
import game.items.ExchangeService;
import game.items.models.ExchangeItem;
import game.items.models.RequiredItem;

import java.io.IOException;

/** NPC Elf (id -137): tukar bahan -> Kotak Hadiah Natal (padanan Dukun). */
public class NpcElf {

    public static final int NPC_ID = -137;
    private static final String KEY_RITUAL = "natal_elf";

    /**
     * Catat 1x pengiriman dagang (narik sapi / pet di buon) yang berhasil.
     * Hanya dihitung selama musim Natal aktif; di luar itu diabaikan.
     */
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
                info.append("\nSetiap pembungkusan berhasil, kamu akan mendapat Kotak Hadiah Natal.");
                s.p.sendNoticeBox(info.toString());
            }
        }
    }
}
