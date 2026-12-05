package game.event.natal;

import game.event.GameEventManager;
import client.io.Session;
import game.items.ExchangeService;
import game.items.models.ExchangeItem;
import game.items.models.RequiredItem;

import java.io.IOException;

public class NpcSantaLady {

    public static final String KEY_BOX1 = "natal_box1";
    public static final String KEY_BOX2  = "natal_box2";
    public static final String KEY_BOX3  = "natal_box3";

    public static void onReceivedMenu(Session s, int index) throws IOException {
        ChristmasEvent event = GameEventManager.gI().getEvent(ChristmasEvent.class);

        if (event == null || event.shouldBeRemoved()) {
            s.p.sendNoticeBox(
                "Maaf Ksatria, event Natal belum dimulai atau sudah berakhir.\n" +
                "Kembali lagi pada 1 Desember - 1 Januari!"
            );
            return;
        }

        switch (index) {
            case 0 -> {
                ExchangeItem item = ExchangeService.gI().getItem(-136, KEY_BOX1);
                if (item == null) {
                    s.p.sendNoticeBox("Box Kecil Natal belum diatur.\nHubungi Admin!");
                    return;
                }
                ExchangeService.gI().exchange(s.p, item);
            }
            case 1 -> {
                ExchangeItem item = ExchangeService.gI().getItem(-136, KEY_BOX2);
                if (item == null) {
                    s.p.sendNoticeBox("Box Sedang Natal belum diatur.\nHubungi Admin!");
                    return;
                }
                ExchangeService.gI().exchange(s.p, item);
            }
            case 2 -> {
                ExchangeItem item = ExchangeService.gI().getItem(-136, KEY_BOX3);
                if (item == null) {
                    s.p.sendNoticeBox("Box Besar Natal belum diatur.\nHubungi Admin!");
                    return;
                }
                ExchangeService.gI().exchange(s.p, item);
            }
            default -> {
                StringBuilder info = new StringBuilder();
                info.append("Selamat Natal, Ksatria!\n\n");

                ExchangeItem hadiah = ExchangeService.gI().getItem(-136, KEY_BOX1);
                if (hadiah != null && hadiah.getRequirements() != null) {
                    info.append("=== BAHAN BOX KECIL: ===\n");
                    for (RequiredItem it : hadiah.getRequirements()) {
                        info.append(" - ")
                            .append(ExchangeService.resolveItemName(it))
                            .append(" ").append(it.getQuantity()).append(" pcs\n");
                    }
                    // info.append("\n");
                }

                ExchangeItem hadiah1 = ExchangeService.gI().getItem(-136, KEY_BOX2);
                if (hadiah1 != null && hadiah1.getRequirements() != null) {
                    info.append("=== BAHAN BOX SEDANG: ===\n");
                    for (RequiredItem it : hadiah1.getRequirements()) {
                        info.append(" - ")
                            .append(ExchangeService.resolveItemName(it))
                            .append(" ").append(it.getQuantity()).append(" pcs\n");
                    }
                }

                ExchangeItem hadiah2 = ExchangeService.gI().getItem(-136, KEY_BOX3);
                if (hadiah2 != null && hadiah2.getRequirements() != null) {
                    info.append("=== BAHAN BOX BESAR: ===\n");
                    for (RequiredItem it : hadiah2.getRequirements()) {
                        info.append(" - ")
                            .append(ExchangeService.resolveItemName(it))
                            .append(" ").append(it.getQuantity()).append(" pcs\n");
                    }
                }

                s.p.sendNoticeBox(info.toString());
            }
        }
    }
}
