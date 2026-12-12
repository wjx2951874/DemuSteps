package com.handemu.step.web

import com.handemu.step.api.Http
import com.handemu.step.api.HttpEngine
import com.handemu.step.api.NetException
import com.handemu.step.data.Kv
import com.handemu.step.data.KvStore
import com.handemu.step.ui.PlatformHooks
import io.ktor.client.HttpClient
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpMethod
import io.ktor.http.headers
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.browser.localStorage
import kotlinx.coroutines.launch

/**
 * 网页端平台实现：与 APK 一一对应
 *   SharedPreferences → localStorage
 *   OkHttp            → Ktor(Js/fetch)
 *   Toast             → 页面内轻提示（由 WebApp 注入）
 *   返回键            → 浏览器不拦截（页面内自带返回按钮）
 */
class LocalStorageKv : KvStore {
    override fun getString(key: String, def: String?): String? =
        localStorage.getItem(key) ?: def
    override fun putString(key: String, value: String?) {
        if (value == null) localStorage.removeItem(key) else localStorage.setItem(key, value)
    }
    override fun getInt(key: String, def: Int): Int =
        localStorage.getItem(key)?.toIntOrNull() ?: def
    override fun putInt(key: String, value: Int) {
        localStorage.setItem(key, value.toString())
    }
    override fun remove(key: String) {
        localStorage.removeItem(key)
    }
}

class KtorEngine : HttpEngine {
    private val client = HttpClient()

    override suspend fun exec(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?,
        connectTimeoutMs: Long,
        readTimeoutMs: Long,
    ): Pair<Int, String> {
        return try {
            val resp = client.request(url) {
                this.method = HttpMethod(method)
                headers { headers.forEach { (k, v) -> append(k, v) } }
                if (body != null) setBody(body)
            }
            resp.status.value to resp.bodyAsText()
        } catch (e: Throwable) {
            throw NetException(e.message ?: "network error")
        }
    }
}

/** 网页端注入：HTTP / 存储 / 平台钩子 */
fun installWebPlatform(toast: (String) -> Unit = { webToast(it) }) {
    Kv.store = LocalStorageKv()
    Http.engine = KtorEngine()
    PlatformHooks.clientTag = "web"
    PlatformHooks.nowMillis = { kotlinx.datetime.Clock.System.now().toEpochMilliseconds() }
    PlatformHooks.toast = toast
    PlatformHooks.openUrl = { url -> openWindow(url) }
    PlatformHooks.copyText = { text -> copyToClipboard(text) }
    PlatformHooks.pickImage = { cb -> pickImageFromBrowser(cb) }
    PlatformHooks.saveAvatar = { dataUrl ->
        runCatching { localStorage.setItem("demu_avatar.dat", dataUrl); true }.getOrDefault(false)
    }
    PlatformHooks.loadAvatar = {
        runCatching { localStorage.getItem("demu_avatar.dat")?.takeIf { it.isNotBlank() } }.getOrNull()
    }
    PlatformHooks.decodeImage = { dataUrl ->
        runCatching {
            val comma = dataUrl.indexOf(',')
            val b64 = if (comma >= 0) dataUrl.substring(comma + 1) else dataUrl
            org.jetbrains.skia.Image.makeFromEncoded(
                kotlin.io.encoding.Base64.decode(b64)
            ).toComposeImageBitmap()
        }.getOrNull()
    }
}

/** 页面内轻提示（Miuix 风格小卡片，右下角浮出） */
fun webToast(message: String) {
    val el = """
        (function(msg){
          var d=document.getElementById('demu-toast');
          if(!d){d=document.createElement('div');d.id='demu-toast';
            d.style.cssText='position:fixed;bottom:96px;left:50%;transform:translateX(-50%);background:#1f1f1f;color:#fff;padding:10px 18px;border-radius:14px;font:14px/1.4 system-ui;box-shadow:0 8px 24px rgba(0,0,0,.28);opacity:0;transition:opacity .18s;z-index:99999;pointer-events:none';
            document.body.appendChild(d);}
          d.textContent=msg;d.style.opacity='1';
          clearTimeout(d._t);d._t=setTimeout(function(){d.style.opacity='0';},1800);
        })("${message.replace("\"", "\\\"").replace("\\", "\\\\")}")
    """.trimIndent()
    jsExec(el)
}

fun openWindow(url: String) {
    jsExec("window.open('${url.replace("'", "\\'")}','_blank')")
}

fun copyToClipboard(text: String) {
    val escaped = text.replace("\\", "\\\\").replace("`", "\\`").replace("$", "\\$")
    jsExec("navigator.clipboard && navigator.clipboard.writeText(`$escaped`)")
}

/** 极薄 JS 执行桥（仅用于浏览器 API，不参与业务逻辑） */
@Suppress("UNUSED_PARAMETER")
private fun jsExec(code: String) {
    evalJs(code)
}

@JsFun("(code) => { (0, eval)(code); }")
external fun evalJs(code: String)

@JsFun("(n) => (window[n] === undefined ? '' : String(window[n]))")
external fun jsGetGlobal(n: String): String

/** 网页选图：弹系统文件框，读到 dataURL 后放在 window.__demuAvatar 里，由轮询取回 */
private fun pickImageFromBrowser(cb: (String?) -> Unit) {
    jsExec(
        """
        (function(){
          window.__demuAvatar = '';
          var inp = document.createElement('input');
          inp.type = 'file'; inp.accept = 'image/*';
          inp.onchange = function(){
            var f = inp.files && inp.files[0];
            if (!f) { window.__demuAvatar = 'cancel'; return; }
            var r = new FileReader();
            r.onload = function(){ window.__demuAvatar = String(r.result || 'cancel'); };
            r.readAsDataURL(f);
          };
          inp.click();
        })()
        """.trimIndent()
    )
    jsLaunch {
        repeat(120) {
            kotlinx.coroutines.delay(100)
            val data = jsGetGlobal("__demuAvatar")
            if (data.isNotEmpty()) {
                if (data == "cancel") { cb(null) } else { cb(data) }
                window_setEmpty()
                return@jsLaunch
            }
        }
        cb(null)
    }
}

private fun window_setEmpty() {
    jsExec("window.__demuAvatar = ''")
}

/** data:image/xxx;base64,AAAA → ByteArray（只保留 base64 段落） */
private val webScope = kotlinx.coroutines.MainScope()

private fun jsLaunch(block: suspend () -> Unit) {
    webScope.launch { block() }
}
