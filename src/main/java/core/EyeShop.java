package core;

import client.Player;
import client.io.Message;
import client.io.Session;
import game.map.MapService;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class EyeShop {

    private EyeShop() {
    }

    public static final byte TYPE = 2;
    /** icon part type 5 = ICON_OFFSET + id mata (hasil salinan 4_N -> 5_(200+N)). */
    public static final int ICON_OFFSET = 200;
    public static final int PRICE_GEM = 500;

    private static final Set<Integer> OPEN = ConcurrentHashMap.newKeySet();

    private static final List<Integer> EYES_ALL = List.of( 9, 10, 11, 12, 13, 14, 15);

    private static List<Integer> eyesFor(Player p) {
        return EYES_ALL;
    }

    private static final Map<Integer, String> EYE_NAMES = Map.ofEntries(
            Map.entry(9, "Mata Polos"),
            Map.entry(10, "Mata Tajam"),
            Map.entry(11, "Mata Sipit"),
            Map.entry(12, "Mata Bulat"),
            Map.entry(13, "Mata Ceria"),
            Map.entry(14, "Mata Lembut"),
            Map.entry(15, "Mata Rimba")
    );

    public static boolean isOpen(Player p) {
        return OPEN.contains((int) p.objectId);
    }

    public static void close(Player p) {
        OPEN.remove((int) p.objectId);
    }

    public static void open(Session conn) throws IOException {
        List<Integer> eyes = eyesFor(conn.p);
        OPEN.add((int) conn.p.objectId);
        Message m = new Message(23);
        m.writer().writeUTF("Toko Mata");
        m.writer().writeByte(TYPE);
        m.writer().writeShort(eyes.size());
        for (int id : eyes) {
            m.writer().writeShort(id);                       // id item = id mata (dikirim balik klien saat beli)
            m.writer().writeUTF(EYE_NAMES.getOrDefault(id, "Mata " + id));
            m.writer().writeShort(ICON_OFFSET + id);         // icon = part 5_(200+id)
            m.writer().writeLong(PRICE_GEM);
            m.writer().writeByte(1);
            m.writer().writeByte(0);                         // options
        }
        conn.addmsg(m);
        m.cleanup();
    }

    public static void buy(Player p, int eyeId) throws IOException {
        if (!eyesFor(p).contains(eyeId)) {          // validasi server-side
            return;
        }
        if (p.eye == eyeId) {
            Service.send_notice_box(p.conn, "Kamu sudah memakai style mata ini");
            return;
        }
        if (p.getGem() < PRICE_GEM) {
            Service.send_notice_box(p.conn, "Permata tidak cukup, butuh " + PRICE_GEM);
            return;
        }
        p.updateGem(-PRICE_GEM);
        p.eye = (byte) eyeId;
        Log.gI().add_log(p.name, "Beli mata style " + eyeId + " menghabiskan " + PRICE_GEM + " permata");
        for (int i = 0; i < p.map.players.size(); i++) {
            Player p0 = p.map.players.get(i);
            if (p0.objectId != p.objectId && Math.abs(p0.x - p.x) < 200 && Math.abs(p0.y - p.y) < 200) {
                MapService.send_in4_other_char(p0.map, p0, p);
            }
        }
        Service.sendMainCharInfo(p);
        p.item.charInventory(5);
    }
}