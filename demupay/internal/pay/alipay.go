package pay

import (
	"context"
	"fmt"
	"math"
	"net/url"
	"strconv"
	"strings"
	"sync"

	"github.com/smartwalle/alipay/v3"
)

const alipayProductCodePreCreate = "FACE_TO_FACE_PAYMENT"

type AlipayConfig struct {
	AppID      string
	PrivateKey string
	PublicKey  string
	Sandbox    bool
	NotifyURL  string
	ReturnURL  string
}

// Alipay 走当面付（FACE_TO_FACE_PAYMENT）预下单，拿到可扫码/可唤起 App 的动态二维码。
type Alipay struct {
	cfg AlipayConfig

	mu     sync.Mutex
	client *alipay.Client
}

func NewAlipay(cfg AlipayConfig) (*Alipay, error) {
	if cfg.AppID == "" || cfg.PrivateKey == "" || cfg.PublicKey == "" {
		return nil, fmt.Errorf("alipay: appId/privateKey/publicKey 均不能为空")
	}
	return &Alipay{cfg: cfg}, nil
}

func (a *Alipay) Name() string { return "alipay" }

func (a *Alipay) clientOrInit() (*alipay.Client, error) {
	a.mu.Lock()
	defer a.mu.Unlock()
	if a.client != nil {
		return a.client, nil
	}
	// 第三个参数 isProduction：!Sandbox 才是生产环境。
	c, err := alipay.New(a.cfg.AppID, a.cfg.PrivateKey, !a.cfg.Sandbox)
	if err != nil {
		return nil, fmt.Errorf("alipay: 初始化客户端失败: %w", err)
	}
	if err := c.LoadAliPayPublicKey(a.cfg.PublicKey); err != nil {
		return nil, fmt.Errorf("alipay: 加载支付宝公钥失败: %w", err)
	}
	a.client = c
	return c, nil
}

func (a *Alipay) Create(ctx context.Context, req CreateReq) (*CreateResp, error) {
	c, err := a.clientOrInit()
	if err != nil {
		return nil, err
	}
	notify := req.NotifyURL
	if notify == "" {
		notify = a.cfg.NotifyURL
	}

	// TradePreCreate 内嵌了 Trade，字段只能逐个赋值，不能在内嵌结构体字面量里直接写。
	param := alipay.TradePreCreate{}
	param.OutTradeNo = req.OutTradeNo
	param.TotalAmount = yuan(req.AmountCents)
	param.Subject = req.Subject
	param.ProductCode = alipayProductCodePreCreate
	param.NotifyURL = notify
	param.GoodsType = "0" // 0 = 虚拟类商品，卡密正属于这一类
	if t := strings.TrimSpace(req.Timeout); t != "" {
		// 官方默认是 3 小时才关单，不传就会出现「本地 15 分钟关了、码还能付」。
		// 传了 timeout_express 后，支付宝到点即关闭交易，再扫码会提示已关闭。
		param.TimeoutExpress = t
	}

	rsp, err := c.TradePreCreate(ctx, param)
	if err != nil {
		return nil, fmt.Errorf("alipay: TradePreCreate 调用失败: %w", err)
	}
	if rsp == nil {
		return nil, fmt.Errorf("alipay: TradePreCreate 返回为空")
	}
	if rsp.IsFailure() {
		return nil, fmt.Errorf("alipay: TradePreCreate 被拒绝: %s", rsp.Error.Error())
	}
	qr := strings.TrimSpace(rsp.QRCode)
	if qr == "" {
		return nil, fmt.Errorf("alipay: TradePreCreate 未返回 qr_code（应用是否已开通当面付？）")
	}
	return &CreateResp{QRCode: qr}, nil
}

func (a *Alipay) Query(ctx context.Context, outTradeNo string) (*QueryResp, error) {
	c, err := a.clientOrInit()
	if err != nil {
		return nil, err
	}
	rsp, err := c.TradeQuery(ctx, alipay.TradeQuery{OutTradeNo: outTradeNo})
	if err != nil {
		if strings.Contains(err.Error(), "ACQ.TRADE_NOT_EXIST") {
			return &QueryResp{}, nil
		}
		return nil, fmt.Errorf("alipay: TradeQuery 失败: %w", err)
	}
	out := &QueryResp{TradeNo: rsp.TradeNo}
	switch rsp.TradeStatus {
	case alipay.TradeStatusSuccess, alipay.TradeStatusFinished:
		out.Paid = true
	case alipay.TradeStatusClosed:
		out.Closed = true
	}
	if out.Paid {
		cents, err := centsFromYuan(rsp.TotalAmount)
		if err != nil {
			return nil, fmt.Errorf("alipay: 解析 total_amount(%q) 失败: %w", rsp.TotalAmount, err)
		}
		out.AmountCents = cents
	}
	return out, nil
}

func (a *Alipay) ParseNotify(ctx context.Context, rawBody string) (*Notify, error) {
	c, err := a.clientOrInit()
	if err != nil {
		return nil, err
	}
	values, err := url.ParseQuery(rawBody)
	if err != nil {
		return nil, fmt.Errorf("alipay: 通知体解析失败: %w", err)
	}
	n, err := c.DecodeNotification(ctx, values)
	if err != nil {
		return nil, fmt.Errorf("alipay: 通知验签失败: %w", err)
	}
	cents, err := centsFromYuan(n.TotalAmount)
	if err != nil {
		return nil, fmt.Errorf("alipay: 通知金额解析失败: %w", err)
	}
	return &Notify{
		OutTradeNo:  n.OutTradeNo,
		TradeNo:     n.TradeNo,
		AmountCents: cents,
		Success:     n.TradeStatus == alipay.TradeStatusSuccess || n.TradeStatus == alipay.TradeStatusFinished,
		AppID:       n.AppId,
		SellerID:    values.Get("seller_id"),
		Raw:         rawBody,
	}, nil
}

func (a *Alipay) Close(ctx context.Context, outTradeNo string) error {
	c, err := a.clientOrInit()
	if err != nil {
		return err
	}
	if _, err := c.TradeClose(ctx, alipay.TradeClose{OutTradeNo: outTradeNo}); err != nil {
		if strings.Contains(err.Error(), "ACQ.TRADE_NOT_EXIST") {
			return nil
		}
		return fmt.Errorf("alipay: 关单失败: %w", err)
	}
	return nil
}

func (a *Alipay) Refund(ctx context.Context, outTradeNo, refundNo string, amountCents int64, reason string) error {
	c, err := a.clientOrInit()
	if err != nil {
		return err
	}
	rsp, err := c.TradeRefund(ctx, alipay.TradeRefund{
		OutTradeNo:   outTradeNo,
		RefundAmount: yuan(amountCents),
		RefundReason: reason,
		OutRequestNo: refundNo,
	})
	if err != nil {
		return fmt.Errorf("alipay: 退款失败: %w", err)
	}
	if rsp.FundChange != "Y" {
		return fmt.Errorf("alipay: 退款未确认到账, fund_change=%s", rsp.FundChange)
	}
	return nil
}

// yuan 把「分」格式化成支付宝要求的两位小数字符串。
func yuan(cents int64) string {
	neg := ""
	if cents < 0 {
		neg = "-"
		cents = -cents
	}
	return fmt.Sprintf("%s%d.%02d", neg, cents/100, cents%100)
}

func centsFromYuan(s string) (int64, error) {
	s = strings.TrimSpace(s)
	if s == "" {
		return 0, fmt.Errorf("金额为空")
	}
	f, err := strconv.ParseFloat(s, 64)
	if err != nil {
		return 0, err
	}
	return int64(math.Round(f * 100)), nil
}
