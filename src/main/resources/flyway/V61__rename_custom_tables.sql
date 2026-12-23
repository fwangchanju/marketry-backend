-- 화면에서 없어진 이름 custom을 표 이름에서도 지운다. 분류는 mine(내 기준), 설정은 쓰임새대로 부른다.
-- 옛 이름은 같은 표를 가리키는 뷰로 남긴다. 옛 이미지로 되돌려도 옛 이름으로 읽고 쓸 수 있어야 해서다. 뷰는 옛 이름을 쓰는 이미지가 없어진 뒤 소유자가 지운다.

-- 다른 작업이 표를 잡고 있으면 오래 기다리지 않고 실패해 이전 상태로 남는다.
SET LOCAL lock_timeout = '15s';

ALTER TABLE custom_sector RENAME TO mine_sector;
ALTER TABLE custom_stock_sector RENAME TO mine_stock_sector;
ALTER TABLE custom_stock_alias RENAME TO mine_stock_alias;
ALTER TABLE custom_snapshot RENAME TO mine_snapshot;
ALTER TABLE custom_scale_threshold RENAME TO color_scale_threshold;
ALTER TABLE custom_value_tier_threshold RENAME TO market_value_tier_threshold;

ALTER SEQUENCE custom_sector_id_seq RENAME TO mine_sector_id_seq;
ALTER SEQUENCE custom_snapshot_id_seq RENAME TO mine_snapshot_id_seq;
ALTER SEQUENCE custom_scale_threshold_id_seq RENAME TO color_scale_threshold_id_seq;
ALTER SEQUENCE custom_value_tier_threshold_id_seq RENAME TO market_value_tier_threshold_id_seq;

ALTER TABLE color_scale_threshold RENAME CONSTRAINT fk_custom_scale_threshold_user TO fk_color_scale_threshold_user;
ALTER TABLE color_scale_threshold RENAME CONSTRAINT pk_custom_scale_threshold TO pk_color_scale_threshold;
ALTER TABLE color_scale_threshold RENAME CONSTRAINT uk_custom_scale_threshold_user_percent TO uk_color_scale_threshold_user_percent;
ALTER TABLE mine_sector RENAME CONSTRAINT fk_custom_sector_parent_user TO fk_mine_sector_parent_user;
ALTER TABLE mine_sector RENAME CONSTRAINT fk_custom_sector_snapshot_user TO fk_mine_sector_snapshot_user;
ALTER TABLE mine_sector RENAME CONSTRAINT fk_custom_sector_user TO fk_mine_sector_user;
ALTER TABLE mine_sector RENAME CONSTRAINT pk_custom_sector TO pk_mine_sector;
ALTER TABLE mine_sector RENAME CONSTRAINT uk_custom_sector_id_user TO uk_mine_sector_id_user;
ALTER TABLE mine_snapshot RENAME CONSTRAINT fk_custom_snapshot_user TO fk_mine_snapshot_user;
ALTER TABLE mine_snapshot RENAME CONSTRAINT pk_custom_snapshot TO pk_mine_snapshot;
ALTER TABLE mine_snapshot RENAME CONSTRAINT uk_custom_snapshot_id_user TO uk_mine_snapshot_id_user;
ALTER TABLE mine_stock_alias RENAME CONSTRAINT fk_custom_stock_alias_stock TO fk_mine_stock_alias_stock;
ALTER TABLE mine_stock_alias RENAME CONSTRAINT fk_custom_stock_alias_user TO fk_mine_stock_alias_user;
ALTER TABLE mine_stock_alias RENAME CONSTRAINT pk_custom_stock_alias TO pk_mine_stock_alias;
ALTER TABLE mine_stock_sector RENAME CONSTRAINT fk_custom_stock_sector_sector_user TO fk_mine_stock_sector_sector_user;
ALTER TABLE mine_stock_sector RENAME CONSTRAINT fk_custom_stock_sector_user TO fk_mine_stock_sector_user;
ALTER TABLE mine_stock_sector RENAME CONSTRAINT pk_custom_stock_sector TO pk_mine_stock_sector;
ALTER TABLE market_value_tier_threshold RENAME CONSTRAINT fk_custom_value_tier_threshold_user TO fk_market_value_tier_threshold_user;
ALTER TABLE market_value_tier_threshold RENAME CONSTRAINT pk_custom_value_tier_threshold TO pk_market_value_tier_threshold;
ALTER TABLE market_value_tier_threshold RENAME CONSTRAINT uk_custom_value_tier_threshold_user_label TO uk_market_value_tier_threshold_user_label;

ALTER INDEX idx_custom_sector_user_parent RENAME TO idx_mine_sector_user_parent;
ALTER INDEX idx_custom_sector_user_snapshot RENAME TO idx_mine_sector_user_snapshot;
ALTER INDEX idx_custom_snapshot_user_id RENAME TO idx_mine_snapshot_user_id;
ALTER INDEX idx_custom_snapshot_user_market RENAME TO idx_mine_snapshot_user_market;
ALTER INDEX idx_custom_stock_sector_user_market RENAME TO idx_mine_stock_sector_user_market;
ALTER INDEX idx_custom_stock_sector_user_sector RENAME TO idx_mine_stock_sector_user_sector;
ALTER INDEX uk_custom_sector_user_market_name RENAME TO uk_mine_sector_user_market_name;
ALTER INDEX uk_custom_sector_user_stable_key RENAME TO uk_mine_sector_user_stable_key;

CREATE VIEW custom_sector AS SELECT * FROM mine_sector;
CREATE VIEW custom_stock_sector AS SELECT * FROM mine_stock_sector;
CREATE VIEW custom_stock_alias AS SELECT * FROM mine_stock_alias;
CREATE VIEW custom_snapshot AS SELECT * FROM mine_snapshot;
CREATE VIEW custom_scale_threshold AS SELECT * FROM color_scale_threshold;
CREATE VIEW custom_value_tier_threshold AS SELECT * FROM market_value_tier_threshold;

-- 회원 표의 컬럼은 뷰로 이을 수 없어 새 컬럼을 더하고 값을 옮긴다. 옛 컬럼은 그대로 둔다.
ALTER TABLE users ADD COLUMN first_mine_classification_at TIMESTAMP;
UPDATE users SET first_mine_classification_at = first_custom_classification_at;
