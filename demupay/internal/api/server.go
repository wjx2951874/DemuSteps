package api

import (
	"bytes"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"io"
	"log"
	"net/http"
	"strconv"
	"strings"
	"time"

	"github.com/wjx2951874/demupay/internal/svc"
)

// 服务间鉴权：业务方用 DEMUPAY_SERVER_SECRET 对
// METHOD\nPATH\nTIMESTAMP\nBODY 做 HMAC-SHA256，放两个头里。
//
// 为什么不用网页那套 Basic/登录态：调用方是服务器不是人，
// 时间戳 + 签名既能防伪造，也能把重放的窗口压到 5 分钟。
const serverClockSkew = 5 * time.Minute

func (s *Server) serverAuth(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if s.cfg.ServerSecret == "" {
			http.Error(w, "服务间接口未启用", http.StatusNotFound)
			return
		}
		tsStr := r.Header.Get("X-Demupay-Timestamp")
		sig := r.Header.Get("X-Demupay-Signature")
		if tsStr == "" || sig == "" {
			http.Error(w, "缺少签名", http.StatusUnauthorized)
			return
		}
		ts, err := strconv.ParseInt(tsStr, 10, 64)
		if err != nil {
			http.Error(w, "时间戳不合法", http.StatusUnauthorized)
			return
		}
		if d := time.Since(time.Unix(ts, 0)); d > serverClockSkew || d < -serverClockSkew {
			http.Error(w, "时间戳超出允许范围", http.StatusUnauthorized)
			return
		}

		raw, err := io.ReadAll(io.LimitReader(r.Body, 1<<20))
		if err != nil {
			http.Error(w, "读取请求体失败", http.StatusBadRequest)
			return
		}
		r.Body = io.NopCloser(bytes.NewReader(raw))

		mac := hmac.New(sha256.New, []byte(s.cfg.ServerSecret))
		mac.Write([]byte(r.Method + "\n" + r.URL.Path + "\n" + tsStr + "\n"))
		mac.Write(raw)
		want := hex.EncodeToString(mac.Sum(nil))
		if !hmac.Equal([]byte(want), []byte(strings.ToLower(sig))) {
			log.Printf("server: %s %s 验签失败", r.Method, r.URL.Path)
			http.Error(w, "验签失败", http.StatusUnauthorized)
			return
		}
		next(w, r)
	}
}

type serverOrderReq struct {
	ProductID int64           `json:"product_id"`
	Qty       int             `json:"qty"`
	Attach    json.RawMessage `json:"attach"`
	BuyerRef  string          `json:"buyer_ref"`
}

func (s *Server) handleServerCreateOrder(w http.ResponseWriter, r *http.Request) {
	var req serverOrderReq
	if err := decodeJSON(r, &req); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	attach := ""
	if len(req.Attach) > 0 {
		// 业务方既可能传对象也可能传字符串，统一规范化成对象文本
		attach = svc.NormalizeAttach(string(req.Attach))
	}
	o, err := s.svc.CreateServerOrder(r.Context(), req.ProductID, req.Qty, attach, req.BuyerRef)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	log.Printf("server: 业务方下单 %s 商品=%d 数量=%d 金额=%d分 attach=%s",
		o.OutTradeNo, req.ProductID, req.Qty, o.AmountCents, attach)
	writeJSON(w, http.StatusOK, s.orderView(o))
}

func (s *Server) handleServerGetOrder(w http.ResponseWriter, r *http.Request) {
	no := r.PathValue("no")
	o, err := s.svc.GetOrder(r.Context(), no)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, s.orderView(o))
}

// handleServerPush 业务方主动催一次入账（比如它那边查到了 delivered 但没收到推送）。
func (s *Server) handleServerPush(w http.ResponseWriter, r *http.Request) {
	no := r.PathValue("no")
	if err := s.svc.PushOrder(r.Context(), no); err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (s *Server) handleAdminPush(w http.ResponseWriter, r *http.Request) {
	no := r.PathValue("no")
	if err := s.svc.PushOrder(r.Context(), no); err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}
