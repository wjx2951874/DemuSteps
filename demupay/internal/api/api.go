package api

import (
	"encoding/json"
	"errors"
	"io"
	"log"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"time"

	qrcode "github.com/skip2/go-qrcode"
	"github.com/wjx2951874/demupay/internal/auth"
	"github.com/wjx2951874/demupay/internal/config"
	"github.com/wjx2951874/demupay/internal/pay"
	"github.com/wjx2951874/demupay/internal/svc"
	"github.com/wjx2951874/demupay/internal/web"
)

// 支付宝客户端唤起协议：把动态二维码内容塞进 qrcode 参数。
const alipayDeepLinkPrefix = "alipays://platformapi/startapp?saId=10000007&qrcode="

type Server struct {
	svc        *svc.Service
	cfg        config.Config
	authClient *auth.Client
}

func New(s *svc.Service, cfg config.Config) *Server {
	return &Server{svc: s, cfg: cfg, authClient: auth.NewClient(cfg.DemuAccountBase)}
}

func (s *Server) Routes() http.Handler {
	mux := http.NewServeMux()

	mux.HandleFunc("GET /api/products", s.handleProducts)
	mux.HandleFunc("POST /api/orders", s.handleCreateOrder)
	mux.HandleFunc("GET /api/orders/{no}", s.handleGetOrder)
	mux.HandleFunc("POST /api/orders/{no}/refresh", s.handleRefresh)
	mux.HandleFunc("GET /api/orders/{no}/qr.png", s.handleQR)
	mux.HandleFunc("GET /api/orders/{no}/delivery", s.handleDelivery)
	mux.HandleFunc("POST /api/notify/alipay", s.handleAlipayNotify)
	mux.HandleFunc("POST /api/dev/pay/{no}", s.handleDevPay)

	// 服务间接口：业务方（DemuSteps）服务端签名调用，不经浏览器。
	mux.HandleFunc("POST /api/server/orders", s.serverAuth(s.handleServerCreateOrder))
	mux.HandleFunc("GET /api/server/orders/{no}", s.serverAuth(s.handleServerGetOrder))
	mux.HandleFunc("POST /api/server/orders/{no}/push", s.serverAuth(s.handleServerPush))
	mux.HandleFunc("GET /api/health", func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, http.StatusOK, map[string]any{"ok": true, "provider": s.svc.Provider().Name()})
	})

	// 后台登录：用 Demu 统一账户换会话，不再有共享密码
	mux.HandleFunc("POST /admin/api/login", s.handleLogin)
	mux.HandleFunc("GET /admin/api/me", s.staff("", s.handleMe))
	mux.HandleFunc("GET /admin/api/staff", s.staff(svc.PermStaff, s.handleStaffList))
	mux.HandleFunc("POST /admin/api/staff", s.staff(svc.PermStaff, s.handleStaffSave))
	mux.HandleFunc("DELETE /admin/api/staff/{id}", s.staff(svc.PermStaff, s.handleStaffDelete))

	mux.HandleFunc("GET /admin/api/stats", s.staff(svc.PermOrdersView, s.handleAdminStats))
	mux.HandleFunc("GET /admin/api/products", s.staff(svc.PermOrdersView, s.handleAdminProducts))
	mux.HandleFunc("POST /admin/api/products", s.staff(svc.PermProducts, s.handleAdminCreateProduct))
	mux.HandleFunc("POST /admin/api/products/{id}/toggle", s.staff(svc.PermProducts, s.handleAdminToggleProduct))
	mux.HandleFunc("POST /admin/api/cards/import", s.staff(svc.PermCards, s.handleAdminImportCards))
	mux.HandleFunc("GET /admin/api/orders", s.staff(svc.PermOrdersView, s.handleAdminOrders))
	mux.HandleFunc("POST /admin/api/orders/{no}/refund", s.staff(svc.PermOrdersRefund, s.handleAdminRefund))
	mux.HandleFunc("POST /admin/api/orders/{no}/redeliver", s.staff(svc.PermOrdersPush, s.handleAdminRedeliver))
	mux.HandleFunc("POST /admin/api/orders/{no}/push", s.staff(svc.PermOrdersPush, s.handleAdminPush))
	mux.HandleFunc("POST /admin/api/orders/{no}/revoke", s.staff(svc.PermOrdersPush, s.handleAdminRevoke))
	mux.HandleFunc("GET /admin/api/backup", s.staff(svc.PermBackup, s.handleAdminBackup))

	mux.Handle("/", http.FileServer(http.FS(web.FS)))
	return mux
}

// ---------- 公开接口 ----------

func (s *Server) handleProducts(w http.ResponseWriter, r *http.Request) {
	ps, err := s.svc.ListProducts(r.Context(), true)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"products": ps})
}

type createOrderReq struct {
	ProductID int64  `json:"product_id"`
	Qty       int    `json:"qty"`
	Email     string `json:"email"`
}

func (s *Server) handleCreateOrder(w http.ResponseWriter, r *http.Request) {
	var req createOrderReq
	if err := decodeJSON(r, &req); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	o, err := s.svc.CreateOrder(r.Context(), req.ProductID, req.Qty, req.Email)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, s.orderView(o))
}

func (s *Server) handleGetOrder(w http.ResponseWriter, r *http.Request) {
	no := r.PathValue("no")
	o, err := s.svc.GetOrder(r.Context(), no)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, s.orderView(o))
}

func (s *Server) handleRefresh(w http.ResponseWriter, r *http.Request) {
	no := r.PathValue("no")
	o, err := s.svc.RefreshOrder(r.Context(), no)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, s.orderView(o))
}

func (s *Server) handleQR(w http.ResponseWriter, r *http.Request) {
	no := r.PathValue("no")
	o, err := s.svc.GetOrder(r.Context(), no)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	if o.QRCode == "" {
		http.Error(w, "暂无二维码", http.StatusNotFound)
		return
	}
	png, err := qrcode.Encode(o.QRCode, qrcode.Medium, 360)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	w.Header().Set("Content-Type", "image/png")
	w.Header().Set("Cache-Control", "no-store")
	_, _ = w.Write(png)
}

func (s *Server) handleDelivery(w http.ResponseWriter, r *http.Request) {
	no := r.PathValue("no")
	token := r.URL.Query().Get("token")
	d, err := s.svc.TakeDelivery(r.Context(), no, token)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"out_trade_no": d.Order.OutTradeNo,
		"product_name": d.Order.ProductName,
		"qty":          d.Order.Qty,
		"amount_cents": d.Order.AmountCents,
		"paid_at":      d.Order.PaidAt,
		"secrets":      d.Secrets,
	})
}

func (s *Server) handleAlipayNotify(w http.ResponseWriter, r *http.Request) {
	raw, err := io.ReadAll(io.LimitReader(r.Body, 1<<20))
	if err != nil {
		http.Error(w, "fail", http.StatusBadRequest)
		return
	}
	body := string(raw)

	n, err := s.svc.Provider().ParseNotify(r.Context(), body)
	if err != nil {
		log.Printf("notify: 验签失败: %v", err)
		http.Error(w, "fail", http.StatusBadRequest)
		return
	}

	log.Printf("notify: 收到 %s 已支付=%v 金额=%d分 trade_no=%s", n.OutTradeNo, n.Success, n.AmountCents, n.TradeNo)

	// AppID 必须与配置一致，防止别的应用的通知打进来。
	if s.cfg.AlipayAppID != "" && n.AppID != "" && n.AppID != s.cfg.AlipayAppID {
		log.Printf("notify: app_id 不匹配: got=%s want=%s", n.AppID, s.cfg.AlipayAppID)
		http.Error(w, "fail", http.StatusBadRequest)
		return
	}

	if !n.Success {
		// 非成功状态（如已关闭）也要返回 success，避免支付宝反复重投。
		log.Printf("notify: %s 非支付成功状态，忽略", n.OutTradeNo)
		w.WriteHeader(http.StatusOK)
		_, _ = w.Write([]byte("success"))
		return
	}

	if _, err := s.svc.Fulfill(r.Context(), n.OutTradeNo, n.TradeNo, n.AmountCents, "notify"); err != nil {
		log.Printf("notify: 发货失败 %s: %v", n.OutTradeNo, err)
		if errors.Is(err, svc.ErrAmountMismatch) {
			// 金额对不上：记录但不再让支付宝重投，交给人工处理。
			w.WriteHeader(http.StatusOK)
			_, _ = w.Write([]byte("success"))
			return
		}
		http.Error(w, "fail", http.StatusInternalServerError)
		return
	}

	w.WriteHeader(http.StatusOK)
	_, _ = w.Write([]byte("success"))
}

// handleDevPay 只在 mock 通道下开放，方便本地跑通全链路。
func (s *Server) handleDevPay(w http.ResponseWriter, r *http.Request) {
	mock, ok := s.svc.Provider().(*pay.Mock)
	if !ok {
		http.Error(w, "仅 mock 通道可用", http.StatusNotFound)
		return
	}
	no := r.PathValue("no")
	o, err := s.svc.GetOrder(r.Context(), no)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	mock.MarkPaid(no, o.AmountCents)
	updated, err := s.svc.RefreshOrder(r.Context(), no)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, s.orderView(updated))
}

// ---------- 视图 ----------

type orderView struct {
	OutTradeNo  string `json:"out_trade_no"`
	ProductName string `json:"product_name"`
	Qty         int    `json:"qty"`
	AmountCents int64  `json:"amount_cents"`
	Status      string `json:"status"`
	ExpiresAt   string `json:"expires_at"`
	PaidAt      string `json:"paid_at,omitempty"`
	QRPngURL    string `json:"qr_png_url,omitempty"`
	DeepLink    string `json:"deep_link,omitempty"`
	DeliveryURL string `json:"delivery_url,omitempty"`

	Kind         string `json:"kind,omitempty"`
	Points       int    `json:"points,omitempty"`
	PushStatus   string `json:"push_status,omitempty"`
	PushAttempts int    `json:"push_attempts,omitempty"`
	PushError    string `json:"push_error,omitempty"`
	Attach       string `json:"attach,omitempty"`
}

func (s *Server) orderView(o *svc.Order) orderView {
	v := orderView{
		OutTradeNo:   o.OutTradeNo,
		ProductName:  o.ProductName,
		Qty:          o.Qty,
		AmountCents:  o.AmountCents,
		Status:       o.Status,
		ExpiresAt:    o.ExpiresAt,
		PaidAt:       o.PaidAt,
		Kind:         o.Kind,
		Points:       o.PointsPerUnit * o.Qty,
		PushStatus:   o.PushStatus,
		PushAttempts: o.PushAttempts,
		PushError:    o.PushError,
		Attach:       svc.NormalizeAttach(o.Attach),
	}
	if o.QRCode != "" && o.Status == svc.StatusPending {
		v.QRPngURL = "/api/orders/" + o.OutTradeNo + "/qr.png"
		v.DeepLink = alipayDeepLinkPrefix + url.QueryEscape(o.QRCode)
	}
	if o.Status == svc.StatusDelivered && o.DeliveryToken != "" {
		v.DeliveryURL = "/delivery.html?no=" + o.OutTradeNo + "&token=" + o.DeliveryToken
	}
	return v
}

// ---------- 后台 ----------

func (s *Server) handleAdminStats(w http.ResponseWriter, r *http.Request) {
	st, err := s.svc.Stats(r.Context())
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, st)
}

func (s *Server) handleAdminProducts(w http.ResponseWriter, r *http.Request) {
	ps, err := s.svc.ListProducts(r.Context(), false)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"products": ps})
}

func (s *Server) handleAdminCreateProduct(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Name          string `json:"name"`
		Description   string `json:"description"`
		PriceCents    int64  `json:"price_cents"`
		MaxPerOrder   int    `json:"max_per_order"`
		Kind          string `json:"kind"`
		PointsPerUnit int    `json:"points_per_unit"`
		PushPath      string `json:"push_path"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	id, err := s.svc.CreateProductFull(r.Context(), svc.ProductInput{
		Name:          req.Name,
		Description:   req.Description,
		PriceCents:    req.PriceCents,
		MaxPerOrder:   req.MaxPerOrder,
		Kind:          req.Kind,
		PointsPerUnit: req.PointsPerUnit,
		PushPath:      req.PushPath,
	})
	if err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"id": id})
}

func (s *Server) handleAdminToggleProduct(w http.ResponseWriter, r *http.Request) {
	id := r.PathValue("id")
	var req struct {
		Active bool `json:"active"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	var n int64
	if err := jsonNumber(id, &n); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	if err := s.svc.SetProductActive(r.Context(), n, req.Active); err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (s *Server) handleAdminImportCards(w http.ResponseWriter, r *http.Request) {
	var req struct {
		ProductID int64    `json:"product_id"`
		Secrets   []string `json:"secrets"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	n, err := s.svc.ImportCards(r.Context(), req.ProductID, req.Secrets)
	if err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"added": n, "submitted": len(req.Secrets)})
}

func (s *Server) handleAdminOrders(w http.ResponseWriter, r *http.Request) {
	status := r.URL.Query().Get("status")
	limit := 100
	if v := r.URL.Query().Get("limit"); v != "" {
		var n int
		if err := jsonNumber(v, &n); err == nil {
			limit = n
		}
	}
	os, err := s.svc.ListOrders(r.Context(), status, limit)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"orders": os})
}

func (s *Server) handleAdminRefund(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Reason string `json:"reason"`
	}
	_ = decodeJSON(r, &req)
	if req.Reason == "" {
		req.Reason = "后台手动退款"
	}
	if err := s.svc.Refund(r.Context(), r.PathValue("no"), req.Reason); err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

// handleAdminRevoke 手动重试「退款后扣回积分」。自动冲正失败时用。
func (s *Server) handleAdminRevoke(w http.ResponseWriter, r *http.Request) {
	if err := s.svc.RevokePoints(r.Context(), r.PathValue("no"), "后台手动冲正"); err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (s *Server) handleAdminRedeliver(w http.ResponseWriter, r *http.Request) {
	if err := s.svc.Redeliver(r.Context(), r.PathValue("no")); err != nil {
		writeErr(w, statusFor(err), err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

// handleAdminBackup 下载一份事务一致的数据库快照，备份脚本直接 curl 这个接口即可。
func (s *Server) handleAdminBackup(w http.ResponseWriter, r *http.Request) {
	name := "demupay-" + time.Now().Format("20060102-150405") + ".db"
	tmp := filepath.Join(os.TempDir(), name)
	_ = os.Remove(tmp)

	if err := s.svc.Snapshot(r.Context(), tmp); err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	defer os.Remove(tmp)

	f, err := os.Open(tmp)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	defer f.Close()

	w.Header().Set("Content-Type", "application/octet-stream")
	w.Header().Set("Content-Disposition", `attachment; filename="`+name+`"`)
	w.Header().Set("Cache-Control", "no-store")
	_, _ = io.Copy(w, f)
}

// ---------- 工具 ----------

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}

func writeErr(w http.ResponseWriter, status int, err error) {
	writeJSON(w, status, map[string]any{"error": err.Error()})
}

func statusFor(err error) int {
	switch {
	case errors.Is(err, svc.ErrProductNotFound), errors.Is(err, svc.ErrOrderNotFound):
		return http.StatusNotFound
	case errors.Is(err, svc.ErrProductOffline), errors.Is(err, svc.ErrOutOfStock),
		errors.Is(err, svc.ErrBadQty), errors.Is(err, svc.ErrNotRefundable):
		return http.StatusConflict
	case errors.Is(err, svc.ErrBadToken), errors.Is(err, svc.ErrLinkExpired),
		errors.Is(err, svc.ErrNotDelivered), errors.Is(err, svc.ErrAmountMismatch):
		return http.StatusForbidden
	default:
		return http.StatusInternalServerError
	}
}

func decodeJSON(r *http.Request, dst any) error {
	defer r.Body.Close()
	dec := json.NewDecoder(io.LimitReader(r.Body, 1<<20))
	dec.DisallowUnknownFields()
	if err := dec.Decode(dst); err != nil {
		return errors.New("请求体不是合法 JSON: " + err.Error())
	}
	return nil
}

func jsonNumber(s string, dst any) error {
	s = strings.TrimSpace(s)
	if s == "" {
		return errors.New("数字为空")
	}
	return json.Unmarshal([]byte(s), dst)
}
