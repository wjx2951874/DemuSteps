package main

import (
	"context"
	"errors"
	"log"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"github.com/wjx2951874/demupay/internal/api"
	"github.com/wjx2951874/demupay/internal/cipher"
	"github.com/wjx2951874/demupay/internal/config"
	"github.com/wjx2951874/demupay/internal/pay"
	"github.com/wjx2951874/demupay/internal/store"
	"github.com/wjx2951874/demupay/internal/svc"
)

func main() {
	log.SetFlags(log.LstdFlags | log.Lmsgprefix)
	log.SetPrefix("[demupay] ")

	cfg, err := config.Load()
	if err != nil {
		log.Fatalf("配置错误: %v", err)
	}
	for _, w := range cfg.InsecureDefaults() {
		log.Printf("⚠ 警告: %s", w)
	}

	db, err := store.Open(cfg.DBPath)
	if err != nil {
		log.Fatalf("打开数据库失败: %v", err)
	}
	defer db.Close()

	box, err := cipher.New(cfg.EncKey)
	if err != nil {
		log.Fatalf("初始化卡密加密失败: %v", err)
	}

	var provider pay.Provider
	switch cfg.Provider {
	case "alipay":
		provider, err = pay.NewAlipay(pay.AlipayConfig{
			AppID:      cfg.AlipayAppID,
			PrivateKey: cfg.AlipayPrivateKey,
			PublicKey:  cfg.AlipayPublicKey,
			Sandbox:    cfg.AlipaySandbox,
			NotifyURL:  cfg.AlipayNotifyURL,
			ReturnURL:  cfg.AlipayReturnURL,
		})
		if err != nil {
			log.Fatalf("初始化支付宝通道失败: %v", err)
		}
	case "mock":
		provider = pay.NewMock()
		log.Printf("⚠ 当前使用 mock 支付通道，仅用于本地联调")
	}
	log.Printf("支付通道: %s | 生产环境: %v", provider.Name(), !cfg.AlipaySandbox)

	service := svc.New(db, provider, box, cfg.OrderTTL)

	// 积分商品：付款后把积分推给业务方（DemuSteps）。
	if cfg.PushBaseURL != "" && cfg.PushSecret != "" {
		service.SetPusher(&svc.HTTPPusher{
			BaseURL: cfg.PushBaseURL,
			Default: cfg.PushPath,
			Secret:  cfg.PushSecret,
			Client:  &http.Client{Timeout: 10 * time.Second},
		})
		service.SetRevokePath(cfg.RevokePath)
		log.Printf("积分推送目标: %s%s（冲正 %s）", cfg.PushBaseURL, cfg.PushPath, cfg.RevokePath)
	} else {
		log.Printf("⚠ 未配置积分推送（DEMUPAY_PUSH_BASE_URL/SECRET），积分订单会停在待入账")
	}
	if cfg.ServerSecret == "" {
		log.Printf("⚠ 未配置 DEMUPAY_SERVER_SECRET，业务方下单接口关闭")
	}

	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()

	go service.RunReconcileLoop(ctx, cfg.ReconcileEvery)

	srv := &http.Server{
		Addr:              cfg.Addr,
		Handler:           api.New(service, cfg).Routes(),
		ReadHeaderTimeout: 10 * time.Second,
		ReadTimeout:       30 * time.Second,
		WriteTimeout:      30 * time.Second,
		IdleTimeout:       60 * time.Second,
	}

	go func() {
		log.Printf("监听 %s | 回调地址 %s", cfg.Addr, cfg.AlipayNotifyURL)
		if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			log.Fatalf("HTTP 服务异常: %v", err)
		}
	}()

	stop := make(chan os.Signal, 1)
	signal.Notify(stop, syscall.SIGINT, syscall.SIGTERM)
	<-stop

	log.Printf("收到退出信号，开始优雅关闭…")
	cancel()
	shutdownCtx, shutdownCancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer shutdownCancel()
	if err := srv.Shutdown(shutdownCtx); err != nil {
		log.Printf("关闭异常: %v", err)
	}
	log.Printf("已退出")
}
