package svc

import (
	"bytes"
	"context"
	"crypto/hmac"
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"strings"
	"time"

	"github.com/wjx2951874/demupay/internal/store"
)

// Pusher 把「已付款的积分订单」交给业务方入账（DemuSteps 加积分）。
// 抽象成接口是为了能换实现、也方便单测里做假实现。
type Pusher interface {
	Push(ctx context.Context, path string, payload PushPayload) error
}

// PushPayload 是推给业务方的全部信息：金额、积分、谁买的。
// Attach 由下单方自定义（DemuSteps 塞的是 {"user_id":123,"sku":"p30"}）。
type PushPayload struct {
	OutTradeNo  string `json:"out_trade_no"`
	ProductID   int64  `json:"product_id"`
	ProductName string `json:"product_name"`
	Qty         int    `json:"qty"`
	Points      int    `json:"points"`
	AmountCents int64  `json:"amount_cents"`
	Attach      string `json:"attach"`
	TradeNo     string `json:"trade_no"`
	PaidAt      string `json:"paid_at"`
	Timestamp   int64  `json:"timestamp"`

	// Action 只有两种：空/"credit" 是入账，revoke 是退款冲正扣回。
	Action string `json:"action,omitempty"`
	Reason string `json:"reason,omitempty"`
}

// NormalizeAttach 把「被多包了一层的 JSON」解开，只留最里面的对象文本。
// 历史原因：业务方曾把 attach 当字符串传，被原样存成 "{\"user_id\":5}"，
// 老单子也要能正常入账，所以读的时候兜一层，最多解三层，解不开就原样返回。
func NormalizeAttach(raw string) string {
	s := strings.TrimSpace(raw)
	for i := 0; i < 3; i++ {
		if s == "" || s == "null" {
			return ""
		}
		if !strings.HasPrefix(s, `"`) {
			break
		}
		var inner string
		if err := json.Unmarshal([]byte(s), &inner); err != nil {
			return raw
		}
		s = strings.TrimSpace(inner)
	}
	if !json.Valid([]byte(s)) {
		return raw
	}
	return s
}

// HTTPPusher 用 HMAC-SHA256 签名推送，业务方验签后才认。
type HTTPPusher struct {
	BaseURL string
	Default string // 商品没配 push_path 时用的默认路径
	Secret  string
	Client  *http.Client
}

func (p *HTTPPusher) Push(ctx context.Context, path string, body PushPayload) error {
	if strings.TrimSpace(p.Secret) == "" {
		return errors.New("未配置 DEMUPAY_PUSH_SECRET，无法推送")
	}
	if path == "" {
		path = p.Default
	}
	if path == "" {
		return errors.New("没有推送目标路径")
	}
	url := strings.TrimRight(p.BaseURL, "/") + "/" + strings.TrimLeft(path, "/")

	body.Timestamp = time.Now().Unix()
	raw, err := json.Marshal(body)
	if err != nil {
		return err
	}

	mac := hmac.New(sha256.New, []byte(p.Secret))
	mac.Write(raw)
	sig := hex.EncodeToString(mac.Sum(nil))

	client := p.Client
	if client == nil {
		client = &http.Client{Timeout: 10 * time.Second}
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, url, bytes.NewReader(raw))
	if err != nil {
		return err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("X-Demupay-Signature", sig)

	resp, err := client.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	respBody, _ := io.ReadAll(io.LimitReader(resp.Body, 4096))
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return fmt.Errorf("推送返回 %d: %s", resp.StatusCode, strings.TrimSpace(string(respBody)))
	}
	return nil
}

// SetPusher 注入推送实现（main 里装配，未配置则为 nil，积分订单只会停在 pending）。
func (s *Service) SetPusher(p Pusher) { s.pusher = p }

// SetRevokePath 设置退款冲正的默认路径（业务方自己的扣回接口）。
func (s *Service) SetRevokePath(path string) { s.revokePath = path }

// RevokePoints 退款后通知业务方把已入账的积分扣回去。
// 钱先退、账后冲：冲正失败不回滚退款，只记 revoke_error，后台可重试。
func (s *Service) RevokePoints(ctx context.Context, outTradeNo, reason string) error {
	o, err := s.GetOrder(ctx, outTradeNo)
	if err != nil {
		return err
	}
	if o.Kind != "points" {
		return nil
	}
	if o.PushStatus != PushOK {
		return fmt.Errorf("订单 %s 未入账，无需扣回", outTradeNo)
	}
	if o.RevokeStatus == PushOK {
		return nil
	}
	if s.pusher == nil {
		return errors.New("未配置推送目标")
	}
	if reason == "" {
		reason = "订单退款冲正"
	}

	payload := PushPayload{
		OutTradeNo:  o.OutTradeNo,
		ProductID:   o.ProductID,
		ProductName: o.ProductName,
		Qty:         o.Qty,
		Points:      o.PointsPerUnit * o.Qty,
		AmountCents: o.AmountCents,
		Attach:      NormalizeAttach(o.Attach),
		PaidAt:      o.PaidAt,
		Action:      "revoke",
		Reason:      reason,
	}
	if err := s.pusher.Push(ctx, s.revokePath, payload); err != nil {
		msg := err.Error()
		if len(msg) > 300 {
			msg = msg[:300]
		}
		_, _ = s.db.ExecContext(ctx,
			`UPDATE orders SET revoke_status=?, revoke_attempts=revoke_attempts+1, revoke_error=? WHERE out_trade_no=?`,
			PushFailed, msg, outTradeNo)
		return err
	}
	_, err = s.db.ExecContext(ctx,
		`UPDATE orders SET revoke_status=?, revoke_attempts=revoke_attempts+1, revoke_error='' WHERE out_trade_no=?`,
		PushOK, outTradeNo)
	if err == nil {
		log.Printf("冲正: %s 已通知业务方扣回 %d 积分", outTradeNo, payload.Points)
	}
	return err
}

// PushOrder 把一张已付款的积分订单推给业务方，成功则 push_status=ok。
// 幂等：业务方按 out_trade_no 去重；本地在 ok 之后不再重复推。
func (s *Service) PushOrder(ctx context.Context, outTradeNo string) error {
	o, err := s.GetOrder(ctx, outTradeNo)
	if err != nil {
		return err
	}
	if o.Kind != "points" {
		return nil
	}
	if o.PushStatus == PushOK {
		return nil
	}
	if o.Status != StatusDelivered {
		return fmt.Errorf("订单 %s 状态 %s，未到可入账状态", outTradeNo, o.Status)
	}
	if s.pusher == nil {
		return errors.New("未配置推送目标")
	}

	var path string
	if err := s.db.QueryRowContext(ctx,
		`SELECT COALESCE(push_path,'') FROM products WHERE id=?`, o.ProductID).Scan(&path); err != nil {
		if !errors.Is(err, sql.ErrNoRows) {
			return err
		}
	}

	payload := PushPayload{
		OutTradeNo:  o.OutTradeNo,
		ProductID:   o.ProductID,
		ProductName: o.ProductName,
		Qty:         o.Qty,
		Points:      o.PointsPerUnit * o.Qty,
		AmountCents: o.AmountCents,
		Attach:      NormalizeAttach(o.Attach),
		TradeNo:     "",
		PaidAt:      o.PaidAt,
	}

	if err := s.pusher.Push(ctx, path, payload); err != nil {
		msg := err.Error()
		if len(msg) > 300 {
			msg = msg[:300]
		}
		_, _ = s.db.ExecContext(ctx,
			`UPDATE orders SET push_status=?, push_attempts=push_attempts+1, push_error=? WHERE out_trade_no=?`,
			PushFailed, msg, outTradeNo)
		return err
	}

	_, err = s.db.ExecContext(ctx,
		`UPDATE orders SET push_status=?, push_attempts=push_attempts+1, push_error='' WHERE out_trade_no=?`,
		PushOK, outTradeNo)
	if err == nil {
		log.Printf("推送: %s 积分 %d 已交给业务方入账", outTradeNo, payload.Points)
	}
	return err
}

// RetryPushes 重推未成功的积分订单。支付宝那边钱已经收了，
// 这笔积分必须最终到账，所以重试次数给到 10 次（30 秒一轮，约 5 分钟）。
func (s *Service) RetryPushes(ctx context.Context) int {
	if s.pusher == nil {
		return 0
	}
	rows, err := s.db.QueryContext(ctx,
		`SELECT o.out_trade_no FROM orders o
		 WHERE o.status=? AND o.push_status IN (?,?) AND o.push_attempts < 10
		 ORDER BY o.id LIMIT 20`, StatusDelivered, PushPending, PushFailed)
	if err != nil {
		log.Printf("推送: 查询待重试订单失败: %v", err)
		return 0
	}
	var list []string
	for rows.Next() {
		var no string
		if err := rows.Scan(&no); err == nil {
			list = append(list, no)
		}
	}
	rows.Close()

	ok := 0
	for _, no := range list {
		if err := s.PushOrder(ctx, no); err != nil {
			log.Printf("推送: 重试 %s 仍失败: %v", no, err)
			continue
		}
		ok++
	}
	if ok > 0 {
		log.Printf("推送: 重试成功 %d/%d 笔", ok, len(list))
	}
	return ok
}

var _ = store.Now
