-- ============================================================================
-- Data event Natal (Gerbang Natal / Grinch Ambush / Elf)
-- Padanan event Halloween "Malam Suro". Jalankan sekali di database server.
-- ============================================================================

-- 1) Mob template. CEK DULU apakah id 241-246 sudah dipakai monster lain:
--    SELECT * FROM `monster_template` WHERE `id` BETWEEN 241 AND 246;
--    Kalau bentrok, ganti id di sini DAN di GerbangNatal.DEFAULT_WAVES /
--    GrinchAmbush.AMBUSH_MOB_TEMPLATE_ID.
--    (hp/dame di sini placeholder; di-override oleh wave config.
--     typeMove = 10 wajib.) Tambahkan kolom NOT NULL lain sesuai skema kamu.
INSERT INTO `monster_template` (`id`, `name`, `level`, `hp`, `dame`, `typeMove`)
VALUES
    (241, 'Kurcaci Nakal',       150,  3000000,  30000, 10),
    (242, 'Boneka Salju Marah',  165,  5000000,  50000, 10),
    (243, 'Rusa Kesurupan',      180,  8000000,  80000, 10),
    (244, 'Raja Kurcaci',        195, 12000000, 120000, 10),
    (245, 'Grinch',              210, 20000000, 200000, 10),
    (246, 'Grinch Pencuri',      200,   400000,  25000, 10)
ON DUPLICATE KEY UPDATE
    `name` = VALUES(`name`), `level` = VALUES(`level`), `hp` = VALUES(`hp`),
    `dame` = VALUES(`dame`), `typeMove` = VALUES(`typeMove`);

-- 2) Tukar bahan di NPC Elf (-137): salin persis dari baris ritual Halloween
--    (biaya & hadiah sama), lalu ubah sesuai kebutuhan Natal.
--    Kode Dukun memakai npc_id -132 untuk aksi tukar.
INSERT INTO `item_exchange`
    (`name`, `npc_id`, `required_items`, `reward_item3`, `reward_item4`,
     `reward_item7`, `reward_exp`, `reward_gold`, `reward_gem`)
SELECT 'natal_elf', -137, `required_items`, `reward_item3`, `reward_item4`,
       `reward_item7`, `reward_exp`, `reward_gold`, `reward_gem`
FROM `item_exchange`
WHERE `name` = 'halloween_dukun' AND `npc_id` = -132
LIMIT 1;
-- Setelah itu ubah bahan/hadiah, contoh:
-- UPDATE `item_exchange` SET `required_items` = '[[478,100,7]]'
--   WHERE `name` = 'natal_elf' AND `npc_id` = -137;
-- Lalu reload exchange (restart server / ChristmasEvent.onStart memanggil loadDatabase()).

-- 3) (Opsional) Override wave dari DB, event_key = 'GERBANG_NATAL'.
--    Tanpa baris ini dipakai 5 wave default di kode.
