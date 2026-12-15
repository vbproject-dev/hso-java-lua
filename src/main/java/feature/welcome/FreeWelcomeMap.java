package feature.welcome;

import client.Player;
import client.io.Message;
import core.Service;
import game.map.Eff_special_skill;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class FreeWelcomeMap {

    // ---------------------------------------------------------------
    // Konfigurasi per map
    // ---------------------------------------------------------------
    public static class Config {
        final String title;      // judul di notice box
        final String[] lines;    // isi sambutan (satu baris per elemen)
        final boolean useBox;    // true = notice box (seperti premium), false = teks kuning di layar
        final int weatherType;   // tipe cuaca client (opcode 76). 2 = salju (dipakai GerbangNatal). -1 = tanpa cuaca
        final int effId;         // id efek ke player (Eff_special_skill.send_eff_Vip). -1 = tanpa efek
        final int effMs;         // lama efek (ms)

        Config(String title, String[] lines, boolean useBox, int weatherType, int effId, int effMs) {
            this.title = title;
            this.lines = lines;
            this.useBox = useBox;
            this.weatherType = weatherType;
            this.effId = effId;
            this.effMs = effMs;
        }
    }

    private static final Map<Integer, Config> CONFIGS = new ConcurrentHashMap<>();

    /** Jangan kirim ulang sambutan ke player yang sama dalam jangka ini (mis. pindah zone / reconnect). */
    private static final long COOLDOWN_MS = 60_000L;

    /** Jeda sebelum animasi dikirim, supaya client selesai memuat map dulu. */
    private static final long ANIM_DELAY_MS = 1_500L;

    private static final Map<Integer, Long> lastWelcome = new ConcurrentHashMap<>();

    private static final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "FreeWelcomeMap");
                t.setDaemon(true);
                return t;
            });

    static {
        // ===== EDIT DI SINI =====
        // GANTI 116 dengan map id yang kamu pakai.
        register(127,
                "✨ Selamat Datang di Area Spesial!",
                new String[]{
                        "Map ini gratis untuk semua ksatria.",
                        "Selamat berpetualang dan semoga beruntung!"
                },
                true,   // pakai notice box
                2,      // cuaca: 2 = salju. Ganti -1 kalau tidak mau
                -1,     // efek player: isi id efek kalau mau, -1 = mati
                3000);
    }

    public static void register(int mapId, String title, String[] lines,
                                boolean useBox, int weatherType, int effId, int effMs) {
        CONFIGS.put(mapId, new Config(title, lines, useBox, weatherType, effId, effMs));
    }

    // ---------------------------------------------------------------
    // Hook — panggil dari MapService.enter()
    // ---------------------------------------------------------------
    public static void onEnter(Player p) {
        try {
            if (p == null || p.conn == null || p.modeBot || p.map == null) return;

            final Config cfg = CONFIGS.get((int) p.map.mapId);
            if (cfg == null) return;

            long now = System.currentTimeMillis();
            Long last = lastWelcome.get(p.objectId);
            if (last != null && now - last < COOLDOWN_MS) return;
            lastWelcome.put(p.objectId, now);

            // ── Teks sambutan ──────────────────────────────────────
            if (cfg.useBox) {
                StringBuilder sb = new StringBuilder(cfg.title);
                for (String line : cfg.lines) sb.append("\n\n").append(line);
                Service.send_notice_box(p.conn, sb.toString());
            } else {
                Service.send_notice_nobox_yellow(p.conn, cfg.title);
                for (String line : cfg.lines) Service.send_notice_nobox_yellow(p.conn, line);
            }

            // ── Animasi (ditunda sebentar) ─────────────────────────
            final int mapIdAtEnter = p.map.mapId;
            scheduler.schedule(() -> {
                try {
                    if (p.conn == null || p.map == null || p.map.mapId != mapIdAtEnter) return;

                    if (cfg.weatherType >= 0) sendWeather(p, (byte) cfg.weatherType);
                    if (cfg.effId >= 0) Eff_special_skill.send_eff_Vip(p, cfg.effId, cfg.effMs, false);
                } catch (Exception ignore) {
                    // animasi hanya kosmetik — jangan sampai mengganggu gameplay
                }
            }, ANIM_DELAY_MS, TimeUnit.MILLISECONDS);

        } catch (Exception ignore) {
            // sambutan hanya kosmetik
        }
    }

    /** Opcode 76 = cuaca; format sama dengan GerbangNatal.sendWeather(). */
    private static void sendWeather(Player p, byte type) {
        try {
            Message mw = new Message(76);
            mw.writer().writeByte(type);
            mw.writer().writeShort(-1);
            mw.writer().writeShort(-1);
            p.conn.addmsg(mw);
            mw.cleanup();
        } catch (Exception ignore) {
        }
    }
}