package feature.anticheat;

import client.Player;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Anti-cheat PASIF: tidak pernah ban / kick / mengubah gameplay.
 * Setiap pelanggaran menambah skor suspicion player; saat skor melewati
 * {@link AntiCheatConfig#FLAG_THRESHOLD} player dicatat ke tabel `anticheat_flag`
 * (ringkasan) dan `anticheat_event` (bukti per kejadian) untuk ditinjau manual.
 *
 * Titik panggil (hook):
 *   AntiCheat.onPacket(p)               - tiap paket masuk (MessageHandler.process_msg)
 *   AntiCheat.onMove(p, dx, dy)         - gerak diterima (MapService.send_move)
 *   AntiCheat.report(p, type, detail)   - pelanggaran lain
 */
@Slf4j
public final class AntiCheat {
    private AntiCheat() {}

    private static boolean skip(Player p) {
        return !AntiCheatConfig.ENABLED
                || p == null
                || p.anticheat == null
                || (p.conn != null && p.conn.ac_admin >= AntiCheatConfig.EXEMPT_ADMIN_LEVEL);
    }

    /** Hitung paket per detik. */
    public static void onPacket(Player p) {
        if (skip(p)) return;
        AntiCheatState st = p.anticheat;
        long now = System.currentTimeMillis();
        int hit = -1;
        synchronized (st) {
            if (now - st.pktWindowStart >= 1000L) {
                if (st.pktCount > AntiCheatConfig.MAX_PACKETS_PER_SEC) hit = st.pktCount;
                st.pktWindowStart = now;
                st.pktCount = 0;
            }
            st.pktCount++;
        }
        if (hit > 0) report(p, CheatType.PACKET_FLOOD, hit + " paket/detik");
    }

    /** Dipanggil untuk gerak yang LOLOS validasi jarak. dx/dy = selisih posisi lama -> baru. */
    public static void onMove(Player p, int dx, int dy) {
        if (skip(p)) return;
        AntiCheatState st = p.anticheat;
        long now = System.currentTimeMillis();
        String detail = null;
        synchronized (st) {
            if (now - st.moveWindowStart >= 1000L) {
                if (st.moveCount > AntiCheatConfig.MAX_MOVES_PER_SEC
                        || st.movePx > AntiCheatConfig.MAX_MOVE_PX_PER_SEC) {
                    detail = st.moveCount + " gerak, " + st.movePx + "px/detik";
                }
                st.moveWindowStart = now;
                st.moveCount = 0;
                st.movePx = 0;
            }
            st.moveCount++;
            st.movePx += Math.abs(dx) + Math.abs(dy);
        }
        if (detail != null) report(p, CheatType.SPEED_HACK, detail);
    }

    /** Catat satu pelanggaran. Aman dipanggil dari thread game; tidak pernah melempar exception. */
    public static void report(Player p, CheatType type, String detail) {
        try {
            if (skip(p)) return;
            AntiCheatState st = p.anticheat;
            long now = System.currentTimeMillis();
            AntiCheatDb.Snapshot snap = null;

            synchronized (st) {
                // turunkan skor sesuai waktu berlalu
                double elapsed = (now - st.lastDecayAt) / 1000.0;
                st.score = Math.max(0, st.score - elapsed * AntiCheatConfig.DECAY_PER_SEC);
                st.lastDecayAt = now;

                st.score += type.weight;
                st.totalHits++;
                st.counts.merge(type, 1, Integer::sum);

                String line = type.name() + "|" + detail;
                if (st.recent.size() >= AntiCheatConfig.RECENT_DETAILS) st.recent.pollFirst();
                st.recent.addLast(line);

                boolean first = false;
                if (!st.flagged && st.score >= AntiCheatConfig.FLAG_THRESHOLD) {
                    st.flagged = true;
                    first = true;
                }
                if (!st.flagged) return;

                long lastEv = st.lastEventAt.getOrDefault(type, 0L);
                boolean writeEvent = now - lastEv >= AntiCheatConfig.EVENT_MIN_INTERVAL_MS;
                boolean writeFlag = first || now - st.lastDbWriteAt >= AntiCheatConfig.DB_MIN_INTERVAL_MS;
                if (!first && !(writeEvent && writeFlag)) return;

                st.lastEventAt.put(type, now);
                st.lastDbWriteAt = now;
                snap = snapshot(p, st, type, detail, first);
            }
            if (snap != null) {
                AntiCheatDb.submit(snap);
                if (snap.firstFlag()) {
                    log.warn("[AntiCheat] player ditandai mencurigakan: {} (id={}, ip={}) skor={} alasan={}",
                            snap.name(), snap.playerId(), snap.ip(), (int) snap.score(), snap.reasons());
                }
            }
        } catch (Exception e) {
            log.debug("[AntiCheat] report error: {}", e.getMessage());
        }
    }

    private static AntiCheatDb.Snapshot snapshot(Player p, AntiCheatState st, CheatType type, String detail,
                                                 boolean first) {
        CheatType top = type;
        int topN = 0;
        StringBuilder reasons = new StringBuilder();
        for (Map.Entry<CheatType, Integer> e : st.counts.entrySet()) {
            if (reasons.length() > 0) reasons.append(',');
            reasons.append(e.getKey().name()).append(':').append(e.getValue());
            if (e.getValue() > topN) {
                topN = e.getValue();
                top = e.getKey();
            }
        }
        return new AntiCheatDb.Snapshot(
                p.objectId, p.name,
                p.conn != null ? p.conn.user : null,
                p.conn != null ? p.conn.ip : null,
                p.map != null ? p.map.mapId : 0, p.x, p.y,
                st.score, st.totalHits, top.name(), type.name(), reasons.toString(),
                first ? new ArrayList<>(st.recent) : List.of(),
                first, type, detail);
    }
}
