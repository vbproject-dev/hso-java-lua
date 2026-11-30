package game.event.pvp;

import client.Player;
import core.Service;
import game.ai.PlayerBot;
import game.map.GameMap;
import lombok.Getter;
import lombok.Setter;


import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

@Getter
@Setter
public class Team {
    private Match match;
    private Type type;
    private final HashMap<Integer, Player> players = new HashMap<>();
    private final List<Building> buildings = new ArrayList<>();

    private static final long SPAWN_GAP_MS = TimeUnit.MILLISECONDS.toMillis(1500);

    private final List<PlayerBot> minions = new CopyOnWriteArrayList<>();
    private final Map<Lane, Integer> pending = new EnumMap<>(Lane.class);
    private PlayerBot minionTemplate;
    private int minionCounter = 0;
    private long lastSpawn = 0;

    public Team(Match match, Type type) {
        this.match = match;
        this.type = type;
    }

    public void init(GameMap map) {
        buildings.clear();

        int id = type == Type.BLUE ? 1000 : 2000;
        int guardId = type == Type.BLUE ? 10_000 : 11_000;

        // Use a team player as the guard's character template.
        Player template = players.values().stream().findFirst().orElse(null);

        for (Lane lane : Lane.values()) {
            int[][] positions = lane.getTurrets(type);

            for (int[] position : positions) {
                Building building = new Building(id++, position[0], position[1], this, lane);
                building.setMap(map);
                buildings.add(building);


                if (template != null) {
                    minionTemplate = PlayerBot.copyFrom(template);
                    minionTemplate.setMap(map);
                    minionTemplate.name = String.format(" %s Team Guard", type.name());
                }

            }
        }
    }

    public void spawnLaneMinions(Lane lane, int count) {
        if (minionTemplate == null || lane == Lane.BASE) return;
        pending.merge(lane, count, Integer::sum);
    }

    private void spawnOne(Lane lane) {
        int baseId = type == Type.BLUE ? 20_000 : 30_000;
        int[] spawn = Lane.BASE.getTurrets(type)[0];

        PlayerBot bot = minionTemplate.cloneAs(baseId + (minionCounter++));
        bot.setMap(match.getMap());
        bot.startLane(this, lane, spawn[0], spawn[1]);
        bot.setOnDie(killer -> {
            minions.remove(bot);
            match.forEachPlayer(p -> Service.removeActor(p, (byte) 0, bot.objectId));
        });
        minions.add(bot);

        match.forEachPlayer(p -> {
            bot.move(p);
            bot.sendBotInfo(p);
        });
    }

    public void addRankPoints(int points) {
        for (Player player : players.values()) {
            player.getRank().addPoints(points);
        }
    }
    public void update() {
        long now = System.currentTimeMillis();

        if (now - lastSpawn >= SPAWN_GAP_MS) {
            lastSpawn = now;
            for (Map.Entry<Lane, Integer> e : pending.entrySet()) {
                if (e.getValue() > 0) {
                    spawnOne(e.getKey());
                    e.setValue(e.getValue() - 1);
                }
            }
        }

        for (Building building : buildings) building.update();
        for (PlayerBot bot : minions) bot.updateAI();
    }

    public void clear() {
        players.clear();
        buildings.clear();
        minions.clear();
    }

}