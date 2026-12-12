#!/usr/bin/env bash
# DemuPay 冒烟测试：要求服务已用 DEMUPAY_PROVIDER=mock 启动。
set -euo pipefail

BASE="${DEMUPAY_BASE_URL:-http://127.0.0.1:8080}"
USER_NAME="${DEMUPAY_ADMIN_USER:-admin}"
PASS="${DEMUPAY_ADMIN_PASS:-demupay}"
AUTH=(-u "${USER_NAME}:${PASS}")

say() { printf '\n\033[1;34m== %s ==\033[0m\n' "$1"; }
jqget() { python3 -c "import json,sys;d=json.load(sys.stdin);print(d$1)"; }

say "0. 健康检查"
curl -s "${BASE}/api/health"; echo

say "1. 新建商品"
PID=$(curl -s "${AUTH[@]}" -X POST "${BASE}/admin/api/products" \
  -d '{"name":"冒烟卡密","description":"smoke test","price_cents":100,"max_per_order":5}' | jqget "['id']")
echo "product_id=${PID}"

say "2. 导入 3 条卡密（含 1 条重复）"
curl -s "${AUTH[@]}" -X POST "${BASE}/admin/api/cards/import" \
  -d "{\"product_id\":${PID},\"secrets\":[\"SMOKE-A\",\"SMOKE-B\",\"SMOKE-A\"]}"; echo

say "3. 下单 2 件"
ORDER=$(curl -s -X POST "${BASE}/api/orders" -d "{\"product_id\":${PID},\"qty\":2,\"email\":\"smoke@example.com\"}")
echo "${ORDER}"
NO=$(echo "${ORDER}" | jqget "['out_trade_no']")

say "4. 模拟付款"
curl -s -X POST "${BASE}/api/dev/pay/${NO}" | jqget "['status']"

say "5. 再付一次（应仍然只发一次货）"
STATUS2=$(curl -s -X POST "${BASE}/api/dev/pay/${NO}" | jqget "['status']")
echo "status=${STATUS2}"

# 二次调用后卡密数量必须仍是 2
TOKEN=$(curl -s "${BASE}/api/orders/${NO}" | jqget "['delivery_url'].split('token=')[-1]")
COUNT=$(curl -s "${BASE}/api/orders/${NO}/delivery?token=${TOKEN}" | jqget "['secrets'].__len__()")
echo "发放卡密数量=${COUNT}"
[ "${COUNT}" = "2" ] || { echo "❌ 幂等失败：卡密数量应为 2"; exit 1; }

say "6. 库存与统计"
curl -s "${AUTH[@]}" "${BASE}/admin/api/stats"; echo

say "✅ 冒烟通过"