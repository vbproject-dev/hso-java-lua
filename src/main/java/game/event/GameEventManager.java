package game.event;

import game.event.btf.BTF;
import game.event.kemerdekaan.KemerdekaanEvent;
import game.event.kemerdekaan.KemerdekaanGemsPagi;
import game.event.kemerdekaan.PersimpanganKematian;
import game.event.halloween.HalloweenEvent;
import game.event.halloween.MalamSuroAmbush;
import game.event.halloween.GerbangArwah;
import game.event.natal.ChristmasEvent;

import game.event.natal.GerbangNatal;
import game.event.natal.GrinchAmbush;

import game.event.pvp.Moba;

import game.event.spin.GemSpin;
import game.event.spin.GoldSpin;
import core.Manager;
import lombok.extern.slf4j.Slf4j;
import model.event.GlobalEvent;
import utils.SQLHelper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public class GameEventManager {
    private static GameEventManager instance;
    private final List<GameEvent> events = new ArrayList<>();
    private final Map<Integer, GlobalEvent> globalEventMap = new HashMap<>();

    public static GameEventManager gI() {
        if (instance == null) instance = new GameEventManager();
        return instance;
    }

    public void createEvent() {
        Manager m = Manager.gI();

        // Setiap event di bawah ini bisa di-on/off lewat hso.conf (bagian [Event]).
        // Event yang ada di package event_daily (Battlefield, CastleSiegeManager,
        // KingCup, DailyQuest, Wedding, dll) TIDAK diatur di sini.
        if (m.event_tambang) addEvent(new Tambang());
        if (m.event_world_boss) addEvent(new WorldBoss());
        if (m.event_premium_boss) addEvent(new BossHDL.PremiumBossManager());
        if (m.event_btf) addEvent(new BTF());
        if (m.event_gold_spin) addEvent(new GoldSpin());
        if (m.event_gem_spin) addEvent(new GemSpin());
        if (m.event_christmas) addEvent(new ChristmasEvent());
        if (m.event_halloween) addEvent(new HalloweenEvent());
        if (m.event_malam_suro_ambush) addEvent(new MalamSuroAmbush());
        if (m.event_gerbang_arwah) addEvent(new GerbangArwah());
        // Sub-event Natal (padanan Halloween): Grinch dadakan + Gerbang Natal (wave defense)
        if (m.event_grinch_ambush) addEvent(new GrinchAmbush());
        if (m.event_gerbang_natal) addEvent(new GerbangNatal());
        if (m.event_kemerdekaan) addEvent(new KemerdekaanEvent());
        if (m.event_persimpangan_kematian) addEvent(new PersimpanganKematian());
        if (m.event_kemerdekaan_gems_pagi) addEvent(new KemerdekaanGemsPagi());
        // Easter egg rahasia (data dari tabel easter_egg; master switch hso.conf: event_easter_egg)
        if (m.event_easter_egg) addEvent(new game.event.easteregg.EasterEggEvent());

        addEvent(new Moba());
    }

    public void addEvent(GameEvent event) {
        events.add(event);
    }

    public void update() {
        for (GameEvent event : events) {
            // Isolasi per event: satu event yang error tidak boleh membuat event lain
            // di daftar ini ikut dilewati pada tick yang sama.
            try {
                event.update();
            } catch (Exception e) {
                System.out.println("[GameEvent] update gagal untuk event " + event.getClass().getSimpleName() + ": " + e);
                e.printStackTrace();
            }
        }
    }

    public <T extends GameEvent> T getEvent(Class<T> clazz) {
        for (GameEvent e : events) {
            if (clazz.isInstance(e)) {
                @SuppressWarnings("unchecked")
                T result = (T) e;
                return result;
            }
        }
        return null;
    }
    public <T extends GameEvent> T getEventName(String name) {
        for (GameEvent event : events) {
            if (event.getName().equalsIgnoreCase(name)) {
                @SuppressWarnings("unchecked")
                T result = (T) event;
                return result;
            }
        }
        return null;
    }


    public GlobalEvent getGlobalEvent(int npcId) {
        return globalEventMap.get(npcId);
    }

    public boolean isEventNpcVisible(int npcId) {
        GlobalEvent ge = globalEventMap.get(npcId);
        if (ge != null && isActive(ge)) return true;
        return switch (npcId) {
            case -120 -> isSeasonActive(ChristmasEvent.class); // Santa
            // Rusa, Elf, Manusia Salju, Nenek Santa: musim Natal
            case -136, -137, -138, -140, -141, -142 -> isSeasonActive(ChristmasEvent.class);
            // Gerbang Natal: musim Natal AKTIF + flag gerbang_natal ON
            case -139 -> isSeasonActive(ChristmasEvent.class) && isFlagOn(GerbangNatal.class);
            case -121, -122, -123 -> isSeasonActive(KemerdekaanEvent.class); // Paskibraka, Pak Lurah, Nenek Merdeka
            // Penjaga Persimpangan: butuh musim Kemerdekaan AKTIF + flag persimpangan ON
            case -126 -> isSeasonActive(KemerdekaanEvent.class) && isFlagOn(PersimpanganKematian.class);
            // Banaspati, Dukun, Pocong, Bapak-Bapak: musim Halloween
            case -131, -132, -133, -135 -> isSeasonActive(HalloweenEvent.class);
            // Gerbang Arwah: musim Halloween AKTIF + flag gerbang_arwah ON
            case -134 -> isSeasonActive(HalloweenEvent.class) && isFlagOn(GerbangArwah.class);
            // NPC easter egg (id dari tabel easter_egg): hanya terlihat selama sedang di-spawn
            default -> !game.event.easteregg.EasterEggEvent.isEggNpc(npcId)
                    || game.event.easteregg.EasterEggEvent.isNpcVisible(npcId);
        };
    }

    /** Event terdaftar DAN flag hso.conf masih ON (menutup celah reload config saat server jalan). */
    private boolean isFlagOn(Class<? extends GameEvent> clazz) {
        GameEvent event = getEvent(clazz);
        return event != null && event.isEnabled();
    }

    private boolean isSeasonActive(Class<? extends GameEvent> clazz) {
        GameEvent event = getEvent(clazz);
        return event != null && event.isEnabled() && !event.shouldBeRemoved();
    }

    public List<GlobalEvent> getAllEvents() {
      return globalEventMap.values().stream().filter(this::isActive).toList();
    }

    public boolean isActive(GlobalEvent event) {
        LocalDateTime now = LocalDateTime.now();
        return !now.isBefore(event.getStartTime()) && now.isBefore(event.getEndTime());
    }

    public void loadGlobalEvent() {
        globalEventMap.clear();

        SQLHelper.selectFrom("global_event")
                .getAsModel(GlobalEvent.class)
                .stream()
                .filter(this::isActive)
                .forEach(event -> globalEventMap.put(event.getNpcId(), event));
    }

}