package com.handemu.step.data

import com.handemu.step.api.AdminOrder
import com.handemu.step.api.AdminRecord
import com.handemu.step.api.AdminStats
import com.handemu.step.api.AdminUser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * 管理后台的进程内缓存。
 *
 * 目的：点进任何一个后台页面先有东西看（上次的统计 / 用户 / 记录 / 档案 / 规则），
 * 再在后台静默刷新，不再每次都是「加载中…」的白板。
 * 只存内存，进程被杀就没了——后台数据本来就是实时的，不值得落盘。
 */
object AdminCache {
    var stats: AdminStats? = null
    var users: List<AdminUser> = emptyList()
    var usersLoaded: Boolean = false
    var records: List<AdminRecord> = emptyList()
    var recordsLoaded: Boolean = false
    var orders: List<AdminOrder> = emptyList()
    var ordersLoaded: Boolean = false

    /** 用户档案聚合结果（按 user_id） */
    val overviews: MutableMap<Int, JsonObject> = mutableMapOf()

    /** 代管页：某用户名下的 Zepp 账号 / 规则列表（进入二级页先渲染上次结果） */
    val accountsByUser: MutableMap<Int, JsonArray> = mutableMapOf()
    val rulesByUser: MutableMap<Int, JsonArray> = mutableMapOf()

    /** 远程规则完整文档（后台编辑页用） */
    var rulesDoc: JsonObject? = null
}
