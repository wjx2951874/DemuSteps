# -*- coding: utf-8 -*-
"""Demu Auth 邮箱注册全流程测试（独立测试库 + 打桩发信）"""
import os
import sys
import threading
import time

TEST_DB = os.path.abspath("data/test_auth.db")
if os.path.exists(TEST_DB):
    os.remove(TEST_DB)
os.environ["DEMU_DATABASE_URL"] = f"sqlite:///{TEST_DB}"

sys.path.insert(0, os.path.abspath("../demu-auth"))
import demu_auth.router as auth_router  # noqa: E402

captured = {}


def fake_send(email, code, ttl_minutes):
    captured["code"] = code
    print(f"[FAKE-MAIL] {email} code={code}", flush=True)


auth_router.send_verify_code = fake_send

import requests  # noqa: E402
import uvicorn  # noqa: E402
from fastapi import FastAPI  # noqa: E402

from demu_auth.database import init_db  # noqa: E402

app = FastAPI()
app.include_router(auth_router.router)
init_db()  # 建测试库表
t = threading.Thread(
    target=lambda: uvicorn.run(app, host="127.0.0.1", port=3211, log_level="warning"),
    daemon=True,
)
t.start()
time.sleep(2.5)

BASE = "http://127.0.0.1:3211"
ok = True


def check(name, cond, extra=""):
    global ok
    mark = "PASS" if cond else "FAIL"
    if not cond:
        ok = False
    print(f"  [{mark}] {name} {extra}")


print("=== 1. 发验证码 ===")
r = requests.post(f"{BASE}/api/auth/send-code", json={"email": "tester@handemu.com"}, timeout=10)
check("send-code 200", r.status_code == 200, str(r.json()))

print("=== 2. 60s 内重发限流 ===")
r = requests.post(f"{BASE}/api/auth/send-code", json={"email": "tester@handemu.com"}, timeout=10)
check("重发被 429 限流", r.status_code == 429, str(r.json()))

print("=== 3. 错误验证码注册 ===")
r = requests.post(f"{BASE}/api/auth/register", json={"email": "tester@handemu.com", "password": "test123456", "code": "000000"}, timeout=10)
check("错误码被拒 400", r.status_code == 400, str(r.json()))

print("=== 4. 正确验证码注册 ===")
r = requests.post(f"{BASE}/api/auth/register", json={"email": "tester@handemu.com", "password": "test123456", "code": captured.get("code", ""), "nickname": "小明"}, timeout=10)
check("注册成功 200 + token", r.status_code == 200 and r.json().get("token"), str(r.json()))
token = r.json().get("token", "")

print("=== 5. 重复邮箱注册 ===")
r = requests.post(f"{BASE}/api/auth/register", json={"email": "tester@handemu.com", "password": "test123456", "code": "000000"}, timeout=10)
check("重复注册被拒 409", r.status_code == 409, str(r.json()))

print("=== 6. 邮箱登录 ===")
r = requests.post(f"{BASE}/api/auth/login", json={"email": "tester@handemu.com", "password": "test123456"}, timeout=10)
check("登录成功 200", r.status_code == 200 and r.json().get("token"), str(r.json()))

print("=== 7. 错误密码 ===")
r = requests.post(f"{BASE}/api/auth/login", json={"email": "tester@handemu.com", "password": "wrongpass"}, timeout=10)
check("错误密码被拒 401", r.status_code == 401)

print("=== 8. me（鉴权）===")
r = requests.get(f"{BASE}/api/auth/me", headers={"Authorization": f"Bearer {token}"}, timeout=10)
check("me 返回邮箱/昵称", r.status_code == 200 and r.json().get("email") == "tester@handemu.com" and r.json().get("nickname") == "小明", str(r.json()))

print("=== 9. 邮箱格式校验 ===")
r = requests.post(f"{BASE}/api/auth/send-code", json={"email": "not-an-email"}, timeout=10)
check("非法邮箱被拒 422", r.status_code == 422)

print("=== 10. 发码后邮箱已注册检查（换码）===")
r = requests.post(f"{BASE}/api/auth/send-code", json={"email": "tester@handemu.com"}, timeout=10)
check("已注册邮箱发码被拒 409", r.status_code == 409, str(r.json()))

print(f"\n总结果: {'ALL PASS' if ok else 'HAS FAILURES'}")
