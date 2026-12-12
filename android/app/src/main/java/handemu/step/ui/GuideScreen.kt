package com.handemu.step.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.handemu.step.platform.TutorialImage
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 使用教程二级屏：首页引导条、设置页教程入口共用同一份内容。
 *
 * @param onBack 返回上一页（首页引导条进入 / 设置页进入都走这个回调）
 */
@Composable
fun GuideScreen(onBack: () -> Unit) {
    val guideScroll = MiuixScrollBehavior()
    Scaffold(
        containerColor = MiuixTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize().nestedScroll(guideScroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                largeTitle = "使用教程",
                scrollBehavior = guideScroll,
                title = "使用教程",
                navigationIcon = { MiuixBackButton(onClick = onBack) },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            GuideSectionTitle("一、注册并登录 Demu 账户")
            GuideBody("在网页或安卓 App 上注册并登录 Demu 账户。")

            GuideSectionTitle("二、注册 Zepp Life 账号并与 Demu 刷步关联")
            GuideBody("Demu 刷步只能修改 Zepp Life 账户里的步数，所以需要先注册一个 Zepp Life 账号并绑定至 Demu 刷步。")
            GuideSub("注册 Zepp Life 账户")
            GuideBody("1. 在应用商店下载「Zepp Life（原小米运动）」，打开后在登录页点底部「注册」，地区选「中国大陆」（注册后不能再改）。")
            GuideBody("2. 用邮箱注册并设置登录密码；邮箱和密码一定要记牢，后面在 Demu 刷步绑定账号时要填。")
            GuideBody("3. 勾选「我已阅读并同意」相关协议后提交。不要用 Apple、小米、微信等第三方账号一键登录，否则 Demu 没法用账号密码绑定。")
            TutorialImage("guide_login", "① Zepp Life 登录页：点底部「注册」进入注册")
            TutorialImage("guide_register", "② 注册页：选中国大陆，用邮箱注册、设密码并牢记，勾选协议后提交")
            GuideSub("绑定到 Demu 刷步")
            GuideBody("回到 Demu 新增账号：填写 Zepp Life 的邮箱、登录密码和备注（如「主号」），提交后系统先校验账密是否正确。绑定一个 Zepp Life 账号扣 5 积分；新注册赠送 10 积分试用；一个 Zepp Life 账号只能绑定在一个 Demu 账户下。")

            GuideSectionTitle("三、绑定第三方平台")
            GuideBody("若希望步数出现在微信运动、支付宝运动等平台，需先在 Zepp Life 里完成授权绑定。")
            GuideBody("1. 打开 Zepp Life，进入「我的 → 第三方接入」，选择要同步的平台：微信在扫码后按提示关注「华米科技」公众号并完成绑定；支付宝跳转后点「确认授权」。")
            GuideBody("2. 首次绑定后刷步数据有延迟，直接到对应平台的运动页面查看即可。")
            GuideNote("QQ 运动暂不支持同步；部分用户的微信/支付宝账号可能被平台风控，可能步数不同步、被平台暂时封禁步数排名等功能，届时请暂停使用本工具至功能恢复。")

            GuideSectionTitle("四、手动刷步")
            GuideBody("可在安卓 App 或网页上操作。")
            GuideBody("1. 在账号卡片点「刷步」，可选固定步数，或在随机区间内自动取值。")
            GuideBody("2. 提交后等待结果：成功后步数写入 Zepp Life，会同步到第三节已绑定的平台。")
            GuideBody("3. 可在「执行记录」里查看每次刷步的步数、时间、来源和结果，其中失败的刷步会显示原因。")

            GuideSectionTitle("五、自动化刷步")
            GuideBody("1. 新建规则，选择生效账号、步数方式和执行时间（每天 / 每周指定日期 / 每月指定日期 / 其他自定义规则），保存后自动生效。")
            GuideBody("2. 远端服务器将会按照自动化规则自动执行，可在记录里查看执行情况；规则随时可开关、编辑或删除。")

            GuideSectionTitle("六、iOS 快捷指令")
            GuideBody("除网页外，iPhone 还能用「快捷指令」调用服务：")
            GuideBody("1. 根据指引前往网页注册并登录 Demu 账户，在网页令牌页生成令牌后复制，粘贴到快捷指令里即可（无需再填账号密码）；令牌可在网页中查看与吊销。")
            GuideBody("2. 在 iOS「快捷指令」里根据提示为指定 Zepp Life 账户按照自定义规则刷步。")
            GuideBody("3. 可加到主屏幕或小组件，一键运行。")

            GuideSectionTitle("七、常见问题")
            GuideBody("提交成功但平台看不到步数：先确认 Zepp Life 第三方已绑定（若已绑定仍未同步，可能账号被第三方平台风控，建议过一段时间再使用本工具）；数据有延迟，稍后再看。")
            GuideBody("提示「账号或密码错误」：确认 Zepp Life 是用账号密码登录，而不是微信 / 小米一键登录；可在 Zepp Life 内重置密码后再填。")
            GuideBody("提示积分不足：进「积分中心」通过兑换码或在线支付充值；刷步失败不扣费。")
            GuideBody("长期不同步：可在 Zepp Life 内注销后重新注册，重新完成第三方绑定，再回 Demu 绑定。")
            GuideNote("服务规则按当前方案执行，平台保留调整权；具体积分与扣费以「积分中心」展示为准。")
        }
    }
}

/** 教程小节标题：body1 加粗 */
@Composable
private fun GuideSectionTitle(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body1,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
    )
}

/** 教程小节标题：body2 加粗，次于章节标题 */
@Composable
private fun GuideSub(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        fontWeight = FontWeight.Bold,
        color = MiuixTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

/** 教程正文：body2 常规行距 */
@Composable
private fun GuideBody(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onBackground,
        modifier = Modifier.padding(vertical = 3.dp),
    )
}

/** 教程备注：浅灰卡片 + 次要色小字 */
@Composable
private fun GuideNote(text: String) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.padding(12.dp),
        )
    }
}
