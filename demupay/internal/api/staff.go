package api

import (
	"context"
	"crypto/subtle"
	"errors"
	"net/http"
	"strings"

	"github.com/wjx2951874/demupay/internal/auth"
	"github.com/wjx2951874/demupay/internal/svc"
)

type ctxKey string

const staffKey ctxKey = "staff"

// staff 是后台的统一闸门：先确认「你是谁」（Demu 账户 JWT），再确认「你能不能做这件事」。
// 没配 DEMU_JWT_SECRET 时退回旧的基本认证，方便本地或应急登录。
func (s *Server) staff(perm string, next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		if s.cfg.DemuJWTSecret == "" {
			s.basic(next)(w, r)
			return
		}

		token := strings.TrimSpace(strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer "))
		if token == "" {
			writeErr(w, http.StatusUnauthorized, errors.New("未登录"))
			return
		}
		claims, err := auth.Parse(s.cfg.DemuJWTSecret, token)
		if err != nil {
			writeErr(w, http.StatusUnauthorized, err)
			return
		}
		st, err := s.svc.StaffGet(r.Context(), claims.UserID)
		if err != nil {
			writeErr(w, http.StatusInternalServerError, err)
			return
		}
		if st == nil {
			writeErr(w, http.StatusForbidden, errors.New("该 Demu 账户还没有后台权限，请让超管在成员管理里添加"))
			return
		}
		if !st.Has(perm) {
			writeErr(w, http.StatusForbidden, errors.New("当前账户没有这项权限"))
			return
		}
		if st.Name == "" && claims.Name != "" {
			st.Name = claims.Name
			s.svc.StaffTouchName(r.Context(), claims.UserID, claims.Name)
		}
		next(w, r.WithContext(context.WithValue(r.Context(), staffKey, st)))
	}
}

// basic 是旧的基本认证，仅在没有配置 JWT 密钥时兜底。
func (s *Server) basic(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		user, pass, ok := r.BasicAuth()
		if !ok ||
			subtle.ConstantTimeCompare([]byte(user), []byte(s.cfg.AdminUser)) != 1 ||
			subtle.ConstantTimeCompare([]byte(pass), []byte(s.cfg.AdminPass)) != 1 {
			w.Header().Set("WWW-Authenticate", `Basic realm="DemuPay Admin"`)
			http.Error(w, "未授权", http.StatusUnauthorized)
			return
		}
		st := &svc.Staff{UserID: 0, Name: s.cfg.AdminUser, Perms: []string{svc.PermAll}}
		next(w, r.WithContext(context.WithValue(r.Context(), staffKey, st)))
	}
}

func staffFrom(r *http.Request) *svc.Staff {
	if v, ok := r.Context().Value(staffKey).(*svc.Staff); ok {
		return v
	}
	return &svc.Staff{}
}

// handleLogin 用 Demu 账户密码换 DemuPay 后台会话（JWT 原样返回，服务端不存密码）。
func (s *Server) handleLogin(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Identifier string `json:"identifier"`
		Password   string `json:"password"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	if strings.TrimSpace(req.Identifier) == "" || req.Password == "" {
		writeErr(w, http.StatusBadRequest, errors.New("请填写 Demu 账户与密码"))
		return
	}
	if s.authClient == nil || s.cfg.DemuJWTSecret == "" {
		writeErr(w, http.StatusBadRequest, errors.New("未启用账户登录（缺少 DEMU_JWT_SECRET）"))
		return
	}

	token, err := s.authClient.Login(r.Context(), strings.TrimSpace(req.Identifier), req.Password)
	if err != nil {
		writeErr(w, http.StatusUnauthorized, err)
		return
	}
	// 校验签名，并拿到昵称与 is_admin（决定要不要自动开超管）
	claims, err := auth.Parse(s.cfg.DemuJWTSecret, token)
	if err != nil {
		writeErr(w, http.StatusUnauthorized, err)
		return
	}
	me, err := s.authClient.Me(r.Context(), token)
	if err != nil {
		writeErr(w, http.StatusBadGateway, err)
		return
	}
	if me.ID != claims.UserID {
		writeErr(w, http.StatusBadGateway, errors.New("账户服务返回的账户不一致"))
		return
	}

	name := me.Nickname
	if strings.TrimSpace(name) == "" {
		name = me.Username
	}
	if strings.TrimSpace(name) == "" {
		name = me.Email
	}

	st, err := s.svc.StaffGet(r.Context(), me.ID)
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	if st == nil {
		// 首次登录 + 账户侧是管理员 → 自动成为超管，避免「后台没人能进」
		madeOwner := false
		if me.IsAdmin {
			madeOwner, err = s.svc.StaffBootstrapOwner(r.Context(), me.ID, name)
			if err != nil {
				writeErr(w, http.StatusInternalServerError, err)
				return
			}
			if madeOwner {
				st, err = s.svc.StaffGet(r.Context(), me.ID)
				if err != nil {
					writeErr(w, http.StatusInternalServerError, err)
					return
				}
			}
		}
		if !madeOwner || st == nil {
			writeErr(w, http.StatusForbidden, errors.New("这个 Demu 账户还没有后台权限，请让超管添加"))
			return
		}
	} else if st.Name == "" && name != "" {
		s.svc.StaffTouchName(r.Context(), me.ID, name)
		st.Name = name
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"token": token,
		"me": map[string]any{
			"user_id": st.UserID,
			"name":    st.Name,
			"perms":   st.Perms,
			"super":   st.Has(svc.PermAll),
		},
	})
}

func (s *Server) handleMe(w http.ResponseWriter, r *http.Request) {
	st := staffFrom(r)
	writeJSON(w, http.StatusOK, map[string]any{
		"user_id": st.UserID,
		"name":    st.Name,
		"perms":   st.Perms,
		"super":   st.Has(svc.PermAll),
		"all":     svc.AllPerms,
		"labels":  svc.PermLabels,
	})
}

func (s *Server) handleStaffList(w http.ResponseWriter, r *http.Request) {
	list, err := s.svc.StaffList(r.Context())
	if err != nil {
		writeErr(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"items":  list,
		"all":    svc.AllPerms,
		"labels": svc.PermLabels,
	})
}

func (s *Server) handleStaffSave(w http.ResponseWriter, r *http.Request) {
	var req struct {
		UserID int64    `json:"user_id"`
		Name   string   `json:"name"`
		Perms  []string `json:"perms"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	// 防止把最后一个超管降权，把自己锁在门外
	if req.UserID == staffFrom(r).UserID {
		hasAll := false
		for _, p := range req.Perms {
			if p == svc.PermAll {
				hasAll = true
			}
		}
		if !hasAll {
			writeErr(w, http.StatusBadRequest, errors.New("不能取消自己的超管权限，请让另一个超管来改"))
			return
		}
	}
	if err := s.svc.StaffSave(r.Context(), req.UserID, req.Name, req.Perms); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (s *Server) handleStaffDelete(w http.ResponseWriter, r *http.Request) {
	var uid int64
	if err := jsonNumber(r.PathValue("id"), &uid); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	if uid == staffFrom(r).UserID {
		writeErr(w, http.StatusBadRequest, errors.New("不能删除自己的后台权限"))
		return
	}
	if err := s.svc.StaffDelete(r.Context(), uid); err != nil {
		writeErr(w, http.StatusBadRequest, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}