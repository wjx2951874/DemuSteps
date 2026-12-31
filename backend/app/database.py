# -*- coding: utf-8 -*-
"""Demu 刷步 - 业务数据模型

users 表由 demu-auth 统一账户包管理；业务表继承其 Base，
与 users 同库同 metadata，通过 user_id 关联 Demu 账户。
"""
import json
import logging
from datetime import datetime, timezone

from sqlalchemy import Boolean, DateTime, Float, ForeignKey, Integer, String, Text, UniqueConstraint, inspect, text
from sqlalchemy.orm import Mapped, mapped_column, relationship

import app.config  # noqa: F401  # 必须先执行：注册 demu-auth 到 sys.path
from demu_auth.database import SessionLocal, engine, init_db  # noqa: F401  (re-export)
from demu_auth.models import Base, User

logger = logging.getLogger("demu.steps.db")


def utcnow() -> datetime:
    return datetime.now(timezone.utc)


class ZeppAccount(Base):
    """Zepp Life 账号（一个用户可绑定多个；凭据 AES 加密存储）"""
    __tablename__ = "zepp_accounts"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    note: Mapped[str | None] = mapped_column(String(64), default=None)  # 账户备注名（选填，显示用）
    zepp_user: Mapped[str] = mapped_column(Text, nullable=False)       # AES 密文（base64）
    zepp_password: Mapped[str] = mapped_column(Text, nullable=False)   # AES 密文（base64）
    random_min: Mapped[int] = mapped_column(Integer, default=18000)
    random_max: Mapped[int] = mapped_column(Integer, default=25000)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, onupdate=utcnow)
    # 已付过日费的「刷步日」个数（上限 10）：只有当天真的扣了 1 积分才 +1，
    # 没刷的日子不计入，所以 10 天会按实际使用顺延，不是绑定时钟的 10 个自然日。
    paid_days: Mapped[int] = mapped_column(Integer, default=0)
    # 账号指纹（HMAC-SHA256，确定性）：用于「一个 Zepp 账号只能绑在一个 Demu 账户下」。
    # 凭据本身是随机 IV 的 AES 密文，无法直接比对，所以额外存一份不可逆指纹，并加唯一索引。
    zepp_fp: Mapped[str | None] = mapped_column(String(64), unique=True, index=True, default=None)

    user: Mapped[User] = relationship()


class StepLog(Base):
    """刷步记录（账号快照随记录落库，账号后续修改/删除不影响历史）"""
    __tablename__ = "step_logs"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    account_id: Mapped[int | None] = mapped_column(Integer, index=True, nullable=True)
    account_label: Mapped[str | None] = mapped_column(String(128), nullable=True)  # 脱敏快照
    account_name: Mapped[str | None] = mapped_column(String(64), nullable=True)  # 账户备注名快照
    steps: Mapped[int] = mapped_column(Integer, nullable=False)
    success: Mapped[bool] = mapped_column(Boolean, default=False)
    source: Mapped[str] = mapped_column(String(16), default="manual")  # manual / batch / cron
    message: Mapped[str] = mapped_column(Text, default="")
    rule_id: Mapped[int | None] = mapped_column(Integer, nullable=True)  # 自动化规则 ID 快照（cron 来源）
    rule_name: Mapped[str | None] = mapped_column(String(64), nullable=True)  # 规则名快照
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, index=True)


class AutomationRule(Base):
    """自动化规则：一条规则可绑定多个账号、分账号配置步数策略。

    frequency:
      daily            每天
      weekday          工作日（周一~周五）
      weekend          周末（周六~周日）
      custom_weekdays  自定义星期（weekdays: "0,1,2"，0=周一 … 6=周日）
      date_list        指定日期（dates: "2026-12-25,..."）

    step_mode:
      fixed            所有账号刷 fixed_steps
      random_global    所有账号在 random_min~random_max 间随机
      per_account      per_account JSON 按账号覆盖策略
    """
    __tablename__ = "automation_rules"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    name: Mapped[str] = mapped_column(String(64), default="")  # 规则名（可空）
    enabled: Mapped[bool] = mapped_column(Boolean, default=True)

    frequency: Mapped[str] = mapped_column(String(16), default="daily")
    weekdays: Mapped[str] = mapped_column(String(16), default="")
    dates: Mapped[str] = mapped_column(Text, default="")
    hour: Mapped[int] = mapped_column(Integer, default=22)
    minute: Mapped[int] = mapped_column(Integer, default=0)

    account_ids: Mapped[str] = mapped_column(Text, default="")  # 空字符串 = 全部账号
    step_mode: Mapped[str] = mapped_column(String(16), default="fixed")
    fixed_steps: Mapped[int] = mapped_column(Integer, default=15000)
    random_min: Mapped[int] = mapped_column(Integer, default=18000)
    random_max: Mapped[int] = mapped_column(Integer, default=25000)
    per_account: Mapped[str] = mapped_column(Text, default="")  # JSON

    last_run_date: Mapped[str | None] = mapped_column(String(10), default=None)  # 当日去重 YYYY-MM-DD（旧字段，兼容保留）
    last_run_key: Mapped[str | None] = mapped_column(String(64), default=None)  # 当日去重键 YYYY-MM-DD#slot

    # 2026-11 自动化增强：多时段 + 随机窗口 + 重试 + 错峰 + 分段 + 每 N 天 / 每月
    slots: Mapped[str] = mapped_column(Text, default="")          # JSON [{"t":"HH:MM","window":0,"stages":1,"gap":5}]
    retry_count: Mapped[int] = mapped_column(Integer, default=0)   # 失败重试次数 0~3
    retry_gap: Mapped[int] = mapped_column(Integer, default=10)    # 重试间隔（分钟）
    stagger_seconds: Mapped[int] = mapped_column(Integer, default=0)  # 账号错峰（秒）
    skip_done: Mapped[bool] = mapped_column(Boolean, default=False)   # 当天已成功则跳过
    every_n_days: Mapped[int] = mapped_column(Integer, default=1)     # 每 N 天（配合 frequency=every_n_days）
    anchor_date: Mapped[str | None] = mapped_column(String(10), default=None)  # 每 N 天的锚点日期
    monthly_days: Mapped[str] = mapped_column(String(64), default="")  # 每月几号，逗号分隔
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, onupdate=utcnow)

    user: Mapped[User] = relationship()


class ShortcutToken(Base):
    """快捷指令令牌（iOS Shortcuts 等纯 HTTP 客户端用）

    设计：JWT 只有 7 天，放进快捷指令里每周都要重新登录一次；
    这里签发一份长期令牌，只存 sha256 摘要，可吊销、可随时重发。
    """
    __tablename__ = "shortcut_tokens"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    token_hash: Mapped[str] = mapped_column(String(64), unique=True, index=True, nullable=False)
    label: Mapped[str] = mapped_column(String(64), default="")
    revoked: Mapped[bool] = mapped_column(Boolean, default=False)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)
    last_used_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)


class LegacyOrder(Base):
    """老版（2022 快捷指令）付费订单补发记录

    背景：旧快捷指令用 ikey 激活码授权，那套体系停用；老用户重新注册 Demu 账户后，
    凭原爱发电订单号领取一枚等值兑换码。一单只能领一次。
    """
    __tablename__ = "legacy_orders"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    order_no: Mapped[str] = mapped_column(String(64), unique=True, index=True, nullable=False)
    amount_cny: Mapped[float] = mapped_column(Float, default=0)
    points: Mapped[int] = mapped_column(Integer, default=0)      # 0 = 按金额×汇率折算
    remark: Mapped[str] = mapped_column(String(128), default="")
    claimed_by: Mapped[int | None] = mapped_column(Integer, index=True, nullable=True)
    claimed_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)
    code: Mapped[str | None] = mapped_column(String(32), nullable=True)  # 发出的兑换码
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)


def load_json(text: str, default):
    if not text:
        return default
    try:
        return json.loads(text)
    except Exception:
        return default


def ensure_schema() -> None:
    """旧库幂等补列：create_all 不会 ALTER 已存在的表。"""
    inspector = inspect(engine)
    if "step_logs" not in inspector.get_table_names():
        return
    columns = {c["name"] for c in inspector.get_columns("step_logs")}
    with engine.begin() as conn:
        if "account_id" not in columns:
            conn.execute(text("ALTER TABLE step_logs ADD COLUMN account_id INTEGER"))
        if "account_label" not in columns:
            conn.execute(text("ALTER TABLE step_logs ADD COLUMN account_label VARCHAR(128)"))
        if "account_name" not in columns:
            conn.execute(text("ALTER TABLE step_logs ADD COLUMN account_name VARCHAR(64)"))
        if "rule_id" not in columns:
            conn.execute(text("ALTER TABLE step_logs ADD COLUMN rule_id INTEGER"))
        if "rule_name" not in columns:
            conn.execute(text("ALTER TABLE step_logs ADD COLUMN rule_name VARCHAR(64)"))
    if "point_logs" in inspector.get_table_names():
        pcolumns = {c["name"] for c in inspector.get_columns("point_logs")}
        with engine.begin() as conn:
            if "account_id" not in pcolumns:
                conn.execute(text("ALTER TABLE point_logs ADD COLUMN account_id INTEGER"))
    if "zepp_accounts" in inspector.get_table_names():
        zcolumns = {c["name"] for c in inspector.get_columns("zepp_accounts")}
        with engine.begin() as conn:
            if "note" not in zcolumns:
                conn.execute(text("ALTER TABLE zepp_accounts ADD COLUMN note VARCHAR(64)"))
            if "paid_days" not in zcolumns:
                conn.execute(text("ALTER TABLE zepp_accounts ADD COLUMN paid_days INTEGER DEFAULT 0"))
                # 历史账号按流水里已扣过的日费条数回填（每条 daily 流水 = 一个已付费刷步日）
                try:
                    ids = conn.execute(text("SELECT id FROM zepp_accounts")).fetchall()
                    for row in ids:
                        aid = int(row[0])
                        cnt = conn.execute(
                            text("SELECT COUNT(*) FROM point_logs WHERE reason='daily' AND "
                                 "(account_id=:i OR (account_id IS NULL AND ref LIKE :p))"),
                            {"i": aid, "p": f"账号 {aid} 当日第%"},
                        ).scalar() or 0
                        conn.execute(
                            text("UPDATE zepp_accounts SET paid_days = :n WHERE id = :i"),
                            {"n": min(int(cnt), 10), "i": aid},
                        )
                except Exception:
                    pass
    if "automation_rules" in inspector.get_table_names():
        acolumns = {c["name"] for c in inspector.get_columns("automation_rules")}
        with engine.begin() as conn:
            if "name" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN name VARCHAR(64) DEFAULT ''"))
            if "last_run_key" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN last_run_key VARCHAR(64)"))
            if "slots" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN slots TEXT DEFAULT ''"))
            if "retry_count" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN retry_count INTEGER DEFAULT 0"))
            if "retry_gap" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN retry_gap INTEGER DEFAULT 10"))
            if "stagger_seconds" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN stagger_seconds INTEGER DEFAULT 0"))
            if "skip_done" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN skip_done BOOLEAN DEFAULT 0"))
            if "every_n_days" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN every_n_days INTEGER DEFAULT 1"))
            if "anchor_date" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN anchor_date VARCHAR(10)"))
            if "monthly_days" not in acolumns:
                conn.execute(text("ALTER TABLE automation_rules ADD COLUMN monthly_days VARCHAR(64) DEFAULT ''"))
    # 付费相关新表：create_all 幂等（已存在表跳过，新表创建）
    Base.metadata.create_all(bind=engine)

    # point_logs.idem_key：支付入账幂等键。老库要补列 + 建唯一索引，
    # 否则两个并发回调（推送 + App 轮询）可能都判定「未入账」而各加一次积分。
    try:
        with engine.begin() as conn:
            cols = {r[1] for r in conn.execute(text("PRAGMA table_info(point_logs)"))}
            if "idem_key" not in cols:
                conn.execute(text("ALTER TABLE point_logs ADD COLUMN idem_key VARCHAR(64)"))
            conn.execute(text(
                "CREATE UNIQUE INDEX IF NOT EXISTS ix_point_logs_idem_key "
                "ON point_logs(idem_key)"
            ))
    except Exception as exc:  # 非 SQLite 或权限问题不阻断启动
        logger.warning("point_logs.idem_key 迁移跳过：%s", exc)


# ---------- 积分 / 付费（2026-11-01 新增） ----------

class PointAccount(Base):
    """积分账户：积分归属 Demu 账户总池，按 Zepp Life 账号独立计费"""
    __tablename__ = "point_accounts"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), unique=True, index=True, nullable=False)
    points: Mapped[int] = mapped_column(Integer, default=0)            # 当前余额
    total_recharged: Mapped[int] = mapped_column(Integer, default=0)   # 累计充值（兑换码+订单，不含试用赠送）
    trial_granted: Mapped[bool] = mapped_column(Boolean, default=False)  # 是否已发注册试用赠送
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, onupdate=utcnow)


class PointLog(Base):
    """积分流水（delta 正=入账 负=扣费）"""
    __tablename__ = "point_logs"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    # 关联刷步账号（日费/阶梯费流水）；入账类流水为空。累计扣费按它精确汇总，不再靠 ref 字符串匹配。
    account_id: Mapped[int | None] = mapped_column(Integer, index=True, nullable=True)
    delta: Mapped[int] = mapped_column(Integer, nullable=False)
    reason: Mapped[str] = mapped_column(String(16), default="")  # trial/bind/daily/overuse/redeem/order/refund/admin
    ref: Mapped[str] = mapped_column(Text, default="")
    # 支付入账幂等键（pay:<订单号> / revoke:<订单号>），唯一约束兜住并发重复回调。
    # 普通流水留空；SQLite/MySQL 的唯一索引对多个 NULL 不冲突。
    idem_key: Mapped[str | None] = mapped_column(String(64), unique=True, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, index=True)


class RedeemCode(Base):
    """兑换码：管理员生成，用户兑换入账"""
    __tablename__ = "redeem_codes"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    code: Mapped[str] = mapped_column(String(32), unique=True, index=True, nullable=False)
    points: Mapped[int] = mapped_column(Integer, nullable=False)
    status: Mapped[str] = mapped_column(String(16), default="unused")  # unused/used/disabled
    used_by: Mapped[int | None] = mapped_column(Integer, nullable=True)
    used_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)
    expires_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)  # 可空=永不过期
    note: Mapped[str] = mapped_column(String(128), default="")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)


class TrialGrant(Base):
    """试用积分发放台账：一台设备 / 一个邮箱 / 一个 IP 每天只能领一次试用。

    只存邮箱别名键、设备哈希、IP 前两段，不存原始身份信息；
    用来堵「Zepp 号随便注册 → 换号换账户无限领 10 分试用」的循环。
    """
    __tablename__ = "trial_grants"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), unique=True, index=True, nullable=False)
    email_key: Mapped[str] = mapped_column(String(128), default="", index=True)
    device_id: Mapped[str] = mapped_column(String(64), default="", index=True)
    ip_share: Mapped[str] = mapped_column(String(64), default="", index=True)
    # 风险评分与处置：full=正常发放 10 分；defer=先发 6 分，首次刷步成功再补 4 分；denied=不发
    score: Mapped[int] = mapped_column(Integer, default=0)
    tier: Mapped[str] = mapped_column(String(16), default="full", index=True)
    reasons: Mapped[str] = mapped_column(Text, default="")
    deferred_points: Mapped[int] = mapped_column(Integer, default=0)
    deferred_granted: Mapped[bool] = mapped_column(Boolean, default=False)
    # 绑定成功后回写的 Zepp 账号指纹：同一 Zepp 号出现在多个试用账户里 = 换壳重领
    zepp_fp: Mapped[str] = mapped_column(String(64), default="", index=True)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)


class AfdianBinding(Base):
    """【已停用】历史表：爱发电账号 ↔ Demu 账户的永久绑定。

    按用户要求（2026-11-28）取消永久绑定：爱发电只按「单笔订单」核销归属，
    核完即结束，不再学习/记录账号与账户的对应关系。本表仅保留结构，代码不再读写。
    """
    __tablename__ = "afdian_bindings"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    afdian_uid: Mapped[str] = mapped_column(String(64), unique=True, index=True, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)


class RechargeOrder(Base):
    """充值订单：用户提交爱发电订单号 → 待核销 → 管理员/自动核销入账"""
    __tablename__ = "recharge_orders"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    order_no: Mapped[str] = mapped_column(String(64), unique=True, index=True, nullable=False)  # 爱发电订单号
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), index=True, nullable=False)
    platform: Mapped[str] = mapped_column(String(16), default="afdian")
    amount_cny: Mapped[float] = mapped_column(Float, default=0)   # 支付金额（元）
    points: Mapped[int] = mapped_column(Integer, default=0)       # 应入账积分（人工核销时确定）
    status: Mapped[str] = mapped_column(String(16), default="pending")  # pending/verified/void
    remark: Mapped[str] = mapped_column(Text, default="")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)
    verified_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)
    verified_by: Mapped[int | None] = mapped_column(Integer, nullable=True)


class GroupInvite(Base):
    """官方交流群入群口令：每个用户一个专属口令，机器人审批时按口令核对身份。

    join_code 全局唯一；首次进入加群入口时惰性生成，落库后不变。
    """
    __tablename__ = "group_invites"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(ForeignKey("users.id"), unique=True, index=True, nullable=False)
    join_code: Mapped[str] = mapped_column(String(24), unique=True, index=True, nullable=False)
    # 入群状态：pending 待审批 / joined 已入群 / rejected 已拒绝
    group_status: Mapped[str] = mapped_column(String(16), default="pending", index=True)
    joined_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)
    joined_by: Mapped[int | None] = mapped_column(Integer, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)
    used_at: Mapped[datetime | None] = mapped_column(DateTime, nullable=True)


class AppConfig(Base):
    """可随时修改的配置（积分规则文案等）：管理后台改完立即生效，不用重新发版"""
    __tablename__ = "app_config"

    key: Mapped[str] = mapped_column(String(64), primary_key=True)
    value: Mapped[str] = mapped_column(Text, default="")
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, onupdate=utcnow)


class AccountDailyUsage(Base):
    """账号当日刷步次数与计费进度（自然日 00:00 重置）"""
    __tablename__ = "account_daily_usage"
    __table_args__ = (UniqueConstraint("account_id", "date", name="uq_account_date"),)

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    account_id: Mapped[int] = mapped_column(Integer, index=True, nullable=False)
    date: Mapped[str] = mapped_column(String(10), nullable=False)  # YYYY-MM-DD
    count: Mapped[int] = mapped_column(Integer, default=0)         # 当日成功请求次数
    daily_charged: Mapped[bool] = mapped_column(Boolean, default=False)  # 当日日费是否已收
    last_tier: Mapped[int] = mapped_column(Integer, default=0)     # 已收超额档位（0=未超）
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow)


class LegacyClaimAttempt(Base):
    """老用户补发领取尝试日志（排查「领取失败」反馈用）。

    单号一律只存打码片段（前 6 位 + 后 4 位），同时记录原始长度与归一化后长度：
    这两个数字一对比就能判断用户是「位数没填全」还是「夹了换行/零宽等杂质」，
    或者名单里确实没有这笔；不用再去翻容易滚掉的容器日志。
    """
    __tablename__ = "legacy_claim_attempts"

    id: Mapped[int] = mapped_column(Integer, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(Integer, index=True, default=0)
    raw_masked: Mapped[str] = mapped_column(String(64), default="")    # 用户原始输入（打码）
    raw_len: Mapped[int] = mapped_column(Integer, default=0)
    norm_masked: Mapped[str] = mapped_column(String(64), default="")   # 归一化后（打码）
    norm_len: Mapped[int] = mapped_column(Integer, default=0)
    has_weird: Mapped[bool] = mapped_column(Boolean, default=False)    # 原始输入含非字母数字
    result: Mapped[str] = mapped_column(String(24), default="", index=True)
    # ok / not_found / already_claimed / ambiguous / bad_input / throttled
    matched_masked: Mapped[str] = mapped_column(String(64), default="")  # 命中的库内单号（打码）
    prefix_matched: Mapped[bool] = mapped_column(Boolean, default=False)
    points: Mapped[int] = mapped_column(Integer, default=0)
    ip: Mapped[str] = mapped_column(String(64), default="")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=utcnow, index=True)
