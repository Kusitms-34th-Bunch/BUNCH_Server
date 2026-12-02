-- Run only against the dedicated, empty database created by loadtest/compose.yaml.
\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE
    application_table TEXT;
    populated BOOLEAN;
BEGIN
    IF current_database() <> 'bunch_loadtest' OR current_user <> 'bunch_loadtest' THEN
        RAISE EXCEPTION 'Load-test seed requires dedicated database and role';
    END IF;
    FOR application_table IN
        SELECT tablename FROM pg_tables
        WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
    LOOP
        EXECUTE format('SELECT EXISTS (SELECT 1 FROM public.%I)', application_table) INTO populated;
        IF populated THEN
            RAISE EXCEPTION 'Load-test seed requires all application tables to be empty; no rows were changed';
        END IF;
    END LOOP;
END $$;

INSERT INTO members (id, role, signup_status, account_status, nickname, completed_at)
SELECT n, 'ROLE_USER', 'COMPLETED', 'ACTIVE', '부하계정' || n, CURRENT_TIMESTAMP - INTERVAL '7 days'
FROM generate_series(1, 20) n;

INSERT INTO member_consents (member_id, type, version, agreed_at, agreed)
SELECT n, kind, 'loadtest-v1', CURRENT_TIMESTAMP - INTERVAL '7 days', TRUE
FROM generate_series(1, 20) n CROSS JOIN (VALUES ('SERVICE'), ('PRIVACY'), ('AGE_OVER_14')) types(kind);

INSERT INTO bunches (id, name, introduction, visibility, character_type, created_by,
                     creation_request_key, creation_fingerprint, created_at)
SELECT n, '부하번치' || n, '로컬 부하 테스트 전용 데이터', 'PUBLIC', 'TYPE_' || n,
       (n - 1) * 5 + 1, md5('bunch-' || n)::uuid, repeat('a', 64), CURRENT_TIMESTAMP - INTERVAL '7 days'
FROM generate_series(1, 4) n;

INSERT INTO bunch_memberships (bunch_id, member_id, role, status, joined_at, role_granted_at, last_used_at)
SELECT (n - 1) / 5 + 1, n, CASE WHEN (n - 1) % 5 = 0 THEN 'OWNER' ELSE 'MEMBER' END,
       'ACTIVE', CURRENT_TIMESTAMP - INTERVAL '7 days', CURRENT_TIMESTAMP - INTERVAL '7 days', CURRENT_TIMESTAMP
FROM generate_series(1, 20) n;

INSERT INTO image_assets (id, object_key, created_at)
SELECT n, 'photos/loadtest-' || n || '/original.jpg', CURRENT_TIMESTAMP - INTERVAL '3 days'
FROM generate_series(1, 1000) n;

INSERT INTO photos (id, bunch_id, image_asset_id, file_hash, processing_status,
                    captured_date, captured_time, date_source, created_at, width, height)
SELECT n, (n - 1) / 250 + 1, n, lpad(to_hex(n), 64, '0'), 'READY',
       CURRENT_DATE - (n % 7)::int, TIME '12:00:00' + (n % 3600) * INTERVAL '1 second',
       'USER', CURRENT_TIMESTAMP - INTERVAL '3 days' + n * INTERVAL '1 second', 1200, 900
FROM generate_series(1, 1000) n;

INSERT INTO photo_uploaders (photo_id, member_id, upload_batch_id, uploaded_at)
SELECT n, ((n - 1) / 250) * 5 + (n - 1) % 5 + 1, md5('batch-' || n)::uuid,
       CURRENT_TIMESTAMP - INTERVAL '3 days' + n * INTERVAL '1 second'
FROM generate_series(1, 1000) n;

INSERT INTO bundles (id, bunch_id, created_by, status, title, visibility, bundle_date,
                     created_at, updated_at, published_at, published_by)
SELECT n, (n - 1) / 20 + 1, ((n - 1) / 20) * 5 + 1, 'PUBLISHED', '로컬 추억 ' || n,
       'PUBLIC', CURRENT_DATE - 1, CURRENT_TIMESTAMP - INTERVAL '2 days',
       CURRENT_TIMESTAMP - INTERVAL '1 day' + n * INTERVAL '1 minute',
       CURRENT_TIMESTAMP - INTERVAL '1 day' + n * INTERVAL '1 minute', ((n - 1) / 20) * 5 + 1
FROM generate_series(1, 80) n;

INSERT INTO bundle_photos (bundle_id, photo_id, image_asset_id, position, added_by, added_at)
SELECT b, ((b - 1) / 20) * 250 + ((b - 1) % 20) * 10 + p + 1,
       ((b - 1) / 20) * 250 + ((b - 1) % 20) * 10 + p + 1,
       p, ((b - 1) / 20) * 5 + 1, CURRENT_TIMESTAMP - INTERVAL '2 days'
FROM generate_series(1, 80) b CROSS JOIN generate_series(0, 9) p;

INSERT INTO bundle_participants (bundle_id, member_id, joined_at)
SELECT b, ((b - 1) / 20) * 5 + p, CURRENT_TIMESTAMP - INTERVAL '2 days'
FROM generate_series(1, 80) b CROSS JOIN generate_series(1, 5) p;

INSERT INTO bundle_comments (bundle_id, member_id, content, created_at, updated_at)
SELECT b, ((b - 1) / 20) * 5 + p, '함께한 로컬 테스트 추억',
       CURRENT_TIMESTAMP - INTERVAL '2 days', CURRENT_TIMESTAMP - INTERVAL '2 days'
FROM generate_series(1, 80) b CROSS JOIN generate_series(1, 5) p;

INSERT INTO bunch_follows (follower_bunch_id, followed_bunch_id, status,
                           created_by_member_id, approved_by_member_id, created_at, approved_at)
SELECT n, n % 4 + 1, 'APPROVED', (n - 1) * 5 + 1, (n % 4) * 5 + 1,
       CURRENT_TIMESTAMP - INTERVAL '2 days', CURRENT_TIMESTAMP - INTERVAL '2 days'
FROM generate_series(1, 4) n;

SELECT setval(pg_get_serial_sequence('members', 'id'), (SELECT max(id) FROM members));
SELECT setval(pg_get_serial_sequence('bunches', 'id'), (SELECT max(id) FROM bunches));
SELECT setval(pg_get_serial_sequence('image_assets', 'id'), (SELECT max(id) FROM image_assets));
SELECT setval(pg_get_serial_sequence('photos', 'id'), (SELECT max(id) FROM photos));
SELECT setval(pg_get_serial_sequence('bundles', 'id'), (SELECT max(id) FROM bundles));
COMMIT;
ANALYZE;
