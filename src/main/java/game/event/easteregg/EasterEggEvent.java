package game.event.easteregg;

import client.Player;
import client.io.Session;
import core.Manager;
import core.Service;
import game.event.GameEvent;
import game.event.GameEventManager;
import game.items.ExchangeService;
import game.map.GameMap;
import game.map.MapManager;
import lombok.extern.slf4j.Slf4j;
import model.map.MapData;
import model.map.NpcData;
import model.map.Point;
import template.ItemTemplate3;

import java.io.IOException;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * EasterEggEvent — easter egg berbasis DATABASE.
 *
 * Alur tiap egg (semua parameternya dari DB):
 *   1. Pemain mengetik `phrase_1` di chat -> NPC egg muncul `npc_lifetime_sec` detik.
 *   2. Ngobrol `required_talks` kali -> NPC membocorkan `phrase_2`.
 *   3. Ucapkan `phrase_2` (di map lain / phrase2_map_id).
 *   4. (opsional) Langkah tambahan dari tabel easter_egg_step: PHRASE / KILL / ITEM, berurutan.
 *   5. Kembali ke NPC -> klaim hadiah (gold, permata, item/equipment) -> masuk Papan Penemu.
 *
 * Progres pemain & klaim disimpan permanen di DB (easter_egg_progress / easter_egg_claim).
 * Petunjuk samar (easter_egg_hint) muncul saat pemain mengklik NPC biasa.
 * Config di-reload otomatis tiap 60 detik. Perintah tes GM (ac_admin > 3) lewat chat: ketik "ee help".
 * Master switch: event_easter_egg di hso.conf.
 */
@Slf4j
public class EasterEggEvent extends GameEvent {

    private static final long RELOAD_INTERVAL_MS = 60_000L;

    /** Kondisi NPC sebuah egg saat ini. */
    static final class EggState {
        volatile boolean active = false;
        volatile int mapId = -1;          // map tempat NPC (tetap tersimpan setelah NPC hilang)
        volatile String mapName = "";
        volatile Point point = null;
        volatile long expireAt = 0L;
    }

    private static volatile Map<String, EggConfig> eggs = new LinkedHashMap<>();
    private static volatile Map<Integer, EggConfig> byNpc = new ConcurrentHashMap<>();
    private static volatile Map<Integer, List<EggConfig.Hint>> hintsByNpc = new HashMap<>();
    private static volatile boolean hasKillSteps = false;

    private static final Map<String, EggState> STATES = new ConcurrentHashMap<>();
    private static final Map<String, EggProgress> PROGRESS = new ConcurrentHashMap<>(); // "nama|code"
    private static final Map<String, Boolean> CLAIMED = new ConcurrentHashMap<>();      // "nama|code"
    private static final Map<String, Long> HINT_LAST = new ConcurrentHashMap<>();       // "nama|hintId"
    private static volatile long lastReload = 0L;

    public EasterEggEvent() {
        // Selalu "aktif" tiap hari; yang membatasi hanya data egg di DB (enabled/start_time/end_time).
        super("EasterEgg", EnumSet.allOf(DayOfWeek.class),
                List.of(new TimeEvent(LocalTime.MIDNIGHT, LocalTime.MAX)));
    }

    @Override
    protected boolean isEnabled() {
        return Manager.gI().event_easter_egg;
    }

    @Override
    protected void onStart() {
        reload();
    }

    @Override
    protected void onEnd() {
        for (EggState st : STATES.values()) despawn(st);
    }

    @Override
    protected void onUpdate() {
        long now = System.currentTimeMillis();
        if (now - lastReload >= RELOAD_INTERVAL_MS) reload();
        for (EggConfig egg : eggs.values()) {
            EggState st = STATES.get(egg.code);
            if (st != null && st.active && (now >= st.expireAt || !egg.enabled || !egg.inWindow())) {
                despawn(st);
            }
        }
    }

    // ═════════ RELOAD DARI DB ════════════════════════════════════════════════
    /** @return true kalau berhasil dimuat dari DB. Kalau gagal, config lama tetap dipakai. */
    public static synchronized boolean reload() {
        lastReload = System.currentTimeMillis(); // juga saat gagal, supaya tidak menghajar DB tiap tick
        Map<String, EggConfig> loaded;
        try {
            loaded = EasterEggDb.loadAll();
        } catch (Exception e) {
            log.error("[EasterEgg] reload dari DB gagal, config lama dipertahankan: {}", e.toString(), e);
            return false;
        }

        // NPC egg yang dihapus / dimatikan / diganti npc_id-nya harus dicabut dulu
        for (EggConfig old : eggs.values()) {
            EggConfig nw = loaded.get(old.code);
            if (nw == null || !nw.enabled || nw.npcId != old.npcId) {
                EggState st = STATES.get(old.code);
                if (st != null) despawn(st);
            }
        }

        Map<Integer, EggConfig> npcMap = new ConcurrentHashMap<>();
        Map<Integer, List<EggConfig.Hint>> hintMap = new HashMap<>();
        boolean kill = false;
        for (EggConfig egg : loaded.values()) {
            if (!egg.enabled) continue;
            npcMap.put(egg.npcId, egg);
            registerNpcTemplate(egg);
            if (egg.hasKillStep()) kill = true;
            for (EggConfig.Hint h : egg.hints) {
                hintMap.computeIfAbsent(h.npcId(), k -> new ArrayList<>()).add(h);
            }
        }
        eggs = loaded;
        byNpc = npcMap;
        hintsByNpc = hintMap;
        hasKillSteps = kill;
        log.info("[EasterEgg] reload: {} egg ({} aktif), {} NPC petunjuk", loaded.size(), npcMap.size(), hintMap.size());
        return true;
    }

    // ═════════ API UNTUK HOOK DI FILE LAMA ═══════════════════════════════════
    public static boolean isEggNpc(int npcId) {
        return byNpc.containsKey(npcId);
    }

    /** Menu klik NPC (null kalau bukan NPC egg). Dipakai MenuController.request_menu. */
    public static String[] menuFor(int npcId) {
        EggConfig egg = byNpc.get(npcId);
        return egg == null ? null : new String[]{egg.menuTalk, egg.menuClaim, egg.menuTop};
    }

    /** Dipakai GameEventManager.isEventNpcVisible: NPC hanya terlihat selama sedang di-spawn. */
    public static boolean isNpcVisible(int npcId) {
        EggConfig egg = byNpc.get(npcId);
        if (egg == null) return false;
        EggState st = STATES.get(egg.code);
        return st != null && st.active && System.currentTimeMillis() < st.expireAt;
    }

    // ═════════ HOOK CHAT (dipanggil dari MapService.send_chat) ═══════════════
    /** @return true kalau chat ini sandi rahasia / perintah GM dan sudah diproses (jangan disiarkan). */
    public static boolean onChat(Session s, String chat) {
        try {
            if (chat == null || s == null || s.p == null || s.p.map == null || s.p.map.mapData == null) return false;
            EasterEggEvent ev = GameEventManager.gI().getEvent(EasterEggEvent.class);
            if (ev == null || !ev.isEnabledInConfig()) return false;

            String raw = chat.trim();
            if (s.ac_admin > 3 && raw.length() > 3 && raw.regionMatches(true, 0, "ee ", 0, 3)) {
                if (handleGmCommand(s, raw)) return true;
            }

            String norm = raw.toLowerCase(Locale.ROOT);
            for (EggConfig egg : eggs.values()) {
                if (!egg.enabled || !egg.inWindow()) continue;
                if (norm.equals(egg.phrase1) && handlePhrase1(s.p, egg)) return true;
            }
            for (EggConfig egg : eggs.values()) {
                if (!egg.enabled || !egg.inWindow()) continue;
                if (norm.equals(egg.phrase2) && handlePhrase2(s.p, egg)) return true;
                if (handleStepPhrase(s.p, egg, norm)) return true;
            }
        } catch (Exception e) {
            log.error("[EasterEgg] onChat gagal: {}", e.toString(), e);
        }
        return false;
    }

    private static final String[] STAGE_NAMES = {
            "0 belum mulai", "1 ngobrol dengan NPC", "2 menunggu sandi 2",
            "3 langkah tambahan", "4 siap klaim", "5 sudah klaim"};

    private static final String GM_HELP =
            "Perintah GM Easter Egg (ketik di chat):\n"
            + "ee list = daftar egg & status NPC\n"
            + "ee info <code> [nama] = progres pemain\n"
            + "ee spawn <code> = NPC muncul di posisimu\n"
            + "ee despawn <code> = NPC dihilangkan\n"
            + "ee stage <code> <0-5> [nama] = set tahap\n"
            + "ee reset <code> [nama] = hapus klaim & progres\n"
            + "ee reload = muat ulang config dari DB";

    private static EggConfig eggOrNotice(Player gm, String code) {
        EggConfig egg = eggs.get(code);
        if (egg == null) gm.sendNoticeBox("Egg dengan code '" + code + "' tidak ditemukan.\nKetik: ee list");
        return egg;
    }

    private static boolean handleGmCommand(Session s, String raw) {
        Player gm = s.p;
        String[] t = raw.split("\\s+", 3); // ee <cmd> <sisanya>
        String cmd = t.length > 1 ? t[1].toLowerCase(Locale.ROOT) : "";
        String rest = t.length > 2 ? t[2].trim() : "";

        switch (cmd) {
            case "help" -> gm.sendNoticeBox(GM_HELP);

            case "reload" -> {
                boolean ok = reload();
                CLAIMED.clear();
                HINT_LAST.clear();
                gm.sendNoticeBox(ok ? "Easter egg di-reload dari DB: " + eggs.size() + " egg."
                                    : "Reload gagal, cek log server.");
            }

            case "list" -> {
                if (eggs.isEmpty()) {
                    gm.sendNoticeBox("Belum ada egg. Cek tabel easter_egg lalu ketik: ee reload");
                    return true;
                }
                StringBuilder sb = new StringBuilder("Daftar Easter Egg:\n");
                long now = System.currentTimeMillis();
                for (EggConfig e : eggs.values()) {
                    EggState st = STATES.get(e.code);
                    sb.append("\n- ").append(e.code).append(e.enabled ? " [ON]" : " [OFF]")
                      .append(e.enabled && !e.inWindow() ? " (di luar jadwal)" : "")
                      .append("\n  NPC ").append(e.npcId).append(", langkah tambahan: ").append(e.steps.size())
                      .append(", penemu: ").append(EasterEggDb.countClaims(e.code));
                    if (st != null && st.active && now < st.expireAt) {
                        sb.append("\n  NPC aktif di ").append(st.mapName)
                          .append(" (sisa ").append((st.expireAt - now) / 1000).append(" dtk)");
                    } else {
                        sb.append("\n  NPC tidak aktif");
                    }
                }
                gm.sendNoticeBox(sb.toString());
            }

            case "spawn", "despawn" -> {
                EggConfig egg = eggOrNotice(gm, rest);
                if (egg == null) return true;
                EggState st = stateOf(egg);
                if (cmd.equals("despawn")) {
                    despawn(st);
                    gm.sendNoticeBox("NPC '" + egg.code + "' dihilangkan.");
                } else {
                    despawn(st); // supaya tidak dobel kalau sedang aktif di tempat lain
                    spawn(egg, st, gm.map.mapData, gm.x, gm.y);
                    gm.sendNoticeBox("NPC '" + egg.code + "' muncul di posisimu selama " + egg.lifetimeSec
                            + " detik.\n(Mode tes: tidak perlu sandi. Progres tetap dimulai dari sandi 1 / ee stage.)");
                }
            }

            case "stage" -> {
                String[] a = rest.split("\\s+", 3); // <code> <tahap> [nama]
                if (a.length < 2) {
                    gm.sendNoticeBox("Format: ee stage <code> <0-5> [nama pemain]");
                    return true;
                }
                EggConfig egg = eggOrNotice(gm, a[0]);
                if (egg == null) return true;
                int stage;
                try {
                    stage = Integer.parseInt(a[1]);
                } catch (NumberFormatException e) {
                    stage = -1;
                }
                if (stage < 0 || stage > 5) {
                    gm.sendNoticeBox("Tahap harus 0-5:\n" + String.join("\n", STAGE_NAMES));
                    return true;
                }
                if (stage == EggProgress.EXTRA && egg.steps.isEmpty()) {
                    gm.sendNoticeBox("Egg '" + egg.code + "' tidak punya langkah tambahan (tabel easter_egg_step).");
                    return true;
                }
                String who = a.length > 2 ? a[2].trim() : gm.name;
                EggProgress pr = progressFor(who, egg);
                synchronized (pr) {
                    pr.stage = stage;
                    pr.talks = 0;
                    pr.stepIdx = 0;
                    pr.stepCount = 0;
                    EasterEggDb.saveProgressAsync(egg.code, who, pr);
                }
                gm.sendNoticeBox("Tahap " + who + " pada egg '" + egg.code + "' = " + STAGE_NAMES[stage]
                        + (stage >= EggProgress.READY ? "\n(tinggal klaim di NPC; ketik ee spawn " + egg.code + ")" : ""));
            }

            case "info" -> {
                String[] a = rest.split("\\s+", 2); // <code> [nama]
                EggConfig egg = eggOrNotice(gm, a[0]);
                if (egg == null) return true;
                String who = a.length > 1 ? a[1].trim() : gm.name;
                EggProgress pr = progressFor(who, egg);
                StringBuilder sb = new StringBuilder("Egg '" + egg.code + "' - " + who + "\n");
                synchronized (pr) {
                    sb.append("Tahap: ").append(STAGE_NAMES[Math.max(0, Math.min(5, pr.stage))]);
                    if (pr.stage == EggProgress.TALK) {
                        sb.append("\nNgobrol: ").append(pr.talks).append("/").append(egg.requiredTalks);
                    }
                    if (pr.stage == EggProgress.EXTRA && pr.stepIdx < egg.steps.size()) {
                        EggConfig.Step st = egg.steps.get(pr.stepIdx);
                        sb.append("\nLangkah ").append(pr.stepIdx + 1).append("/").append(egg.steps.size())
                          .append(": ").append(st.type());
                        if ("KILL".equals(st.type())) sb.append(" ").append(pr.stepCount).append("/").append(st.quantity());
                    }
                }
                sb.append("\nSudah klaim: ").append(EasterEggDb.isClaimed(egg.code, who) ? "ya" : "belum");
                gm.sendNoticeBox(sb.toString());
            }

            case "reset" -> {
                String[] a = rest.split("\\s+", 2); // <code> [nama]
                EggConfig target = eggOrNotice(gm, a[0]);
                if (target == null) return true;
                String who = a.length > 1 ? a[1].trim() : null;
                EasterEggDb.resetEgg(target.code, who);
                String suffix = "|" + target.code;
                if (who == null) {
                    PROGRESS.keySet().removeIf(k -> k.endsWith(suffix));
                    CLAIMED.keySet().removeIf(k -> k.endsWith(suffix));
                } else {
                    PROGRESS.remove(who + suffix);
                    CLAIMED.remove(who + suffix);
                }
                gm.sendNoticeBox("Klaim & progres egg '" + target.code + "'"
                        + (who == null ? " (semua pemain)" : " untuk " + who) + " di-reset.");
            }

            default -> {
                return false; // bukan perintah egg: biarkan jadi chat biasa
            }
        }
        return true;
    }

    // ═════════ HOOK KLIK NPC BIASA — petunjuk samar (MenuController.request_menu) ═════
    public static void onNpcClick(Session conn, int npcId) {
        try {
            List<EggConfig.Hint> hs = hintsByNpc.get(npcId);
            if (hs == null || conn == null || conn.p == null) return;
            Player p = conn.p;
            long now = System.currentTimeMillis();
            for (EggConfig.Hint h : hs) {
                EggConfig egg = eggs.get(h.eggCode());
                if (egg == null || !egg.enabled || !egg.inWindow()) continue;
                if (alreadyClaimed(p, egg)) continue;
                int stage = progressOf(p, egg).stage;
                if (stage < h.minStage() || stage > h.maxStage()) continue;
                String k = p.name + "|" + h.id();
                Long last = HINT_LAST.get(k);
                if (last != null && now - last < h.cooldownSec() * 1000L) continue;
                if (ThreadLocalRandom.current().nextInt(100) >= h.chancePercent()) continue;
                HINT_LAST.put(k, now);
                Service.send_notice_nobox_white(conn, egg.fillText(h.text()));
                return; // satu petunjuk per klik
            }
        } catch (Exception e) {
            log.error("[EasterEgg] onNpcClick gagal: {}", e.toString(), e);
        }
    }

    // ═════════ HOOK KILL MOB (MobInMap) ══════════════════════════════════════
    public static void onMobKilled(Player p, int mobId) {
        if (!hasKillSteps || p == null || p.map == null || p.map.mapData == null) return;
        try {
            for (EggConfig egg : eggs.values()) {
                if (!egg.enabled || !egg.inWindow() || !egg.hasKillStep()) continue;
                EggProgress pr = progressOf(p, egg);
                synchronized (pr) {
                    if (pr.stage != EggProgress.EXTRA || pr.stepIdx >= egg.steps.size()) continue;
                    EggConfig.Step st = egg.steps.get(pr.stepIdx);
                    if (!"KILL".equals(st.type()) || st.mobId() == null || st.mobId() != mobId) continue;
                    if (st.mapId() != null && st.mapId() != mapIdOf(p)) continue;

                    pr.stepCount++;
                    if (pr.stepCount >= st.quantity()) {
                        advance(p, egg, pr, true);
                    } else {
                        if (pr.stepCount % 3 == 0) save(p, egg, pr);
                        if (pr.stepCount % 5 == 0 || st.quantity() <= 10) {
                            try {
                                Service.send_notice_nobox_white(p.conn, "Easter Egg: " + pr.stepCount + "/" + st.quantity());
                            } catch (Exception ignore) {
                                // pesan progres tidak boleh mengganggu kill
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.error("[EasterEgg] onMobKilled gagal: {}", e.toString(), e);
        }
    }

    // ═════════ LOGIKA TAHAPAN ════════════════════════════════════════════════
    private static int mapIdOf(Player p) {
        return p.map.mapData.getId();
    }

    private static String key(Player p, EggConfig egg) {
        return p.name + "|" + egg.code;
    }

    /** Progres pemain (dimuat dari DB sekali per sesi server, lalu di memori). */
    static EggProgress progressOf(Player p, EggConfig egg) {
        return progressFor(p.name, egg);
    }

    static EggProgress progressFor(String name, EggConfig egg) {
        String k = name + "|" + egg.code;
        EggProgress pr = PROGRESS.get(k);
        if (pr == null) {
            EggProgress loaded = EasterEggDb.loadProgress(egg.code, name);
            pr = PROGRESS.putIfAbsent(k, loaded);
            if (pr == null) pr = loaded;
        }
        synchronized (pr) {
            // admin mengubah jumlah langkah di DB: jangan biarkan pemain tersangkut
            if (pr.stage == EggProgress.EXTRA && pr.stepIdx >= egg.steps.size()) pr.stage = EggProgress.READY;
        }
        return pr;
    }

    private static void save(Player p, EggConfig egg, EggProgress pr) {
        EasterEggDb.saveProgressAsync(egg.code, p.name, pr);
    }

    static EggConfig eggByNpc(int npcId) {
        return byNpc.get(npcId);
    }

    static boolean alreadyClaimed(Player p, EggConfig egg) {
        String k = key(p, egg);
        Boolean c = CLAIMED.get(k);
        if (c == null) {
            c = EasterEggDb.isClaimed(egg.code, p.name);
            CLAIMED.put(k, c);
        }
        return c;
    }

    /** NPC egg memang sedang ada DAN pemain berada di map yang sama (cegah klik palsu dari map lain). */
    static boolean isNpcInPlayerMap(Player p, EggConfig egg) {
        EggState st = STATES.get(egg.code);
        return st != null && st.active && System.currentTimeMillis() < st.expireAt && st.mapId == mapIdOf(p);
    }

    private static EggState stateOf(EggConfig egg) {
        return STATES.computeIfAbsent(egg.code, k -> new EggState());
    }

    private static boolean handlePhrase1(Player p, EggConfig egg) throws IOException {
        if (egg.triggerMapId != null && egg.triggerMapId != mapIdOf(p)) return false;
        if (alreadyClaimed(p, egg)) return false; // sudah tamat -> chat biasa

        EggProgress pr = progressOf(p, egg);
        synchronized (pr) {
            if (pr.stage == EggProgress.NONE) {
                pr.stage = egg.requiredTalks <= 0 ? EggProgress.PHRASE2 : EggProgress.TALK;
                pr.talks = 0;
                save(p, egg, pr);
            }
        }

        EggState st = stateOf(egg);
        if (st.active && System.currentTimeMillis() < st.expireAt) {
            if (st.mapId == mapIdOf(p)) p.sendNoticeBox(egg.text("SPAWN_HERE"));
            else p.sendNoticeBox(egg.text("SPAWN_ELSEWHERE", "map", st.mapName));
            return true;
        }

        MapData md;
        int x, y;
        if (egg.spawnMapId != null) {
            md = MapManager.getInstance().getMapData(egg.spawnMapId);
            if (md == null) {
                log.warn("[EasterEgg] egg '{}': spawn_map_id {} tidak ada di map_data", egg.code, egg.spawnMapId);
                return false;
            }
            x = egg.spawnX != null ? egg.spawnX : 300;
            y = egg.spawnY != null ? egg.spawnY : 200;
        } else {
            md = p.map.mapData;
            x = p.x;
            y = p.y;
        }
        spawn(egg, st, md, x, y);

        if (md.getId() == mapIdOf(p)) p.sendNoticeBox(egg.text("SPAWN"));
        else p.sendNoticeBox(egg.text("SPAWN_ELSEWHERE", "map", st.mapName));
        return true;
    }

    private static boolean handlePhrase2(Player p, EggConfig egg) {
        EggProgress pr = progressOf(p, egg);
        synchronized (pr) {
            if (pr.stage != EggProgress.PHRASE2) return false; // belum waktunya -> chat biasa
            int mid = mapIdOf(p);
            EggState st = stateOf(egg);
            boolean wrong = egg.phrase2MapId != null
                    ? mid != egg.phrase2MapId
                    : (egg.phrase2OtherMap && mid == st.mapId);
            if (wrong) {
                p.sendNoticeBox(egg.text("PHRASE2_WRONG_MAP"));
                return true;
            }
            if (egg.steps.isEmpty()) {
                pr.stage = EggProgress.READY;
                p.sendNoticeBox(egg.text("PHRASE2_OK"));
            } else {
                pr.stage = EggProgress.EXTRA;
                pr.stepIdx = 0;
                pr.stepCount = 0;
                p.sendNoticeBox(egg.text("PHRASE2_OK_MORE"));
            }
            save(p, egg, pr);
            return true;
        }
    }

    /** Langkah tambahan bertipe PHRASE. */
    private static boolean handleStepPhrase(Player p, EggConfig egg, String norm) {
        boolean any = false;
        for (EggConfig.Step s : egg.steps) {
            if ("PHRASE".equals(s.type()) && norm.equals(s.phrase())) {
                any = true;
                break;
            }
        }
        if (!any) return false; // murah: kebanyakan chat berhenti di sini

        EggProgress pr = progressOf(p, egg);
        synchronized (pr) {
            if (pr.stage != EggProgress.EXTRA || pr.stepIdx >= egg.steps.size()) return false;
            EggConfig.Step st = egg.steps.get(pr.stepIdx);
            if (!"PHRASE".equals(st.type()) || !norm.equals(st.phrase())) return false;
            if (st.mapId() != null && st.mapId() != mapIdOf(p)) {
                p.sendNoticeBox(egg.text("PHRASE2_WRONG_MAP"));
                return true;
            }
            advance(p, egg, pr, true);
            return true;
        }
    }

    /** Selesaikan langkah tambahan yang sedang berjalan (panggil di dalam synchronized(pr)). */
    private static void advance(Player p, EggConfig egg, EggProgress pr, boolean notify) {
        EggConfig.Step done = egg.steps.get(pr.stepIdx);
        pr.stepIdx++;
        pr.stepCount = 0;
        boolean last = pr.stepIdx >= egg.steps.size();
        if (last) pr.stage = EggProgress.READY;
        save(p, egg, pr);
        if (!notify) return;

        StringBuilder sb = new StringBuilder();
        if (done.doneText() != null && !done.doneText().isBlank()) sb.append(egg.fillText(done.doneText()));
        if (last) {
            if (sb.length() > 0) sb.append("\n\n");
            sb.append(egg.text("ALL_STEPS_DONE"));
        } else if (sb.length() == 0) {
            sb.append(egg.text("STEP_DONE"));
        }
        p.sendNoticeBox(sb.toString());
    }

    // ═════════ AKSI DI NPC (dipanggil NpcRahasia) ════════════════════════════
    static void talk(Player p, EggConfig egg) {
        EggProgress pr = progressOf(p, egg);
        synchronized (pr) {
            switch (pr.stage) {
                case EggProgress.TALK -> {
                    pr.talks++;
                    if (pr.talks < egg.requiredTalks) {
                        p.sendNoticeBox(egg.textAt("TALK", pr.talks)
                                + "\n\n(" + pr.talks + "/" + egg.requiredTalks + ")");
                    } else {
                        pr.stage = EggProgress.PHRASE2;
                        p.sendNoticeBox(egg.text("REVEAL"));
                    }
                    save(p, egg, pr);
                }
                case EggProgress.PHRASE2 -> p.sendNoticeBox(egg.text("HINT"));
                case EggProgress.EXTRA -> p.sendNoticeBox(stepHint(egg, pr));
                case EggProgress.READY, EggProgress.DONE -> p.sendNoticeBox(egg.text("TALK_DONE"));
                default -> p.sendNoticeBox(egg.text("NO_PROGRESS"));
            }
        }
    }

    private static String stepHint(EggConfig egg, EggProgress pr) {
        EggConfig.Step st = egg.steps.get(pr.stepIdx);
        String[] kv = {"done", String.valueOf(pr.stepCount), "need", String.valueOf(st.quantity())};
        if (st.hintText() != null && !st.hintText().isBlank()) return egg.fillText(st.hintText(), kv);
        return egg.text("STEP_HINT_" + st.type(), kv);
    }

    static void claim(Player p, EggConfig egg) throws IOException {
        EggProgress pr = progressOf(p, egg);
        synchronized (pr) {
            if (pr.stage == EggProgress.DONE) {
                p.sendNoticeBox(egg.text("ALREADY_DONE"));
                return;
            }

            // Langkah tambahan bertipe ITEM: diserahkan lewat menu "klaim"
            if (pr.stage == EggProgress.EXTRA) {
                EggConfig.Step st = egg.steps.get(pr.stepIdx);
                if (!"ITEM".equals(st.type())) {
                    p.sendNoticeBox(egg.text("CLAIM_EARLY"));
                    return;
                }
                if (p.item.total_item_by_id(st.itemCategory(), st.itemId()) < st.quantity()) {
                    p.sendNoticeBox(egg.text("STEP_ITEM_MISSING"));
                    return;
                }
                if (st.consume()) {
                    p.item.remove(st.itemCategory(), st.itemId(), st.quantity());
                    p.item.charInventory(st.itemCategory());
                }
                // kalau ini langkah terakhir, langsung lanjut klaim hadiah tanpa pop-up ganda
                boolean lastStep = pr.stepIdx + 1 >= egg.steps.size();
                advance(p, egg, pr, !lastStep);
            }

            if (pr.stage != EggProgress.READY) {
                p.sendNoticeBox(egg.text("CLAIM_EARLY"));
                return;
            }

            // Pastikan tas cukup SEBELUM klaim dicatat
            int slots = 0;
            for (EggConfig.Reward r : egg.rewards) slots += (r.category() == 3) ? r.quantity() : 1;
            if (slots > 0 && p.item.get_bag_able() < slots) {
                p.sendNoticeBox(egg.text("BAG_FULL"));
                return;
            }

            boolean fresh;
            try {
                fresh = EasterEggDb.tryClaim(egg.code, p.name); // atomik: mencegah klaim ganda
            } catch (SQLException e) {
                log.error("[EasterEgg] tryClaim gagal {}/{}: {}", egg.code, p.name, e.getMessage());
                p.sendNoticeBox(egg.text("ERROR"));
                return;
            }
            pr.stage = EggProgress.DONE;
            save(p, egg, pr);
            CLAIMED.put(key(p, egg), true);
            if (!fresh) {
                p.sendNoticeBox(egg.text("ALREADY_DONE"));
                return;
            }
            giveReward(p, egg);
        }
    }

    static void showTop(Player p, EggConfig egg) {
        List<String[]> rows = EasterEggDb.topClaims(egg.code, 10);
        StringBuilder sb = new StringBuilder(egg.text("TOP_HEADER")).append("\n");
        if (rows.isEmpty()) {
            sb.append("\n").append(egg.text("TOP_EMPTY"));
        } else {
            int i = 1;
            for (String[] r : rows) {
                sb.append("\n").append(i++).append(". ").append(r[0]).append(" (").append(r[1]).append(")");
            }
        }
        p.sendNoticeBox(sb.toString());
    }

    private static void giveReward(Player p, EggConfig egg) throws IOException {
        StringBuilder sb = new StringBuilder(egg.text("REWARD")).append("\n");
        if (egg.rewardGold > 0) {
            p.updateGold(egg.rewardGold);
            sb.append("\n+ ").append(egg.rewardGold).append(" gold");
        }
        if (egg.rewardGem > 0) {
            p.updateGem(egg.rewardGem);
            sb.append("\n+ ").append(egg.rewardGem).append(" permata");
        }
        boolean[] touched = new boolean[8];
        for (EggConfig.Reward r : egg.rewards) {
            if (r.category() == 3) {
                int id = r.itemId();
                if (id < 0 || id >= ItemTemplate3.item.size() || ItemTemplate3.item.get(id) == null) {
                    log.warn("[EasterEgg] hadiah equipment id {} tidak ada di ItemTemplate3 (egg '{}')", id, egg.code);
                    continue;
                }
                for (int i = 0; i < r.quantity(); i++) {
                    p.item.add_item_bag3_default((short) id, r.expireDays(), r.lock());
                }
                touched[3] = true;
                sb.append("\n+ ").append(ItemTemplate3.item.get(id).getName());
                if (r.quantity() > 1) sb.append(" x").append(r.quantity());
                if (r.expireDays() > 0) sb.append(" (").append(r.expireDays()).append(" hari)");
            } else {
                p.item.add_item_bag47((short) r.itemId(), (short) r.quantity(), (byte) r.category());
                touched[r.category()] = true;
                String name;
                try {
                    name = ExchangeService.resolveItemName(r.itemId());
                } catch (Exception e) {
                    name = null;
                }
                sb.append("\n+ ").append(name != null ? name : ("item #" + r.itemId()))
                  .append(" x").append(r.quantity());
            }
        }
        for (int cat = 0; cat < touched.length; cat++) {
            if (touched[cat]) p.item.charInventory(cat);
        }
        p.sendNoticeBox(sb.toString());

        if (egg.announceFirst && EasterEggDb.countClaims(egg.code) == 1) {
            try {
                Manager.gI().chatKTGprocess(egg.text("ANNOUNCE", "player", p.name));
            } catch (Exception ignore) {
                // pengumuman gagal tidak boleh membatalkan hadiah
            }
        }
    }

    // ═════════ SPAWN / DESPAWN NPC ═══════════════════════════════════════════
    private static synchronized void spawn(EggConfig egg, EggState st, MapData md, int x, int y) {
        registerNpcTemplate(egg);
        List<Point> pts = new ArrayList<>(md.getNpc() != null ? md.getNpc() : List.of());
        Point pt = new Point(egg.npcId, x, y);
        pts.add(pt);
        md.setNpc(pts);

        st.point = pt;
        st.mapId = md.getId();
        st.mapName = md.getName() != null ? md.getName() : ("map " + md.getId());
        st.expireAt = System.currentTimeMillis() + egg.lifetimeSec * 1000L;
        st.active = true;
        refreshMapNpcs(md);
        log.info("[EasterEgg] '{}' muncul di map {} ({}, {}) selama {} detik", egg.code, st.mapId, x, y, egg.lifetimeSec);
    }

    private static synchronized void despawn(EggState st) {
        if (!st.active) return;
        st.active = false;
        MapData md = MapManager.getInstance().getMapData(st.mapId);
        if (md != null && md.getNpc() != null && st.point != null) {
            List<Point> pts = new ArrayList<>(md.getNpc());
            pts.remove(st.point);
            md.setNpc(pts);
            refreshMapNpcs(md);
        }
        st.point = null;
        log.info("[EasterEgg] NPC menghilang dari map {}", st.mapId);
    }

    /** Kirim ulang daftar NPC ke semua pemain di semua zona map tsb supaya NPC langsung muncul/hilang. */
    private static void refreshMapNpcs(MapData md) {
        for (GameMap[] zones : GameMap.entrys) {
            if (zones == null || zones.length == 0 || zones[0] == null) continue;
            if (zones[0].mapData == null || zones[0].mapData.getId() != md.getId()) continue;
            for (GameMap zone : zones) {
                if (zone == null) continue;
                List<Player> copy;
                try {
                    copy = new ArrayList<>(zone.players);
                } catch (Exception e) {
                    continue; // list sedang berubah, lewati tick ini
                }
                for (Player pl : copy) {
                    try {
                        zone.sendNpcData(pl, md);
                    } catch (Exception ignore) {
                        // satu pemain gagal tidak boleh menghentikan yang lain
                    }
                }
            }
        }
    }

    /** Daftarkan NpcData egg dengan mengkloning tampilan NPC yang sudah ada (npc_template_id). */
    private static void registerNpcTemplate(EggConfig egg) {
        MapManager mm = MapManager.getInstance();
        NpcData base = mm.getNpcData(egg.npcTemplateId);
        if (base == null) {
            log.warn("[EasterEgg] egg '{}': npc_template_id {} tidak ada di tabel npc; NPC tidak bisa dibuat",
                    egg.code, egg.npcTemplateId);
            return;
        }
        NpcData n = new NpcData();
        n.setId(egg.npcId);
        n.setName(egg.npcName);
        n.setDialogName(egg.npcName);
        n.setDialogText("...");
        n.setImageId(base.getImageId());
        n.setBigAvatar(base.getBigAvatar());
        n.setTotalFrame(base.getTotalFrame());
        n.setWBlock(base.getWBlock());
        n.setHBlock(base.getHBlock());
        n.setPerson(base.isPerson());
        n.setShowHp(false);
        mm.registerNpc(n);
    }
}
