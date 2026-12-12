package store

import (
	"database/sql"
	"fmt"
	"os"
	"path/filepath"
	"time"

	_ "modernc.org/sqlite"
)

// TS 统一时间格式，全部按 RFC3339（UTC）存，读取时再转本地。
func TS(t time.Time) string { return t.UTC().Format(time.RFC3339) }

func Now() string { return TS(time.Now()) }

// Open 打开 SQLite。连接池限制为 1：SQLite 只允许单写者，
// 单连接可以让「读-判断-写」在进程内天然串行，避免超卖和重复发卡。
func Open(path string) (*sql.DB, error) {
	if dir := filepath.Dir(path); dir != "" && dir != "." {
		if err := os.MkdirAll(dir, 0o755); err != nil {
			return nil, fmt.Errorf("创建数据目录失败: %w", err)
		}
	}
	dsn := fmt.Sprintf("file:%s?_pragma=journal_mode(WAL)&_pragma=busy_timeout(5000)&_pragma=foreign_keys(1)&_pragma=synchronous(NORMAL)", path)
	db, err := sql.Open("sqlite", dsn)
	if err != nil {
		return nil, err
	}
	db.SetMaxOpenConns(1)
	db.SetMaxIdleConns(1)
	db.SetConnMaxLifetime(0)
	if err := db.Ping(); err != nil {
		return nil, err
	}
	if err := Migrate(db); err != nil {
		return nil, err
	}
	return db, nil
}

const schema = `
CREATE TABLE IF NOT EXISTS products (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  name          TEXT    NOT NULL,
  description   TEXT    NOT NULL DEFAULT '',
  price_cents   INTEGER NOT NULL,
  max_per_order INTEGER NOT NULL DEFAULT 10,
  active        INTEGER NOT NULL DEFAULT 1,
  kind          TEXT    NOT NULL DEFAULT 'card',
  points_per_unit INTEGER NOT NULL DEFAULT 0,
  push_path     TEXT    NOT NULL DEFAULT '',
  created_at    TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS cards (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  product_id    INTEGER NOT NULL,
  secret_cipher TEXT    NOT NULL,
  secret_hash   TEXT    NOT NULL UNIQUE,
  status        TEXT    NOT NULL DEFAULT 'unsold',
  order_id      INTEGER,
  locked_at     TEXT,
  sold_at       TEXT,
  created_at    TEXT    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_cards_pick ON cards(product_id, status, id);

CREATE TABLE IF NOT EXISTS orders (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  out_trade_no   TEXT    NOT NULL UNIQUE,
  product_id     INTEGER NOT NULL,
  qty            INTEGER NOT NULL,
  amount_cents   INTEGER NOT NULL,
  status         TEXT    NOT NULL DEFAULT 'pending',
  qr_code        TEXT    NOT NULL DEFAULT '',
  buyer_email    TEXT    NOT NULL DEFAULT '',
  alipay_trade_no TEXT   NOT NULL DEFAULT '',
  delivery_token TEXT    NOT NULL DEFAULT '',
  attach         TEXT    NOT NULL DEFAULT '',
  push_status    TEXT    NOT NULL DEFAULT '',
  push_attempts  INTEGER NOT NULL DEFAULT 0,
  push_error     TEXT    NOT NULL DEFAULT '',
  paid_at        TEXT,
  delivered_at   TEXT,
  expires_at     TEXT    NOT NULL,
  created_at     TEXT    NOT NULL,
  notify_count   INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_orders_status ON orders(status, expires_at);

CREATE TABLE IF NOT EXISTS order_cards (
  order_id INTEGER NOT NULL,
  card_id  INTEGER NOT NULL,
  PRIMARY KEY (order_id, card_id)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_order_cards_card ON order_cards(card_id);

CREATE TABLE IF NOT EXISTS staff (
  user_id    INTEGER PRIMARY KEY,
  name       TEXT    NOT NULL DEFAULT '',
  perms      TEXT    NOT NULL DEFAULT '',
  created_at TEXT    NOT NULL
);

CREATE TABLE IF NOT EXISTS notify_log (
  id           INTEGER PRIMARY KEY AUTOINCREMENT,
  out_trade_no TEXT NOT NULL,
  raw          TEXT NOT NULL,
  created_at   TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_notify_log_no ON notify_log(out_trade_no);
`

func Migrate(db *sql.DB) error {
	if _, err := db.Exec(schema); err != nil {
		return err
	}
	// 老库升级：SQLite 不支持 ADD COLUMN IF NOT EXISTS，先查 PRAGMA 再补。
	cols := []struct{ table, name, decl string }{
		{"products", "kind", "TEXT NOT NULL DEFAULT 'card'"},
		{"products", "points_per_unit", "INTEGER NOT NULL DEFAULT 0"},
		{"products", "push_path", "TEXT NOT NULL DEFAULT ''"},
		{"orders", "attach", "TEXT NOT NULL DEFAULT ''"},
		{"orders", "push_status", "TEXT NOT NULL DEFAULT ''"},
		{"orders", "push_attempts", "INTEGER NOT NULL DEFAULT 0"},
		{"orders", "push_error", "TEXT NOT NULL DEFAULT ''"},
		{"orders", "revoke_status", "TEXT NOT NULL DEFAULT ''"},
		{"orders", "revoke_attempts", "INTEGER NOT NULL DEFAULT 0"},
		{"orders", "revoke_error", "TEXT NOT NULL DEFAULT ''"},
	}
	for _, c := range cols {
		if err := ensureColumn(db, c.table, c.name, c.decl); err != nil {
			return err
		}
	}
	return nil
}

func ensureColumn(db *sql.DB, table, name, decl string) error {
	rows, err := db.Query("PRAGMA table_info(" + table + ")")
	if err != nil {
		return err
	}
	defer rows.Close()
	exists := false
	for rows.Next() {
		var cid int
		var colName, colType string
		var notNull, pk int
		var dflt sql.NullString
		if err := rows.Scan(&cid, &colName, &colType, &notNull, &dflt, &pk); err != nil {
			return err
		}
		if colName == name {
			exists = true
		}
	}
	if err := rows.Err(); err != nil {
		return err
	}
	if exists {
		return nil
	}
	_, err = db.Exec(fmt.Sprintf("ALTER TABLE %s ADD COLUMN %s %s", table, name, decl))
	return err
}
