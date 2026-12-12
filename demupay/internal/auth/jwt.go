package auth

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"strconv"
	"strings"
	"time"
)

// Claims 是 Demu 统一账户签发的 JWT 里我们真正用到的字段。
// 只认 sub（用户 id）做鉴权，name 仅用于展示，和 demu-auth 的约定一致。
type Claims struct {
	UserID int64
	Name   string
	Issuer string
	Exp    int64
}

var (
	ErrBadToken   = errors.New("凭证格式不正确")
	ErrBadSig     = errors.New("凭证签名校验失败")
	ErrExpired    = errors.New("登录已过期，请重新登录")
	ErrNoSecret   = errors.New("未配置 DEMU_JWT_SECRET")
	ErrBadPayload = errors.New("凭证内容无法解析")
)

type rawClaims struct {
	Iss  string `json:"iss"`
	Sub  string `json:"sub"`
	Name string `json:"name"`
	Exp  int64  `json:"exp"`
	Iat  int64  `json:"iat"`
}

// Parse 本地校验 HS256 签名并取出用户身份。
// 不调远程：每个后台请求都打一次账户服务太慢，而且账户服务挂了后台就全挂。
// 签名密钥与 demu-auth 共用，所以别的服务签的 token 天然不认。
func Parse(secret, token string) (*Claims, error) {
	if secret == "" {
		return nil, ErrNoSecret
	}
	parts := strings.Split(strings.TrimSpace(token), ".")
	if len(parts) != 3 {
		return nil, ErrBadToken
	}

	mac := hmac.New(sha256.New, []byte(secret))
	mac.Write([]byte(parts[0] + "." + parts[1]))
	want := base64.RawURLEncoding.EncodeToString(mac.Sum(nil))
	// 注意：base64url 签名大小写混排，不能单边转小写，否则永远不相等
	if !hmac.Equal([]byte(want), []byte(parts[2])) {
		return nil, ErrBadSig
	}

	raw, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		return nil, ErrBadPayload
	}
	var c rawClaims
	if err := json.Unmarshal(raw, &c); err != nil {
		return nil, ErrBadPayload
	}
	uid, err := strconv.ParseInt(strings.TrimSpace(c.Sub), 10, 64)
	if err != nil || uid <= 0 {
		return nil, ErrBadPayload
	}
	if c.Exp > 0 && time.Now().Unix() >= c.Exp {
		return nil, ErrExpired
	}
	return &Claims{UserID: uid, Name: c.Name, Issuer: c.Iss, Exp: c.Exp}, nil
}

// Fresh 判断 token 是否即将过期（前端据此提前重新登录）。
func (c *Claims) Fresh() bool {
	if c.Exp == 0 {
		return true
	}
	return time.Until(time.Unix(c.Exp, 0)) > 5*time.Minute
}