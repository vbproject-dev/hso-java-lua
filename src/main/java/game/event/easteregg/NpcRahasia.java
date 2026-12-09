package game.event.easteregg;

import client.Player;
import client.io.Session;

import java.io.IOException;

/**
 * NpcRahasia — handler klik NPC untuk SEMUA egg (id NPC & isi dialog diambil dari DB).
 *
 * Dipanggil dari MenuController.java (sebelum switch utama):
 *   if (EasterEggEvent.isEggNpc(npcId)) {
 *       NpcRahasia.onReceivedMenu(conn, npcId, index);
 *       return;
 *   }
 *
 * Menu: 0 = menu_talk (ngobrol), 1 = menu_claim (klaim hadiah / serahkan item), 2 = menu_top (papan penemu)
 */
public class NpcRahasia {

    public static void onReceivedMenu(Session s, int npcId, int index) throws IOException {
        Player p = s.p;
        EggConfig egg = EasterEggEvent.eggByNpc(npcId);
        if (egg == null) {
            p.sendNoticeBox("Tidak ada siapa-siapa di sini.");
            return;
        }
        if (!EasterEggEvent.isNpcInPlayerMap(p, egg)) {
            p.sendNoticeBox(egg.text("NPC_GONE"));
            return;
        }
        if (index == 2) { // papan penemu: boleh dilihat siapa saja
            EasterEggEvent.showTop(p, egg);
            return;
        }
        if (EasterEggEvent.alreadyClaimed(p, egg)) {
            p.sendNoticeBox(egg.text("ALREADY_DONE"));
            return;
        }
        if (EasterEggEvent.progressOf(p, egg).stage == EggProgress.NONE) {
            p.sendNoticeBox(egg.text("NO_PROGRESS"));
            return;
        }

        switch (index) {
            case 0 -> EasterEggEvent.talk(p, egg);
            case 1 -> EasterEggEvent.claim(p, egg);
            default -> p.sendNoticeBox("...");
        }
    }
}
