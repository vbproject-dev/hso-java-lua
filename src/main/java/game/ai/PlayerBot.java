package game.ai;

import client.Pet;
import client.Player;
import client.io.Message;
import core.Manager;
import core.Service;
import core.Util;
import core.lua.JavaToLua;
import core.lua.NativeLua;
import event_daily.CastleSiegeManager;
import game.event.GameEventManager;
import game.event.btf.BTF;
import game.event.kemerdekaan.KristalEvent;
import game.event.pvp.*;
import game.guild.Guild;
import game.map.*;
import game.mount.Mount;
import game.pvp.PvpManager;
import io.ytcode.pathfinding.astar.Path;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import model.player.PlayerData;
import model.player.PlayerWear;
import template.*;
import utils.SQLHelper;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;


@Slf4j
@Getter
@Setter
public class PlayerBot extends MainObject {
    private PlayerData data;
    private Skill[] skills;
    private Mount mount;
    private List<Pet> pets;
    private Guild guild;

    private short hairId;
    private short maskId;
    private short cloakId;
    private short weaponId;
    private short wingId;
    private short titleId;

    private Path path;

    private GameMap map;

    private int[] fashion;
    private Consumer<MainObject> onDie;


    private Team team;
    private Lane lane;
    private int[][] waypoints;
    private int waypointIndex;

    private long lastTick, lastAttack, lastSync;

    private static final int SPEED = 130;        // pixels per second
    private static final int ATTACK_RANGE = 100;
    private static final long ATTACK_DELAY = 800;
    private static final long SYNC_INTERVAL = 250;


    private PlayerBot(PlayerData data, int objectId) {
        this.data = data;
        this.objectId = objectId;
        this.clazz = (byte) data.getClazz();
        this.level = (short) data.getLevel();
        this.fashion = new int[]{-1, -1, -1, -1, -1, -1, -1};
        this.pets = new ArrayList<>();
        this.effectDefault = new ArrayList<>();
    }

    public static PlayerBot copyFrom(Player player) {
        PlayerData data = SQLHelper.selectFrom("player")
                .where("id", player.objectId)
                .firstAsModel(PlayerData.class);

        PlayerBot bot = new PlayerBot(data, player.objectId);
        bot.fashion = player.fashion;
        bot.guild = player.myclan;
        bot.pets = player.mypet;
        bot.map = player.map;
        bot.map_id = player.map_id;
        bot.zone_id = player.zone_id;
        bot.x = player.x;
        bot.y = player.y;
        bot.mount = player.mount;
        bot.maskId = Service.getMaskId(player);
        bot.cloakId = Service.getCloakId(player);
        bot.hairId = Service.getHairId(player);
        bot.weaponId = Service.getWeaponId(player);
        bot.wingId = Service.getWingId(player);
        bot.titleId = Service.getTitleId(player);
        bot.initial();
        return bot;
    }

    public PlayerBot cloneAs(int newObjectId) {
        PlayerBot bot = new PlayerBot(data, newObjectId);
        bot.fashion = fashion;
        bot.guild = guild;
        bot.pets = pets;
        bot.map = map;
        bot.map_id = map_id;
        bot.zone_id = zone_id;
        bot.mount = mount;
        bot.maskId = maskId;
        bot.cloakId = cloakId;
        bot.hairId = hairId;
        bot.weaponId = weaponId;
        bot.wingId = wingId;
        bot.titleId = titleId;
        bot.initial();
        return bot;
    }


    public void initial() {
        skills = Manager.gI().getSkillByClazz(clazz);
        maxHp = getMaxHP();
        hp = maxHp;
        maxMp = getMaxMP();
        mp = maxMp;
        isdie = false;
    }

    public void startLane(Team team, Lane lane, int spawnX, int spawnY) {
        this.team = team;
        this.lane = lane;
        this.typepk = team.getType().getFlag();
        this.waypoints = lane.getMinionPath(team.getType());
        this.waypointIndex = 1;
        this.x = (short) spawnX;
        this.y = (short) spawnY;

        this.lastTick = System.currentTimeMillis();
    }

    private int getPoint(int i) {
        int point = 0;
        switch (i) {
            case 1 -> point += data.point1 + getPlusPoint(23);
            case 2 -> point += data.point2 + getPlusPoint(24);
            case 3 -> point += data.point3 + getPlusPoint(25);
            case 4 -> point += data.point4 + getPlusPoint(26);
        }
        return point;
    }

    public int getPlusPoint(int i) {
        int param = 0;
        switch (i) {
            case 23 -> {
                param += getTotalItemParam(i);
                EffTemplate ef = getEffectDefault(23);
                if (ef != null) {
                    param += (data.point1 * (ef.param / 100)) / 100;
                }
                for (Pet temp : pets) {
                    if (temp.is_follow) {
                        for (PetOption op : temp.op) {
                            if (op.id == 23) {
                                param += op.value;
                                break;
                            }
                        }
                        break;
                    }
                }
            }
            case 24 -> {
                param += getTotalItemParam(i);
                for (Pet temp : pets) {
                    if (temp.is_follow) {
                        for (PetOption op : temp.op) {
                            if (op.id == 24) {
                                param += op.value;
                                break;
                            }
                        }
                        break;
                    }
                }
            }
            case 25 -> {
                param += getTotalItemParam(i);
                for (Pet temp : pets) {
                    if (temp.is_follow) {
                        for (PetOption op : temp.op) {
                            if (op.id == 25) {
                                param += op.value;
                                break;
                            }
                        }
                        break;
                    }
                }
            }
            case 26 -> {
                param += getTotalItemParam(i);
                for (Pet temp : pets) {
                    if (temp.is_follow) {
                        for (PetOption op : temp.op) {
                            if (op.id == 26) {
                                param += op.value;
                                break;
                            }
                        }
                        break;
                    }
                }
            }
        }
        return param;
    }

    @Override
    public int getBaseDamage() {
        return getStatInfo(40);
    }

    @Override
    public int getDameProp(int type) {
        if (type == 0) {
            long dame = getTotalItemParam(0);
            switch (data.getClazz()) {
                case 0, 1 -> dame += getPoint(1) * 4L;
                case 2, 3 -> dame += getPoint(4) * 4L;
            }
            dame += ((dame * (getPercentDameProp(0) / 100)) / 100);
            if (dame > 2_000_000_000) {
                dame = 2_000_000_000;
            }
            return (int) dame;
        }
        long dprop = 0;
        switch (data.getClazz()) {
            case 0: {
                if (type == 2) {
                    dprop += getPoint(1) * 4L;
                    dprop += getTotalItemParam(2);
                }
                break;
            }
            case 1: {
                if (type == 4) {
                    dprop += getPoint(1) * 4L;
                    dprop += getTotalItemParam(4);
                }
                break;
            }
            case 2: {
                if (type == 1) {
                    dprop += getPoint(4) * 4L;
                    dprop += getTotalItemParam(1);
                }
                break;
            }
            case 3: {
                if (type == 3) {
                    dprop += getPoint(4) * 4L;
                    dprop += getTotalItemParam(3);
                }
                break;
            }
        }
        dprop += ((dprop * (getPercentDameProp(type) / 100)) / 100);
        if (dprop > 2_000_000_000) {
            dprop = 2_000_000_000;
        }
        return (int) dprop;
    }

    public int getSkillPointPlus(int i) {
        int par = 0;
        if (i >= 1 && i <= 8 || i == 19 || i == 20 || i == 17) {
            par = getTotalItemParam(37);
        }
        if ((i >= 9 && i <= 16) || i == 18) {
            par = getTotalItemParam(38);
        }
        return Math.min(par, 5);
    }

    @Override
    public int getDefensePercent(int type) {
        int param = getTotalItemParam(type) + getTotalSkillParam(type);
        EffTemplate ef = getEffectDefault(4);
        if (ef != null) {
            param -= 1000;
        }
        if (param < 0) {
            param = 0;
        }
        return param;
    }

    @Override
    public int getTotalItemParam(int id) {
        int param = 0;
        for (PlayerWear temp : data.getItemwear()) {
            if (temp != null) {
                if (data.getLevel() < temp.getLevel()) {
                    continue;
                }
                for (Option op : temp.getOption()) {
                    if (op.id == id) {
                        param += op.getParam(temp.getTier());
                    }
                }
            }
        }
        return param;
    }

    @Override
    public int getMaxHP() {
        long hpm = (int) (2500 * Manager.ratio_hp);
        switch (data.getClazz()) {
            case 0 -> hpm += (550 + getPoint(3) * 320L);
            case 1 -> hpm += (getPoint(3) * 300L);
            case 2 -> hpm += (50 + getPoint(3) * 310L);
            case 3 -> hpm += (120 + getPoint(3) * 300L);
        }
        int percent = getTotalItemParam(27);
        if (data.getSkill()[9] > 0) {
            for (Option op : skills[9].mLvSkill[data.getSkill()[9] - 1].minfo) {
                if (op.id == 27) {
                    percent += op.getParam(0);
                    break;
                }
            }
        }
        hpm += ((hpm * (percent / 100)) / 100);
        if (mount != null) {
            switch (mount.getType()) {
                case 11, 12, 13, 20, 114, 121 -> {
                    hpm += (hpm / 10);
                }
            }
        }
        EffTemplate ef = getEffectDefault(2);
        if (ef != null) {
            hpm = (hpm * 8) / 10;
        }
        if (hpm > 2_000_000_000) {
            hpm = 2_000_000_000;
        }
        return (int) (hpm * Manager.ratio_hp);
    }

    @Override
    public int getMaxMP() {
        long mpm = 250;
        switch (data.getClazz()) {
            case 0, 1 -> mpm += getPoint(4) * 10L;
            case 2 -> mpm += 10 + getPoint(3) + getPoint(4) * 11L;
            case 3 -> mpm += 5 + getPoint(3) + getPoint(4) * 11L;
        }
        int percent = getTotalItemParam(28);
        if (data.getSkill()[10] > 0) {
            for (Option op : skills[10].mLvSkill[data.getSkill()[10] - 1].minfo) {
                if (op.id == 28) {
                    percent += op.getParam(0);
                    break;
                }
            }
        }
        mpm += ((mpm * (percent / 100)) / 100);
        EffTemplate ef = getEffectDefault(2);
        if (ef != null) {
            mpm = (mpm * 8) / 10;
        }
        if (mpm > 2_000_000_000) {
            mpm = 2_000_000_000;
        }
        return (int) mpm;
    }

    @Override
    public int getTotalSkillParam(int id) {
        int param = 0;

        byte[] skillPoint = data.getSkill();
        for (int i = 0; i < skillPoint.length; i++) {
            if (skillPoint[i] > 0) {
                Option[] temp = skills[i].mLvSkill[getSkillPoint(i) - 1].minfo;
                for (Option op : temp) {
                    if (op.id == id) {
                        param += op.getParam(0);
                    }
                }
            }
        }
        return param;
    }

    @Override
    public int getPierce() {
        int pie = getTotalItemParam(36) + getTotalSkillParam(36);
        pie += getPoint(4) * 2;
        EffTemplate ef = getEffectDefault(36);
        if (ef != null) {
            pie += ef.param;
        }
        return (int) (pie / 2.1);
    }

    @Override
    public int getReflectDamage() {
        // Jika skill refleksi aktif → dijamin 100%
        EffTemplate ef = getEffectDefault(35);
        if (ef != null) {
            return 10_000;
        }
        int param = 2 * getPoint(3);
        param += getTotalItemParam(35);
        param += getTotalSkillParam(35); // FIX: sertakan bonus refleksi dari skill
        return (int) (param / 2.1);
    }

    @Override
    public int getMiss() {
        int param = 2 * getPoint(2);
        param += getTotalItemParam(34);
        EffTemplate ef = getEffectDefault(34);
        if (ef != null) {
            param += ef.param;
        }
        return (int) (param / 1.8);
    }

    @Override
    public int getCrit() {
        int crit = getTotalItemParam(33) + getTotalSkillParam(33);
        crit += getPoint(1) * 2;
        EffTemplate ef = getEffectDefault(33);
        if (ef != null) {
            crit += ef.param;
        }
        return (int) (crit / 2.1);
    }

    public int getSkillPoint(int i) {
        if (data.getSkill()[i] > 0) {
            int val = data.getSkill()[i] + getSkillPointPlus(i);
            return Math.min(val, 15);
        }
        return 0;
    }

    @Override
    public boolean isPlayer() {
        return true;
    }

    public void takeDamage(GameMap gameMap, MainObject hitter, int idxSkill, LvSkill temp, int type) throws IOException {

        boolean penetration = hitter.getPierce() > Util.random(10_000);
        float bonusDamage = 0;
        float damageReduction = 0;
        float ptCrit = 0;
        int lifesteal = 0;
        long totalDamage = hitter.getBaseDamage();

        //<editor-fold desc="BASE DAMAGE CALCULATION">
        if (type == 0) {
            int tempDameProp = hitter.getDameProp(0);
            int dameProp = tempDameProp - (int) (penetration ? 0 : tempDameProp * 0.0001 * getDefensePercent(16));
            totalDamage += Math.max(dameProp, 0);
        } else if (type == 1) {
            switch (hitter.clazz) {
                case 0: {
                    int tempDameProp = hitter.getDameProp(2);
                    int dameProp = tempDameProp
                            - (int) (penetration ? 0 : tempDameProp * 0.0001 * getDefensePercent(18));
                    totalDamage += Math.max(dameProp, 0);
                    break;
                }
                case 1: {
                    int tempDameProp = hitter.getDameProp(4);
                    int dameProp = tempDameProp
                            - (int) (penetration ? 0 : tempDameProp * 0.0001 * getDefensePercent(20));
                    totalDamage += Math.max(dameProp, 0);
                    break;
                }
                case 2: {
                    int tempDameProp = hitter.getDameProp(1);
                    int dameProp = tempDameProp
                            - (int) (penetration ? 0 : tempDameProp * 0.0001 * getDefensePercent(17));
                    totalDamage += Math.max(dameProp, 0);
                    break;
                }
                case 3: {
                    int tempDameProp = hitter.getDameProp(3);
                    int dameProp = tempDameProp
                            - (int) (penetration ? 0 : tempDameProp * 0.0001 * getDefensePercent(19));
                    totalDamage += Math.max(dameProp, 0);
                    break;
                }
            }
        } else {
            totalDamage += hitter.getDameProp(0);
        }
        //</editor-fold>

        //<editor-fold desc="SKILL ATTRIBUTE CALCULATION">
        if (hitter.isPlayer()) {
            if (idxSkill == 19 && hitter.clazz == 1) {
                for (Option op : temp.minfo) {
                    if (op.id == 4) {
                        totalDamage += op.getParam(0);
                    }
                    if (op.id == 11) {
                        totalDamage += totalDamage * (op.getParam(0) / 100) / 100;
                    }
                }
            } else {
                for (int i = temp.minfo.length - 1; i >= 0; i--) {
                    Option op = temp.minfo[i];
                    if (type == 0) {
                        if (op.id == 0) {
                            totalDamage += op.getParam(0);
                        }
                        if (op.id == 7) {
                            totalDamage += totalDamage * (op.getParam(0) / 100) / 100;
                        }
                    } else {
                        if (op.id == 1 || op.id == 2 || op.id == 3 || op.id == 4) {
                            totalDamage += op.getParam(0);
                        }
                        if (op.id == 9 || op.id == 10 || op.id == 11 || op.id == 8) {
                            totalDamage += totalDamage * (op.getParam(0) / 100) / 100;
                        }
                    }
                }
            }
        }
        //</editor-fold>

        //<editor-fold desc="MOUNT CALCULATION">
        Mount hitterMount = null;


        if (hitter instanceof Player p) {
            hitterMount = p.mount;
        } else if (hitter instanceof PlayerBot bot) {
            hitterMount = bot.mount;
        }

        if (hitterMount != null) {
            if (hitterMount.getType() == 3) {
                bonusDamage += 0.2F;
            } else if (hitterMount.getType() == 5) {
                bonusDamage += 0.4F;
            } else if (hitterMount.getType() == 11 || hitterMount.getType() == 12) {
                bonusDamage += 0.1F;
            } else if ((hitterMount.getType() == 20 && hitterMount.getPart() == 114)
                    || (hitterMount.getType() == 22 && hitterMount.getPart() == 117)) {
                bonusDamage += 0.15F;
            } else if ((hitterMount.getType() == 20 && hitterMount.getPart() == 116)) {
                bonusDamage += 0.35F;
            }
        }
        //</editor-fold>

        //<editor-fold desc="DAMAGE REDUCTION CALCULATION">
        List<Float> giamdame = new ArrayList<>();
        EffTemplate ef = hitter.getEffectDefault(3);
        if (ef != null) {
            giamdame.add((float) 0.2);
        }
        if (hitter instanceof Player p && p.getlevelpercent() < 0) {
            giamdame.add((float) 0.5);
        }

        //</editor-fold>

        //<editor-fold desc="WING CALCULATION">
        if (hitter.isPlayer() && hitter instanceof Player p) {
            EffTemplate temp2 = hitter.getEffectDefault(StrucEff.PowerWing);
            if (temp2 == null) {
                Item3 it = p.item.wear[10];
                if (it != null) {
                    int percent = 0;
                    int time = 0;
                    for (Option op : it.op) {
                        if (op.id == 41) {
                            percent = op.getParam(it.tier);
                        } else if (op.id == 42) {
                            time = op.getParam(it.tier);
                        }
                    }
                    if (percent > Util.random(10_000)) {

                        hitter.addEffectDefault(StrucEff.PowerWing, 1000, time);

                        try {
                            Message mw = new Message(40);
                            mw.writer().writeByte(0);
                            mw.writer().writeByte(1);
                            mw.writer().writeShort(hitter.objectId);
                            mw.writer().writeByte(21);
                            mw.writer().writeInt(time);
                            mw.writer().writeShort(hitter.objectId);
                            mw.writer().writeByte(0);
                            mw.writer().writeByte(30);
                            byte[] id__ = new byte[]{7, 8, 9, 10, 11, 15, 0, 1, 2, 3, 4, 14};
                            int[] par__ = new int[]{2000, 2000, 2000, 2000, 2000, 2000,
                                    2 * (hitter.getStatInfo(0) / 10), 2 * (hitter.getStatInfo(1) / 10),
                                    2 * (hitter.getStatInfo(2) / 10), 2 * (hitter.getStatInfo(3) / 10),
                                    2 * (hitter.getStatInfo(4) / 10), 2 * (hitter.getStatInfo(14) / 10)};
                            mw.writer().writeByte(id__.length);

                            for (int i = 0; i < id__.length; i++) {
                                mw.writer().writeByte(id__[i]);
                                mw.writer().writeInt(par__[i]);
                            }

                            MapService.sendMsgPlayerInside(p.map, p, mw, true);
                            mw.cleanup();
                        } catch (Exception ignore) {
                        }
                    }
                }
            } else {
                bonusDamage += 0.2F;
            }
        }
        //</editor-fold>


        //<editor-fold desc="FINAL DAMAGE CALCULATION">
        int def = getDefBase();

        if (totalDamage > 2_000_000_000) {
            totalDamage = 2_000_000_000;
        }
        totalDamage -= (long) (totalDamage * 0.35);
        totalDamage -= (penetration ? 0 : def);
        if (!giamdame.isEmpty()) {
            for (float f : giamdame) {
                totalDamage -= (long) (totalDamage * f);
            }
        }
        //</editor-fold>

        List<Eff_TextFire> textDamage = new ArrayList<>();

        if (lifesteal > 0) {
            textDamage.add(new Eff_TextFire(0, (int) totalDamage));
            textDamage.add(new Eff_TextFire(2, lifesteal));
            hp += lifesteal;
            if (hp > getMaxHP()) {
                hp = getMaxHP();
            }
        }

        if (penetration) {
            textDamage.add(new Eff_TextFire(1, (int) totalDamage));
        } else if (hitter.getCrit() > Util.random(10_000)) {
            // dame *= 2;
            totalDamage += (long) (totalDamage * (ptCrit + 1));
            if (totalDamage > Integer.MAX_VALUE) {
                totalDamage = Integer.MAX_VALUE;
            }
            textDamage.add(new Eff_TextFire(4, (int) totalDamage));
        }

        hp -= (int) totalDamage;

        //<editor-fold desc="REFLECT DAMAGE CALCULATION">
        if (getReflectDamage() > Util.random(10_000)) {
            int reflectDamage = (int) (totalDamage * 0.5);
            reflectDamage -= hitter.getDefBase();

            if (type == 1) {
                if (hitter.clazz == 0) {
                    reflectDamage -= (int) (reflectDamage * 0.0001 * hitter.getDefensePercent(18));
                } else if (hitter.clazz == 1) {
                    reflectDamage -= (int) (reflectDamage * 0.0001 * hitter.getDefensePercent(20));
                } else if (hitter.clazz == 2) {
                    reflectDamage -= (int) (reflectDamage * 0.0001 * hitter.getDefensePercent(17));
                } else if (hitter.clazz == 3) {
                    reflectDamage -= (int) (reflectDamage * 0.0001 * hitter.getDefensePercent(19));
                }
            } else {
                reflectDamage -= (int) (reflectDamage * 0.0001 * hitter.getDefensePercent(16));
            }
            if (reflectDamage <= 0) {
                reflectDamage = 1;
            }

            textDamage.add(new Eff_TextFire(5, reflectDamage));
            hitter.hp -= reflectDamage;
            if (hitter.hp <= 0) {
                hitter.hp = 5;
            }
        }
        //</editor-fold>

        if (hp <= 0) {
            setDie(map, hitter);
            sendDie(hitter);

            if (onDie != null) {
                onDie.accept(hitter);
            }
        }

        if (hitter instanceof Player p) {
            firePlayer(gameMap, p, idxSkill, (int) totalDamage, textDamage);
        } else {
            MapService.mob_fire(gameMap, hitter, this, (int) totalDamage, Collections.emptyList());
        }
    }

    private void sendDie(MainObject hitter) {
        map.broadcast(player -> {
            try {
                Message m = new Message(41);
                m.writer().writeShort(objectId);
                m.writer().writeShort(hitter.objectId);
                m.writer().writeShort(hitter.typepk);
                m.writer().writeByte(hitter.getTypeObject());
                player.conn.addmsg(m);
                m.cleanup();
            } catch (Exception ignore) {
            }
        });

    }

    private void firePlayer(GameMap gameMap, MainObject p, int indexskill, int totalDamage,
                            List<Eff_TextFire> ListFire) throws IOException {

        Message m = new Message(6);
        m.writer().writeShort(p.objectId);
        m.writer().writeByte(indexskill);
        m.writer().writeByte(1);
        m.writer().writeShort(objectId);
        m.writer().writeInt(totalDamage); // dame
        m.writer().writeInt(hp); // hp after
        m.writer().writeByte(ListFire.size());
        for (Eff_TextFire ef : ListFire) {
            if (ef == null) {
                continue;
            }
            m.writer().writeByte(ef.type); // 1: xuyen giap, 2:hut hp, 3: hut mp, 4: chi mang, 5: phan don
            m.writer().writeInt(ef.dame); // par
        }
        m.writer().writeInt(p.hp);
        m.writer().writeInt(p.mp);
        m.writer().writeByte(11);
        m.writer().writeInt(0);
        MapService.sendMsgPlayerInside(gameMap, p, m, true);
        m.cleanup();
    }

    public void sendBotInfo(Player notify) {

        try {
            List<PlayerPart> parts = data.getItemwear()
                    .stream()
                    .filter(wear -> wear.getIndex() == 0 || wear.getIndex() == 1 || wear.getIndex() == 6 || wear.getIndex() == 7 || wear.getIndex() == 10)
                    .map(wear -> new PlayerPart(wear.getType(), wear.getPart()))
                    .toList();

            Message m = new Message(5);
            m.writer().writeShort(objectId);
            m.writer().writeUTF(name != null ? name : data.getName());
            m.writer().writeShort(x);
            m.writer().writeShort(y);
            m.writer().writeByte(data.getClazz());
            m.writer().writeByte(-1); // IS BOT ?
            m.writer().writeByte(data.getBody()[0]);
            m.writer().writeByte(data.getBody()[1]);
            m.writer().writeByte(data.getBody()[2]);
            m.writer().writeShort(data.getLevel());
            m.writer().writeInt(hp);
            m.writer().writeInt(maxHp);
            m.writer().writeByte(typepk);
            m.writer().writeShort(0); // Point PK

            m.writer().writeByte(parts.size());
            for (PlayerPart wear : parts) {
                m.writer().writeByte(wear.getType());
                m.writer().writeByte(wear.getPart());

                m.writer().writeByte(3);

                m.writer().writeShort(-1);
                m.writer().writeShort(-1);
                m.writer().writeShort(-1);

                m.writer().writeShort(-1); // EFFECT
            }

            if (guild == null) {
                m.writer().writeShort(-1);
            } else {
                m.writer().writeShort(guild.icon);
                m.writer().writeInt(Guild.get_id_clan(guild));
                m.writer().writeUTF(guild.shortName);
                m.writer().writeByte(guild.get_mem_type(data.getName()));
            }

            // PET


            Pet pet = null;
            for (Pet tmp : pets) {
                if (tmp.is_follow) {
                    pet = tmp;
                    break;
                }
            }

            if (pet == null) {
                m.writer().writeByte(-1);
            } else {
                m.writer().writeByte(pet.type);
                m.writer().writeByte(pet.spriteImage);
                m.writer().writeByte(pet.nframe);
            }


            m.writer().writeByte(fashion.length);
            for (int value : fashion) {

                if (notify.conn.version < 280) {
                    m.writer().writeByte(value);
                } else {
                    m.writer().writeShort(value);
                }
            }

            m.writer().writeShort(-1);          //TransformationImageId
            m.writer().writeByte(mount == null ? -1 : mount.getType());            // Type Mount
            m.writer().writeBoolean(false);     // isFootSnow
            m.writer().writeByte(1);            // TypeFocus
            m.writer().writeByte(0);            // TypeFire

            m.writer().writeShort(maskId);            // MaskID
            m.writer().writeByte(1);              // isMaskInFront()
            m.writer().writeShort(cloakId);            // getCloakId()
            m.writer().writeShort(weaponId);            // getWeaponId()
            m.writer().writeShort(mount == null ? -1 : mount.getPart());            // getMountId()
            m.writer().writeShort(hairId);            // getHairId()
            m.writer().writeShort(wingId);            // getWingId()
            m.writer().writeShort(-1);            // getIdName()
            m.writer().writeShort(-1);            // p.getBodyId()
            m.writer().writeShort(-1);            // getLegId()
            m.writer().writeShort(-1);            //
            notify.conn.addmsg(m);
            m.cleanup();
        } catch (Exception ignore) {

        }

    }

    public void move(Player player) {
        try {
            Message m22 = new Message(4);
            m22.writer().writeByte(0);
            m22.writer().writeShort(0);

            m22.writer().writeShort(objectId);
            m22.writer().writeShort(x);
            m22.writer().writeShort(y);
            m22.writer().writeByte(-1);
            player.conn.addmsg(m22);
            m22.cleanup();
        } catch (Exception ignore) {

        }

    }

    public void attackTarget(MainObject focus, int idxSkill, LvSkill temp, int type) throws IOException {


        if (focus == null || isdie || isStunes(true)) {
            return;
        }


        if (Math.abs(x - focus.x) > 300 || Math.abs(y - focus.y) > 300) {
            return;
        }


        EffTemplate ef;
        long dame = getBaseDamage();
        float DamePlus = 0;
        boolean xuyengiap = getPierce() > Util.random(10_000);

        // <editor-fold defaultstate="collapsed" desc="Get Dame default...">
        if (type == 0) {
            int tempDameProp = getDameProp(0);
            int dameProp = tempDameProp - (int) (xuyengiap ? 0 : tempDameProp * 0.0001 * focus.getDefensePercent(16));
            dame += Math.max(dameProp, 0);
        } else if (type == 1) {
            switch (clazz) {
                case 0: {
                    int tempDameProp = getDameProp(2);
                    int dameProp = tempDameProp
                            - (int) (xuyengiap ? 0 : tempDameProp * 0.0001 * focus.getDefensePercent(18));
                    dame += Math.max(dameProp, 0);
                    break;
                }
                case 1: {
                    int tempDameProp = getDameProp(4);
                    int dameProp = tempDameProp
                            - (int) (xuyengiap ? 0 : tempDameProp * 0.0001 * focus.getDefensePercent(20));
                    dame += Math.max(dameProp, 0);
                    break;
                }
                case 2: {
                    int tempDameProp = getDameProp(1);
                    int dameProp = tempDameProp
                            - (int) (xuyengiap ? 0 : tempDameProp * 0.0001 * focus.getDefensePercent(17));
                    dame += Math.max(dameProp, 0);
                    break;
                }
                case 3: {
                    int tempDameProp = getDameProp(3);
                    int dameProp = tempDameProp
                            - (int) (xuyengiap ? 0 : tempDameProp * 0.0001 * focus.getDefensePercent(19));
                    dame += Math.max(dameProp, 0);
                    break;
                }
            }
        } else {
            dame += getDameProp(0);
        }
        // </editor-fold>

        // <editor-fold defaultstate="collapsed" desc="Skill...">

        if (idxSkill == 19 && clazz == 1) {
            for (Option op : temp.minfo) {
                if (op.id == 4) {
                    dame += op.getParam(0);
                }
                if (op.id == 11) {
                    dame += dame * (op.getParam(0) / 100) / 100;
                }
            }

            if (temp.per_Sub_Eff > 0 && Util.random(100) < temp.per_Sub_Eff) {
                long dotDuration = (long) temp.time_Sub_Eff * 1000L;
                if (dotDuration <= 0) dotDuration = 5000L; // default 5 detik
                int dotDamagePerTick = (int) Math.max(1, dame / 5); // 20% dame per tick
                focus.addEffectDefault(StrucEff.BongDoc, dotDamagePerTick, System.currentTimeMillis() + dotDuration);
            }
        } else {
            for (int i = temp.minfo.length - 1; i >= 0; i--) {
                Option op = temp.minfo[i];
                if (type == 0) {
                    if (op.id == 0) {
                        dame += op.getParam(0);
                    }
                    if (op.id == 7) {
                        dame += dame * (op.getParam(0) / 100) / 100;
                    }
                } else {
                    if (op.id == 1 || op.id == 2 || op.id == 3 || op.id == 4) {
                        dame += op.getParam(0);
                    }
                    if (op.id == 9 || op.id == 10 || op.id == 11 || op.id == 8) {
                        dame += dame * (op.getParam(0) / 100) / 100;
                    }
                }
            }
        }


        // </editor-fold>
        // <editor-fold defaultstate="collapsed" desc="kuda...">
        if (mount != null) {
            if (mount.getType() == 3) {
                DamePlus += 0.2F;
            } else if (mount.getType() == 5) {
                DamePlus += 0.4F;
            } else if (mount.getType() == 11 || mount.getType() == 12) {
                DamePlus += 0.1F;
            } else if ((mount.getType() == 20 && mount.getPart() == 114)
                    || (mount.getType() == 22 && mount.getPart() == 117)) {
                DamePlus += 0.15F;
            } else if ((mount.getType() == 20 && mount.getPart() == 116)) {
                DamePlus += 0.35F;
            }
        }
        // </editor-fold>
        List<Float> giamdame = new ArrayList<>();
        ef = getEffectDefault(3);
        if (ef != null) {
            giamdame.add((float) 0.2);

        }


        // <editor-fold defaultstate="collapsed" desc="Kekuatan sayap...">

        EffTemplate temp2 = getEffectDefault(StrucEff.PowerWing);
        if (temp2 == null) {
            PlayerWear it = data.getItemIndex(10);
            if (it != null) {
                int percent = 0;
                int time = 0;
                for (Option op : it.getOption()) {
                    if (op.id == 41) {
                        percent = op.getParam(it.getTier());
                    } else if (op.id == 42) {
                        time = op.getParam(it.getTier());
                    }
                }
                if (percent > Util.random(10_000)) {
                    //
                    addEffectDefault(StrucEff.PowerWing, 1000, time);
                    //
                    Message mw = new Message(40);
                    mw.writer().writeByte(0);
                    mw.writer().writeByte(1);
                    mw.writer().writeShort(objectId);
                    mw.writer().writeByte(21);
                    mw.writer().writeInt(time);
                    mw.writer().writeShort(objectId);
                    mw.writer().writeByte(0);
                    mw.writer().writeByte(30);
                    byte[] id__ = new byte[]{7, 8, 9, 10, 11, 15, 0, 1, 2, 3, 4, 14};
                    int[] par__ = new int[]{2000, 2000, 2000, 2000, 2000, 2000,
                            2 * (getStatInfo(0) / 10), 2 * (getStatInfo(1) / 10),
                            2 * (getStatInfo(2) / 10), 2 * (getStatInfo(3) / 10),
                            2 * (getStatInfo(4) / 10), 2 * (getStatInfo(14) / 10)};
                    mw.writer().writeByte(id__.length);
                    //
                    for (int i = 0; i < id__.length; i++) {
                        mw.writer().writeByte(id__[i]);
                        mw.writer().writeInt(par__[i]);
                    }
                    //
                    MapService.sendMsgPlayerInside(map, this, mw, true);
                    mw.cleanup();
                }
            }
        } else {
            DamePlus += 0.2;
        }


        // </editor-fold>
        ef = getEffectDefault(53);
        int hpmax = getMaxHP();
        int HoiHP = 0;
        if (ef != null && hp < hpmax) {
            HoiHP += hpmax / 100;
        }


        giamdame.add((float) (focus.getTotalItemParam(80) * 0.0001));


        dame += (long) (dame * DamePlus);

        int def = focus.getDefBase();

        if (dame > 2_000_000_000) {
            dame = 2_000_000_000;
        }
        dame -= (long) (dame * 0.5);


        List<Eff_TextFire> ListEf = new ArrayList<>();
        ListEf.add(new Eff_TextFire(0, (int) dame));

        if (xuyengiap) {
            ListEf.add(new Eff_TextFire(1, (int) dame));
        } else if (getCrit() > Util.random(10_000)) {
            // dame *= 2;
            dame += dame * 1;
            if (dame > 2_000_000_000) {
                dame = 2_000_000_000;
            }
            ListEf.add(new Eff_TextFire(4, (int) dame));
        }

        focus.hp -= (int) dame;


        if (focus.hp <= 0) {

            boolean inGracePeriod = focus.isPlayer() && focus.getEffectDefault(-130) != null;
            if (focus.isPlayer()) {
                focus.hp = 5;
                focus.isdie = false;
                focus.addEffectDefault(-130, 1, System.currentTimeMillis() + 1500);
            } else if (inGracePeriod) {
                focus.hp = 1;
                focus.isdie = false;
            } else {

                focus.setDie(map, this);

                if (focus.isPlayer()) {
                    MapService.Player_Die(map, focus, this, true);

                    if (Manager.gI().useLua && NativeLua.isLoaded()) {
                        Player localPlayer = (Player) focus;
                        Boolean isHandleByLua = JavaToLua.call("core.LuaBridge.onPlayerDie", new Object[]{localPlayer});
                        if (isHandleByLua != null && isHandleByLua) {
                            return;
                        }
                    }

                    if (GameMap.isMobaMap(map.mapId)) {
                        var player = (Player) focus;
                        Match match = MobaManager.getInstance().getMatch(player);
                        if (match != null) {
                            match.onPlayerDie(player, this);
                        }
                    }
                } else {
                    MapService.MainObj_Die(map, null, focus, true);
                }

            }

        }
        long finalDamage = dame;
        team.getMatch().forEachPlayer(player -> {
            try {

                Message m = new Message(9);
                m.writer().writeShort(objectId);
                m.writer().writeByte(idxSkill);
                m.writer().writeByte(1);
                m.writer().writeShort(focus.objectId);
                m.writer().writeInt((int) finalDamage); // dame
                m.writer().writeInt(focus.hp); // hp mob after

                m.writer().writeByte(ListEf.size());
                for (Eff_TextFire et : ListEf) {

                    m.writer().writeByte(et.type);
                    m.writer().writeInt(et.dame);

                }

                m.writer().writeInt(hp);
                m.writer().writeInt(mp);
                m.writer().writeByte(11);
                m.writer().writeInt(0);

                player.conn.addmsg(m);
            } catch (IOException ignore) {
            }
        });


    }

    public void updateAI() {
        if (isdie || team == null || waypoints == null) return;

        long now = System.currentTimeMillis();
        long elapsed = Math.min(now - lastTick, TimeUnit.SECONDS.toMillis(1));
        int step = (int) (SPEED * elapsed / TimeUnit.SECONDS.toMillis(1));

        // not enough time passed to move 1 pixel: wait
        if (step < 1) return;
        lastTick = now;

        Match match = team.getMatch();

        // Attack the turret if it is in range
        Building target = match.getNextBuilding(team, lane);
        if (target != null) {

            if (Math.abs(target.x - x) <= ATTACK_RANGE && Math.abs(target.y - y) <= ATTACK_RANGE) {

                if (now - lastAttack >= ATTACK_DELAY) {
                    lastAttack = now;


                    try {
                        LvSkill lv = skills[0].mLvSkill[Math.min(1, skills[0].mLvSkill.length - 1)];
                        attackTarget(target, 0, lv, 2);

                    } catch (Exception ignore) {
                    }
                }
                return;
            }
        }


        // Otherwise walk to the next waypoint
        int[] wp = waypoints[waypointIndex];
        long dx = wp[0] - x;
        long dy = wp[1] - y;
        long dist = (long) Math.sqrt(dx * dx + dy * dy);

        if (dist <= step) {
            x = (short) wp[0];
            y = (short) wp[1];
            if (waypointIndex < waypoints.length - 1) waypointIndex++;
        } else {
            x += (short) (dx * step / dist);
            y += (short) (dy * step / dist);
        }

        if (now - lastSync >= SYNC_INTERVAL) {
            lastSync = now;
            match.forEachPlayer(this::move);
        }
    }

}