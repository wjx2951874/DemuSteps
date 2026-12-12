package svc

import (
	"context"
	"errors"
	"sync"
	"testing"
	"time"
)

// fakePusher 记录收到几次推送，可控制前几次失败。
type fakePusher struct {
	mu    sync.Mutex
	calls []PushPayload
	failN int
}

func (f *fakePusher) Push(ctx context.Context, path string, p PushPayload) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.failN > 0 {
		f.failN--
		return errors.New("上游 502")
	}
	f.calls = append(f.calls, p)
	return nil
}

func (f *fakePusher) count() int {
	f.mu.Lock()
	defer f.mu.Unlock()
	return len(f.calls)
}

// 积分商品：下单不锁卡密、付款后推送一次、重复回调不重复推。
func TestPointsOrderPushesOnce(t *testing.T) {
	s, mock := newTestSvc(t)
	ctx := context.Background()

	pusher := &fakePusher{}
	s.SetPusher(pusher)

	id, err := s.CreateProductFull(ctx, ProductInput{
		Name: "30 积分", PriceCents: 600, MaxPerOrder: 5, Kind: "points", PointsPerUnit: 30,
	})
	if err != nil {
		t.Fatalf("创建积分商品失败: %v", err)
	}

	o, err := s.CreateServerOrder(ctx, id, 2, `{"user_id":7}`, "u7")
	if err != nil {
		t.Fatalf("服务端下单失败: %v", err)
	}
	if o.Status != StatusPending {
		t.Fatalf("新订单应为 pending，实际 %s", o.Status)
	}

	mock.MarkPaid(o.OutTradeNo, o.AmountCents)
	res, err := s.RefreshOrder(ctx, o.OutTradeNo)
	if err != nil {
		t.Fatalf("刷新订单失败: %v", err)
	}
	if res.Status != StatusDelivered {
		t.Fatalf("积分订单应直接 delivered，实际 %s", res.Status)
	}

	// 推送是异步 goroutine，等它落地。
	deadline := time.Now().Add(3 * time.Second)
	for time.Now().Before(deadline) && pusher.count() == 0 {
		time.Sleep(20 * time.Millisecond)
	}
	if pusher.count() != 1 {
		t.Fatalf("应推送 1 次，实际 %d", pusher.count())
	}
	got := pusher.calls[0]
	if got.Points != 60 || got.AmountCents != 1200 {
		t.Fatalf("推送内容不对: points=%d amount=%d", got.Points, got.AmountCents)
	}
	if got.Attach != `{"user_id":7}` {
		t.Fatalf("attach 应原样透传，实际 %q", got.Attach)
	}

	// 重复回调：状态已是 delivered，不能再次推送。
	if _, err := s.Fulfill(ctx, o.OutTradeNo, "trade-x", o.AmountCents, "notify"); err != nil {
		t.Fatalf("重复发货不应报错: %v", err)
	}
	time.Sleep(200 * time.Millisecond)
	if pusher.count() != 1 {
		t.Fatalf("重复回调不应重复推送，实际 %d", pusher.count())
	}

	after, _ := s.GetOrder(ctx, o.OutTradeNo)
	if after.PushStatus != PushOK {
		t.Fatalf("push_status 应为 ok，实际 %s", after.PushStatus)
	}
}

// 推送失败要留 failed 状态，下一轮对账能补推成功。
func TestPointsPushRetry(t *testing.T) {
	s, mock := newTestSvc(t)
	ctx := context.Background()

	pusher := &fakePusher{failN: 1}
	s.SetPusher(pusher)

	id, _ := s.CreateProductFull(ctx, ProductInput{
		Name: "10 积分", PriceCents: 250, Kind: "points", PointsPerUnit: 10,
	})
	o, err := s.CreateServerOrder(ctx, id, 1, `{"user_id":9}`, "")
	if err != nil {
		t.Fatalf("下单失败: %v", err)
	}
	mock.MarkPaid(o.OutTradeNo, o.AmountCents)
	if _, err := s.RefreshOrder(ctx, o.OutTradeNo); err != nil {
		t.Fatalf("刷新失败: %v", err)
	}

	deadline := time.Now().Add(3 * time.Second)
	for time.Now().Before(deadline) {
		cur, _ := s.GetOrder(ctx, o.OutTradeNo)
		if cur.PushStatus == PushFailed {
			break
		}
		time.Sleep(20 * time.Millisecond)
	}
	cur, _ := s.GetOrder(ctx, o.OutTradeNo)
	if cur.PushStatus != PushFailed {
		t.Fatalf("首次推送失败应记 failed，实际 %s", cur.PushStatus)
	}

	if n := s.RetryPushes(ctx); n != 1 {
		t.Fatalf("重试应成功 1 笔，实际 %d", n)
	}
	cur, _ = s.GetOrder(ctx, o.OutTradeNo)
	if cur.PushStatus != PushOK {
		t.Fatalf("重试后应 ok，实际 %s", cur.PushStatus)
	}
	if pusher.count() != 1 {
		t.Fatalf("业务方应只收到 1 次成功推送，实际 %d", pusher.count())
	}
}

// 卡密商品不受影响：仍然按库存发货，推送状态保持空。
func TestCardOrderUntouched(t *testing.T) {
	s, mock := newTestSvc(t)
	ctx := context.Background()
	s.SetPusher(&fakePusher{})

	id := seedProduct(t, s, 100, 1)
	o, err := s.CreateOrder(ctx, id, 1, "a@b.c")
	if err != nil {
		t.Fatalf("下单失败: %v", err)
	}
	mock.MarkPaid(o.OutTradeNo, o.AmountCents)
	res, err := s.RefreshOrder(ctx, o.OutTradeNo)
	if err != nil {
		t.Fatalf("刷新失败: %v", err)
	}
	if res.Status != StatusDelivered {
		t.Fatalf("卡密订单应 delivered，实际 %s", res.Status)
	}
	if res.PushStatus != PushNone {
		t.Fatalf("卡密订单不该有推送状态，实际 %q", res.PushStatus)
	}
}
