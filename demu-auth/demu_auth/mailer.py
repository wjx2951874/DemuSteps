# -*- coding: utf-8 -*-
"""Demu Auth - 阿里云邮箱 SMTP 发信（注册验证码）"""
import logging
import smtplib
from email.header import Header
from email.mime.text import MIMEText
from email.utils import formataddr

from demu_auth.config import SMTP_FROM, SMTP_HOST, SMTP_PASSWORD, SMTP_PORT, SMTP_USER

logger = logging.getLogger("demu.mailer")


class MailError(Exception):
    """发信失败（由路由层转成可读错误返回给用户）"""


def send_verify_code(to_email: str, code: str, ttl_minutes: int) -> None:
    """发送注册验证码邮件。失败抛 MailError。"""
    subject = "【Demu】账户注册验证码"
    body = (
        f"你好，\n\n"
        f"你在 Demu 账户注册中使用的验证码是：{code}\n\n"
        f"验证码 {ttl_minutes} 分钟内有效，请尽快输入完成注册。\n"
        f"如非本人操作，请忽略本邮件。\n\n"
        f"—— Demu 服务（handemu.com）"
    )
    _send(to_email, subject, body)


def _send(to_email: str, subject: str, body: str) -> None:
    msg = MIMEText(body, "plain", "utf-8")
    msg["Subject"] = Header(subject, "utf-8")
    msg["From"] = formataddr(("Demu", SMTP_FROM))
    msg["To"] = to_email
    try:
        with smtplib.SMTP_SSL(SMTP_HOST, SMTP_PORT, timeout=20) as server:
            server.login(SMTP_USER, SMTP_PASSWORD)
            server.sendmail(SMTP_FROM, [to_email], msg.as_string())
    except Exception as exc:  # 网络 / 认证 / 限流统一转可读错误
        logger.error("邮件发送失败 to=%s err=%s", to_email, type(exc).__name__)
        raise MailError(f"邮件发送失败（{type(exc).__name__}），请稍后再试") from exc
