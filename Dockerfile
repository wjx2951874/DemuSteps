# DemuSteps 后端镜像（FastAPI + mimotion + demu-auth）
# 构建：docker build -t demu-steps .
FROM python:3.12-slim

WORKDIR /app

# 先装依赖（利用层缓存）
COPY backend/requirements.txt /app/backend/requirements.txt
RUN pip install --no-cache-dir -r /app/backend/requirements.txt

# 源码（路径布局与本地一致，config/zepp_client 按相对路径注册模块）
COPY backend/ /app/backend/
COPY demu-auth/ /app/demu-auth/
COPY vendor/mimotion/ /app/vendor/mimotion/
COPY web/ /app/web/

WORKDIR /app/backend

EXPOSE 3210
CMD ["python", "run.py"]
