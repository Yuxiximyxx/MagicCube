package io.github.yuxiximyxx.honortoolbox.xiaoxingauto

/**
 * 建设银行（com.chinamworld.main）专用解析（v1.11.47 新增
 * 来源，小乐点名）：银行动账文案与微信/支付宝的「支付成功」
 * 句式完全不同，[PayParser] 的触发词表套不上，单独成文；
 * 解析出的 [ParsedPayment] 仍走与既有来源完全相同的一条
 * 链（[ConfirmLauncher] 确认窗 → 同一套去重 → 小星官方
 * Scheme 入账），本类只负责「认出这一笔 + 给出账户线索」。
 *
 * 两条通道各一个入口：
 * - 通知通道 [parseNotification]：建行 App 的交易提醒通知。
 *   银行文案基线（动账提醒的通行句式）：带「尾号 xxxx」+
 *   方向词（支出/消费/收入/入账…）+ 两位小数金额；金额优先
 *   取方向词邻近的那一个（避开句尾的余额数字）；商户能按
 *   [PayParser] 句式抠到就抠，抠不到记「未知商户」（确认窗
 *   里可改，与既有来源同口径）。
 * - 账单页通道 [accountClue]：交易详情页本身由通用
 *   [BillPageParser] 解析（「交易对象/交易时间/交易金额」与
 *   带符号主金额它都认），本类只补它给不出的账户线索——
 *   页首「您尾号为 1185 的储蓄账户最新交易提醒」里的尾号
 *   与卡种，拼成「建设银行储蓄卡（1185）」交给
 *   [RouteHint] 归一化匹配账户（去尾号括号后按名精确匹配
 *   小星里的「建设银行储蓄卡」）。
 *
 * 账户线索口径：卡种只认页面/通知明说的（出现「信用卡」
 * 算信用卡，其余按储蓄卡）；尾号提不到就不带尾号。对不上
 * 任何已同步账户时 [RouteHint] 返回 null，确认窗回落建行
 * 默认账户（Config.ccbAccount），不乱猜——解析细节随
 * [DiagLog] 的 notify-hit / page-hit 行打出（方式=字段即
 * 线索原文），真机可核。
 */
object CcbParser {

    private val TAIL_REGEX = Regex("""尾号(?:为)?\s*(\d{4})""")

    private val EXPENSE_WORDS = listOf(
        "支出", "消费", "付款", "支付", "扣款", "转出", "取款", "代扣",
    )
    private val INCOME_WORDS = listOf(
        "收入", "入账", "转入", "到账", "存入",
    )
    private val EXCLUDES = listOf(
        "验证码", "登录", "注销", "失败", "撤销", "冲正",
        "还款提醒", "到期提醒", "请及时", "优惠", "抽奖",
    )

    /** 方向词/金额标签邻近的两位小数金额：银行文案的主金额总贴着方向词，余额在句尾。 */
    private val DIRECTION_AMOUNT = Regex(
        """(?:支出|消费|付款|支付|扣款|转出|取款|收入|入账|转入|金额)[:：]?\s*(?:人民币)?\s*(\d[\d,]*\.\d{2})""",
    )
    private val YUAN_AMOUNT = Regex("""(\d[\d,]*\.\d{2})\s*元""")

    fun parseNotification(title: String, text: String, bigText: String): ParsedPayment? {
        val hay = listOf(title, text, bigText).filter { it.isNotBlank() }
            .joinToString(" ").trim()
        if (hay.isBlank()) return null
        // 建行门：尾号句式或明示建设银行，二者居一才当建行动账处理
        if (!hay.contains("尾号") && !hay.contains("建设银行")) return null
        if (EXCLUDES.any { hay.contains(it) }) return null

        val expense = EXPENSE_WORDS.any { hay.contains(it) }
        val income = INCOME_WORDS.any { hay.contains(it) } && !expense
        if (!expense && !income) return null

        val amount = extractAmount(hay) ?: return null
        val merchant = PayParser.merchantIn(hay, income)
            ?: if (title.isNotBlank() && title !in BANK_TITLES) title else "未知商户"
        return ParsedPayment(
            type = if (income) "收入" else "支出",
            amount = amount,
            merchant = merchant,
            payMethod = accountClue(hay),
        )
    }

    /**
     * 账户线索：卡种（信用卡/储蓄卡）+ 尾号 →「建设银行储蓄
     * 卡（1185）」形态；[RouteHint.normalize] 会把尾号括号
     * 去掉再按名匹配。文本里既没尾号也没卡种/建行字样时
     * 返回 null（不给线索，确认窗走默认账户）。
     */
    fun accountClue(text: String): String? {
        if (text.isBlank()) return null
        val tail = TAIL_REGEX.find(text)?.groupValues?.get(1)
        val credit = text.contains("信用卡")
        val debit = text.contains("储蓄账户") || text.contains("储蓄卡") ||
            text.contains("借记卡")
        if (tail == null && !credit && !debit && !text.contains("建设银行")) return null
        val kind = if (credit) "建设银行信用卡" else "建设银行储蓄卡"
        return if (tail != null) "$kind（$tail）" else kind
    }

    private val BANK_TITLES = setOf(
        "建设银行", "中国建设银行", "交易提醒", "动账提醒", "账户变动", "通知",
    )

    private fun extractAmount(hay: String): Double? {
        DIRECTION_AMOUNT.find(hay)?.let { m ->
            val v = m.groupValues[1].replace(",", "").toDoubleOrNull()
            if (v != null && v > 0.0 && v <= 1_000_000.0) return v
        }
        // 兜底：第一个「xx.xx 元」，但跳过紧贴「余额」的那个
        for (m in YUAN_AMOUNT.findAll(hay)) {
            val before = hay.substring(maxOf(0, m.range.first - 4), m.range.first)
            if (before.contains("余额")) continue
            val v = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
            if (v > 0.0 && v <= 1_000_000.0) return v
        }
        return PayParser.amountIn(hay)
    }
}
