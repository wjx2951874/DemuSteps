package svc

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"errors"
	"fmt"
	"log"
	"strings"
	"time"

	"github.com/wjx2951874/demupay/internal/cipher"
	"github.com/wjx2951874/demupay/internal/pay"
	"github.com/wjx2951874/demupay/internal/store"
)

var (
	ErrProductNotFound = errors.New("商品不存在")
	ErrProductOffline  = errors.New("商品已下架")
	ErrBadQty          = errors.New("购买数量不合法")
	ErrOutOfStock      = errors.New("库存不足")
	ErrOrderNotFound   = errors.New("订单不存在")
	ErrAmountMismatch  = errors.New("支付金额与订单金额不一致")
	ErrBadToken        = errors.New("交付链接无效")
	ErrLinkExpired     = errors.New("交付链接已过期")
	ErrNotDelivered    = errors.New("订单尚未完成发货")
	ErrNotRefundable   = errors.New("当前状态不可退款")
)

// 订单状态机
//
//	pending → delivering → delivered
//	                     → paid_shortage（库存不足，需人工补发）
//	pending → closed（超时/下单失败）
//	delivered → refunded
const (
	StatusPending      = "pending"
	StatusDelivering   = "delivering"
	StatusDelivered    = "delivered"
	StatusPaidShortage = "paid_shortage"
	StatusClosed       = "closed"
	StatusRefunded     = "refunded"
)

type Service struct {
	db     *sql.DB
	pay    pay.Provider
	box    *cipher.Box
	ttl    time.Duration
	nowFn  func() time.Time
	pusher Pusher

	revokePath string // 退款冲正默认路径
}

func New(db *sql.DB, p pay.Provider, box *cipher.Box, ttl time.Duration) *Service {
	return &Service{db: db, pay: p, box: box, ttl: ttl, nowFn: time.Now}
}

func (s *Service) Provider() pay.Provider { return s.pay }

// ttlDuration 把本地订单有效期转成支付宝接受的写法（1m~15d，不收小数）。
func (s *Service) ttlDuration() string {
	d := s.ttl
	if d <= 0 {
		return ""
	}
	if d < time.Minute {
		d = time.Minute
	}
	return fmt.Sprintf("%dm", int(d.Minutes()))
}

// ---------- 商品 & 卡密 ----------

type Product struct {
	ID            int64  `json:"id"`
	Name          string `json:"name"`
	Description   string `json:"description"`
	PriceCents    int64  `json:"price_cents"`
	MaxPerOrder   int    `json:"max_per_order"`
	Active        bool   `json:"active"`
	Stock         int    `json:"stock"`
	Kind          string `json:"kind"`            // card=卡密，points=积分（付款后回调业务方加积分）
	PointsPerUnit int    `json:"points_per_unit"` // 每件含多少积分，仅 kind=points 有效
	PushPath      string `json:"push_path"`       // 积分推送目标路径，空则用全局默认
}

// ProductInput 后台建商品入参（卡密商品只填前四项即可）。
type ProductInput struct {
	Name          string
	Description   string
	PriceCents    int64
	MaxPerOrder   int
	Kind          string
	PointsPerUnit int
	PushPath      string
}

func (s *Service) CreateProduct(ctx context.Context, name, desc string, priceCents int64, maxPer int) (int64, error) {
	return s.CreateProductFull(ctx, ProductInput{
		Name: name, Description: desc, PriceCents: priceCents, MaxPerOrder: maxPer,
	})
}

func (s *Service) CreateProductFull(ctx context.Context, in ProductInput) (int64, error) {
	if strings.TrimSpace(in.Name) == "" {
		return 0, errors.New("商品名不能为空")
	}
	if in.PriceCents <= 0 {
		return 0, errors.New("价格必须大于 0")
	}
	if in.MaxPerOrder <= 0 {
		in.MaxPerOrder = 10
	}
	kind := strings.TrimSpace(in.Kind)
	if kind == "" {
		kind = "card"
	}
	if kind != "card" && kind != "points" {
		return 0, errors.New("商品类型只能是 card 或 points")
	}
	if kind == "points" && in.PointsPerUnit <= 0 {
		return 0, errors.New("积分商品的每件积分数必须大于 0")
	}
	if kind == "card" {
		in.PointsPerUnit = 0
	}
	res, err := s.db.ExecContext(ctx,
		`INSERT INTO products(name, description, price_cents, max_per_order, active, kind, points_per_unit, push_path, created_at)
		 VALUES(?,?,?,?,1,?,?,?,?)`,
		in.Name, in.Description, in.PriceCents, in.MaxPerOrder, kind, in.PointsPerUnit,
		strings.TrimSpace(in.PushPath), store.Now())
	if err != nil {
		return 0, err
	}
	return res.LastInsertId()
}

func (s *Service) SetProductActive(ctx context.Context, id int64, active bool) error {
	_, err := s.db.ExecContext(ctx, `UPDATE products SET active=? WHERE id=?`, boolInt(active), id)
	return err
}

func (s *Service) ListProducts(ctx context.Context, onlyActive bool) ([]Product, error) {
	q := `SELECT p.id, p.name, p.description, p.price_cents, p.max_per_order, p.active,
	        p.kind, p.points_per_unit, p.push_path,
	        (SELECT COUNT(1) FROM cards c WHERE c.product_id=p.id AND c.status='unsold')
	      FROM products p`
	if onlyActive {
		q += ` WHERE p.active=1`
	}
	q += ` ORDER BY p.id DESC`
	rows, err := s.db.QueryContext(ctx, q)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []Product
	for rows.Next() {
		var p Product
		var active int
		if err := rows.Scan(&p.ID, &p.Name, &p.Description, &p.PriceCents, &p.MaxPerOrder, &active,
			&p.Kind, &p.PointsPerUnit, &p.PushPath, &p.Stock); err != nil {
			return nil, err
		}
		p.Active = active == 1
		out = append(out, p)
	}
	return out, rows.Err()
}

// ImportCards 批量导入卡密，自动去重（按明文 sha256），返回实际入库数量。
func (s *Service) ImportCards(ctx context.Context, productID int64, secrets []string) (int, error) {
	var exists int
	if err := s.db.QueryRowContext(ctx, `SELECT COUNT(1) FROM products WHERE id=?`, productID).Scan(&exists); err != nil {
		return 0, err
	}
	if exists == 0 {
		return 0, ErrProductNotFound
	}

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()

	now := store.Now()
	added := 0
	seen := map[string]struct{}{}
	for _, raw := range secrets {
		secret := strings.TrimSpace(raw)
		if secret == "" {
			continue
		}
		sum := sha256.Sum256([]byte(secret))
		h := hex.EncodeToString(sum[:])
		if _, dup := seen[h]; dup {
			continue
		}
		seen[h] = struct{}{}

		enc, err := s.box.Seal(secret)
		if err != nil {
			return added, err
		}
		res, err := tx.ExecContext(ctx,
			`INSERT OR IGNORE INTO cards(product_id, secret_cipher, secret_hash, status, created_at) VALUES(?,?,?,'unsold',?)`,
			productID, enc, h, now)
		if err != nil {
			return added, err
		}
		if n, _ := res.RowsAffected(); n > 0 {
			added++
		}
	}
	if err := tx.Commit(); err != nil {
		return added, err
	}
	return added, nil
}

// ---------- 下单 ----------

type Order struct {
	ID            int64  `json:"id"`
	OutTradeNo    string `json:"out_trade_no"`
	ProductID     int64  `json:"product_id"`
	ProductName   string `json:"product_name"`
	Qty           int    `json:"qty"`
	AmountCents   int64  `json:"amount_cents"`
	Status        string `json:"status"`
	QRCode        string `json:"qr_code"`
	BuyerEmail    string `json:"buyer_email"`
	DeliveryToken string `json:"-"`
	ExpiresAt     string `json:"expires_at"`
	CreatedAt     string `json:"created_at"`
	PaidAt        string `json:"paid_at,omitempty"`
	DeliveredAt   string `json:"delivered_at,omitempty"`

	// 积分类商品专用
	Kind          string `json:"kind,omitempty"`
	PointsPerUnit int    `json:"points_per_unit,omitempty"`
	Attach        string `json:"attach,omitempty"`
	PushStatus    string `json:"push_status,omitempty"`
	RevokeStatus  string `json:"revoke_status,omitempty"`
	RevokeError   string `json:"revoke_error,omitempty"`
	PushAttempts  int    `json:"push_attempts,omitempty"`
	PushError     string `json:"push_error,omitempty"`
}

// 推送状态：空=卡密订单（无需推送）/ pending=待推 / ok=已入账 / failed=重试中
const (
	PushNone    = ""
	PushPending = "pending"
	PushOK      = "ok"
	PushFailed  = "failed"
)

func pushInitStatus(kind string) string {
	if kind == "points" {
		return PushPending
	}
	return PushNone
}

func (s *Service) CreateOrder(ctx context.Context, productID int64, qty int, email string) (*Order, error) {
	return s.createOrder(ctx, productID, qty, email, "", "")
}

// CreateServerOrder 供业务方（如 DemuSteps）服务端下单：不带支付页，直接拿二维码/深链，
// attach 原样透传到发货推送里，用来告诉业务方「这笔钱是谁充的」。
func (s *Service) CreateServerOrder(ctx context.Context, productID int64, qty int, attach, buyerRef string) (*Order, error) {
	return s.createOrder(ctx, productID, qty, buyerRef, attach, buyerRef)
}

func (s *Service) createOrder(ctx context.Context, productID int64, qty int, email, attach, buyerRef string) (*Order, error) {
	if qty <= 0 || qty > 50 {
		return nil, ErrBadQty
	}

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback()

	var name, kind string
	var price int64
	var maxPer, active, pointsPerUnit int
	err = tx.QueryRowContext(ctx,
		`SELECT name, price_cents, max_per_order, active, kind, points_per_unit FROM products WHERE id=?`, productID).
		Scan(&name, &price, &maxPer, &active, &kind, &pointsPerUnit)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrProductNotFound
	}
	if err != nil {
		return nil, err
	}
	if active != 1 {
		return nil, ErrProductOffline
	}
	if qty > maxPer {
		return nil, fmt.Errorf("%w: 单笔最多 %d 件", ErrBadQty, maxPer)
	}

	now := s.nowFn()
	amount := price * int64(qty)
	no := newTradeNo(now)
	expires := now.Add(s.ttl)

	res, err := tx.ExecContext(ctx,
		`INSERT INTO orders(out_trade_no, product_id, qty, amount_cents, status, buyer_email, attach, push_status, expires_at, created_at)
		 VALUES(?,?,?,?,?,?,?,?,?,?)`,
		no, productID, qty, amount, StatusPending, strings.TrimSpace(email), attach,
		pushInitStatus(kind), store.TS(expires), store.TS(now))
	if err != nil {
		return nil, err
	}
	orderID, err := res.LastInsertId()
	if err != nil {
		return nil, err
	}

	// 卡密商品：预锁库存。积分商品没有实体库存，直接跳过，否则必然误判「库存不足」。
	if kind != "points" {
		lock, err := tx.ExecContext(ctx,
			`UPDATE cards SET status='locked', order_id=?, locked_at=?
			 WHERE id IN (SELECT id FROM cards WHERE product_id=? AND status='unsold' ORDER BY id LIMIT ?)`,
			orderID, store.TS(now), productID, qty)
		if err != nil {
			return nil, err
		}
		locked, _ := lock.RowsAffected()
		if int(locked) < qty {
			return nil, ErrOutOfStock
		}
	}

	if err := tx.Commit(); err != nil {
		return nil, err
	}

	order := &Order{
		ID: orderID, OutTradeNo: no, ProductID: productID, ProductName: name,
		Qty: qty, AmountCents: amount, Status: StatusPending,
		BuyerEmail: strings.TrimSpace(email), ExpiresAt: store.TS(expires), CreatedAt: store.TS(now),
		Kind: kind, PointsPerUnit: pointsPerUnit, Attach: attach,
	}

	// 预下单放在事务之外：第三方接口慢，不能占着数据库写锁。
	resp, err := s.pay.Create(ctx, pay.CreateReq{
		OutTradeNo:  no,
		AmountCents: amount,
		Subject:     fmt.Sprintf("%s x%d", name, qty),
		// 让支付宝的关单时间和本地 TTL 对齐（默认它是 3 小时，二维码 2 小时）
		Timeout: s.ttlDuration(),
	})
	if err != nil {
		s.releaseAndClose(ctx, orderID, "预下单失败: "+err.Error())
		return nil, fmt.Errorf("发起支付失败: %w", err)
	}

	order.QRCode = resp.QRCode
	if _, err := s.db.ExecContext(ctx, `UPDATE orders SET qr_code=? WHERE id=?`, resp.QRCode, orderID); err != nil {
		return nil, err
	}
	return order, nil
}

// releaseAndClose 释放预锁的卡密并关闭订单。
func (s *Service) releaseAndClose(ctx context.Context, orderID int64, reason string) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return
	}
	defer tx.Rollback()
	if _, err := tx.ExecContext(ctx, `UPDATE cards SET status='unsold', order_id=NULL, locked_at=NULL WHERE order_id=? AND status='locked'`, orderID); err != nil {
		return
	}
	if _, err := tx.ExecContext(ctx, `UPDATE orders SET status=? WHERE id=? AND status=?`, StatusClosed, orderID, StatusPending); err != nil {
		return
	}
	_ = tx.Commit()
}

func (s *Service) GetOrder(ctx context.Context, outTradeNo string) (*Order, error) {
	var o Order
	var paidAt, deliveredAt sql.NullString
	err := s.db.QueryRowContext(ctx,
		`SELECT o.id, o.out_trade_no, o.product_id, p.name, o.qty, o.amount_cents, o.status, o.qr_code,
		        o.buyer_email, o.delivery_token, o.expires_at, o.created_at, o.paid_at, o.delivered_at,
		        COALESCE(p.kind,'card'), COALESCE(p.points_per_unit,0), o.attach, o.push_status, o.push_attempts, o.push_error,
		        o.revoke_status, o.revoke_error
		 FROM orders o LEFT JOIN products p ON p.id=o.product_id WHERE o.out_trade_no=?`, outTradeNo).
		Scan(&o.ID, &o.OutTradeNo, &o.ProductID, &o.ProductName, &o.Qty, &o.AmountCents, &o.Status,
			&o.QRCode, &o.BuyerEmail, &o.DeliveryToken, &o.ExpiresAt, &o.CreatedAt, &paidAt, &deliveredAt,
			&o.Kind, &o.PointsPerUnit, &o.Attach, &o.PushStatus, &o.PushAttempts, &o.PushError,
			&o.RevokeStatus, &o.RevokeError)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, ErrOrderNotFound
	}
	if err != nil {
		return nil, err
	}
	o.PaidAt = paidAt.String
	o.DeliveredAt = deliveredAt.String
	return &o, nil
}

// ---------- 支付结果处理（核心） ----------

type FulfillResult struct {
	Already     bool
	Delivered   bool
	Shortage    bool
	AmountCents int64
	Token       string
}

// Fulfill 是唯一的发货入口：回调和主动对账都走它，靠状态 CAS 保证一单只发一次。
func (s *Service) Fulfill(ctx context.Context, outTradeNo, tradeNo string, paidCents int64, source string) (FulfillResult, error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return FulfillResult{}, err
	}
	defer tx.Rollback()

	var id, amount int64
	var qty int
	var status, token, kind string
	err = tx.QueryRowContext(ctx,
		`SELECT o.id, o.amount_cents, o.qty, o.status, o.delivery_token, COALESCE(p.kind,'card')
		 FROM orders o LEFT JOIN products p ON p.id=o.product_id WHERE o.out_trade_no=?`, outTradeNo).
		Scan(&id, &amount, &qty, &status, &token, &kind)
	if errors.Is(err, sql.ErrNoRows) {
		return FulfillResult{}, ErrOrderNotFound
	}
	if err != nil {
		return FulfillResult{}, err
	}

	if status == StatusDelivered || status == StatusRefunded {
		log.Printf("发货: %s 已处理过，重复通知忽略（来源=%s 状态=%s）", outTradeNo, source, status)
		return FulfillResult{Already: true, Delivered: status == StatusDelivered, AmountCents: amount, Token: token}, nil
	}

	// 金额校验：少付、多付都不发货。
	if paidCents > 0 && paidCents != amount {
		return FulfillResult{AmountCents: amount}, fmt.Errorf("%w: 订单 %d 分，实付 %d 分（来源 %s）",
			ErrAmountMismatch, amount, paidCents, source)
	}

	// 抢单：把 pending/closed 改成 delivering 的那一方才继续往下走。
	claim, err := tx.ExecContext(ctx,
		`UPDATE orders SET status=? WHERE id=? AND status IN (?,?)`, StatusDelivering, id, StatusPending, StatusClosed)
	if err != nil {
		return FulfillResult{}, err
	}
	if n, _ := claim.RowsAffected(); n == 0 {
		return FulfillResult{Already: true, AmountCents: amount, Token: token}, nil
	}

	now := store.Now()
	var n int64
	if kind == "points" {
		// 积分商品没有卡密，「发货」就是把这笔订单推给业务方加积分，下面统一走推送。
		n = int64(qty)
	} else {
		sold, err := tx.ExecContext(ctx,
			`UPDATE cards SET status='sold', sold_at=? WHERE order_id=? AND status='locked'`, now, id)
		if err != nil {
			return FulfillResult{}, err
		}
		n, _ = sold.RowsAffected()
	}

	if token == "" {
		token = newToken()
	}

	final := StatusDelivered
	if kind != "points" && int(n) < qty {
		final = StatusPaidShortage
	}

	if _, err := tx.ExecContext(ctx,
		`UPDATE orders
		 SET status=?, paid_at=COALESCE(paid_at, ?), delivered_at=CASE WHEN ? THEN ? ELSE delivered_at END,
		     alipay_trade_no=CASE WHEN ?<>'' THEN ? ELSE alipay_trade_no END,
		     delivery_token=?, notify_count=notify_count+1,
		     push_status=CASE WHEN ?='points' AND (push_status='' OR push_status='failed') THEN ? ELSE push_status END
		 WHERE id=?`,
		final, now, final == StatusDelivered, now, tradeNo, tradeNo, token, kind, PushPending, id); err != nil {
		return FulfillResult{}, err
	}

	if _, err := tx.ExecContext(ctx,
		`INSERT OR IGNORE INTO order_cards(order_id, card_id)
		 SELECT order_id, id FROM cards WHERE order_id=? AND status='sold'`, id); err != nil {
		return FulfillResult{}, err
	}

	if err := tx.Commit(); err != nil {
		return FulfillResult{}, err
	}

	// 积分订单：提交后再推送（推送要发 HTTP，绝不能占着数据库事务）。
	// 推失败不阻塞支付宝回调，push_status 会留在 failed，由对账循环反复重试到成功。
	if kind == "points" {
		go func() {
			pctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
			defer cancel()
			if err := s.PushOrder(pctx, outTradeNo); err != nil {
				log.Printf("推送: %s 入账失败，等待重试: %v", outTradeNo, err)
			}
		}()
	}

	log.Printf("发货: %s 来源=%s 张数=%d/%d 实付=%d分 trade_no=%s 结果=%s",
		outTradeNo, source, n, qty, paidCents, tradeNo, final)

	return FulfillResult{
		Delivered:   final == StatusDelivered,
		Shortage:    final == StatusPaidShortage,
		AmountCents: amount,
		Token:       token,
	}, nil
}

// RefreshOrder 供前端轮询：先问通道，必要时补一次对账。
func (s *Service) RefreshOrder(ctx context.Context, outTradeNo string) (*Order, error) {
	o, err := s.GetOrder(ctx, outTradeNo)
	if err != nil {
		return nil, err
	}
	if o.Status == StatusDelivered || o.Status == StatusRefunded || o.Status == StatusPaidShortage {
		return o, nil
	}

	q, err := s.pay.Query(ctx, outTradeNo)
	if err == nil && q != nil {
		if q.Paid {
			if _, ferr := s.Fulfill(ctx, outTradeNo, q.TradeNo, q.AmountCents, "poll"); ferr != nil {
				return nil, ferr
			}
			return s.GetOrder(ctx, outTradeNo)
		}
		if q.Closed {
			s.closeOrder(ctx, o.ID)
			return s.GetOrder(ctx, outTradeNo)
		}
	}

	// 超时未付：关单并释放库存。
	if expired(o.ExpiresAt, s.nowFn()) && o.Status == StatusPending {
		s.closeOrder(ctx, o.ID)
		_ = s.pay.Close(ctx, outTradeNo)
		return s.GetOrder(ctx, outTradeNo)
	}
	return o, nil
}

func (s *Service) closeOrder(ctx context.Context, orderID int64) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return
	}
	defer tx.Rollback()
	if _, err := tx.ExecContext(ctx, `UPDATE cards SET status='unsold', order_id=NULL, locked_at=NULL WHERE order_id=? AND status='locked'`, orderID); err != nil {
		return
	}
	if _, err := tx.ExecContext(ctx, `UPDATE orders SET status=? WHERE id=? AND status=?`, StatusClosed, orderID, StatusPending); err != nil {
		return
	}
	_ = tx.Commit()
}

// ---------- 交付 ----------

type Delivery struct {
	Order   *Order   `json:"order"`
	Secrets []string `json:"secrets"`
}

// TakeDelivery 校验一次性 token 与时效后，解密返回卡密。
func (s *Service) TakeDelivery(ctx context.Context, outTradeNo, token string) (*Delivery, error) {
	o, err := s.GetOrder(ctx, outTradeNo)
	if err != nil {
		return nil, err
	}
	if o.Status == StatusPaidShortage {
		return nil, errors.New("已付款但库存不足，请联系客服补发")
	}
	if o.Status != StatusDelivered {
		return nil, ErrNotDelivered
	}
	if token == "" || token != o.DeliveryToken {
		return nil, ErrBadToken
	}
	if o.DeliveredAt != "" {
		if t, err := time.Parse(time.RFC3339, o.DeliveredAt); err == nil {
			if s.nowFn().Sub(t) > 24*time.Hour {
				return nil, ErrLinkExpired
			}
		}
	}

	rows, err := s.db.QueryContext(ctx,
		`SELECT c.secret_cipher FROM order_cards oc JOIN cards c ON c.id=oc.card_id
		 WHERE oc.order_id=? ORDER BY oc.card_id`, o.ID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var secrets []string
	for rows.Next() {
		var enc string
		if err := rows.Scan(&enc); err != nil {
			return nil, err
		}
		plain, err := s.box.Open(enc)
		if err != nil {
			return nil, fmt.Errorf("卡密解密失败: %w", err)
		}
		secrets = append(secrets, plain)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return &Delivery{Order: o, Secrets: secrets}, nil
}

// ---------- 后台 ----------

func (s *Service) ListOrders(ctx context.Context, status string, limit int) ([]Order, error) {
	if limit <= 0 || limit > 500 {
		limit = 100
	}
	q := `SELECT o.id, o.out_trade_no, o.product_id, COALESCE(p.name,''), o.qty, o.amount_cents, o.status, o.qr_code,
	             o.buyer_email, o.delivery_token, o.expires_at, o.created_at, o.paid_at, o.delivered_at,
	             COALESCE(p.kind,'card'), COALESCE(p.points_per_unit,0), o.push_status, o.push_attempts, o.push_error,
	             o.revoke_status, o.revoke_error
	      FROM orders o LEFT JOIN products p ON p.id=o.product_id`
	args := []any{}
	if status != "" {
		q += ` WHERE o.status=?`
		args = append(args, status)
	}
	q += ` ORDER BY o.id DESC LIMIT ?`
	args = append(args, limit)

	rows, err := s.db.QueryContext(ctx, q, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []Order
	for rows.Next() {
		var o Order
		var paidAt, deliveredAt sql.NullString
		if err := rows.Scan(&o.ID, &o.OutTradeNo, &o.ProductID, &o.ProductName, &o.Qty, &o.AmountCents,
			&o.Status, &o.QRCode, &o.BuyerEmail, &o.DeliveryToken, &o.ExpiresAt, &o.CreatedAt, &paidAt, &deliveredAt,
			&o.Kind, &o.PointsPerUnit, &o.PushStatus, &o.PushAttempts, &o.PushError,
			&o.RevokeStatus, &o.RevokeError); err != nil {
			return nil, err
		}
		o.PaidAt, o.DeliveredAt = paidAt.String, deliveredAt.String
		out = append(out, o)
	}
	return out, rows.Err()
}

// Redeliver 处理 paid_shortage：补齐卡密并转成 delivered。
func (s *Service) Redeliver(ctx context.Context, outTradeNo string) error {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()

	var id, productID int64
	var qty int
	var status string
	err = tx.QueryRowContext(ctx, `SELECT id, product_id, qty, status FROM orders WHERE out_trade_no=?`, outTradeNo).
		Scan(&id, &productID, &qty, &status)
	if errors.Is(err, sql.ErrNoRows) {
		return ErrOrderNotFound
	}
	if err != nil {
		return err
	}
	if status != StatusPaidShortage {
		return fmt.Errorf("订单状态为 %s，无需补发", status)
	}

	var sold int
	if err := tx.QueryRowContext(ctx, `SELECT COUNT(1) FROM cards WHERE order_id=? AND status='sold'`, id).Scan(&sold); err != nil {
		return err
	}
	need := qty - sold
	if need <= 0 {
		_, err := tx.ExecContext(ctx, `UPDATE orders SET status=? WHERE id=?`, StatusDelivered, id)
		if err != nil {
			return err
		}
		return tx.Commit()
	}

	now := store.Now()
	lock, err := tx.ExecContext(ctx,
		`UPDATE cards SET status='locked', order_id=?, locked_at=?
		 WHERE id IN (SELECT id FROM cards WHERE product_id=? AND status='unsold' ORDER BY id LIMIT ?)`,
		id, now, productID, need)
	if err != nil {
		return err
	}
	if n, _ := lock.RowsAffected(); int(n) < need {
		return ErrOutOfStock
	}
	if _, err := tx.ExecContext(ctx, `UPDATE cards SET status='sold', sold_at=? WHERE order_id=? AND status='locked'`, now, id); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx,
		`INSERT OR IGNORE INTO order_cards(order_id, card_id) SELECT order_id, id FROM cards WHERE order_id=? AND status='sold'`, id); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, `UPDATE orders SET status=?, delivered_at=? WHERE id=?`, StatusDelivered, now, id); err != nil {
		return err
	}
	return tx.Commit()
}

func (s *Service) Refund(ctx context.Context, outTradeNo, reason string) error {
	o, err := s.GetOrder(ctx, outTradeNo)
	if err != nil {
		return err
	}
	if o.Status != StatusDelivered && o.Status != StatusPaidShortage {
		return ErrNotRefundable
	}
	refundNo := o.OutTradeNo + "-r" + time.Now().Format("20060102150405")
	if err := s.pay.Refund(ctx, o.OutTradeNo, refundNo, o.AmountCents, reason); err != nil {
		return err
	}
	if _, err = s.db.ExecContext(ctx, `UPDATE orders SET status=? WHERE id=?`, StatusRefunded, o.ID); err != nil {
		return err
	}
	// 积分订单：钱退了，积分也得扣回去，否则等于白送。
	// 冲正失败不影响退款结果，只留痕给后台重试。
	if o.Kind == "points" && o.PushStatus == PushOK {
		if err := s.RevokePoints(ctx, o.OutTradeNo, reason); err != nil {
			log.Printf("冲正失败: %s %v（可在后台重试）", o.OutTradeNo, err)
		}
	}
	return nil
}

// Snapshot 用 VACUUM INTO 生成一份一致的数据库快照。
// WAL 模式下直接拷 .db 文件可能丢最近的写入，VACUUM INTO 是事务一致的。
func (s *Service) Snapshot(ctx context.Context, path string) error {
	if _, err := s.db.ExecContext(ctx, `VACUUM INTO ?`, path); err != nil {
		return fmt.Errorf("生成数据库快照失败: %w", err)
	}
	return nil
}

type Stats struct {
	Products    int   `json:"products"`
	CardsUnsold int   `json:"cards_unsold"`
	Orders      int   `json:"orders"`
	Delivered   int   `json:"delivered"`
	Shortage    int   `json:"shortage"`
	PaidCents   int64 `json:"paid_cents"`
}

func (s *Service) Stats(ctx context.Context) (*Stats, error) {
	var st Stats
	err := s.db.QueryRowContext(ctx, `SELECT
		(SELECT COUNT(1) FROM products),
		(SELECT COUNT(1) FROM cards WHERE status='unsold'),
		(SELECT COUNT(1) FROM orders),
		(SELECT COUNT(1) FROM orders WHERE status='delivered'),
		(SELECT COUNT(1) FROM orders WHERE status='paid_shortage'),
		(SELECT COALESCE(SUM(amount_cents),0) FROM orders WHERE status IN ('delivered','paid_shortage','refunded'))`).
		Scan(&st.Products, &st.CardsUnsold, &st.Orders, &st.Delivered, &st.Shortage, &st.PaidCents)
	return &st, err
}

// ---------- 工具 ----------

func newTradeNo(now time.Time) string {
	b := make([]byte, 4)
	_, _ = rand.Read(b)
	return "DP" + now.Format("20060102150405") + strings.ToUpper(hex.EncodeToString(b))
}

func newToken() string {
	b := make([]byte, 16)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

func expired(expiresAt string, now time.Time) bool {
	t, err := time.Parse(time.RFC3339, expiresAt)
	if err != nil {
		return false
	}
	return now.After(t)
}

func boolInt(b bool) int {
	if b {
		return 1
	}
	return 0
}
