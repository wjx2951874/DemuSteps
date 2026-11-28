# -*- coding: utf-8 -*-
"""邮箱质量判定：一次性 / 临时邮箱域名黑名单 + 域名能否收信（MX/A）。

对照主流风控做法（Stripe、Sift 都把「一次性邮箱域名」列为基础信号）：
低成本、低误伤，先拦掉公开的临时邮箱服务，剩下的再用设备/IP 兜。
"""
DISPOSABLE_DOMAINS = {
    # 国际常见
    "mailinator.com", "mailinator2.com", "mailinator.net", "mailinator.org",
    "guerrillamail.com", "guerrillamail.net", "guerrillamail.org", "guerrillamail.de",
    "sharklasers.com", "grr.la", "guerrillamail.info", "guerrillamail.biz",
    "10minutemail.com", "10minutemail.net", "10minutemail.co.za",
    "temp-mail.org", "temp-mail.io", "tempmail.com", "tempmailaddress.com", "tempmail.ninja",
    "maildrop.cc", "yopmail.com", "yopmail.fr", "yopmail.net",
    "dispostable.com", "discard.email", "discardmail.com", "discardmail.de",
    "trashmail.com", "trashmail.net", "trashmail.de", "trashmail.org",
    "fake-mail.net", "fakeemail.net", "spamgourmet.com", "spamgourmet.net",
    "mohmal.com", "luxusmail.org", "emailfake.com", "generator.email",
    "getnada.com", "nada.email", "mailnesia.com", "mintemail.com",
    "throwawaymail.com", "mailcatch.com", "inboxkitten.com", "burner.kiwi",
    "tempinbox.com", "tempemail.net", "tempemail.co", "tempail.com",
    "mailsac.com", "harakirimail.com", "mail-temp.com", "tempmailer.com",
    "emailondeck.com", "fakemailgenerator.com", "burnermail.io", "anonbox.net",
    "1secmail.com", "1secmail.net", "1secmail.org", "cock.li",
    "vmmails.com", "kzccv.com", "chacuo.net", "24mail.chacuo.net",
}

# 后缀匹配：域名以这些结尾的也算（含子域）
DISPOSABLE_SUFFIXES = (
    "mailinator.com", "guerrillamail.com", "temp-mail.org", "temp-mail.io",
    "yopmail.com", "sharklasers.com", "chacuo.net", "1secmail.com",
)


def email_domain(email: str) -> str:
    mail = (email or "").strip().lower()
    return mail.split("@", 1)[1] if "@" in mail else ""


def is_disposable(email: str) -> bool:
    domain = email_domain(email)
    if not domain:
        return False
    if domain in DISPOSABLE_DOMAINS:
        return True
    return any(domain == s or domain.endswith("." + s) for s in DISPOSABLE_SUFFIXES)


# ---------- 域名能否收信（MX / A 记录） ----------
# 黑名单只能拦「已被收录」的临时邮箱；新域名、私搭 catch-all 域名拦不住。
# 真正能收信的域名必须有 MX（或少数用 A 兜底），没有记录的域名基本是「一次性壳」。
import os
import time

try:  # dnspython 缺失时整段降级为「不判定」，不影响主流程
    import dns.resolver as _resolver
    _HAS_DNS = True
except Exception:  # pragma: no cover
    _resolver = None
    _HAS_DNS = False

_MX_TTL = 6 * 3600
_MX_CACHE: dict[str, tuple[float, bool]] = {}
_MX_CACHE_MAX = 5000


def mx_check_enabled() -> bool:
    return os.environ.get("DEMU_MX_CHECK", "1") not in ("0", "false", "False", "")


def domain_receivable(domain: str, timeout: float = 2.0) -> bool | None:
    """True=域名有 MX/A（正常）；False=域名不存在或无法收信；None=未启用/查询失败（按未知处理）。"""
    domain = (domain or "").strip().lower()
    if not domain or not _HAS_DNS or not mx_check_enabled():
        return None
    hit = _MX_CACHE.get(domain)
    if hit and time.time() - hit[0] < _MX_TTL:
        return hit[1]
    ok = False
    try:
        r = _resolver.Resolver()
        r.timeout = timeout
        r.lifetime = timeout
        try:
            ans = r.resolve(domain, "MX", raise_on_no_answer=False)
            # dnspython 2.9 起 answer 属性可能为 None，真正的记录在 rrset 上
            ok = bool(ans.rrset)
        except Exception:
            ok = False
        if not ok:
            # 少数域名用 A 记录收信（无 MX 但仍能投递），再给一次机会
            try:
                ans = r.resolve(domain, "A", raise_on_no_answer=False)
                ok = bool(ans.rrset)
            except Exception:
                ok = False
    except Exception:
        return None
    if len(_MX_CACHE) > _MX_CACHE_MAX:
        _MX_CACHE.clear()
    _MX_CACHE[domain] = (time.time(), ok)
    return ok
