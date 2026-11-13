-- DemuAccount (Demu 账户) - 用户头像
-- 头像以 data URL（data:image/jpeg;base64,...）形式存库，客户端上传前已压到 320px / <200KB，
-- 保证单行体积在 D1 限制内，且各端（APK / 网页）都能直接渲染。
ALTER TABLE users ADD COLUMN avatar TEXT;
