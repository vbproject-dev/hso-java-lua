package game.event.natal;

import client.Player;
import client.io.Session;
import core.Service;
import core.Util;
import game.event.GameEventManager;

import java.io.IOException;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** NPC Manusia Salju (id -138): hadiah kejutan harian (padanan Pocong). */
public class NpcManusiaSalju {

    private static final Map<String, LocalDate> lastClaimDate = new ConcurrentHashMap<>();

    private static final int TREAT_CHANCE_PCT = 70; // sisanya (30%) cuma bercanda
    private static final int TREAT_MIN = 2;
    private static final int TREAT_MAX = 15;

    public static void onReceivedMenu(Session s, int index) throws IOException {
        ChristmasEvent event = GameEventManager.gI().getEvent(ChristmasEvent.class);

        if (event == null || event.shouldBeRemoved()) {
            s.p.sendNoticeBox("Manusia salju itu diam saja... sepertinya belum Natal.");
            return;
        }

        switch (index) {
            case 0 -> claimHadiah(s.p);
            default -> s.p.sendNoticeBox(
                "*Manusia Salju melambai dengan ranting*\n\n" +
                "Ayo main tebak hadiah denganku — sekali sehari!\n" +
                "70% kamu dapat Material Natal gratis, 30% cuma dikerjain (gak rugi apa-apa kok)."
            );
        }
    }

    private static void claimHadiah(Player p) throws IOException {
        LocalDate today = LocalDate.now();
        LocalDate last = lastClaimDate.get(p.name);

        if (last != null && last.isEqual(today)) {
            p.sendNoticeBox("Manusia Salju sudah main sama kamu hari ini. Datang lagi besok ya!");
            return;
        }
        lastClaimDate.put(p.name, today);

        if (Util.random(99) < TREAT_CHANCE_PCT) {
            short qty = (short) Util.nextInt(TREAT_MIN, TREAT_MAX);
            p.item.add_item_bag47(GrinchAmbush.TOKEN_ID, qty, GrinchAmbush.ITEM_CAT_MATERIAL);
            p.item.charInventory(7);
            Service.Show_open_box_notice_item(
                p, "Hadiah Kejutan! Kamu Mendapatkan",
                new short[]{GrinchAmbush.TOKEN_ID},
                new int[]{qty},
                new short[]{GrinchAmbush.ITEM_CAT_MATERIAL}
            );
        } else {
            p.sendNoticeBox(
                "\"HO HO... eh, salah!\" Manusia Salju ternyata cuma menyembunyikan bola salju...\n" +
                "...lalu melemparnya ke kamu. Gak dapat apa-apa kali ini. Coba lagi besok!"
            );
        }
    }
}
