package game.event.pvp;

import lombok.Getter;

@Getter
public enum RankTier {
    BRONZE(0),
    SILVER(100),
    GOLD(300),
    PLATINUM(600),
    DIAMOND(1000),
    MASTER(1500),
    GRANDMASTER(2000),
    KING(3000);

    private final int points;

    RankTier(int points) {
        this.points = points;
    }

    public static RankTier getRank(int points) {
        RankTier rank = BRONZE;

        for (RankTier tier : values()) {
            if (points >= tier.points) {
                rank = tier;
            }
        }

        return rank;
    }
}