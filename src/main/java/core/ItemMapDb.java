package core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Data dasar item map tetap dari file data/msg/item_map. Tabel map_item_block (satu-satunya tabel)
 * menambahkan blok tile solid di atasnya:
 *   baris = tinggi blok (tile) dari kaki item ke atas, lebar otomatis selebar gambar (dari dx item).
 *   lebar = (opsional, 0 = otomatis) lebar blok di tengah item, mis. 2 untuk batang pohon.
 *   geser = (opsional) geser blok ke bawah (+) / atas (-) dalam tile.
 * Blok dari tabel DIGABUNG dengan blok asli di file (tidak menggantikan).
 */
public final class ItemMapDb {

    private ItemMapDb() {}

    private static final class Rec {
        int id, layer, dx, dy;
        List<int[]> cells = new ArrayList<>();
        Set<Long> seen = new HashSet<>();

        void add(int x, int y) {
            if (x < -128 || x > 127 || y < -128 || y > 127) {
                throw new IllegalStateException("item " + id + ": tile di luar jangkauan (-128..127)");
            }
            if (seen.add(((long) x << 32) ^ (y & 0xffffffffL))) cells.add(new int[]{x, y});
        }
    }

    /** base = isi file data/msg/item_map (dengan atau tanpa awalan 2 byte panjang). */
    public static byte[] build(byte[] base) throws SQLException, IOException {
        try (Connection con = SQL.gI().getConnection()) {
            return build(base, con);
        }
    }

    public static byte[] build(byte[] base, Connection con) throws SQLException, IOException {
        boolean prefixed = base.length > 4 && (((base[0] & 0xff) << 8) | (base[1] & 0xff)) == base.length - 2;
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(base));
        if (prefixed) in.readUnsignedShort();
        int count = in.readUnsignedShort();

        List<Rec> recs = new ArrayList<>(count);
        Map<Integer, Rec> first = new HashMap<>(); // client memakai kecocokan id pertama
        for (int i = 0; i < count; i++) {
            Rec r = new Rec();
            r.id = in.readUnsignedShort();
            r.layer = in.readByte();
            r.dx = in.readShort();
            r.dy = in.readShort();
            int n = in.readUnsignedByte();
            for (int k = 0; k < n; k++) r.add(in.readByte(), in.readByte());
            recs.add(r);
            first.putIfAbsent(r.id, r);
        }

        try (PreparedStatement ps = con.prepareStatement(
                "SELECT item_id, baris, lebar, geser FROM map_item_block ORDER BY item_id");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Rec r = first.get(rs.getInt(1));
                if (r == null) continue; // id tidak ada di file item_map
                int baris = rs.getInt(2), lebar = rs.getInt(3), geser = rs.getInt(4);
                int left, right;
                if (lebar > 0) {
                    left = -(lebar / 2);
                    right = left + lebar - 1;
                } else {
                    left = Math.floorDiv(r.dx, 24);
                    right = Math.floorDiv(-r.dx, 24);
                }
                for (int y = -baris + geser; y <= -1 + geser; y++) {
                    for (int x = left; x <= right; x++) r.add(x, y);
                }
            }
        }

        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(body);
        out.writeShort(recs.size());
        for (Rec r : recs) {
            if (r.cells.size() > 127) {
                throw new IllegalStateException("item " + r.id + " punya " + r.cells.size() + " tile solid (maks 127)");
            }
            out.writeShort(r.id);
            out.writeByte(r.layer);
            out.writeShort(r.dx);
            out.writeShort(r.dy);
            out.writeByte(r.cells.size());
            for (int[] c : r.cells) {
                out.writeByte(c[0]);
                out.writeByte(c[1]);
            }
        }
        out.flush();
        byte[] b = body.toByteArray();
        if (!prefixed) return b;
        ByteArrayOutputStream full = new ByteArrayOutputStream();
        DataOutputStream fo = new DataOutputStream(full);
        fo.writeShort(b.length);
        fo.write(b);
        fo.flush();
        return full.toByteArray();
    }
}
