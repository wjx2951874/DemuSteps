package svc

import (
	"context"
	"errors"
	"path/filepath"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/wjx2951874/demupay/internal/cipher"
	"github.com/wjx2951874/demupay/internal/pay"
	"github.com/wjx2951874/demupay/internal/store"
)

func newTestSvc(t *testing.T) (*Service, *pay.Mock) {
	t.Helper()
	db, err := store.Open(filepath.Join(t.TempDir(), "test.db"))
	if err != nil {
		t.Fatalf("打开测试库失败: %v", err)
	}
	t.Cleanup(func() { _ = db.Close() })

	box, err := cipher.New([]byte("0123456789abcdef0123456789abcdef"))
	if err != nil {
		t.Fatalf("初始化加密失败: %v", err)
	}
	mock := pay.NewMock()
	return New(db, mock, box, 15*time.Minute), mock
}

func seedProduct(t *testing.T, s *Service, price int64, cards int) int64 {
	t.Helper()
	ctx := context.Background()
	id, err := s.CreateProduct(ctx, "测试卡密", "单元测试商品", price, 10)
	if err != nil {
		t.Fatalf("创建商品失败: %v", err)
	}
	secrets := make([]string, 0, cards)
	for i := 0; i < cards; i++ {
		secrets = append(secrets, "CARD-"+time.Now().Format("150405.000000")+"-"+string(rune('A'+i)))
	}
	n, err := s.ImportCards(ctx, id, secrets)
	if err != nil {
		t.Fatalf("导入卡密失败: %v", err)
	}
	if n != cards {
		t.Fatalf("导入卡密数量不符: got=%d want=%d", n, cards)
	}
	return id
}

// 预锁必须是原子的：库存不足时直接拒绝，不能发出半单。
func TestCreateOrderPreventsOversell(t *testing.T) {
	s, _ := newTestSvc(t)
	ctx := context.Background()
	pid := seedProduct(t, s, 500, 2)

	if _, err := s.CreateOrder(ctx, pid, 2, "a@example.com"); err != nil {
		t.Fatalf("首单应成功: %v", err)
	}
	if _, err := s.CreateOrder(ctx, pid, 1, "b@example.com"); !errors.Is(err, ErrOutOfStock) {
		t.Fatalf("库存耗尽应报 ErrOutOfStock，实际: %v", err)
	}

	ps, err := s.ListProducts(ctx, true)
	if err != nil {
		t.Fatal(err)
	}
	if ps[0].Stock != 0 {
		t.Fatalf("剩余库存应为 0，实际 %d", ps[0].Stock)
	}
}

// 并发打进来的回调/轮询只能发一次货。
func TestFulfillIsIdempotent(t *testing.T) {
	s, _ := newTestSvc(t)
	ctx := context.Background()
	pid := seedProduct(t, s, 300, 3)

	order, err := s.CreateOrder(ctx, pid, 3, "c@example.com")
	if err != nil {
		t.Fatalf("下单失败: %v", err)
	}

	var delivered, already int64
	var wg sync.WaitGroup
	for i := 0; i < 20; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			res, err := s.Fulfill(ctx, order.OutTradeNo, "TRADE-1", order.AmountCents, "test")
			if err != nil {
				t.Errorf("并发发货报错: %v", err)
				return
			}
			if res.Already {
				atomic.AddInt64(&already, 1)
				return
			}
			if res.Delivered {
				atomic.AddInt64(&delivered, 1)
			}
		}()
	}
	wg.Wait()

	if delivered != 1 {
		t.Fatalf("应当只有一次真正发货，实际 %d 次", delivered)
	}
	if already != 19 {
		t.Fatalf("其余应判为重复，实际 %d 次", already)
	}

	final, err := s.GetOrder(ctx, order.OutTradeNo)
	if err != nil {
		t.Fatal(err)
	}
	if final.Status != StatusDelivered {
		t.Fatalf("最终状态应为 delivered，实际 %s", final.Status)
	}

	d, err := s.TakeDelivery(ctx, order.OutTradeNo, final.DeliveryToken)
	if err != nil {
		t.Fatalf("取卡密失败: %v", err)
	}
	if len(d.Secrets) != 3 {
		t.Fatalf("应发 3 张卡密，实际 %d", len(d.Secrets))
	}
}

// 少付一分钱都不能发货。
func TestFulfillRejectsAmountMismatch(t *testing.T) {
	s, _ := newTestSvc(t)
	ctx := context.Background()
	pid := seedProduct(t, s, 1000, 1)

	order, err := s.CreateOrder(ctx, pid, 1, "")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := s.Fulfill(ctx, order.OutTradeNo, "T", order.AmountCents-1, "test"); !errors.Is(err, ErrAmountMismatch) {
		t.Fatalf("应报 ErrAmountMismatch，实际: %v", err)
	}

	o, _ := s.GetOrder(ctx, order.OutTradeNo)
	if o.Status != StatusPending {
		t.Fatalf("金额不符时订单应保持 pending，实际 %s", o.Status)
	}
}

// 交付链接必须有正确 token，且订单未发货时拒绝。
func TestTakeDeliveryGuards(t *testing.T) {
	s, _ := newTestSvc(t)
	ctx := context.Background()
	pid := seedProduct(t, s, 100, 1)

	order, err := s.CreateOrder(ctx, pid, 1, "")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := s.TakeDelivery(ctx, order.OutTradeNo, "whatever"); !errors.Is(err, ErrNotDelivered) {
		t.Fatalf("未发货应报 ErrNotDelivered，实际: %v", err)
	}

	if _, err := s.Fulfill(ctx, order.OutTradeNo, "T", order.AmountCents, "test"); err != nil {
		t.Fatal(err)
	}
	if _, err := s.TakeDelivery(ctx, order.OutTradeNo, "wrong-token"); !errors.Is(err, ErrBadToken) {
		t.Fatalf("错误 token 应报 ErrBadToken，实际: %v", err)
	}
}

// 超时未付要释放预锁的卡密，避免库存被永久占死。
func TestReconcileReleasesExpiredOrders(t *testing.T) {
	s, _ := newTestSvc(t)
	s.ttl = time.Millisecond
	ctx := context.Background()
	pid := seedProduct(t, s, 200, 1)

	if _, err := s.CreateOrder(ctx, pid, 1, ""); err != nil {
		t.Fatal(err)
	}
	time.Sleep(5 * time.Millisecond)

	s.Reconcile(ctx)

	ps, err := s.ListProducts(ctx, true)
	if err != nil {
		t.Fatal(err)
	}
	if ps[0].Stock != 1 {
		t.Fatalf("关单后库存应恢复为 1，实际 %d", ps[0].Stock)
	}
}

// 回调丢了也能靠主动对账把货补发出去。
func TestReconcileRescuesPaidOrder(t *testing.T) {
	s, mock := newTestSvc(t)
	ctx := context.Background()
	pid := seedProduct(t, s, 400, 1)

	order, err := s.CreateOrder(ctx, pid, 1, "")
	if err != nil {
		t.Fatal(err)
	}
	mock.MarkPaid(order.OutTradeNo, order.AmountCents)

	rescued, _ := s.Reconcile(ctx)
	if rescued != 1 {
		t.Fatalf("应救回 1 单，实际 %d", rescued)
	}

	o, err := s.GetOrder(ctx, order.OutTradeNo)
	if err != nil {
		t.Fatal(err)
	}
	if o.Status != StatusDelivered {
		t.Fatalf("对账后应已发货，实际 %s", o.Status)
	}
}
