package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demu.steps.api.AccountOut
import com.demu.steps.api.Api
import com.demu.steps.api.ApiException
import com.demu.steps.api.unauthorized
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.FloatingActionButton
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.Contacts
import top.yukonga.miuix.kmp.icon.extended.More
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/**
 * 刷步 Tab：多 Zepp 账号卡片管理。
 * - 点击卡片 → 底部抽屉选择固定/随机步数后立即刷步
 * - 长按卡片 → 底部抽屉编辑账号 / 随机范围 / 删除（密码留空不修改）
 * - 右下角 FAB → 添加账号
 * - 顶部「统一刷步」→ 给全部账号刷相同固定步数
 */
@Composable
fun StepTab(
    token: String?,
    onNeedLogin: (() -> Unit) -> Unit,
    onSessionExpired: () -> Unit,
    onError: (String, String) -> Unit,
) {
    var accounts by remember { mutableStateOf<List<AccountOut>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val currentToken by rememberUpdatedState(token)
    val scope = rememberCoroutineScope()

    // 本地结果弹窗
    var infoVisible by remember { mutableStateOf(false) }
    var infoTitle by remember { mutableStateOf("提示") }
    var infoMessage by remember { mutableStateOf("") }
    var confirmVisible by remember { mutableStateOf(false) }
    var confirmTitle by remember { mutableStateOf("确认") }
    var confirmMessage by remember { mutableStateOf("") }
    var confirmAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // 添加账号抽屉
    var showAdd by remember { mutableStateOf(false) }
    var addUser by remember { mutableStateOf("") }
    var addPass by remember { mutableStateOf("") }
    var addMin by remember { mutableFloatStateOf(12000f) }
    var addMax by remember { mutableFloatStateOf(20000f) }

    // 编辑账号抽屉
    var showEdit by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<AccountOut?>(null) }
    var editUser by remember { mutableStateOf("") }
    var editPass by remember { mutableStateOf("") }
    var editMin by remember { mutableFloatStateOf(12000f) }
    var editMax by remember { mutableFloatStateOf(20000f) }

    // 单账号刷步抽屉
    var showRun by remember { mutableStateOf(false) }
    var runningAccount by remember { mutableStateOf<AccountOut?>(null) }
    var runMode by remember { mutableStateOf("fixed") }
    var runSteps by remember { mutableFloatStateOf(15000f) }

    // 统一刷步抽屉
    var showBatch by remember { mutableStateOf(false) }
    var batchSteps by remember { mutableFloatStateOf(15000f) }

    // 刷步确认弹窗（InstallerX 风格：点"开始"后先弹确认再执行）
    var showBatchConfirm by remember { mutableStateOf(false) }
    var showRunConfirm by remember { mutableStateOf(false) }

    // 滚动 tick：驱动液态玻璃 backdrop 重录（滚动不黑块）
    val sScroll = rememberScrollState()
    LaunchedEffect(sScroll) {
        androidx.compose.runtime.snapshotFlow { sScroll.value }.collect { ScrollTick.value++ }
    }

    fun showInfo(title: String, message: String) {
        infoTitle = title
        infoMessage = message
        infoVisible = true
    }

    fun loadAccounts() {
        val t = currentToken ?: return
        loading = true
        scope.launch {
            try {
                accounts = Api.listAccounts(t).items
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired() else onError("加载失败", e.message ?: "无法获取账号列表")
            } catch (e: Exception) {
                onError("网络错误", "无法连接服务器，请检查网络后重试")
            }
            loading = false
        }
    }

    LaunchedEffect(token) {
        if (token == null) {
            accounts = emptyList()
            return@LaunchedEffect
        }
        loadAccounts()
    }

    fun openAdd() {
        addUser = ""
        addPass = ""
        addMin = 12000f
        addMax = 20000f
        showAdd = true
    }

    fun saveAdd() {
        val t = currentToken
        if (t == null) {
            onNeedLogin { openAdd() }
            return
        }
        if (addUser.trim().length < 3) {
            showInfo("提示", "请填写正确的 Zepp 账号（至少 3 位）")
            return
        }
        if (addPass.isBlank()) {
            showInfo("提示", "请填写 Zepp 密码")
            return
        }
        if (addMin > addMax) {
            showInfo("提示", "随机步数下限不能大于上限")
            return
        }
        scope.launch {
            try {
                Api.createAccount(t, addUser.trim(), addPass, addMin.toInt(), addMax.toInt())
                showAdd = false
                showInfo("提示", "账号已添加")
                loadAccounts()
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired() else showInfo("添加失败", e.message ?: "添加失败，请稍后重试")
            } catch (e: Exception) {
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    fun openEdit(account: AccountOut) {
        editing = account
        editUser = ""
        editPass = ""
        editMin = account.randomMin.toFloat()
        editMax = account.randomMax.toFloat()
        showEdit = true
    }

    fun saveEdit() {
        val t = currentToken ?: return
        val account = editing ?: return
        if (editUser.trim().isNotEmpty() && editUser.trim().length < 3) {
            showInfo("提示", "Zepp 账号至少 3 位；留空则不修改")
            return
        }
        if (editMin > editMax) {
            showInfo("提示", "随机步数下限不能大于上限")
            return
        }
        scope.launch {
            try {
                Api.updateAccount(
                    t, account.id,
                    zeppUser = editUser.trim().ifBlank { null },
                    zeppPassword = editPass.ifBlank { null },
                    randomMin = editMin.toInt(),
                    randomMax = editMax.toInt(),
                )
                showEdit = false
                showInfo("提示", "账号已更新")
                loadAccounts()
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired() else showInfo("保存失败", e.message ?: "保存失败，请稍后重试")
            } catch (e: Exception) {
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    fun confirmDelete() {
        val t = currentToken ?: return
        val account = editing ?: return
        scope.launch {
            try {
                Api.deleteAccount(t, account.id)
                showEdit = false
                showInfo("提示", "账号已删除")
                loadAccounts()
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired() else showInfo("删除失败", e.message ?: "删除失败，请稍后重试")
            } catch (e: Exception) {
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    fun openRun(account: AccountOut) {
        runningAccount = account
        runMode = "fixed"
        runSteps = account.randomMin.toFloat().coerceIn(1000f, 98800f)
        showRun = true
    }

    fun doRunSingle() {
        val t = currentToken ?: return
        val account = runningAccount ?: return
        scope.launch {
            try {
                val res = Api.runSingle(
                    t, account.id,
                    mode = runMode,
                    steps = if (runMode == "fixed") runSteps.toInt() else null,
                )
                showRun = false
                showInfo(if (res.ok) "刷步成功" else "刷步失败", res.message)
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired() else showInfo("刷步失败", e.message ?: "操作失败，请稍后重试")
            } catch (e: Exception) {
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    fun doBatch() {
        val t = currentToken ?: return
        scope.launch {
            try {
                val res = Api.runBatch(t, batchSteps.toInt())
                showBatch = false
                val summary = if (res.failCount == 0) {
                    "全部 ${res.okCount} 个账号刷步成功"
                } else {
                    val failed = res.results.filter { !it.ok }.joinToString("\n") { "· ${it.account}：${it.message}" }
                    "成功 ${res.okCount} 个，失败 ${res.failCount} 个\n$failed"
                }
                showInfo(if (res.failCount == 0) "统一刷步完成" else "部分账号失败", summary)
            } catch (e: ApiException) {
                if (e.unauthorized) onSessionExpired() else showInfo("统一刷步失败", e.message ?: "操作失败，请稍后重试")
            } catch (e: Exception) {
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(sScroll)
                .padding(16.dp),
        ) {
            // 页面大标题（与 Tab 同名，HyperFlow 页头风格）
            Text(
                text = "刷步",
                fontSize = 28.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))

            if (token == null) {
                SmallTitle(text = "Zepp Life 账号")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(text = "登录后添加并管理 Zepp Life 账号，可添加多个。", fontSize = 14.sp)
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { onNeedLogin { } },
                            colors = ButtonDefaults.buttonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(text = "去登录") }
                    }
                }
                Spacer(Modifier.height(48.dp))
                return@Column
            }

            SmallTitle(text = "统一刷步")
            val batchCardColor = if (MiuixTheme.colorScheme.surface.luminance() < 0.5f) {
                androidx.compose.ui.graphics.Color(0xFF1A3A5C)
            } else {
                androidx.compose.ui.graphics.Color(0xFFDFF0FF)
            }
            val batchTextColor = if (batchCardColor.luminance() < 0.5f) {
                androidx.compose.ui.graphics.Color(0xFFFAFAFA)
            } else {
                androidx.compose.ui.graphics.Color(0xFF1A1A1A)
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.defaultColors(color = batchCardColor),
                onClick = {
                    if (accounts.isEmpty()) showInfo("提示", "请先添加 Zepp Life 账号")
                    else showBatch = true
                },
                pressFeedbackType = PressFeedbackType.Tilt,
                showIndication = true,
            ) {
                Box(Modifier.fillMaxWidth()) {
                    // 右下角半透明大圆环图标（HyperFlow HomeStatusCard 同款）
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .offset(x = 40.dp, y = 26.dp),
                        contentAlignment = Alignment.BottomEnd,
                    ) {
                        Icon(
                            modifier = Modifier.size(110.dp),
                            imageVector = Icons.Rounded.CheckCircleOutline,
                            tint = MiuixTheme.colorScheme.primary.copy(alpha = 0.5f),
                            contentDescription = null,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "统一刷步",
                                fontSize = 20.sp,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                                color = batchTextColor,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (loading) "正在加载账号…" else "为全部 ${accounts.size} 个账号刷相同步数，点击开始",
                                fontSize = 13.sp,
                                color = batchTextColor.copy(alpha = 0.8f),
                            )
                        }
                        if (loading) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        } else {
                            Icon(
                                modifier = Modifier.size(26.dp),
                                imageVector = MiuixIcons.More,
                                tint = batchTextColor.copy(alpha = 0.6f),
                                contentDescription = null,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))

            SmallTitle(text = "我的账号（${accounts.size}）")
            if (accounts.isEmpty()) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(text = "还没有 Zepp Life 账号", fontSize = 14.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(text = "点击右下角 + 添加账号", fontSize = 12.sp)
                    }
                }
            } else {
                accounts.forEach { account ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = { openRun(account) },
                                onLongClick = { openEdit(account) },
                            ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // 圆形底色图标（HyperFlow EnvItem 同款：CircleShape + 主色淡底）
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.Contacts,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(text = account.account, fontSize = 15.sp)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "随机范围 ${account.randomMin} ~ ${account.randomMax} 步",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                )
                            }
                            Icon(
                                imageVector = MiuixIcons.More,
                                contentDescription = "更多",
                                tint = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.45f),
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
            Spacer(Modifier.height(96.dp))
        }

        // 右下角加号
        FloatingActionButton(
            onClick = {
                if (token == null) onNeedLogin { } else openAdd()
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp),
        ) {
            Icon(imageVector = MiuixIcons.Add, contentDescription = "添加账号")
        }

        // ---------- 添加账号 ----------
        OverlayBottomSheet(
            show = showAdd,
            title = "添加 Zepp Life 账号",
            startAction = {
                TextButton(text = "取消", onClick = { showAdd = false })
            },
            endAction = {
                TextButton(
                    text = "添加",
                    onClick = { saveAdd() },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            },
            onDismissRequest = { showAdd = false },
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                TextField(
                    value = addUser,
                    onValueChange = { addUser = it },
                    label = "Zepp Life 账号（手机号 / 邮箱）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = addPass,
                    onValueChange = { addPass = it },
                    label = "Zepp Life 密码",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                SliderPreference(
                    value = addMin,
                    onValueChange = { addMin = it },
                    title = "随机步数下限",
                    valueText = addMin.toInt().toString(),
                    valueRange = 1000f..98800f,
                    steps = 977,
                )
                SliderPreference(
                    value = addMax,
                    onValueChange = { addMax = it },
                    title = "随机步数上限",
                    valueText = addMax.toInt().toString(),
                    valueRange = 1000f..98800f,
                    steps = 977,
                )
            }
        }

        // ---------- 编辑账号 ----------
        OverlayBottomSheet(
            show = showEdit,
            title = "编辑账号",
            startAction = {
                TextButton(text = "取消", onClick = { showEdit = false })
            },
            endAction = {
                TextButton(
                    text = "保存",
                    onClick = { saveEdit() },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            },
            onDismissRequest = { showEdit = false },
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                TextField(
                    value = editUser,
                    onValueChange = { editUser = it },
                    label = "账号（留空不修改）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                TextField(
                    value = editPass,
                    onValueChange = { editPass = it },
                    label = "密码（留空不修改）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                SliderPreference(
                    value = editMin,
                    onValueChange = { editMin = it },
                    title = "随机步数下限",
                    valueText = editMin.toInt().toString(),
                    valueRange = 1000f..98800f,
                    steps = 977,
                )
                SliderPreference(
                    value = editMax,
                    onValueChange = { editMax = it },
                    title = "随机步数上限",
                    valueText = editMax.toInt().toString(),
                    valueRange = 1000f..98800f,
                    steps = 977,
                )
                Spacer(Modifier.height(12.dp))
                TextButton(
                    text = "删除此账号",
                    onClick = {
                        confirmTitle = "删除账号"
                        confirmMessage = "确定删除 ${editing?.account ?: "该账号"} 吗？关联的自动化规则也会移除引用。"
                        confirmAction = { confirmDelete() }
                        confirmVisible = true
                    },
                    colors = ButtonDefaults.textButtonColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // ---------- 单账号刷步 ----------
        OverlayBottomSheet(
            show = showRun,
            title = "刷步 · ${runningAccount?.account ?: ""}",
            startAction = {
                TextButton(text = "取消", onClick = { showRun = false })
            },
            endAction = {
                TextButton(
                    text = "确定",
                    onClick = { showRun = false; showRunConfirm = true },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            },
            onDismissRequest = { showRun = false },
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                RadioButtonPreference(
                    title = "固定步数",
                    selected = runMode == "fixed",
                    onClick = { runMode = "fixed" },
                )
                RadioButtonPreference(
                    title = "随机步数（账号范围内）",
                    selected = runMode == "random",
                    onClick = { runMode = "random" },
                )
                if (runMode == "fixed") {
                    SliderPreference(
                        value = runSteps,
                        onValueChange = { runSteps = it },
                        title = "目标步数",
                        valueText = runSteps.toInt().toString(),
                        valueRange = 1000f..98800f,
                        steps = 977,
                    )
                } else {
                    Text(
                        text = "将在 ${runningAccount?.randomMin ?: 0} ~ ${runningAccount?.randomMax ?: 0} 之间随机生成步数",
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
        }

        // ---------- 统一刷步 ----------
        OverlayBottomSheet(
            show = showBatch,
            title = "统一刷步",
            startAction = {
                TextButton(text = "取消", onClick = { showBatch = false })
            },
            endAction = {
                TextButton(
                    text = "开始刷步",
                    onClick = { showBatch = false; showBatchConfirm = true },
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            },
            onDismissRequest = { showBatch = false },
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                // InstallerX 风格信息区：账号头像群 + 执行说明
                Row(verticalAlignment = Alignment.CenterVertically) {
                    accounts.take(5).forEach { acc ->
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = acc.account.takeLast(4),
                                fontSize = 10.sp,
                                color = MiuixTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                    }
                    if (accounts.size > 5) {
                        Text(
                            text = "+${accounts.size - 5}",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = "${accounts.size} 个账号",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "将为全部账号统一写入 ${batchSteps.toInt()} 步。",
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(8.dp))
                SliderPreference(
                    value = batchSteps,
                    onValueChange = { batchSteps = it },
                    title = "目标步数",
                    valueText = batchSteps.toInt().toString(),
                    valueRange = 1000f..98800f,
                    steps = 977,
                )
            }
        }
    }

    // ---------- InstallerX 风格确认弹窗：统一刷步 ----------
    HyperDialog(
        show = showBatchConfirm,
        onDismiss = { showBatchConfirm = false },
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircleOutline,
                contentDescription = null,
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "统一刷步",
            fontSize = 18.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "将为 ${accounts.size} 个账号写入 ${batchSteps.toInt()} 步",
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth()) {
            Button(
                onClick = { showBatchConfirm = false },
                colors = ButtonDefaults.buttonColors(),
                modifier = Modifier.weight(1f),
            ) { Text("取消") }
            Spacer(Modifier.width(20.dp))
            Button(
                onClick = { showBatchConfirm = false; doBatch() },
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.weight(1f),
            ) { Text("开始刷步") }
        }
    }

    // ---------- InstallerX 风格确认弹窗：单账号刷步 ----------
    HyperDialog(
        show = showRunConfirm,
        onDismiss = { showRunConfirm = false },
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = MiuixIcons.Contacts,
                contentDescription = null,
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(30.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = runningAccount?.account ?: "刷步",
            fontSize = 18.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (runMode == "fixed") {
                "将写入 ${runSteps.toInt()} 步"
            } else {
                "将在 ${runningAccount?.randomMin ?: 0} ~ ${runningAccount?.randomMax ?: 0} 步之间随机"
            },
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth()) {
            Button(
                onClick = { showRunConfirm = false },
                colors = ButtonDefaults.buttonColors(),
                modifier = Modifier.weight(1f),
            ) { Text("取消") }
            Spacer(Modifier.width(20.dp))
            Button(
                onClick = { showRunConfirm = false; doRunSingle() },
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.weight(1f),
            ) { Text("开始刷步") }
        }
    }

    InfoDialog(
        title = infoTitle,
        message = infoMessage,
        show = infoVisible,
        onDismiss = { infoVisible = false },
    )
    ConfirmDialog(
        title = confirmTitle,
        message = confirmMessage,
        confirmText = "删除",
        show = confirmVisible,
        onDismiss = { confirmVisible = false },
        onConfirm = { confirmAction?.invoke() },
    )
}
