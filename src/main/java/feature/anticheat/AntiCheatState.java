package feature.anticheat;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.Map;

/** State anti-cheat per player (menempel di objek Player, otomatis hilang saat player keluar). */
public class AntiCheatState {
    double score;
    long lastDecayAt = System.currentTimeMillis();

    // jendela gerak
    long moveWindowStart;
    int moveCount;
    int movePx;

    // jendela paket
    long pktWindowStart;
    int pktCount;

    // pelaporan
    boolean flagged;
    int totalHits;
    long lastDbWriteAt;
    final Map<CheatType, Integer> counts = new EnumMap<>(CheatType.class);
    final Map<CheatType, Long> lastEventAt = new EnumMap<>(CheatType.class);
    final ArrayDeque<String> recent = new ArrayDeque<>();

    public synchronized double getScore() {
        return score;
    }

    public synchronized boolean isFlagged() {
        return flagged;
    }
}
