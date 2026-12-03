package game.event.natal;

import client.io.Session;

import java.io.IOException;

/** NPC Nenek Santa (id -140): lore saja (padanan Bapak-Bapak). */
public class NpcNenekSanta {

    public static void onReceivedMenu(Session s, int index) throws IOException {
        s.p.sendNoticeBox(
            "Halo Nak, aku Nenek Santa.\n\n" +
            "Natal adalah waktu berbagi dan kehangatan.\n" +
            "Datanglah ke desa saat Natal tiba, dan bantu kami menjaga Pohon Natal dari Grinch!"
        );
    }
}
