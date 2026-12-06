package io.github.yuxiximyxx.honortoolbox.xiaoxingauto

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Bundle
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import org.json.JSONArray
import org.json.JSONObject
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 小星账户同步（v1.11.39 新增，只读）：在小星记账进程内读它
 * 自己的真实账户清单，同步回模块配置，省得用户对着小星的
 * 账户页在设置里一个个手敲名字对齐。
 *
 * 为什么现在能读、当初定案不 hook 小星：入账有官方 Scheme、
 * 没必要碰加固——那条定案不变，本类只做只读读取，绝不往
 * 小星写任何东西（不调 put/事务/事件，只走查询）。加固
 * （百度 sagittarius）在运行时会自解密，类在内存里可反射：
 * 实体类名静态分析已确认（com.cxincx.xxjz.entity.
 * AccountEntity，类名未混淆），数据层调用形态在小星明文
 * 代码里有实证——c3.h.n(Class) 拿 Box 包装、.l() 建
 * QueryBuilder、.d() 建 Query、.r() 取 List，全程反射照
 * 这个形态走。账户分组（小星的「账户类型」）有三种可能
 * 的存法，本类按顺序试：ToOne 关系指向类型实体、类型
 * 实体 id 外键、内置类型下标（资源数组 account_type_name
 * 的 8 项顺序）；都对不上就落「未分组」，并把前几个账户
 * 的全字段转储进诊断日志，真机一看便知卡在哪一环。
 *
 * 安全口径：全程 try 全包、分环节记 stage（class/box/
 * query/fields），任何一环失败只是同步不成、静默回退手动
 * 清单，绝不让小星进程崩溃或卡顿——读取在后台线程、每次
 * 进程启动最多试三轮（3s/8s/20s），成功即停。
 */
object XiaoxingAccountSync {

    private const val PKG = "com.cxincx.xxjz"
    private const val ENTITY_CLASS = "com.cxincx.xxjz.entity.AccountEntity"
    private const val HELPER_CLASS = "c3.h"

    /** 小星内置账户类型名（资源数组 account_type_name 的顺序，下标型分组按它映射）。 */
    private val BUILTIN_TYPE_NAMES = listOf(
        "现金", "储蓄卡", "信用账户", "网络账户", "投资账户", "储值卡", "虚拟账户", "借贷",
    )

    /** 可能的类型实体类（静态分析未定名：entity 包里的 h0/j0 与 AccountBookEntity 是候选）。 */
    private val TYPE_ENTITY_CANDIDATES = listOf(
        "com.cxincx.xxjz.entity.h0",
        "com.cxincx.xxjz.entity.j0",
        "com.cxincx.xxjz.entity.AccountBookEntity",
        "com.cxincx.xxjz.entity.AccountTypeEntity",
        "com.cxincx.xxjz.entity.AccountGroupEntity",
    )

    private val scheduled = AtomicBoolean(false)
    private val done = AtomicBoolean(false)

    @Volatile
    private var lpClassLoader: ClassLoader? = null

    fun install(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != PKG) return
        // 只在小星主进程读：账户数据是全进程一份，子进程重复读只会多同步几次
        if (lpparam.processName != lpparam.packageName) return
        lpClassLoader = lpparam.classLoader
        try {
            XposedHelpers.findAndHookMethod(
                Application::class.java, "attach", Context::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val app = param.thisObject as? Application ?: return
                        scheduleAttempts(app)
                    }
                },
            )
            log("账户同步 hook 已装载（只读）")
        } catch (t: Throwable) {
            log("账户同步 hook 装载失败: $t")
        }
    }

    /** attach 后在后台线程分三轮尝试：加固解密与 ObjectBox 初始化都需要时间，轮次拉开。 */
    private fun scheduleAttempts(app: Application) {
        if (!scheduled.compareAndSet(false, true)) return
        Thread {
            val delays = longArrayOf(3_000, 8_000, 20_000)
            for ((round, delay) in delays.withIndex()) {
                if (done.get()) break
                try {
                    Thread.sleep(delay)
                } catch (t: InterruptedException) {
                    return@Thread
                }
                if (done.get()) break
                val last = round == delays.lastIndex
                try {
                    attempt(app, last)
                } catch (t: Throwable) {
                    // 兜底：尝试本身出任何岔子都不许波及小星进程
                    DiagLog.log(app, "sync", "第 ${round + 1} 轮尝试异常（已放行）: $t")
                }
            }
        }.apply { isDaemon = true; name = "xa-account-sync" }.start()
    }

    private fun attempt(app: Application, last: Boolean) {
        // 总开关门控（同步敲 Provider 读真配置：本线程是自己的
        // 后台线程，不在任何回调里，允许同步等）
        val config = fetchConfigBlocking(app)
        if (config != null && !config.enabled) {
            done.set(true)
            DiagLog.log(app, "sync", "总开关关闭，跳过账户同步")
            return
        }
        when (val r = readAccounts(app)) {
            is ReadResult.Ok -> {
                done.set(true)
                sendAccounts(app, r.pairs)
            }
            is ReadResult.Fail -> {
                DiagLog.log(app, "sync", "读取失败 stage=${r.stage}：${r.detail}")
                if (last) sendFailure(app, r.stage)
            }
        }
    }

    private fun fetchConfigBlocking(app: Application): Config? = try {
        val uri = Uri.parse("content://${ConfigStore.PROVIDER_AUTHORITY}")
        val bundle = app.contentResolver.call(uri, ConfigStore.PROVIDER_METHOD_GET, null, null)
        bundle?.getString(ConfigStore.PROVIDER_EXTRA_CONFIG)?.let { ConfigStore.fromJson(it) }
    } catch (t: Throwable) {
        null
    }

    // ---------- 读取（全反射，每步都是一个 stage） ----------

    private sealed class ReadResult {
        data class Ok(val pairs: List<Pair<String, String>>) : ReadResult()
        data class Fail(val stage: String, val detail: String) : ReadResult()
    }

    private fun loaders(app: Application): List<ClassLoader> {
        val out = ArrayList<ClassLoader>()
        app.classLoader?.let { out.add(it) }
        lpClassLoader?.let { if (it !in out) out.add(it) }
        app.baseContext?.classLoader?.let { if (it !in out) out.add(it) }
        return out
    }

    private fun loadClass(app: Application, name: String): Class<*>? {
        for (cl in loaders(app)) {
            try {
                return Class.forName(name, false, cl)
            } catch (t: Throwable) {
                // 换下一个 loader 继续试
            }
        }
        return null
    }

    /** 反射拿 Box 包装：c3.h.n(Class)（小星明文代码实证的调用形态），方法名混淆以本版 APK 为准、带标准名兜底。 */
    private fun boxFor(app: Application, entityClass: Class<*>): Any? {
        val helper = loadClass(app, HELPER_CLASS) ?: return null
        val m = findMethod(helper, listOf("n"), static = true, paramCount = 1) ?: return null
        return try {
            m.invoke(null, entityClass)
        } catch (t: Throwable) {
            null
        }
    }

    /** Box 包装 → QueryBuilder.l() → Query.d() → List.r()（明文调用形态），每步带标准 ObjectBox 名兜底。 */
    private fun queryAll(app: Application, entityClass: Class<*>): List<*>? {
        val box = boxFor(app, entityClass) ?: return null
        val qb = invokeNoArg(box, listOf("l", "query")) ?: return null
        val query = invokeNoArg(qb, listOf("d", "build")) ?: return null
        val list = try {
            invokeNoArg(query, listOf("r", "find")) as? List<*>
        } finally {
            runCatching { invokeNoArg(query, listOf("close")) }
        }
        return list
    }

    private fun readAccounts(app: Application): ReadResult {
        val entityClass = loadClass(app, ENTITY_CLASS)
            ?: return ReadResult.Fail("class", "$ENTITY_CLASS 未找到（加固未解密完或类名已变）")
        val helper = loadClass(app, HELPER_CLASS)
            ?: return ReadResult.Fail("box", "$HELPER_CLASS 未找到（数据层辅助类定位失败）")
        if (findMethod(helper, listOf("n"), static = true, paramCount = 1) == null) {
            return ReadResult.Fail("box", "c3.h 上没有 n(Class) 静态方法")
        }
        val raw = try {
            queryAll(app, entityClass)
        } catch (t: Throwable) {
            return ReadResult.Fail("query", "查询链抛异常: $t")
        } ?: return ReadResult.Fail("query", "Box/QueryBuilder/Query 任一环返回空")
        if (raw.isEmpty()) {
            return ReadResult.Fail("query", "账户 Box 读到 0 条")
        }

        // 前 3 个账户的全字段转储：真机定位字段名只靠它
        raw.take(3).forEachIndexed { i, entity ->
            if (entity != null) DiagLog.log(app, "sync", "账户字段转储[$i]：${dumpFields(entity)}")
        }

        val extractor = FieldExtractor(app)
        val rows = ArrayList<Triple<Long, String, String>>()
        for (entity in raw) {
            if (entity == null) continue
            try {
                if (extractor.isDeleted(entity)) continue
                val name = extractor.accountName(entity)
                if (name.isNullOrBlank()) continue
                rows.add(Triple(extractor.orderOf(entity), extractor.groupOf(entity), name))
            } catch (t: Throwable) {
                return ReadResult.Fail("fields", "字段提取抛异常: $t")
            }
        }
        if (rows.isEmpty()) {
            return ReadResult.Fail("fields", "读到 ${raw.size} 条但没提取出任何账户名（见字段转储）")
        }
        val sorted = rows.sortedBy { it.first }
        DiagLog.log(app, "sync", "读到 ${sorted.size} 个账户，分组=${sorted.map { it.second }.distinct()}")
        return ReadResult.Ok(sorted.map { it.second to it.third })
    }

    private fun dumpFields(entity: Any): String {
        val sb = StringBuilder(entity.javaClass.name).append('{')
        var first = true
        for ((name, field) in fieldsOf(entity.javaClass)) {
            if (!first) sb.append(", ")
            first = false
            val v = try {
                field.get(entity)
            } catch (t: Throwable) {
                "<读失败>"
            }
            val text = when (v) {
                null -> "null"
                is String -> "\"${v.take(24)}\""
                else -> v.toString().take(40)
            }
            sb.append(name).append(':').append(field.type.simpleName).append('=').append(text)
        }
        return sb.append('}').toString()
    }

    /** 类（含父类）的全部声明字段，按名索引（子类同名字段优先）。 */
    private fun fieldsOf(clazz: Class<*>): LinkedHashMap<String, Field> {
        val out = LinkedHashMap<String, Field>()
        var c: Class<*>? = clazz
        while (c != null && c != Any::class.java) {
            for (f in c.declaredFields) {
                if (f.isSynthetic) continue
                if (!out.containsKey(f.name)) {
                    runCatching { f.isAccessible = true }
                    out[f.name] = f
                }
            }
            c = c.superclass
        }
        return out
    }

    private fun findMethod(
        clazz: Class<*>,
        names: List<String>,
        static: Boolean,
        paramCount: Int,
    ): Method? {
        var c: Class<*>? = clazz
        while (c != null && c != Any::class.java) {
            for (m in c.declaredMethods) {
                if (m.name in names && m.parameterTypes.size == paramCount &&
                    Modifier.isStatic(m.modifiers) == static
                ) {
                    runCatching { m.isAccessible = true }
                    return m
                }
            }
            c = c.superclass
        }
        return null
    }

    private fun invokeNoArg(target: Any, names: List<String>): Any? {
        val m = findMethod(target.javaClass, names, static = false, paramCount = 0) ?: return null
        return m.invoke(target)
    }

    // ---------- 字段提取（名字/分组的自适应定位） ----------

    private inner class FieldExtractor(private val app: Application) {

        private val nameCandidates = listOf("name", "accountName", "title", "label", "account")
        private val nonNameHints = listOf("icon", "color", "remark", "note", "pinyin", "url", "desc", "memo", "symbol", "img")
        private val idFieldNames = listOf("typeId", "groupId", "accountTypeId", "bookId", "categoryId")
        private val indexFieldNames = listOf("type", "accountType", "category", "groupType", "kind", "accountKind")
        private val stringGroupNames = listOf("group", "groupName", "typeName", "categoryName", "accountTypeName")

        /** 类型实体 id→名 映射（懒加载，任一候选类读通就用）。 */
        private var typeIdNames: Map<Long, String>? = null

        fun isDeleted(entity: Any): Boolean {
            val fields = fieldsOf(entity.javaClass)
            for (n in listOf("isDelete", "isDeleted", "deleted")) {
                val f = fields[n] ?: continue
                val v = runCatching { f.get(entity) }.getOrNull()
                if (v == true) return true
            }
            return false
        }

        fun orderOf(entity: Any): Long {
            val fields = fieldsOf(entity.javaClass)
            val f = fields["order"] ?: return 0L
            return (runCatching { f.get(entity) }.getOrNull() as? Number)?.toLong() ?: 0L
        }

        fun accountName(entity: Any): String? = extractName(entity)

        /** 从任意对象上按候选名提取「名字」字符串（账户本体与类型实体共用）。 */
        fun extractName(obj: Any): String? {
            val fields = fieldsOf(obj.javaClass)
            for (n in nameCandidates) {
                val f = fields[n] ?: continue
                val v = runCatching { f.get(obj) }.getOrNull() as? String
                if (!v.isNullOrBlank()) return v.trim()
            }
            // 兜底：第一个不像图标/备注类字段的非空 String
            for ((name, f) in fields) {
                if (f.type != String::class.java) continue
                if (nonNameHints.any { name.contains(it, ignoreCase = true) }) continue
                val v = runCatching { f.get(obj) }.getOrNull() as? String
                if (!v.isNullOrBlank()) return v.trim()
            }
            return null
        }

        fun groupOf(entity: Any): String {
            val fields = fieldsOf(entity.javaClass)
            // (a) ToOne 关系 → 目标实体的名字（小星「账户类型」是可自定义实体，最可能走关系）
            for ((_, f) in fields) {
                if (!f.type.name.endsWith("ToOne")) continue
                val rel = runCatching { f.get(entity) }.getOrNull() ?: continue
                val target = runCatching { invokeNoArg(rel, listOf("getTarget")) }.getOrNull()
                if (target != null) {
                    extractName(target)?.let { return it }
                }
                val targetId = (runCatching { invokeNoArg(rel, listOf("getTargetId")) }
                    .getOrNull() as? Number)?.toLong()
                if (targetId != null && targetId > 0) {
                    typeIdNames()[targetId]?.let { return it }
                }
            }
            // (b) 类型 id 外键 → 类型实体映射
            for (n in idFieldNames) {
                val f = fields[n] ?: continue
                val id = (runCatching { f.get(entity) }.getOrNull() as? Number)?.toLong() ?: continue
                if (id > 0) typeIdNames()[id]?.let { return it }
            }
            // (b2) 已确认存在的 q() 方法：语义未知，只在能命中类型实体映射时采用
            val q = findMethod(entity.javaClass, listOf("q"), static = false, paramCount = 0)
            if (q != null) {
                val id = (runCatching { q.invoke(entity) }.getOrNull() as? Number)?.toLong()
                if (id != null && id > 0) typeIdNames()[id]?.let { return it }
            }
            // (c) 内置类型下标
            for (n in indexFieldNames) {
                val f = fields[n] ?: continue
                val v = (runCatching { f.get(entity) }.getOrNull() as? Number)?.toInt() ?: continue
                if (v in BUILTIN_TYPE_NAMES.indices) return BUILTIN_TYPE_NAMES[v]
            }
            // (d) 字符串分组字段
            for (n in stringGroupNames) {
                val f = fields[n] ?: continue
                val v = runCatching { f.get(entity) }.getOrNull() as? String
                if (!v.isNullOrBlank()) return v.trim()
            }
            return "未分组"
        }

        private fun typeIdNames(): Map<Long, String> {
            typeIdNames?.let { return it }
            val out = HashMap<Long, String>()
            for (candidate in TYPE_ENTITY_CANDIDATES) {
                val clazz = loadClass(app, candidate) ?: continue
                val list = try {
                    queryAll(app, clazz)
                } catch (t: Throwable) {
                    null
                } ?: continue
                for (e in list) {
                    if (e == null) continue
                    val idF = fieldsOf(e.javaClass)["id"] ?: continue
                    val id = (runCatching { idF.get(e) }.getOrNull() as? Number)?.toLong() ?: continue
                    val name = extractName(e) ?: continue
                    out[id] = name
                }
                if (out.isNotEmpty()) {
                    DiagLog.log(app, "sync", "类型实体映射来自 $candidate：$out")
                    break
                }
            }
            typeIdNames = out
            return out
        }
    }

    // ---------- 回送模块进程 ----------

    private fun sendAccounts(app: Application, pairs: List<Pair<String, String>>) {
        try {
            val arr = JSONArray()
            for ((group, name) in pairs) {
                arr.put(JSONObject().put("group", group).put("name", name))
            }
            val extras = Bundle().apply {
                putString(ConfigStore.KEY_SYNC_JSON, arr.toString())
            }
            val uri = Uri.parse("content://${ConfigStore.PROVIDER_AUTHORITY}")
            app.contentResolver.call(uri, ConfigStore.PROVIDER_METHOD_SYNC_ACCOUNTS, null, extras)
            DiagLog.log(app, "sync", "账户同步已送回模块：${pairs.size} 个账户")
        } catch (t: Throwable) {
            DiagLog.log(app, "sync", "账户同步送回失败（send 环节）: $t")
            sendFailure(app, "send")
        }
    }

    private fun sendFailure(app: Application, stage: String) {
        try {
            val uri = Uri.parse("content://${ConfigStore.PROVIDER_AUTHORITY}")
            app.contentResolver.call(uri, ConfigStore.PROVIDER_METHOD_SYNC_FAIL, stage, null)
        } catch (t: Throwable) {
            // 状态没报回去也无妨，诊断日志里有 stage
        }
    }

    private fun log(msg: String) {
        XposedBridge.log("XiaoxingAuto: $msg")
    }
}
