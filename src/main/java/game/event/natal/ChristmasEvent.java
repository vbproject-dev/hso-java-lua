package game.event.natal;

import core.Manager;
import game.event.GameEvent;
import game.items.ExchangeService;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

/**
 * Event induk Natal. Musim: 1 Des - 1 Jan. Sub-event: GerbangNatal (wave
 * defense Pohon Natal) dan GrinchAmbush (boss dadakan).
 */
public class ChristmasEvent extends GameEvent {

    private static final int START_MONTH = 12;
    private static final int START_DAY   = 15;
    private static final int END_MONTH   = 1;
    private static final int END_DAY     = 30;

    // ── Flag Gerbang Natal ───────────────────────────────────────────────────
    private boolean pohonHancur = false;
    private boolean wavePernahDimenangkan = false;

    public ChristmasEvent() {
        super(
                "Christmas Event",
                Set.of(DayOfWeek.values()),
                List.of(new TimeEvent(LocalTime.MIN, LocalTime.MAX))
        );
    }

    @Override
    protected boolean isEnabled() {
        return Manager.gI().event_christmas;
    }

    @Override
    protected void onStart() {
        ExchangeService.gI().loadDatabase();
    }

    @Override
    protected void onEnd() {
    }

    @Override
    protected void onUpdate() {
    }

    @Override
    public boolean shouldBeRemoved() {
        return !isActive(START_MONTH, START_DAY, END_MONTH, END_DAY);
    }

    // ── Hook Gerbang Natal ───────────────────────────────────────────────────

    /** Dipanggil GerbangNatal saat Pohon Natal hancur: klaim hadiah dikunci. */
    public void onKristalHancur() {
        this.pohonHancur = true;
        broadcast("[Natal] Pohon Natal HANCUR! Pasukan Grinch berhasil merusak Natal. " +
                  "Lindungi lebih baik lain kali!");
    }

    /** Dipanggil GerbangNatal saat semua wave berhasil dipertahankan. */
    public void onKristalSelamat() {
        this.wavePernahDimenangkan = true;
        broadcast("[Natal] Pohon Natal SELAMAT! Para pemberani berhasil mengusir pasukan Grinch.");
    }

    /** Dipanggil GerbangNatal.onStart(): status hadiah dihitung ulang tiap malam. */
    public void resetHarian() {
        this.pohonHancur = false;
        this.wavePernahDimenangkan = false;
    }

    public boolean isHadiahDikunci() { return pohonHancur; }

    public boolean isWaveSudahMenang() { return wavePernahDimenangkan; }

    private boolean isActive(int startMonth, int startDay, int endMonth, int endDay) {
        LocalDate today = LocalDate.now();
        LocalDate start = LocalDate.of(today.getYear(), startMonth, startDay);
        LocalDate end = LocalDate.of(today.getYear(), endMonth, endDay);

        // Rentang melewati pergantian tahun (Des -> Jan)
        if (end.isBefore(start)) {
            if (today.getMonthValue() == 1) {
                start = start.minusYears(1);
            } else {
                end = end.plusYears(1);
            }
        }
        return !today.isBefore(start) && !today.isAfter(end);
    }
}
