# 网页端 Wasm（Miuix）方案

## 结论
Miuix 官方发布了 wasm-js 产物（`top.yukonga.miuix.kmp:miuix-ui-wasm-js` 等，0.9.4），
依赖 Compose Foundation 1.12.0 + Kotlin 2.4.20 —— 与 APK 完全同版本。
因此网页可以用 Compose Multiplatform Web(Wasm) 渲染，**复用 APK 的同一套 Miuix 组件**，
不需要再用 CSS 模仿 HyperOS。

## 工程
- 目录：`webapp/`（独立 Gradle 工程，不污染 `android/`）
- 入口：`webapp/composeApp/src/wasmJsMain/kotlin/com/demu/steps/web/main.kt`（`ComposeViewport`）
- 页面：`webapp/composeApp/src/wasmJsMain/kotlin/com/demu/steps/web/App.kt`
- 静态页：`webapp/composeApp/src/wasmJsMain/resources/index.html`（含 WebGL 检测 + 错误红字层）
- 构建：`webapp $ gradle :composeApp:wasmJsBrowserDistribution`
- CI：`.github/workflows/build-web.yml`（云端出包，产出 `miuix-web.zip`）

## 已知约束
- **必须 WebGL**：Compose Web 渲染依赖 WebGL。浏览器未启用 WebGL（省电/精简模式、关闭硬件加速）会白屏，
  `index.html` 里已做检测并给出中文提示而不是白屏。
- **体积**：未压缩 13MB；Caddy 对 `application/wasm` 开 gzip 后首屏约 4.7MB（935KB + 3.5MB + js）。
  首次加载慢，之后有缓存。
- **中文输入**：Compose Web 的 TextField 在部分国产输入法下候选窗定位可能异常，登录页需实测。

## 部署（VPS，`/root/demusteps`）
```bash
# 1. 解压产物到 web/miuix
rm -rf /tmp/mw && mkdir -p /tmp/mw
unzip -o /tmp/miuix-web.zip -d /tmp/mw
rm -rf web/miuix && mkdir -p web/miuix
cp -r /tmp/mw/productionExecutable/* web/miuix/

# 2. web/ 是 COPY 进镜像的，必须重建
docker compose build backend && docker compose up -d backend
```
- 访问路径：`https://step.handemu.com/miuix/`
- 后端 `main.py` 已注册 `.wasm → application/wasm`，否则浏览器拒绝流式实例化。
- `Caddyfile` 已对 wasm/js/html/json/css 显式开启 `encode zstd gzip`（Caddy 默认不压 wasm）。

## 待办
- [ ] 真机确认观感 / 首屏耗时 / 中文输入法
- [ ] 确认后把三个 Tab（刷步、记录、设置）+ 积分中心迁到 Wasm 版
- [ ] 登录页与 Admin 面板迁移（Admin 可先保留 Vant 版，用路径分流）
