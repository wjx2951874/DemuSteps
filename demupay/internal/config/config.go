package config

import (
	"crypto/sha256"
	"fmt"
	"os"
	"strconv"
	"strings"
	"time"
)

// Config 是 DemuPay 的全部运行时配置，全部来自环境变量，方便 docker-compose 注入。
type Config struct {
	Addr      string
	DBPath    string
	BaseURL   string
	AdminUser string
	AdminPass string
	EncKey    []byte

	OrderTTL       time.Duration
	ReconcileEvery time.Duration

	// Provider: alipay / mock
	Provider string

	AlipayAppID      string
	AlipayPrivateKey string
	AlipayPublicKey  string
	AlipaySandbox    bool
	AlipayNotifyURL  string
	AlipayReturnURL  string

	// 后台登录：复用 Demu 统一账户（account.handemu.com）与共享 JWT 密钥。
	// 配了 DemuJWTSecret 就走账户登录，否则退回旧的基本认证（方便本地调试）。
	DemuJWTSecret   string
	DemuAccountBase string

	// 服务间对接（业务方下单 + 发货回调），两侧各一个独立密钥，互不复用。
	ServerSecret string // 业务方 → DemuPay 下单/查单 的签名密钥
	PushSecret   string // DemuPay → 业务方 入账推送的签名密钥
	PushBaseURL  string // 入账推送的目标站，如 http://demu-steps:8000
	PushPath     string // 商品未单独配置时的默认推送路径
	RevokePath   string // 退款冲正（扣回积分）的推送路径
}

func Load() (Config, error) {
	c := Config{
		Addr:      env("DEMUPAY_ADDR", ":8080"),
		DBPath:    env("DEMUPAY_DB", "data/demupay.db"),
		BaseURL:   strings.TrimRight(env("DEMUPAY_BASE_URL", "http://127.0.0.1:8080"), "/"),
		AdminUser: env("DEMUPAY_ADMIN_USER", "admin"),
		AdminPass: env("DEMUPAY_ADMIN_PASS", ""),
		Provider:  env("DEMUPAY_PROVIDER", "alipay"),

		AlipayAppID:      env("ALIPAY_APP_ID", ""),
		AlipayPrivateKey: env("ALIPAY_PRIVATE_KEY", ""),
		AlipayPublicKey:  env("ALIPAY_PUBLIC_KEY", ""),
		AlipaySandbox:    envBool("ALIPAY_SANDBOX", true),
		AlipayNotifyURL:  env("ALIPAY_NOTIFY_URL", ""),
		AlipayReturnURL:  env("ALIPAY_RETURN_URL", ""),

		DemuJWTSecret:   env("DEMU_JWT_SECRET", ""),
		DemuAccountBase: env("DEMU_ACCOUNT_BASE", "https://account.handemu.com"),

		ServerSecret: env("DEMUPAY_SERVER_SECRET", ""),
		PushSecret:   env("DEMUPAY_PUSH_SECRET", ""),
		PushBaseURL:  env("DEMUPAY_PUSH_BASE_URL", ""),
		PushPath:     env("DEMUPAY_PUSH_PATH", ""),
		RevokePath:   env("DEMUPAY_REVOKE_PATH", "/api/points/demupay/revoke"),
	}

	ttl, err := time.ParseDuration(env("DEMUPAY_ORDER_TTL", "15m"))
	if err != nil {
		return c, fmt.Errorf("DEMUPAY_ORDER_TTL 格式错误: %w", err)
	}
	c.OrderTTL = ttl

	every, err := time.ParseDuration(env("DEMUPAY_RECONCILE_EVERY", "30s"))
	if err != nil {
		return c, fmt.Errorf("DEMUPAY_RECONCILE_EVERY 格式错误: %w", err)
	}
	c.ReconcileEvery = every

	if c.AdminPass == "" {
		c.AdminPass = "demupay"
	}

	if c.AlipayNotifyURL == "" {
		c.AlipayNotifyURL = c.BaseURL + "/api/notify/alipay"
	}
	if c.AlipayReturnURL == "" {
		c.AlipayReturnURL = c.BaseURL + "/pay.html"
	}

	key := env("DEMUPAY_ENC_KEY", "")
	if key == "" {
		// 开发默认值：由固定串派生，仅用于本地跑通；生产必须显式配置。
		sum := sha256.Sum256([]byte("demupay-insecure-default-key"))
		c.EncKey = sum[:]
	} else {
		if len(key) != 32 {
			return c, fmt.Errorf("DEMUPAY_ENC_KEY 必须是 32 字节的字符串，当前 %d", len(key))
		}
		c.EncKey = []byte(key)
	}

	return c, c.Validate()
}

func (c Config) Validate() error {
	switch c.Provider {
	case "alipay":
		if c.AlipayAppID == "" || c.AlipayPrivateKey == "" || c.AlipayPublicKey == "" {
			return fmt.Errorf("provider=alipay 时必须配置 ALIPAY_APP_ID / ALIPAY_PRIVATE_KEY / ALIPAY_PUBLIC_KEY")
		}
	case "mock":
	default:
		return fmt.Errorf("未知的 DEMUPAY_PROVIDER: %s", c.Provider)
	}
	return nil
}

// IsProd 用来判断是否走了不安全的默认值。
func (c Config) InsecureDefaults() []string {
	var out []string
	if os.Getenv("DEMUPAY_ENC_KEY") == "" {
		out = append(out, "DEMUPAY_ENC_KEY 未设置，卡密使用开发默认密钥加密")
	}
	if os.Getenv("DEMUPAY_ADMIN_PASS") == "" {
		out = append(out, "DEMUPAY_ADMIN_PASS 未设置，后台使用默认密码 demupay")
	}
	if c.DemuJWTSecret == "" {
		out = append(out, "DEMU_JWT_SECRET 未设置，后台退回基本认证（不推荐线上使用）")
	}
	return out
}

func env(k, def string) string {
	if v := strings.TrimSpace(os.Getenv(k)); v != "" {
		return v
	}
	return def
}

func envBool(k string, def bool) bool {
	v := strings.TrimSpace(os.Getenv(k))
	if v == "" {
		return def
	}
	b, err := strconv.ParseBool(v)
	if err != nil {
		return def
	}
	return b
}
