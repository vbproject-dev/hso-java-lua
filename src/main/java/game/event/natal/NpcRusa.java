package game.event.natal;

import client.io.Session;
import game.event.GameEventManager;

import java.io.IOException;

/** NPC Rusa Kutub (id -136): mendeteksi lokasi Grinch (padanan Banaspati). */
public class NpcRusa {

    public static void onReceivedMenu(Session s, int index) throws IOException {
        ChristmasEvent event = GameEventManager.gI().getEvent(ChristmasEvent.class);

        if (event == null || event.shouldBeRemoved()) {
            s.p.sendNoticeBox("Salju belum turun... belum ada tanda-tanda Natal, Nak.");
            return;
        }

        switch (index) {
            case 0 -> {
                GrinchAmbush ambush = GameEventManager.gI().getEvent(GrinchAmbush.class);
                if (ambush != null && ambush.isGhostActive()) {
                    String mapName = ambush.getGhostMapName();
                    s.p.sendNoticeBox(
                        "🦌 Hidung Rusa berkedip merah!\n\n" +
                        "\"Aku mencium Grinch... di " + (mapName != null ? mapName : "suatu tempat") + "!\n" +
                        "Cepat ke sana sebelum dia kabur membawa hadiah Natal!\""
                    );
                } else {
                    s.p.sendNoticeBox(
                        "🦌 Hidung Rusa tenang.\n\n" +
                        "\"Tidak ada Grinch yang berkeliaran saat ini. Coba tanya lagi nanti, Nak.\""
                    );
                }
            }
            default -> s.p.sendNoticeBox(
                "Aku Rusa Kutub penarik kereta Santa.\n\n" +
                "Setiap Natal, Grinch muncul tiba-tiba untuk mencuri hadiah.\n\n" +
                "Tanya aku kapan saja untuk tahu di mana dia bersembunyi — " +
                "tapi keberanianmu sendiri yang menentukan hasilnya."
            );
        }
    }
}
