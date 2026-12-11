package feature.anticheat;

import core.SQL;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Penulis DB anti-cheat. Semua tulis lewat satu thread terpisah dengan antrian terbatas,
 * jadi thread game tidak pernah menunggu database.
 */
@Slf4j
final class AntiCheatDb {
    private AntiCheatDb() {}

    /** Data yang sudah di-snapshot di thread game sebelum dikirim ke thread DB. */
    record Snapshot(int playerId, String name, String account, String ip, int mapId, int x, int y,
                    double score, int totalHits, String topType, String lastType, String reasons,
                    List<String> details, boolean firstFlag, CheatType eventType, String eventDetail) {}

    private static final ThreadPoolExecutor EXEC = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(AntiCheatConfig.DB_QUEUE_SIZE),
            r -> {
                Thread t = new Thread(r, "anticheat-db");
                t.setDaemon(true);
                return t;
            },
            new ThreadPoolExecutor.DiscardPolicy());

    private static volatile boolean tablesReady = false;

    static void submit(Snapshot s) {
        EXEC.execute(() -> write(s));
    }

    private static synchronized void ensureTables(Connection c) throws Exception {
        if (tablesReady) return;
        try (Statement st = c.createStatement()) {
            st.execute("CREATE TABLE IF NOT EXISTS `anticheat_flag` ("
                    + "`id` INT NOT NULL AUTO_INCREMENT,"
                    + "`player_id` INT NOT NULL,"
                    + "`player_name` VARCHAR(64) NOT NULL,"
                    + "`account` VARCHAR(64) NULL,"
                    + "`ip` VARCHAR(64) NULL,"
                    + "`score` DOUBLE NOT NULL DEFAULT 0,"
                    + "`hit_count` INT NOT NULL DEFAULT 0,"
                    + "`top_type` VARCHAR(32) NULL,"
                    + "`last_type` VARCHAR(32) NULL,"
                    + "`reasons` VARCHAR(255) NULL,"
                    + "`map_id` INT NULL,"
                    + "`status` ENUM('SUSPECT','CLEARED','CONFIRMED') NOT NULL DEFAULT 'SUSPECT',"
                    + "`note` VARCHAR(255) NULL,"
                    + "`first_flagged_at` DATETIME NOT NULL,"
                    + "`last_flagged_at` DATETIME NOT NULL,"
                    + "PRIMARY KEY (`id`),"
                    + "UNIQUE KEY `uq_player_id` (`player_id`),"
                    + "KEY `idx_status_score` (`status`,`score`)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.execute("CREATE TABLE IF NOT EXISTS `anticheat_event` ("
                    + "`id` BIGINT NOT NULL AUTO_INCREMENT,"
                    + "`player_id` INT NOT NULL,"
                    + "`player_name` VARCHAR(64) NOT NULL,"
                    + "`ip` VARCHAR(64) NULL,"
                    + "`type` VARCHAR(32) NOT NULL,"
                    + "`detail` VARCHAR(255) NULL,"
                    + "`score_after` DOUBLE NOT NULL,"
                    + "`map_id` INT NULL,"
                    + "`x` INT NULL,"
                    + "`y` INT NULL,"
                    + "`created_at` DATETIME NOT NULL,"
                    + "PRIMARY KEY (`id`),"
                    + "KEY `idx_player` (`player_id`,`created_at`),"
                    + "KEY `idx_type` (`type`,`created_at`)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        }
        if (!c.getAutoCommit()) c.commit();
        tablesReady = true;
    }

    private static String cut(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static void write(Snapshot s) {
        try (Connection c = SQL.gI().getConnection()) {
            ensureTables(c);

            // Satu baris per player; status (CLEARED/CONFIRMED) yang sudah diset admin TIDAK ditimpa.
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO `anticheat_flag` (`player_id`,`player_name`,`account`,`ip`,`score`,`hit_count`,"
                            + "`top_type`,`last_type`,`reasons`,`map_id`,`first_flagged_at`,`last_flagged_at`) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?,NOW(),NOW()) "
                            + "ON DUPLICATE KEY UPDATE `player_name`=VALUES(`player_name`),`account`=VALUES(`account`),"
                            + "`ip`=VALUES(`ip`),`score`=GREATEST(`score`,VALUES(`score`)),`hit_count`=VALUES(`hit_count`),"
                            + "`top_type`=VALUES(`top_type`),`last_type`=VALUES(`last_type`),`reasons`=VALUES(`reasons`),"
                            + "`map_id`=VALUES(`map_id`),`last_flagged_at`=NOW()")) {
                ps.setInt(1, s.playerId());
                ps.setString(2, cut(s.name(), 64));
                ps.setString(3, cut(s.account(), 64));
                ps.setString(4, cut(s.ip(), 64));
                ps.setDouble(5, s.score());
                ps.setInt(6, s.totalHits());
                ps.setString(7, s.topType());
                ps.setString(8, s.lastType());
                ps.setString(9, cut(s.reasons(), 255));
                ps.setInt(10, s.mapId());
                ps.executeUpdate();
            }

            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO `anticheat_event` (`player_id`,`player_name`,`ip`,`type`,`detail`,`score_after`,"
                            + "`map_id`,`x`,`y`,`created_at`) VALUES (?,?,?,?,?,?,?,?,?,NOW())")) {
                if (s.firstFlag() && s.details() != null) {
                    // bukti yang mengantar player ke threshold
                    for (String d : s.details()) {
                        bindEvent(ps, s, d.substring(0, Math.max(0, d.indexOf('|'))), d.substring(d.indexOf('|') + 1));
                        ps.addBatch();
                    }
                } else if (s.eventType() != null) {
                    bindEvent(ps, s, s.eventType().name(), s.eventDetail());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            if (!c.getAutoCommit()) c.commit();
        } catch (Exception e) {
            log.warn("[AntiCheat] gagal menulis ke DB: {}", e.getMessage());
        }
    }

    private static void bindEvent(PreparedStatement ps, Snapshot s, String type, String detail) throws Exception {
        ps.setInt(1, s.playerId());
        ps.setString(2, cut(s.name(), 64));
        ps.setString(3, cut(s.ip(), 64));
        ps.setString(4, cut(type, 32));
        ps.setString(5, cut(detail, 255));
        ps.setDouble(6, s.score());
        ps.setInt(7, s.mapId());
        ps.setInt(8, s.x());
        ps.setInt(9, s.y());
    }
}
