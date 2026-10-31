package com.demu.steps.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Add
import top.yukonga.miuix.kmp.icon.extended.Contacts
import top.yukonga.miuix.kmp.icon.extended.Delete
import top.yukonga.miuix.kmp.icon.extended.More
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions

/**
 * 刷步 Tab：多 Zepp 账号卡片管理（InstallerX Miuix 弹窗范式）。
 * - 点击卡片主体 → 账户编辑页（备注/密码可改，密码更新需验证；账号不可改）
 * - 卡片右侧蓝色「刷步」按钮 → 贴底弹窗：账户名（脱敏）刷步，自定义步数/随机规则二选一
 * - 右下角 FAB → 添加账号（先验证 Zepp 凭据，通过才入库）
 * - 顶部「统一刷步」卡片 → 全部账号刷相同步数
 */
@Composable
fun StepTab(
    token: String?,
    barStyle: Int,
    onNeedLogin: (() -> Unit) -> Unit,
    onSessionExpired: () -> Unit,
    onError: (String, String) -> Unit,
    onSubPageChange: (Boolean) -> Unit,
) {
    var accounts by remember { mutableStateOf<List<AccountOut>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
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

    // 添加账号弹窗（InstallerX 范式）
    var showAdd by remember { mutableStateOf(false) }
    var addNote by remember { mutableStateOf("") }
    var addUser by remember { mutableStateOf("") }
    var addPass by remember { mutableStateOf("") }
    var addMin by remember { mutableFloatStateOf(12000f) }
    var addMax by remember { mutableFloatStateOf(20000f) }
    var adding by remember { mutableStateOf(false) }

    // 编辑页（点击卡片主体进入）
    var editingPage by remember { mutableStateOf<AccountOut?>(null) }
    var editPageNote by remember { mutableStateOf("") }
    var editPagePass by remember { mutableStateOf("") }
    var editPageMin by remember { mutableFloatStateOf(12000f) }
    var editPageMax by remember { mutableFloatStateOf(20000f) }
    var editSaving by remember { mutableStateOf(false) }

    // 单账号刷步弹窗（InstallerX 范式）
    var showRun by remember { mutableStateOf(false) }
    var runningAccount by remember { mutableStateOf<AccountOut?>(null) }
    var runMode by remember { mutableStateOf("fixed") }
    var runStepsText by remember { mutableStateOf("15000") }

    // 统一刷步面板
    var showBatch by remember { mutableStateOf(false) }
    var batchSteps by remember { mutableFloatStateOf(15000f) }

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
        addNote = ""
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
        adding = true
        scope.launch {
            try {
                Api.createAccount(t, addUser.trim(), addPass, note = addNote, randomMin = addMin.toInt(), randomMax = addMax.toInt())
                adding = false
                showAdd = false
                showInfo("账号已添加", if (addNote.isBlank()) "Zepp 账号已添加并验证通过" else "「${addNote.trim()}」已添加并验证通过")
                loadAccounts()
            } catch (e: ApiException) {
                adding = false
                if (e.unauthorized) onSessionExpired() else showInfo("添加失败", e.message ?: "添加失败，请稍后重试")
            } catch (e: Exception) {
                adding = false
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    fun openEditPage(account: AccountOut) {
        editingPage = account
        editPageNote = account.note ?: ""
        editPagePass = ""
        editPageMin = account.randomMin.toFloat()
        editPageMax = account.randomMax.toFloat()
    }

    fun saveEditPage() {
        val t = currentToken ?: return
        val account = editingPage ?: return
        if (editPageMin > editPageMax) {
            showInfo("提示", "随机步数下限不能大于上限")
            return
        }
        editSaving = true
        scope.launch {
            try {
                Api.updateAccount(
                    t, account.id,
                    note = editPageNote,
                    zeppPassword = editPagePass.ifBlank { null },
                    randomMin = editPageMin.toInt(),
                    randomMax = editPageMax.toInt(),
                )
                editSaving = false
                editingPage = null
                if (editPagePass.isNotBlank()) {
                    showInfo("已保存", "备注与密码已更新，新密码已验证通过")
                } else {
                    showInfo("已保存", "账户信息已更新")
                }
                loadAccounts()
            } catch (e: ApiException) {
                editSaving = false
                if (e.unauthorized) onSessionExpired() else showInfo("保存失败", e.message ?: "保存失败，请稍后重试")
            } catch (e: Exception) {
                editSaving = false
                showInfo("网络错误", "无法连接服务器，请检查网络后重试")
            }
        }
    }

    fun confirmDelete() {
        val t = currentToken ?: return
        val account = editingPage ?: return
        scope.launch {
            try {
                Api.deleteAccount(t, account.id)
                editingPage = null
                showInfo("账号已删除", if (account.note.isNullOrBlank()) account.account else account.note!!)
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
        runStepsText = account.randomMin.toString().coerceAtMost("98800")
        showRun = true
    }

    fun doRunSingle() {
        val t = currentToken ?: return
        val account = runningAccount ?: return
        val steps = runStepsText.toIntOrNull()
        if (runMode == "fixed" && (steps == null || steps < 1000 || steps > 98800)) {
            showInfo("提示", "请输入 1000 ~ 98800 之间的步数")
            return
        }
        scope.launch {
            try {
                busy = true
                val res = Api.runSingle(
                    t, account.id,
                    mode = runMode,
                    steps = if (runMode == "fixed") steps else null,
                )
                busy = false
                showRun = false
                showInfo(if (res.ok) "刷步成功" else "刷步失败", res.message)
            } catch (e: ApiException) {
                busy = false
                if (e.unauthorized) onSessionExpired() else showInfo("刷步失败", e.message ?: "操作失败，请稍后重试")
            } catch (e: Exception) {
                busy = false
                showInfo("网络错误", "网络异常，请检查网络")
            }
        }
    }

    fun doBatch() {
        val t = currentToken ?: return
        scope.launch {
            try {
                busy = true
                val res = Api.runBatch(t, batchSteps.toInt())
                busy = false
                showBatch = false
                val summary = if (res.failCount == 0) {
                    "全部 ${res.okCount} 个账号刷步成功"
                } else {
                    val failed = res.results.filter { !it.ok }.joinToString("\n") { "· ${it.account}：${it.message}" }
                    "成功 ${res.okCount} 个，失败 ${res.failCount} 个\n$failed"
                }
                showInfo(if (res.failCount == 0) "统一刷步完成" else "部分账号失败", summary)
            } catch (e: ApiException) {
                busy = false
                if (e.unauthorized) onSessionExpired() else showInfo("统一刷步失败", e.message ?: "操作失败，请稍后重试")
            } catch (e: Exception) {
                busy = false
                showInfo("网络错误", "网络异常，请检查网络")
            }
        }
    }

    // ============ 账户编辑页（点击卡片主体进入，Miuix 原生二级页） ============
    val editing = editingPage
    // 二级页打开/关闭：通知 MainScreen 隐藏底部 Tab 与顶栏
    LaunchedEffect(editing != null) {
        onSubPageChange(editing != null)
    }
    if (editing != null) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                TopAppBar(
                    title = "编辑账户",
                    navigationIcon = { MiuixBackButton(onClick = { editingPage = null }) },
                )
            },
        ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(sScroll)
                .padding(paddingValues)
                .padding(16.dp),
        ) {
            Spacer(Modifier.height(8.dp))

            // 账号只读卡
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
                        Text(text = editing.account, fontSize = 15.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Zepp 账号不可修改",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            TextField(
                value = editPageNote,
                onValueChange = { editPageNote = it },
                label = "账户名（备注，可不填）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            TextField(
                value = editPagePass,
                onValueChange = { editPagePass = it },
                label = "新密码（不回显，留空不修改）",
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            SliderPreference(
                value = editPageMin,
                onValueChange = { editPageMin = it },
                title = "随机步数下限",
                valueText = editPageMin.toInt().toString(),
                valueRange = 1000f..98800f,
                steps = 977,
            )
            SliderPreference(
                value = editPageMax,
                onValueChange = { editPageMax = it },
                title = "随机步数上限",
                valueText = editPageMax.toInt().toString(),
                valueRange = 1000f..98800f,
                steps = 977,
            )
            Spacer(Modifier.height(20.dp))

            Button(
                onClick = { saveEditPage() },
                enabled = !editSaving,
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (editSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("验证并保存…")
                } else {
                    Text("保存（新密码将先验证）")
                }
            }
            Spacer(Modifier.height(12.dp))
            TextButton(
                text = "删除此账号",
                onClick = {
                    confirmTitle = "删除账号"
                    confirmMessage = "确定删除 ${editing.note?.takeIf { it.isNotBlank() } ?: editing.account} 吗？关联的自动化规则也会移除引用。"
                    confirmAction = { confirmDelete() }
                    confirmVisible = true
                },
                colors = ButtonDefaults.textButtonColors(
                    textColor = MiuixTheme.colorScheme.error,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(48.dp))
        }
        }
        // 编辑页不渲染主列表与弹层
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(sScroll)
                    .padding(16.dp),
            ) {
                // 页面大标题已移到 MainScreen 的 Miuix TopAppBar（largeTitle）——
                // Miuix 的大标题是 TopAppBar 的一部分，会随内容滚动折叠，不能手搓 Text 放滚动区里。

                if (token != null) {
                GroupTitle("统一刷步")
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
                                    fontWeight = FontWeight.SemiBold,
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
                } // end 统一刷步（仅登录态展示）

                GroupTitle("Zepp Life 账户（${accounts.size}）")
                if (accounts.isEmpty()) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(text = "暂无登录账户，请点击右下角加号添加", fontSize = 14.sp)
                        }
                    }
                } else {
                    accounts.forEach { account ->
                        val displayName = account.note?.takeIf { it.isNotBlank() } ?: account.account
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = { openEditPage(account) },
                                    onLongClick = { openEditPage(account) },
                                ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // 圆形底色图标（HyperFlow EnvItem 同款，做大成 48dp 身份卡样式）
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(MiuixTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MiuixIcons.Contacts,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.primary,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = displayName,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        text = "${account.account} · 随机 ${account.randomMin}~${account.randomMax} 步",
                                        fontSize = 13.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.55f),
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "点击卡片可编辑账户",
                                        fontSize = 12.sp,
                                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.4f),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                // 紧凑「刷步」按钮：小尺寸，不占满卡片
                                // ⚠️ 不再混用 textStyles.button + fontSize（字号打架，用户多次打回）；
                                // 只给显式 13.sp + Medium，与 34dp 按钮比例协调
                                Button(
                                    onClick = { openRun(account) },
                                    colors = ButtonDefaults.buttonColorsPrimary(),
                                    modifier = Modifier.height(34.dp),
                                ) {
                                    Text("刷步", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                // v0.5.12 同款：悬浮/液态时尾部留 96dp 让最后一行可滚到胶囊上沿；标准导航栏贴底不留白
                Spacer(Modifier.height(if (barStyle != 0) 96.dp else 0.dp))
            }

            // 右下角加号：抬到悬浮底栏之上，不贴边（未登录时先弹登录，登录后自动继续添加）
            DemuFab(
                barStyle = barStyle,
                imageVector = MiuixIcons.Add,
                contentDescription = "添加账号",
                onClick = {
                    if (token == null) onNeedLogin { openAdd() } else openAdd()
                },
            )

            // ---------- 添加账号（InstallerX 贴底弹窗，无取消按钮/无加号图标） ----------
            OverlayBottomSheet(
                show = showAdd,
                title = "添加账户",
                onDismissRequest = { showAdd = false },
            ) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(
                        text = "添加账户",
                        style = MiuixTheme.textStyles.title3,
                        fontWeight = FontWeight.Bold,
                        color = MiuixTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "输入 Zepp Life 账号与密码，验证通过后才会保存",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    )
                    Spacer(Modifier.height(20.dp))
                    TextField(
                        value = addNote,
                        onValueChange = { addNote = it },
                        label = "账户名（备注，可不填）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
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
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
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
                    Spacer(Modifier.height(8.dp))
                    MiuixTipCard("添加前将验证 Zepp 账号与密码，验证通过才会保存")
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { saveAdd() },
                        enabled = !adding,
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (adding) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("正在验证并添加…")
                        } else {
                            Text("验证并添加")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }

            // ---------- 单账号刷步（InstallerX 贴底弹窗） ----------
            OverlayBottomSheet(
                show = showRun,
                title = "刷步",
                startAction = {
                    TextButton(text = "取消", onClick = { showRun = false })
                },
                onDismissRequest = { showRun = false },
            ) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    MiuixSheetHeader(
                        imageVector = MiuixIcons.Contacts,
                        title = runningAccount?.note?.takeIf { it.isNotBlank() } ?: runningAccount?.account ?: "刷步",
                        subtitle = runningAccount?.account,
                    )
                    RadioButtonPreference(
                        title = "自定义步数",
                        selected = runMode == "fixed",
                        onClick = { runMode = "fixed" },
                    )
                    if (runMode == "fixed") {
                        TextField(
                            value = runStepsText,
                            onValueChange = { runStepsText = it.filter { c -> c.isDigit() }.take(5) },
                            label = "目标步数（1000 ~ 98800）",
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    RadioButtonPreference(
                        title = "使用随机规则",
                        selected = runMode == "random",
                        onClick = { runMode = "random" },
                    )
                    if (runMode == "random") {
                        MiuixTipCard(
                            "将在 ${runningAccount?.randomMin ?: 0} ~ ${runningAccount?.randomMax ?: 0} 之间随机生成步数",
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { doRunSingle() },
                        colors = ButtonDefaults.buttonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("确定刷步") }
                    Spacer(Modifier.height(12.dp))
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
                        onClick = { doBatch() },
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                },
                onDismissRequest = { showBatch = false },
            ) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    MiuixSheetHeader(
                        imageVector = MiuixIcons.Refresh,
                        title = "统一刷步",
                        subtitle = "${accounts.size} 个账号 · 相同步数",
                    )
                    // 账号头像群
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
                                    text = (acc.note?.takeIf { it.isNotBlank() } ?: acc.account).takeLast(4),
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
    }

    // 刷步/添加验证等耗时操作：全屏加载覆盖（居中 64dp 大转圈，用户要求覆盖全屏）
    FullScreenLoading(show = adding || busy)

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
