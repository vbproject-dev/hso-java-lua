package game.event.pvp;

import client.Player;
import client.io.Message;
import core.Service;
import game.ai.PlayerBot;
import game.map.GameMap;
import lombok.Getter;
import lombok.Setter;
import template.MainObject;
import utils.Timer;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

@Getter
@Setter

public class Building extends MainObject {
    private Team team;
    private Lane lane;
    private GameMap map;

    private long lastAttackTime;
    private static final long ATTACK_DELAY = TimeUnit.SECONDS.toMillis(2);
    private static final int ATTACK_RANGE = 150;

    public Building(int id, int x, int y, Team team, Lane lane) {
        this.objectId = id;
        this.x =(short) x;
        this.y = (short)y;
        this.team = team;
        this.lane = lane;
        this.level = 300;
        this.maxHp = 5000_000;
        this.hp = this.maxHp;
        this.name = lane == Lane.BASE
                ? String.format("%s Team Base", team.getType())
                : String.format("%s %s Turret", team.getType(), lane);

        dame = 300;
    }

    @Override
    public int getBaseDamage() {
        var dmg = dame * this.level * (0.8 + Math.random() * 0.4); // 80%-120%
        return (int) (lane == Lane.BASE ? dmg * 3 : dmg);
    }

    public void sendBuildingInfo(Player player) {
        try {

            Message m = new Message(4);
            m.writer().writeByte(1);
            m.writer().writeShort(64);
            m.writer().writeShort(this.objectId);
            m.writer().writeShort(this.x);
            m.writer().writeShort(this.y);
            m.writer().writeByte(-1);
            player.conn.addmsg(m);

            Message mm = new Message(7);
            mm.writer().writeShort(this.objectId);
            mm.writer().writeByte((byte) this.level);
            mm.writer().writeShort(this.x);
            mm.writer().writeShort(this.y);
            mm.writer().writeInt(this.hp);
            mm.writer().writeInt(this.maxHp);
            mm.writer().writeByte(0);
            mm.writer().writeInt(4);

            mm.writer().writeShort(-1);

            mm.writer().writeUTF(this.name);
            mm.writer().writeByte(0);
            mm.writer().writeByte(2);
            mm.writer().writeByte(0);
            mm.writer().writeUTF("");
            mm.writer().writeLong(-11111);
            mm.writer().writeByte(4);

         player.conn.addmsg(mm);
        } catch (Exception ignore) {}
    }

    @Override
    public void setDie(GameMap gameMap, MainObject mainAtk) throws IOException {
        isdie = true;


        if (this.lane == Lane.BASE) {
            team.getMatch().onBaseDestroyed(this);
        }else{
            team.getMatch().notif(String.format("%s telah menghancurkan %s ", mainAtk.name, this.name));
        }

        Timer.countdown(TimeUnit.SECONDS.toMillis(5), null, ()->  team.getMatch().forEachPlayer(player -> Service.removeActor(player, (byte)1, objectId)));

    }


    public void update() {
        if (isdie) return;

        long now = System.currentTimeMillis();
        if (now - lastAttackTime < ATTACK_DELAY) return;

        Team enemyTeam = team.getMatch().getEnemyTeam(team.getType());
        long rangeSq = (long) ATTACK_RANGE * ATTACK_RANGE;

        // 1. Minions have priority: attack the closest one in range
        PlayerBot minionTarget = null;
        long best = Long.MAX_VALUE;

        for (PlayerBot minion : enemyTeam.getMinions()) {
            if (minion.isdie) continue;

            long dx = minion.x - x;
            long dy = minion.y - y;
            long distSq = dx * dx + dy * dy;

            if (distSq <= rangeSq && distSq < best) {
                best = distSq;
                minionTarget = minion;
            }
        }

        if (minionTarget != null) {
            try {
                minionTarget.takeDamage(map, this, 0, null, 2);
                lastAttackTime = now;
            } catch (IOException ignore) {}
            return;
        }


        for (Player enemy : enemyTeam.getPlayers().values()) {
            if (enemy.map != map || enemy.isdie) continue;

            int dx = enemy.x - x;
            int dy = enemy.y - y;
            if (dx * dx + dy * dy > rangeSq) continue;

            try {
                MainObject.attack(map, this, enemy, 0, null, 2);
                lastAttackTime = now;
            } catch (IOException ignore) {
            }
        }
    }


}
