package pay

import "context"

// CreateReq 预下单请求。金额一律用「分」传递，避免浮点误差。
type CreateReq struct {
	OutTradeNo  string
	AmountCents int64
	Subject     string
	NotifyURL   string
	ReturnURL   string
	// Timeout 支付超时（如 "15m"）：传给支付宝，让支付宝那边和本地同时关单，
	// 否则本地 15 分钟关单、支付宝二维码还能扫 2 小时，用户会付到一张「已关闭」的单子。
	Timeout string
}

type CreateResp struct {
	QRCode string
	PayURL string
}

type QueryResp struct {
	Paid        bool
	Closed      bool
	TradeNo     string
	AmountCents int64
}

// Notify 是验签通过后的异步通知。
type Notify struct {
	OutTradeNo  string
	TradeNo     string
	AmountCents int64
	Success     bool
	AppID       string
	SellerID    string
	Raw         string
}

// Provider 是支付通道的最小接口。新增通道只需要实现这五个方法。
type Provider interface {
	Name() string
	Create(ctx context.Context, req CreateReq) (*CreateResp, error)
	Query(ctx context.Context, outTradeNo string) (*QueryResp, error)
	ParseNotify(ctx context.Context, rawBody string) (*Notify, error)
	Close(ctx context.Context, outTradeNo string) error
	Refund(ctx context.Context, outTradeNo, refundNo string, amountCents int64, reason string) error
}
