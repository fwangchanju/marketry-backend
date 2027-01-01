-- 소유자가 운영 DB에서 직접 한 변경. 마이그레이션 파일에는 DROP을 넣을 수 없어(CI가 막음) 파일만으로 만든 DB는 운영과 다르다.
-- DB 시험이 운영과 같은 구조를 보도록 마이그레이션을 모두 적용한 뒤 이 파일을 적용한다. 시험에서만 쓰고 운영에는 적용되지 않는다.
-- 소유자가 운영 DB를 직접 바꾸면 여기에도 적는다. 2026-12-24에 운영 복사본과 구조 전체를 비교해 같음을 확인했다.

-- 일본·미국·대만 종목과 시장마다 같은 그룹 이름을 담으려고 푼 제약(V53 설명, infra/sql/copy-snapshot-classification.sql).
ALTER TABLE mine_sector DROP CONSTRAINT uk_custom_sector_user_name;
ALTER TABLE mine_stock_sector DROP CONSTRAINT fk_custom_stock_sector_stock;

-- 화면과 종류가 늘어 넓힌 허용 값. COMPARE는 2026-12-28에, CALENDAR·TREND는 2026-12-31에, GROUP은 2027-01-01에 더했다(SECTOR의 새 이름).
ALTER TABLE admin_client_metrics_daily DROP CONSTRAINT ck_admin_client_metrics_page;
ALTER TABLE admin_client_metrics_daily ADD CONSTRAINT ck_admin_client_metrics_page
    CHECK (page IN ('HOME', 'SUMMARY', 'MAP', 'GRAPH', 'CUSTOM', 'CHART', 'SECTOR', 'GROUP', 'STOCK', 'COMPARE', 'CALENDAR', 'TREND'));
ALTER TABLE admin_client_metrics_daily DROP CONSTRAINT ck_admin_client_metrics_type;
ALTER TABLE admin_client_metrics_daily ADD CONSTRAINT ck_admin_client_metrics_type
    CHECK (metric_type IN ('PAGE_LOAD', 'CLIENT_ERROR', 'MAP_MOBILE_CAPTURE', 'PC_CAPTURE'));
-- 배너 전환 간격을 화면과 같게 5~60초의 5초 단위로 모두 받는다. 2026-12-28에 소유자가 운영에서 바꿨다.
ALTER TABLE banner_rotation_setting DROP CONSTRAINT banner_rotation_setting_interval_seconds_check;
ALTER TABLE banner_rotation_setting ADD CONSTRAINT banner_rotation_setting_interval_seconds_check
    CHECK (interval_seconds BETWEEN 5 AND 60 AND interval_seconds % 5 = 0);

-- 쓰지 않아 지운 표.
DROP TABLE index_contribution_ranking_snapshot;
DROP TABLE intraday_investor_ranking_snapshot;
DROP TABLE investor_trading_summary_snapshot;
DROP TABLE overseas_classification_backup;
DROP TABLE overseas_classification_category_draft;
DROP TABLE overseas_classification_draft_edit;
DROP TABLE overseas_classification_publication;
DROP TABLE overseas_stock_classification;
DROP TABLE overseas_stock_classification_draft;
DROP TABLE program_trading_daily;
DROP TABLE program_trading_history;
DROP TABLE program_trading_ranking_snapshot;
DROP TABLE short_selling_daily;
DROP TABLE telegram_image_setting;
DROP TABLE watch_stock;

-- 이름을 바꾼 뒤(V61) 옛 서버를 위해 남겨 두었던 옛 이름 뷰와 회원 표의 옛 칸. 2026-12-24에 소유자가 운영에서 지웠다.
DROP VIEW custom_sector, custom_stock_sector, custom_stock_alias, custom_snapshot, custom_scale_threshold, custom_value_tier_threshold;
ALTER TABLE users DROP COLUMN first_custom_classification_at;
