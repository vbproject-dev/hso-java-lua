package equipment;

import client.Player;
import core.Service;
import template.ItemTemplate3;
import template.MedalV2Config;
import template.Option;

import template.Item3;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static equipment.EnumOption.*;

/** Khusus GM: membuat Medal V2 Hijau tier 15 dengan semua stat bernilai maksimum. */
public class MedalGM {

    private static final int HIJAU = 5;

    public static void buatRataKanan(Player p, int clazz) throws IOException {
        // cek ulang di sini, jangan hanya mengandalkan menu yang disembunyikan
        if (p.conn.ac_admin <= 3) return;
        if (p.item.get_bag_able() < 1) {
            Service.send_notice_box(p.conn, "Tas penuh!");
            return;
        }

        short id = MedalV2Config.getMedalItemIdFromIndexV2(clazz);
        if (id == -1) return;
        ItemTemplate3 temp = ItemTemplate3.item.get((int) id);

        Item3 medal = new Item3();
        medal.id = temp.getId();
        medal.clazz = temp.getClazz();
        medal.type = temp.getType();
        medal.level = 60;
        medal.icon = temp.getIcon();
        medal.color = (byte) HIJAU;
        medal.part = temp.getPart();
        medal.name = temp.getName();
        medal.tier = 15;
        medal.time_use = 0;
        medal.islock = true; // terkunci, supaya tidak beredar ke pemain lain
        medal.opMedal = List.of();
        medal.op = new ArrayList<>(semuaStat(id));

        p.item.add_item_bag3(medal);
        p.item.charInventory(3);
        System.out.println("[GM] " + p.name + " membuat " + medal.name + " rata kanan");
        Service.send_notice_box(p.conn, medal.name + " rata kanan masuk ke tas.");
    }

    private static List<Option> semuaStat(short idItem) {
        List<StatConfig> configs = new ArrayList<>();

        // Semua jenis damage dan damage %
        for (EnumOption e : List.of(PHYSICAL_DMG, ICE_DMG, FIRE_DMG, LIGHTING_DMG, POISON_DMG)) {
            configs.add(new StatConfig(e, 1600, 1600));
        }
        for (EnumOption e : List.of(PHYSICAL_DMG_P, ICE_DMG_P, FIRE_DMG_P, LIGHTING_DMG_P, POISON_DMG_P)) {
            configs.add(new StatConfig(e, 11, 11));
        }
        List<Option> hasil = new ArrayList<>();
        for (StatConfig c : configs) {
            hasil.add(new StatEntry(c.getOption(), c.getMaxValue()).toOption(idItem));
        }

        // Semua stat dari pool Medal V2, diambil nilai tertingginya
        for (List<StatConfig> grup : StatGenerator.buildMedalV2Pool()) {
            for (StatConfig c : grup) {
                hasil.add(new StatEntry(c.getOption(), maksimum(c)).toOption(idItem));
            }
        }
        return hasil;
    }

    // Mengikuti aturan kenaikan per warna di StatConfig.generateRandomValue
    private static double maksimum(StatConfig c) {
        double max = c.getMaxValue();
        if (c.getMinValue() == max) return max;
        if (c.getOption().isPercent()) return max + HIJAU;
        return switch (c.getOption()) {
            case STR, VIT, DEX, INT -> max + HIJAU * 5;
            case PASSIVE_SKILL, ATK_SKILL -> max + HIJAU;
            default -> max + HIJAU * 100;
        };
    }
}