# -*- coding: utf-8 -*-
"""邮箱质量判定：一次性 / 临时邮箱域名黑名单。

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
