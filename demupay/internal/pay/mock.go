package pay

import (
	"context"
	"fmt"
	"sync"
)

// Mock 是本地联调和单元测试用的假通道：不发真实请求，手动标记支付。
type Mock struct {
	mu   sync.Mutex
	paid map[string]int64
}

func NewMock() *Mock {
	return &Mock{paid: map[string]int64{}}
}

func (m *Mock) Name() string { return "mock" }

func (m *Mock) Create(ctx context.Context, req CreateReq) (*CreateResp, error) {
	if req.OutTradeNo == "" {
		return nil, fmt.Errorf("mock: out_trade_no 为空")
	}
	return &CreateResp{QRCode: "https://qr.alipay.com/mock/" + req.OutTradeNo}, nil
}

func (m *Mock) Query(ctx context.Context, outTradeNo string) (*QueryResp, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	cents, ok := m.paid[outTradeNo]
	if !ok {
		return &QueryResp{}, nil
	}
	return &QueryResp{Paid: true, TradeNo: "MOCK" + outTradeNo, AmountCents: cents}, nil
}

func (m *Mock) ParseNotify(ctx context.Context, rawBody string) (*Notify, error) {
	return nil, fmt.Errorf("mock: 不支持真实回调，请用 /api/dev/pay/{no}")
}

func (m *Mock) Close(ctx context.Context, outTradeNo string) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	delete(m.paid, outTradeNo)
	return nil
}

func (m *Mock) Refund(ctx context.Context, outTradeNo, refundNo string, amountCents int64, reason string) error {
	return nil
}

// MarkPaid 仅供开发环境模拟付款成功。
func (m *Mock) MarkPaid(outTradeNo string, cents int64) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.paid[outTradeNo] = cents
}
