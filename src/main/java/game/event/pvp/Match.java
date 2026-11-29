package game.event.pvp;


import client.Player;
import client.io.Message;
import core.Service;
import game.ai.PlayerBot;
import game.map.GameMap;
import game.map.MapService;
import lombok.Getter;
import model.map.Vgo;
import template.MainObject;
import utils.PathFinding;
import utils.Timer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

@Getter
public class Match {
    private final int id;
    private final Map<Type, Team> teams = new HashMap<>();
    private final GameMap map;
    private MobaState state = MobaState.PLAYING;

    private static final long MATCH_DURATION = TimeUnit.MINUTES.toSeconds(30);
    private long startTime;

    private final PathFinding pathFinding;

    private static final long WAVE_INTERVAL_MS = TimeUnit.MINUTES.toMillis(3);
    private static final int MINIONS_PER_LANE = 1;
    private long lastWave = 0;


    public Match(int id, List<Player> players, GameMap map, int teamSize) {
        this.id = id;
        this.map = map;
        this.pathFinding = new PathFinding(map.mapData.getTileData());
        teams.put(Type.BLUE, new Team(this, Type.BLUE));
        teams.put(Type.RED, new Team(this, Type.RED));

        int index = 0;

        for (Team team : teams.values()) {
            for (int i = 0; i < teamSize && index < players.size(); i++) {
                Player player = players.get(index++);
                team.getPlayers().put(player.objectId, player);
            }
            team.init(map);
        }
    }

    public void start() {
        startTime = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis());
        lastWave = 0;

        for (Team team : teams.values()) {
            Type type = team.getType();

            for (Player player : team.getPlayers().values()) {
                MapService.leave(player.map, player);

                player.map = map;
                player.x = (short) type.getSpawnX();
                player.y = (short) type.getSpawnY();
                player.xOld = player.x;
                player.yOld = player.y;
                player.typepk = team.getType().getFlag();

                MapService.enter(player.map, player);
            }
        }

    }

    private void spawnWave() {
        for (Team team : teams.values()) {
            for (Lane lane : Lane.values()) {
                if (lane == Lane.BASE) continue;
                team.spawnLaneMinions(lane, MINIONS_PER_LANE);
            }
        }
    }

    public boolean isTeamMateBuilding(Player player, Building building) {
        for (Team team : teams.values()) {
            if (!team.getPlayers().containsKey(player.objectId)) continue;
            return (building != null && building.getTeam().getType() == team.getType());

        }
        return false;
    }

    public boolean canAttackBuilding(Building target) {
        Team team = target.getTeam();
        Lane lane = target.getLane();

        if (lane == Lane.BASE) {
            for (Building building : team.getBuildings()) {
                if (building.getLane() != Lane.BASE && !building.isdie) {
                    return false;
                }
            }
            return true;
        }

        List<Building> laneBuildings = team.getBuildings().stream()
                .filter(building -> building.getLane() == lane)
                .toList();

        int targetIndex = laneBuildings.indexOf(target);

        for (int i = laneBuildings.size() - 1; i > targetIndex; i--) {
            if (!laneBuildings.get(i).isdie) {
                return false;
            }
        }

        return true;
    }

    public void onEnter(Player player) {
        // Send building info when player entered map
        for (Team team : teams.values()) {
            for (Building object : team.getBuildings()) {
                object.sendBuildingInfo(player);
            }

            for (PlayerBot object : team.getMinions()) {
                object.move(player);
            }

        }

        Service.sendTime(player, "Berakhir dalam", (int) MATCH_DURATION);
    }

    public void onBaseDestroyed(Building building) {
        Type winner = building.getTeam().getType() == Type.BLUE ? Type.RED : Type.BLUE;
        finish(winner);
    }

    public Building getBuilding(int id) {
        for (Team team : teams.values()) {
            for (Building object : team.getBuildings()) {
                if (object.objectId == id) {
                    return object;
                }
            }
        }

        return null;
    }

    public PlayerBot getGuard(int id) {
        for (Team team : teams.values()) {
            for (PlayerBot object : team.getMinions()) {
                if (object.objectId == id) {
                    return object;
                }
            }
        }

        return null;
    }



    public List<Player> getNearbyEnemies(Building building, int range) {
        Team enemyTeam = teams.get(building.getTeam().getType() == Type.BLUE ? Type.RED : Type.BLUE);
        List<Player> enemies = new ArrayList<>();
        int rangeSq = range * range;

        for (Player player : enemyTeam.getPlayers().values()) {
            if (player.map != map) continue;

            int dx = player.x - building.x;
            int dy = player.y - building.y;

            if (dx * dx + dy * dy <= rangeSq) {
                enemies.add(player);
            }
        }

        return enemies;
    }


    public void notif(String msg) {
        try {
            Message m = new Message(53);
            m.writer().writeUTF(msg);
            m.writer().writeByte(1);
            broadcast(m);
        } catch (IOException ignore) {
        }
    }

    public void broadcast(Message msg) {
        for (Team team : teams.values()) {
            for (Player player : team.getPlayers().values()) {
                player.conn.addmsg(msg);
            }
        }
    }

    public void forEachPlayer(Consumer<Player> action) {
        for (Team team : teams.values()) {
            team.getPlayers().values().forEach(action);
        }
    }

    private void finish(Type winnerType) {
        if (state == MobaState.ENDED) return;

        Team winner = teams.get(winnerType);
        Team loser = getEnemyTeam(winnerType);

        winner.addRankPoints(20);
        loser.addRankPoints(-10);

        notif(String.format("Tim %s memenangkan pertandingan! +20 Poin Rank",
                winnerType.name()));

        end();
    }

    public void end() {

        if (state == MobaState.ENDED) return;
        state = MobaState.ENDED;
        forEachPlayer(player ->    Service.sendTime(player, "Kembali ke desa dalam", 15));
        Timer.countdown(TimeUnit.SECONDS.toMillis(15), null, () -> {
                    for (Team team : teams.values()) {
                        for (Player player : team.getPlayers().values()) {
                            MapService.leave(player.map, player);
                            player.typepk = -1;
                            Service.sendTime(player, "", 0);

                            try {
                                player.changeMap(player, Vgo.create(player, 1, 432, 354));
                            } catch (IOException ignore) {
                            }
                        }
                    }

                    for (Team team : teams.values())
                        team.clear();

                    MobaManager.getInstance().removeMatch(id);
                }

        );


    }

    public Team getTeam(Player player) {
        for (Team team : teams.values()) {
            if (team.getPlayers().containsKey(player.objectId)) {
                return team;
            }
        }
        return null;
    }

    public Team getEnemyTeam(Type type) {
        return teams.get(type == Type.BLUE ? Type.RED : Type.BLUE);
    }

    public Building getNextBuilding(Team team, Lane lane) {
        Team enemy = getEnemyTeam(team.getType());

        // Find the next available turret in this lane.
        for (Building building : enemy.getBuildings()) {
            if (building.getLane() == lane
                    && !building.isdie
                    && canAttackBuilding(building)) {
                return building;
            }
        }

        // Attack the base after the turrets are destroyed.
        for (Building building : enemy.getBuildings()) {
            if (building.getLane() == Lane.BASE
                    && !building.isdie
                    && canAttackBuilding(building)) {
                return building;
            }
        }

        return null;
    }

    public void onPlayerDie(Player player, MainObject attacker) {
        var team = getTeam(player);
        if (team != null) {
            Timer.countdown(TimeUnit.SECONDS.toMillis(15), tick -> {
                try {

                    Service.send_notice_nobox_white(player.conn, String.format("Bangkit dalam %d detik", tick));

                } catch (IOException ignore) {
                }
            }, () -> {


                try {

                    // Spawn at team base
                    player.x = (short) team.getType().getSpawnX();
                    player.y = (short) team.getType().getSpawnY();
                    Message m = new Message(4);
                    m.writer().writeByte(0);
                    m.writer().writeShort(0);
                    m.writer().writeShort(player.objectId);
                    m.writer().writeShort(player.x);
                    m.writer().writeShort(player.y);
                    m.writer().writeByte(-1);
                    MapService.update_inside_player(map, m, player);

                    player.isdie = false;
                    player.hp = player.body.getMaxHP();
                    player.mp = player.body.getMaxMP();
                    Service.sendMainCharInfo(player);
                    Service.send_combo(player.conn);
                    Service.usepotion(player, 0, player.body.getMaxHP());
                    Service.usepotion(player, 1, player.body.getMaxMP());
                } catch (Exception ignore) {
                }


            });
        }

    }

    public void onDisconnected(Player player) {
        Team team = getTeam(player);
        if (team == null || state == MobaState.ENDED) return;

        team.getPlayers().remove(player.objectId);

        notif(String.format("%s dari tim %s telah meninggalkan pertandingan.",
                player.name, team.getType().name()));

        if (team.getPlayers().isEmpty()) {
            Team winner = getEnemyTeam(team.getType());
            finish(winner.getType());
        }

    }

    public void update() {
        if (state == MobaState.ENDED) return;

        long now = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis());
        long remaining = MATCH_DURATION - (now - startTime);

        if (remaining <= 0) {
            notif("Waktu pertandingan habis! Pertandingan berakhir seri.");
            end();
            return;
        }

        long nowMs = System.currentTimeMillis();
        if (nowMs - lastWave >= WAVE_INTERVAL_MS) {
            lastWave = nowMs;
            spawnWave();
        }

        for (Team team : teams.values()) {
            team.update();
        }

    }
}