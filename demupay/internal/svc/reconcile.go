package svc

import (
	"context"
	"database/sql"
	"errors"
	"log"
	"time"

	"github.com/wjx2951874/demupay/internal/store"
)

// Reconcile 扫两遍：
//  1. 未过期的 pending 订单逐个查通道，已付就走发卡（回调丢了也能救回来）
//  2. 已过期的 pending 订单统一关单，释放预锁的卡密
func (s *Service) Reconcile(ctx context.Context) (rescued int, closed int) {
	now := store.TS(s.nowFn())

	rows, err := s.db.QueryContext(ctx,
		`SELECT out_trade_no FROM orders WHERE status=? AND expires_at > ? ORDER BY id LIMIT 100`,
		StatusPending, now)
	if err != nil {
		log.Printf("reconcile: 查询待对账订单失败: %v", err)
		return 0, 0
	}
	var pending []string
	for rows.Next() {
		var no string
		if err := rows.Scan(&no); err == nil {
			pending = append(pending, no)
		}
	}
	rows.Close()

	for _, no := range pending {
		q, err := s.pay.Query(ctx, no)
		if err != nil {
			log.Printf("reconcile: 查询 %s 失败: %v", no, err)
			continue
		}
		if q == nil || !q.Paid {
			continue
		}
		if _, err := s.Fulfill(ctx, no, q.TradeNo, q.AmountCents, "reconcile"); err != nil {
			if errors.Is(err, ErrAmountMismatch) {
				log.Printf("reconcile: 金额不一致，需人工核单: %s", no)
				continue
			}
			log.Printf("reconcile: 补发 %s 失败: %v", no, err)
			continue
		}
		rescued++
		log.Printf("reconcile: 补发成功 %s（回调未到，对账兜底）", no)
	}

	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		log.Printf("reconcile: 开启事务失败: %v", err)
		return rescued, 0
	}
	defer tx.Rollback()

	res, err := tx.ExecContext(ctx,
		`UPDATE cards SET status='unsold', order_id=NULL, locked_at=NULL
		 WHERE status='locked' AND order_id IN (SELECT id FROM orders WHERE status=? AND expires_at <= ?)`,
		StatusPending, now)
	if err != nil {
		log.Printf("reconcile: 释放卡密失败: %v", err)
		return rescued, 0
	}
	released, _ := res.RowsAffected()

	upd, err := tx.ExecContext(ctx,
		`UPDATE orders SET status=? WHERE status=? AND expires_at <= ?`, StatusClosed, StatusPending, now)
	if err != nil {
		log.Printf("reconcile: 关单失败: %v", err)
		return rescued, 0
	}
	closedN, _ := upd.RowsAffected()
	if err := tx.Commit(); err != nil {
		log.Printf("reconcile: 提交失败: %v", err)
		return rescued, 0
	}
	if released > 0 {
		log.Printf("reconcile: 释放了 %d 张卡密，关闭 %d 个订单", released, closedN)
	}
	return rescued, int(closedN)
}

// RunReconcileLoop 后台常驻，随 ctx 退出。
func (s *Service) RunReconcileLoop(ctx context.Context, every time.Duration) {
	if every <= 0 {
		every = 30 * time.Second
	}
	tk := time.NewTicker(every)
	defer tk.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-tk.C:
			func() {
				defer func() {
					if r := recover(); r != nil {
						log.Printf("reconcile: panic 已恢复: %v", r)
					}
				}()
				s.Reconcile(ctx)
				// 积分订单：钱收了但推送没成功，必须重试到入账为止。
				s.RetryPushes(ctx)
			}()
		}
	}
}

var _ = sql.ErrNoRows
