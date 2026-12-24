package menu;

import client.Player;
import core.Service;
import template.Item3;
import template.Medal_Material_V2;
import utils.CheckItem;

import java.io.IOException;
import java.util.List;

/** NPC Ancient City: Astronot (-113) dan Dokter (-114). Tidak memberi hadiah apa pun. */
public class NpcAncientCity {

    public static void openAstronot(Player player) {
        List<Menu> kuis = MenuHelper.SubMenuBuilder.create(-113)
                .submenu("Soal 1: jumlah material 1 medal?", jawaban("5", "3", "7"))
                .submenu("Soal 2: material V2 bisa digabung?", jawaban("Tidak", "Bisa", "Hanya ungu"))
                .submenu("Soal 3: tier tertinggi medal?", jawaban("15", "10", "20"))
                .build();

        open(player, -113, "Astronot", MenuHelper.forNpc(-113)
                .menu("Melihat", p -> notice(p, "Resep 1 Medal V2:\n2 material putih\n1 biru\n1 kuning\n1 ungu\n"
                        + "Bahan diacak untuk tiap kelas. Cek di Pandai Medal."))
                .submenu("Kuis", kuis)
                .menu("Informasi", p -> notice(p, "Beli bahan di Toko Material pada Pandai Medal, "
                        + "lalu pilih Buat Medal V2 sesuai kelasmu."))
                .build());
    }

    public static void openDokter(Player player) {
        open(player, -114, "Dokter", MenuHelper.forNpc(-114)
                .menu("Periksa", NpcAncientCity::periksa)
                .menu("Informasi", p -> notice(p, "Aku memeriksa Medal V2 yang kamu pakai dan stok bahan di tasmu."))
                .build());
    }

    // Pilihan pertama yang dikirim adalah jawaban benar; urutan tampil digeser
    private static List<Menu> jawaban(String benar, String salah1, String salah2) {
        return MenuHelper.SubMenuBuilder.create(-113)
                .item(salah1, p -> notice(p, "Salah, coba lagi."))
                .item(benar, p -> notice(p, "Benar!"))
                .item(salah2, p -> notice(p, "Salah, coba lagi."))
                .build();
    }

    private static void periksa(Player p) throws IOException {
        StringBuilder s = new StringBuilder("Medal V2 terpakai:\n");
        boolean ada = false;
        for (int i = 10; i < 24; i++) {
            Item3 w = p.item.wear[i];
            if (w == null || w.type != 16 || !CheckItem.isMedalV2(w.id)) continue;
            ada = true;
            s.append(w.name).append(" (tier ").append(w.tier).append("/15)\n");
        }
        if (!ada) s.append("belum ada\n");

        int putih = 0;
        for (short[] grup : Medal_Material_V2.m_white) putih += hitung(p, grup);
        s.append("Bahan di tas:\nPutih ").append(putih)
                .append(", Biru ").append(hitung(p, Medal_Material_V2.m_blue))
                .append(", Kuning ").append(hitung(p, Medal_Material_V2.m_yellow))
                .append(", Ungu ").append(hitung(p, Medal_Material_V2.m_violet));
        notice(p, s.toString());
    }

    private static int hitung(Player p, short[] ids) {
        int total = 0;
        for (short id : ids) total += p.item.total_item_by_id(7, id);
        return total;
    }

    private static void notice(Player p, String text) throws IOException {
        Service.send_notice_box(p.conn, text);
    }

    private static void open(Player player, int npc, String title, List<Menu> menus) {
        MenuManager.openMenu(player, Menu.builder().npc(npc).title(title).name("").menus(menus).build());
    }
}
