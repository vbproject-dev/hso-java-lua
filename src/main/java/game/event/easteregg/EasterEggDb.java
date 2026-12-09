package game.event.easteregg;

import core.SQL;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Akses database easter egg: membuat/memigrasi tabel otomatis, mengisi 1 egg bawaan kalau kosong,
 * memuat konfigurasi, serta menyimpan progres & klaim pemain.
 */
@Slf4j
final class EasterEggDb {

    private EasterEggDb() {}

    /** Penulisan progres dilakukan di thread terpisah supaya thread game tidak menunggu DB. */
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "easteregg-db");
        t.setDaemon(true);
        return t;
    });

    // ═════════ SKEMA ═════════════════════════════════════════════════════════
    static void ensureSchema(Connection c) throws SQLException {
        try (Statement st = c.createStatement()) {
            st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS `easter_egg` (" +
                " `id` INT NOT NULL AUTO_INCREMENT," +
                " `code` VARCHAR(40) NOT NULL," +
                " `enabled` TINYINT(1) NOT NULL DEFAULT 1," +
                " `npc_id` INT NOT NULL," +
                " `npc_name` VARCHAR(60) NOT NULL DEFAULT 'Si Misterius'," +
                " `npc_template_id` INT NOT NULL DEFAULT -132," +
                " `menu_talk` VARCHAR(40) NOT NULL DEFAULT 'Ngobrol'," +
                " `menu_claim` VARCHAR(40) NOT NULL DEFAULT 'Tunjukkan Bukti'," +
                " `menu_top` VARCHAR(40) NOT NULL DEFAULT 'Papan Penemu'," +
                " `phrase_1` VARCHAR(100) NOT NULL," +
                " `phrase_2` VARCHAR(100) NOT NULL," +
                " `trigger_map_id` INT NULL," +
                " `spawn_map_id` INT NULL," +
                " `spawn_x` INT NULL," +
                " `spawn_y` INT NULL," +
                " `phrase2_map_id` INT NULL," +
                " `phrase2_other_map` TINYINT(1) NOT NULL DEFAULT 1," +
                " `npc_lifetime_sec` INT NOT NULL DEFAULT 180," +
                " `required_talks` INT NOT NULL DEFAULT 3," +
                " `reward_gold` BIGINT NOT NULL DEFAULT 0," +
                " `reward_gem` INT NOT NULL DEFAULT 0," +
                " `announce_first` TINYINT(1) NOT NULL DEFAULT 1," +
                " `start_time` DATETIME NULL," +
                " `end_time` DATETIME NULL," +
                " PRIMARY KEY (`id`)," +
                " UNIQUE KEY `uk_easter_egg_code` (`code`)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS `easter_egg_reward` (" +
                " `id` INT NOT NULL AUTO_INCREMENT," +
                " `egg_id` INT NOT NULL," +
                " `category` TINYINT NOT NULL DEFAULT 7," +
                " `item_id` INT NOT NULL," +
                " `quantity` INT NOT NULL DEFAULT 1," +
                " `expire_days` INT NOT NULL DEFAULT 0," +
                " `is_lock` TINYINT(1) NOT NULL DEFAULT 1," +
                " PRIMARY KEY (`id`)," +
                " KEY `ix_egg_reward_egg` (`egg_id`)," +
                " CONSTRAINT `fk_egg_reward` FOREIGN KEY (`egg_id`) REFERENCES `easter_egg` (`id`) ON DELETE CASCADE" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS `easter_egg_text` (" +
                " `id` INT NOT NULL AUTO_INCREMENT," +
                " `egg_id` INT NOT NULL," +
                " `kind` VARCHAR(30) NOT NULL," +
                " `seq` INT NOT NULL DEFAULT 1," +
                " `text` TEXT NOT NULL," +
                " PRIMARY KEY (`id`)," +
                " KEY `ix_egg_text_egg` (`egg_id`)," +
                " CONSTRAINT `fk_egg_text` FOREIGN KEY (`egg_id`) REFERENCES `easter_egg` (`id`) ON DELETE CASCADE" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS `easter_egg_step` (" +
                " `id` INT NOT NULL AUTO_INCREMENT," +
                " `egg_id` INT NOT NULL," +
                " `seq` INT NOT NULL DEFAULT 1," +
                " `type` VARCHAR(10) NOT NULL," +
                " `phrase` VARCHAR(100) NULL," +
                " `map_id` INT NULL," +
                " `mob_id` INT NULL," +
                " `item_category` TINYINT NULL," +
                " `item_id` INT NULL," +
                " `quantity` INT NOT NULL DEFAULT 1," +
                " `consume` TINYINT(1) NOT NULL DEFAULT 0," +
                " `hint_text` TEXT NULL," +
                " `done_text` TEXT NULL," +
                " PRIMARY KEY (`id`)," +
                " KEY `ix_egg_step_egg` (`egg_id`)," +
                " CONSTRAINT `fk_egg_step` FOREIGN KEY (`egg_id`) REFERENCES `easter_egg` (`id`) ON DELETE CASCADE" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS `easter_egg_hint` (" +
                " `id` INT NOT NULL AUTO_INCREMENT," +
                " `egg_id` INT NOT NULL," +
                " `npc_id` INT NOT NULL," +
                " `chance_percent` INT NOT NULL DEFAULT 20," +
                " `min_stage` INT NOT NULL DEFAULT 0," +
                " `max_stage` INT NOT NULL DEFAULT 4," +
                " `cooldown_sec` INT NOT NULL DEFAULT 600," +
                " `text` TEXT NOT NULL," +
                " PRIMARY KEY (`id`)," +
                " KEY `ix_egg_hint_egg` (`egg_id`)," +
                " CONSTRAINT `fk_egg_hint` FOREIGN KEY (`egg_id`) REFERENCES `easter_egg` (`id`) ON DELETE CASCADE" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS `easter_egg_progress` (" +
                " `egg_code` VARCHAR(40) NOT NULL," +
                " `player_name` VARCHAR(50) NOT NULL," +
                " `stage` INT NOT NULL DEFAULT 0," +
                " `talks` INT NOT NULL DEFAULT 0," +
                " `step_idx` INT NOT NULL DEFAULT 0," +
                " `step_count` INT NOT NULL DEFAULT 0," +
                " `updated_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP," +
                " PRIMARY KEY (`egg_code`,`player_name`)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.executeUpdate(
                "CREATE TABLE IF NOT EXISTS `easter_egg_claim` (" +
                " `egg_code` VARCHAR(40) NOT NULL," +
                " `player_name` VARCHAR(50) NOT NULL," +
                " `claimed_at` TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP," +
                " PRIMARY KEY (`egg_code`,`player_name`)," +
                " KEY `ix_egg_claim_time` (`egg_code`,`claimed_at`)" +
                ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        }
        // Migrasi untuk instalasi versi sebelumnya (kolom yang baru ditambahkan)
        addColumnIfMissing(c, "easter_egg", "menu_top", "VARCHAR(40) NOT NULL DEFAULT 'Papan Penemu'");
        addColumnIfMissing(c, "easter_egg_reward", "expire_days", "INT NOT NULL DEFAULT 0");
        addColumnIfMissing(c, "easter_egg_reward", "is_lock", "TINYINT(1) NOT NULL DEFAULT 1");
        c.commit();
    }

    private static void addColumnIfMissing(Connection c, String table, String column, String ddl) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT COUNT(*) FROM information_schema.COLUMNS " +
                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?")) {
            ps.setString(1, table);
            ps.setString(2, column);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) return;
            }
        }
        try (Statement st = c.createStatement()) {
            st.executeUpdate("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` " + ddl);
            log.info("[EasterEgg] migrasi: kolom {}.{} ditambahkan", table, column);
        }
    }

    /** Kalau tabel `easter_egg` kosong, isi 1 egg bawaan ("vibe") + semua teks defaultnya. */
    static void seedIfEmpty(Connection c) throws SQLException {
        try (Statement st = c.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM `easter_egg`")) {
            if (rs.next() && rs.getInt(1) > 0) return;
        }
        long eggId;
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO `easter_egg` (`code`,`enabled`,`npc_id`,`npc_name`,`npc_template_id`," +
                "`phrase_1`,`phrase_2`,`phrase2_other_map`,`npc_lifetime_sec`,`required_talks`," +
                "`reward_gold`,`reward_gem`,`announce_first`) " +
                "VALUES ('vibe',1,-143,'Si Misterius',-132,'vibe project was here'," +
                "'ksatria tidak pernah tidur',1,180,3,5000000,50,1)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("gagal ambil id egg bawaan");
                eggId = keys.getLong(1);
            }
        }
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO `easter_egg_text` (`egg_id`,`kind`,`seq`,`text`) VALUES (?,?,?,?)")) {
            for (Map.Entry<String, String[]> e : EggConfig.DEFAULTS.entrySet()) {
                String[] arr = e.getValue();
                for (int i = 0; i < arr.length; i++) {
                    ps.setLong(1, eggId);
                    ps.setString(2, e.getKey());
                    ps.setInt(3, i + 1);
                    ps.setString(4, arr[i]);
                    ps.addBatch();
                }
            }
            ps.executeBatch();
        }
        c.commit();
        log.info("[EasterEgg] tabel kosong -> egg bawaan 'vibe' dibuat (id {})", eggId);
    }

    // ═════════ MUAT KONFIGURASI ══════════════════════════════════════════════
    /** Muat semua egg (enabled maupun tidak) keyed by code. Lempar exception kalau DB gagal. */
    static Map<String, EggConfig> loadAll() throws SQLException {
        try (Connection c = SQL.gI().getConnection()) {
            ensureSchema(c);
            seedIfEmpty(c);

            Map<Integer, EggConfig> byId = new LinkedHashMap<>();
            Map<String, EggConfig> byCode = new LinkedHashMap<>();
            Map<Integer, EggConfig> npcUsed = new HashMap<>();

            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT * FROM `easter_egg` ORDER BY `id`")) {
                while (rs.next()) {
                    EggConfig e = new EggConfig();
                    e.id = rs.getInt("id");
                    e.code = rs.getString("code").trim();
                    e.enabled = rs.getInt("enabled") != 0;
                    e.npcId = rs.getInt("npc_id");
                    e.npcName = rs.getString("npc_name");
                    e.npcTemplateId = rs.getInt("npc_template_id");
                    e.menuTalk = rs.getString("menu_talk");
                    e.menuClaim = rs.getString("menu_claim");
                    e.menuTop = rs.getString("menu_top");
                    e.phrase1 = norm(rs.getString("phrase_1"));
                    e.phrase2 = norm(rs.getString("phrase_2"));
                    e.triggerMapId = getInteger(rs, "trigger_map_id");
                    e.spawnMapId = getInteger(rs, "spawn_map_id");
                    e.spawnX = getInteger(rs, "spawn_x");
                    e.spawnY = getInteger(rs, "spawn_y");
                    e.phrase2MapId = getInteger(rs, "phrase2_map_id");
                    e.phrase2OtherMap = rs.getInt("phrase2_other_map") != 0;
                    e.lifetimeSec = Math.max(5, rs.getInt("npc_lifetime_sec"));
                    e.requiredTalks = Math.max(0, rs.getInt("required_talks"));
                    e.rewardGold = Math.max(0L, rs.getLong("reward_gold"));
                    e.rewardGem = Math.max(0, rs.getInt("reward_gem"));
                    e.announceFirst = rs.getInt("announce_first") != 0;
                    e.startTime = rs.getTimestamp("start_time");
                    e.endTime = rs.getTimestamp("end_time");

                    // validasi dasar: baris rusak dilewati, bukan menggagalkan semuanya
                    if (e.code.isEmpty() || e.code.length() > 40 || e.phrase1.isEmpty() || e.phrase2.isEmpty()) {
                        log.warn("[EasterEgg] egg id {} dilewati: code/sandi kosong atau code > 40 karakter", e.id);
                        continue;
                    }
                    if (e.enabled && npcUsed.containsKey(e.npcId)) {
                        log.warn("[EasterEgg] egg '{}' dilewati: npc_id {} sudah dipakai egg '{}'",
                                e.code, e.npcId, npcUsed.get(e.npcId).code);
                        continue;
                    }
                    if (e.enabled) npcUsed.put(e.npcId, e);
                    byId.put(e.id, e);
                    byCode.put(e.code, e);
                }
            }

            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT `egg_id`,`category`,`item_id`,`quantity`,`expire_days`,`is_lock` " +
                         "FROM `easter_egg_reward` ORDER BY `id`")) {
                while (rs.next()) {
                    EggConfig e = byId.get(rs.getInt("egg_id"));
                    if (e == null) continue;
                    int cat = rs.getInt("category");
                    if (cat != 3 && cat != 4 && cat != 7) {
                        log.warn("[EasterEgg] hadiah item egg '{}' dilewati: category {} (hanya 3, 4, atau 7)", e.code, cat);
                        continue;
                    }
                    e.rewards.add(new EggConfig.Reward(cat, rs.getInt("item_id"),
                            Math.max(1, rs.getInt("quantity")), Math.max(0, rs.getInt("expire_days")),
                            rs.getInt("is_lock") != 0));
                }
            }

            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT `egg_id`,`seq`,`type`,`phrase`,`map_id`,`mob_id`,`item_category`,`item_id`," +
                         "`quantity`,`consume`,`hint_text`,`done_text` FROM `easter_egg_step` ORDER BY `egg_id`,`seq`,`id`")) {
                while (rs.next()) {
                    EggConfig e = byId.get(rs.getInt("egg_id"));
                    if (e == null) continue;
                    String type = rs.getString("type").trim().toUpperCase(Locale.ROOT);
                    String phrase = norm(rs.getString("phrase"));
                    Integer mapId = getInteger(rs, "map_id");
                    Integer mobId = getInteger(rs, "mob_id");
                    Integer itemCat = getInteger(rs, "item_category");
                    Integer itemId = getInteger(rs, "item_id");
                    int qty = Math.max(1, rs.getInt("quantity"));
                    boolean ok = switch (type) {
                        case "PHRASE" -> !phrase.isEmpty();
                        case "KILL" -> mobId != null;
                        case "ITEM" -> itemId != null && itemCat != null && (itemCat == 4 || itemCat == 7);
                        default -> false;
                    };
                    if (!ok) {
                        log.warn("[EasterEgg] langkah egg '{}' (seq {}) dilewati: type '{}' tidak valid / kolom wajib kosong "
                                + "(PHRASE: phrase; KILL: mob_id; ITEM: item_category 4/7 + item_id)",
                                e.code, rs.getInt("seq"), type);
                        continue;
                    }
                    e.steps.add(new EggConfig.Step(rs.getInt("seq"), type, phrase, mapId, mobId,
                            itemCat == null ? 0 : itemCat, itemId == null ? 0 : itemId, qty,
                            rs.getInt("consume") != 0, rs.getString("hint_text"), rs.getString("done_text")));
                }
            }

            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT `id`,`egg_id`,`npc_id`,`chance_percent`,`min_stage`,`max_stage`,`cooldown_sec`,`text` " +
                         "FROM `easter_egg_hint` ORDER BY `id`")) {
                while (rs.next()) {
                    EggConfig e = byId.get(rs.getInt("egg_id"));
                    if (e == null) continue;
                    e.hints.add(new EggConfig.Hint(rs.getInt("id"), e.code, rs.getInt("npc_id"),
                            Math.min(100, Math.max(0, rs.getInt("chance_percent"))),
                            rs.getInt("min_stage"), rs.getInt("max_stage"),
                            Math.max(0, rs.getInt("cooldown_sec")), rs.getString("text")));
                }
            }

            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery(
                         "SELECT `egg_id`,`kind`,`text` FROM `easter_egg_text` ORDER BY `egg_id`,`kind`,`seq`,`id`")) {
                while (rs.next()) {
                    EggConfig e = byId.get(rs.getInt("egg_id"));
                    if (e == null) continue;
                    e.texts.computeIfAbsent(rs.getString("kind").trim().toUpperCase(Locale.ROOT),
                            k -> new ArrayList<>()).add(rs.getString("text"));
                }
            }
            return byCode;
        }
    }

    // ═════════ PROGRES PEMAIN ════════════════════════════════════════════════
    static EggProgress loadProgress(String code, String player) {
        EggProgress pr = new EggProgress();
        try (Connection c = SQL.gI().getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT `stage`,`talks`,`step_idx`,`step_count` FROM `easter_egg_progress` " +
                     "WHERE `egg_code` = ? AND `player_name` = ?")) {
            ps.setString(1, code);
            ps.setString(2, player);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    pr.stage = rs.getInt(1);
                    pr.talks = rs.getInt(2);
                    pr.stepIdx = rs.getInt(3);
                    pr.stepCount = rs.getInt(4);
                }
            }
        } catch (SQLException e) {
            log.error("[EasterEgg] gagal muat progres {}/{}: {}", code, player, e.getMessage());
        }
        return pr;
    }

    /** Simpan progres di thread terpisah (nilai disalin sekarang, jadi aman dipanggil di dalam synchronized). */
    static void saveProgressAsync(String code, String player, EggProgress pr) {
        final int stage = pr.stage, talks = pr.talks, stepIdx = pr.stepIdx, stepCount = pr.stepCount;
        IO.execute(() -> {
            try (Connection c = SQL.gI().getConnection();
                 PreparedStatement ps = c.prepareStatement(
                         "INSERT INTO `easter_egg_progress` (`egg_code`,`player_name`,`stage`,`talks`,`step_idx`,`step_count`) " +
                         "VALUES (?,?,?,?,?,?) ON DUPLICATE KEY UPDATE " +
                         "`stage` = VALUES(`stage`), `talks` = VALUES(`talks`), " +
                         "`step_idx` = VALUES(`step_idx`), `step_count` = VALUES(`step_count`)")) {
                ps.setString(1, code);
                ps.setString(2, player);
                ps.setInt(3, stage);
                ps.setInt(4, talks);
                ps.setInt(5, stepIdx);
                ps.setInt(6, stepCount);
                ps.executeUpdate();
                c.commit();
            } catch (SQLException e) {
                log.error("[EasterEgg] gagal simpan progres {}/{}: {}", code, player, e.getMessage());
            }
        });
    }

    // ═════════ KLAIM & PAPAN PENEMU ══════════════════════════════════════════
    static boolean isClaimed(String code, String player) {
        try (Connection c = SQL.gI().getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT 1 FROM `easter_egg_claim` WHERE `egg_code` = ? AND `player_name` = ? LIMIT 1")) {
            ps.setString(1, code);
            ps.setString(2, player);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            log.error("[EasterEgg] gagal cek klaim {}/{}: {}", code, player, e.getMessage());
            return false;
        }
    }

    /** Catat klaim secara atomik. @return true kalau BARU tercatat; false kalau pemain sudah pernah klaim. */
    static boolean tryClaim(String code, String player) throws SQLException {
        try (Connection c = SQL.gI().getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "INSERT IGNORE INTO `easter_egg_claim` (`egg_code`,`player_name`) VALUES (?,?)")) {
            ps.setString(1, code);
            ps.setString(2, player);
            boolean inserted = ps.executeUpdate() == 1;
            c.commit();
            return inserted;
        }
    }

    static int countClaims(String code) {
        try (Connection c = SQL.gI().getConnection();
             PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM `easter_egg_claim` WHERE `egg_code` = ?")) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            log.error("[EasterEgg] gagal hitung klaim {}: {}", code, e.getMessage());
            return 0;
        }
    }

    /** Daftar penemu terawal: tiap elemen {nama, tanggal dd/MM/yyyy}. */
    static List<String[]> topClaims(String code, int limit) {
        List<String[]> out = new ArrayList<>();
        SimpleDateFormat fmt = new SimpleDateFormat("dd/MM/yyyy");
        try (Connection c = SQL.gI().getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT `player_name`,`claimed_at` FROM `easter_egg_claim` WHERE `egg_code` = ? " +
                     "ORDER BY `claimed_at`, `player_name` LIMIT ?")) {
            ps.setString(1, code);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp(2);
                    out.add(new String[]{rs.getString(1), ts == null ? "-" : fmt.format(ts)});
                }
            }
        } catch (SQLException e) {
            log.error("[EasterEgg] gagal muat papan penemu {}: {}", code, e.getMessage());
        }
        return out;
    }

    /** Hapus klaim + progres satu egg (semua pemain kalau player == null). */
    static void resetEgg(String code, String player) {
        try (Connection c = SQL.gI().getConnection()) {
            for (String table : new String[]{"easter_egg_claim", "easter_egg_progress"}) {
                String sql = "DELETE FROM `" + table + "` WHERE `egg_code` = ?" + (player != null ? " AND `player_name` = ?" : "");
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, code);
                    if (player != null) ps.setString(2, player);
                    ps.executeUpdate();
                }
            }
            c.commit();
        } catch (SQLException e) {
            log.error("[EasterEgg] gagal reset {}: {}", code, e.getMessage());
        }
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    private static Integer getInteger(ResultSet rs, String col) throws SQLException {
        int v = rs.getInt(col);
        return rs.wasNull() ? null : v;
    }
}
