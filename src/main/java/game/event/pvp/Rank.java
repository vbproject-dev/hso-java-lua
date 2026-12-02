package game.event.pvp;


import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class Rank {
    private int points;

    public void addPoints(int points) {
        this.points = Math.max(0, this.points + points);
    }

    public RankTier getTier() {
        return RankTier.getRank(points);
    }
}