#!/usr/bin/env python3
"""部署网页产物后跑一次：为每个 .wasm 生成 .br / .gz 预压缩文件。
用法：python3 scripts/web_compress.py /root/demusteps/web
"""
import glob, os, sys, gzip, shutil
try:
    import brotli
except ImportError:
    brotli = None

root = sys.argv[1] if len(sys.argv) > 1 else "."
for f in glob.glob(os.path.join(root, "*.wasm")):
    if brotli:
        br = f + ".br"
        if not os.path.exists(br) or os.path.getmtime(br) < os.path.getmtime(f):
            open(br, "wb").write(brotli.compress(open(f, "rb").read(), quality=11))
            print(br, os.path.getsize(br))
    gz = f + ".gz"
    if not os.path.exists(gz) or os.path.getmtime(gz) < os.path.getmtime(f):
        with open(f, "rb") as i, gzip.open(gz, "wb", compresslevel=9) as o:
            shutil.copyfileobj(i, o)
        print(gz, os.path.getsize(gz))
