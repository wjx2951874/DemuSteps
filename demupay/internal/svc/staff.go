package svc

import (
	"context"
	"database/sql"
	"errors"
	"sort"
	"strings"

	"github.com/wjx2951874/demupay/internal/store"
)

// 后台权限点：一个账户拿了哪些，就只显示、只放行哪些接口。
// 用字符串而不是位掩码，方便直接存进 SQLite 也方便前端渲染。
const (
	PermAll          = "*"              // 超管：全权限，含成员管理
	PermOrdersView   = "orders.view"    // 看订单/统计
	PermOrdersRefund = "orders.refund"  // 退款
	PermOrdersPush   = "orders.push"    // 补发 / 重推积分
	PermProducts     = "products.write" // 建商品、上下架
	PermCards        = "cards.write"    // 导卡密
	PermBackup       = "backup"         // 下载数据库快照
	PermStaff        = "staff.manage"   // 管理后台成员
)

// AllPerms 是给前端渲染权限勾选框用的全集（不含 *）。
var AllPerms = []string{
	PermOrdersView, PermOrdersRefund, PermOrdersPush,
	PermProducts, PermCards, PermBackup, PermStaff,
}

var PermLabels = map[string]string{
	PermAll:          "全部权限（超管）",
	PermOrdersView:   "查看订单与统计",
	PermOrdersRefund: "订单退款",
	PermOrdersPush:   "补发 / 重推积分",
	PermProducts:     "商品与上架管理",
	PermCards:        "导入卡密",
	PermBackup:       "下载数据库备份",
	PermStaff:        "管理后台成员",
}

type Staff struct {
	UserID    int64    `json:"user_id"`
	Name      string   `json:"name"`
	Perms     []string `json:"perms"`
	CreatedAt string   `json:"created_at"`
}

func (s Staff) Has(perm string) bool {
	if perm == "" {
		return true
	}
	for _, p := range s.Perms {
		if p == PermAll || p == perm {
			return true
		}
	}
	return false
}

func splitPerms(raw string) []string {
	out := []string{}
	for _, p := range strings.Split(raw, ",") {
		p = strings.TrimSpace(p)
		if p == "" {
			continue
		}
		out = append(out, p)
	}
	sort.Strings(out)
	return out
}

func joinPerms(perms []string) (string, error) {
	seen := map[string]bool{}
	out := []string{}
	for _, p := range perms {
		p = strings.TrimSpace(p)
		if p == "" || seen[p] {
			continue
		}
		if p != PermAll {
			known := false
			for _, k := range AllPerms {
				if k == p {
					known = true
					break
				}
			}
			if !known {
				return "", errors.New("未知的权限点: " + p)
			}
		}
		seen[p] = true
		out = append(out, p)
	}
	sort.Strings(out)
	return strings.Join(out, ","), nil
}

// StaffGet 取某个 Demu 账户的后台身份，没有则返回 nil（= 没开权限）。
func (s *Service) StaffGet(ctx context.Context, userID int64) (*Staff, error) {
	var name, perms, createdAt string
	err := s.db.QueryRowContext(ctx,
		`SELECT name, perms, created_at FROM staff WHERE user_id=?`, userID).
		Scan(&name, &perms, &createdAt)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	return &Staff{UserID: userID, Name: name, Perms: splitPerms(perms), CreatedAt: createdAt}, nil
}

func (s *Service) StaffList(ctx context.Context) ([]Staff, error) {
	rows, err := s.db.QueryContext(ctx, `SELECT user_id, name, perms, created_at FROM staff ORDER BY user_id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Staff{}
	for rows.Next() {
		var st Staff
		var perms string
		if err := rows.Scan(&st.UserID, &st.Name, &perms, &st.CreatedAt); err != nil {
			return nil, err
		}
		st.Perms = splitPerms(perms)
		out = append(out, st)
	}
	return out, rows.Err()
}

func (s *Service) StaffCount(ctx context.Context) (int, error) {
	var n int
	err := s.db.QueryRowContext(ctx, `SELECT COUNT(1) FROM staff`).Scan(&n)
	return n, err
}

// StaffSave 新增或改权限。userID 必须是 Demu 账户 id（由账户服务确认过）。
func (s *Service) StaffSave(ctx context.Context, userID int64, name string, perms []string) error {
	if userID <= 0 {
		return errors.New("账户 id 不合法")
	}
	raw, err := joinPerms(perms)
	if err != nil {
		return err
	}
	if raw == "" {
		return errors.New("至少要给一项权限，或直接删除该成员")
	}
	_, err = s.db.ExecContext(ctx,
		`INSERT INTO staff(user_id, name, perms, created_at) VALUES(?,?,?,?)
		 ON CONFLICT(user_id) DO UPDATE SET name=excluded.name, perms=excluded.perms`,
		userID, strings.TrimSpace(name), raw, store.Now())
	return err
}

// StaffTouchName 登录时顺手把昵称同步过来，成员列表不至于只有一串数字 id。
func (s *Service) StaffTouchName(ctx context.Context, userID int64, name string) {
	name = strings.TrimSpace(name)
	if name == "" {
		return
	}
	_, _ = s.db.ExecContext(ctx, `UPDATE staff SET name=? WHERE user_id=? AND name<>?`, name, userID, name)
}

func (s *Service) StaffDelete(ctx context.Context, userID int64) error {
	res, err := s.db.ExecContext(ctx, `DELETE FROM staff WHERE user_id=?`, userID)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return errors.New("该成员不存在")
	}
	return nil
}

// StaffBootstrapOwner：第一个登录且账户侧 is_admin=true 的人自动成为超管。
// 这样不用在环境变量里写死谁是谁，也不会出现「后台没人能进」的死锁。
func (s *Service) StaffBootstrapOwner(ctx context.Context, userID int64, name string) (bool, error) {
	n, err := s.StaffCount(ctx)
	if err != nil {
		return false, err
	}
	if n > 0 {
		return false, nil
	}
	if err := s.StaffSave(ctx, userID, name, []string{PermAll}); err != nil {
		return false, err
	}
	return true, nil
}