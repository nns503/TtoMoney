package com.ttomoney.imports

data class ParsedPayment(
    val amount: Long?,
    val date: String?,
    val merchant: String?,
    val eligibleForAutomaticEntry: Boolean,
    val approvalReference: ApprovalReference? = null,
    val shortDate: String? = null,
    val transactionMinute: Int? = null,
)

data class ApprovalReference(val issuer: String, val cardSuffix: String, val number: String)

object PaymentTextParser {
    private const val MAX_AMOUNT = 999_999_999_999L
    private val payment = Regex("결제|승인|이용금액|환불")
    private val unrelated = Regex("인증번호|인증\\s*코드|\\bOTP\\b|광고|이벤트", RegexOption.IGNORE_CASE)
    private val approval = Regex("(?<![가-힣])승인(?=\\s|[.!:]|$)|결제(?:가)?\\s*완료|결제(?:가)?\\s*되었")
    private val signedAmount = Regex("(?<![0-9])[-−+]\\s*(?:₩\\s*)?[0-9,]+\\s*원")
    private val adjustment = Regex("취소|환불|충전|이체|거절|실패|예정|요청|미승인|후불|해외|외화|USD|₩\\s*-")
    private const val DIGITS = "[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,12}"
    private val amount = Regex("(?<![0-9,.+\\-−])(?:₩\\s*($DIGITS)(?![0-9,])|($DIGITS)\\s*원(?![가-힣]))")
    private val cumulative = Regex("누적|합계|잔액|한도|적립|할인|청구금액")
    private val inlineCardTotal = Regex("\\s+누적(?=\\s*[0-9₩])")
    private val date = Regex("(?<![0-9/.-])(20[0-9]{2})[-/.]([0-9]{1,2})[-/.]([0-9]{1,2})(?![0-9])")
    private val koreanDate = Regex("(20[0-9]{2})년\\s*([0-9]{1,2})월\\s*([0-9]{1,2})일")
    private val monthDay = Regex("(?<![0-9/.-])([0-9]{1,2})/([0-9]{1,2})(?![0-9/])")
    private val transactionTime = Regex("""^\s*(?:[T,]\s*)?([01]?[0-9]|2[0-3]):([0-5][0-9])(?::[0-5][0-9])?(?![0-9])""")
    private val labeledTime = Regex("""^(?:결제|승인)\s*(?:시각|시간)\s*[:：]\s*(.+)$""")
    private val merchant = Regex("^(?:가맹점(?:명)?|사용처|이용처|결제처)\\s*[:：]\\s*(.+)$")
    private val inlineMerchant = Regex("^([가-힣A-Za-z][가-힣A-Za-z0-9 ()&·]{0,59}?)\\s+[0-9,]+\\s*원\\s*(?:승인|결제(?:\\s*완료)?)\\s*[.!]?$")
    private val cardLine = Regex("""^(?:\[([^\]]+카드)\]|([가-힣]+카드))\s+(?:[0-9]{4}\s+)?(?:\S{1,16}님?\s+)?승인\s+($DIGITS)\s*원\s+(?:일시불\s+)?[0-9]{1,2}/[0-9]{1,2}\s+[0-9]{1,2}:[0-9]{2}\s+([^\n]{1,80})$""")
    private val samsungApproval = Regex(
        """^삼성(?:카드)?[ \t]*[0-9]{4}[ \t]*승인(?:[ \t]+[가-힣A-Za-z*＊•]{1,16})?[ \t]*\n""" +
            """[ \t]*(?:$DIGITS)[ \t]*원[ \t]+(?:일시불|[0-9]{1,2}개월)[ \t]*\n""" +
            """[ \t]*[0-9]{1,2}/[0-9]{1,2}[ \t]+(?:[01]?[0-9]|2[0-3]):[0-5][0-9][ \t]+([^\n]+)$""",
        RegexOption.MULTILINE,
    )
    private val approvalNumber = Regex("^승인번호\\s*[:：]\\s*([0-9]{6,12})$")
    private val cardReference = Regex("^(?:결제수단|카드)\\s*[:：]\\s*([가-힣A-Za-z ]{2,24}카드)\\s*[(* •-]*([0-9]{4})\\s*\\)?$")

    fun parse(text: String, receivedDate: String? = null): ParsedPayment? {
        if (text.length > 4096 || !payment.containsMatchIn(text) || unrelated.containsMatchIn(text)) return null
        val normalized = text.replace('｜', '|').replace("\r\n", "\n").replace('\r', '\n')
        val lines = normalized.split('\n', '·', '|').map(String::trim)
        val amountValues = lines.flatMap { line ->
            val beforeTotals = line.substring(0, cumulative.find(line)?.range?.first ?: line.length)
            amount.findAll(beforeTotals).mapNotNull {
                val digits = it.groupValues[1].ifEmpty { it.groupValues[2] }
                digits.replace(",", "").toLongOrNull()?.takeIf { value -> value in 1..MAX_AMOUNT }
            }.toList()
        }
        val explicitDates = listOf(date, koreanDate).flatMap { it.findAll(normalized).toList() }
        val shortDates = if (explicitDates.isEmpty()) monthDay.findAll(normalized).toList() else emptyList()
        val short = shortDates.map { it.groupValues.drop(1) }.distinct().singleOrNull()
        val transactionMinute = (
            (explicitDates + shortDates).map { normalized.substring(it.range.last + 1) } +
                lines.mapNotNull { labeledTime.matchEntire(it)?.groupValues?.get(1) }
            ).mapNotNull { value ->
                transactionTime.find(value.substringBefore('\n'))?.let { it.groupValues[1].toInt() * 60 + it.groupValues[2].toInt() }
            }.distinct().singleOrNull()
        val transactionDate = if (explicitDates.isNotEmpty()) explicitDates.map {
            isoDate(it.groupValues[1], it.groupValues[2], it.groupValues[3])
        }.distinct().singleOrNull()
        else recentDate(short, receivedDate)
        val merchantValues = lines.mapNotNull { merchant.matchEntire(it)?.groupValues?.get(1)?.trim()?.take(80) }
            .distinct()
        val inline = lines.mapNotNull { inlineMerchant.matchEntire(it)?.groupValues?.get(1) }.distinct().singleOrNull()
        val compact = lines.mapNotNull { line ->
            val end = cumulative.find(line)?.range?.first ?: line.length
            cardLine.matchEntire(line.substring(0, end).trim())?.groupValues?.get(4)?.trim()
        }.distinct().singleOrNull()
        val samsung = samsungApproval.findAll(normalized)
            .mapNotNull {
                val name = it.groupValues[1].split(inlineCardTotal, limit = 2).first().trim()
                name.takeIf(String::isNotBlank)?.take(80)
            }
            .distinct().toList().singleOrNull()
        val card = lines.mapNotNull(cardReference::matchEntire).map { it.groupValues.drop(1) }.distinct().singleOrNull()
        val number = lines.mapNotNull { approvalNumber.matchEntire(it)?.groupValues?.get(1) }.distinct().singleOrNull()
        return ParsedPayment(
            amount = amountValues.singleOrNull(),
            date = transactionDate,
            merchant = if (merchantValues.isEmpty()) samsung ?: compact ?: inline?.takeUnless(payment::containsMatchIn)
                else merchantValues.singleOrNull()?.takeIf(String::isNotBlank),
            eligibleForAutomaticEntry = approval.containsMatchIn(normalized) && !adjustment.containsMatchIn(normalized) &&
                !signedAmount.containsMatchIn(normalized),
            approvalReference = if (card != null && number != null) ApprovalReference(card[0], card[1], number) else null,
            shortDate = short?.joinToString("-") { it.padStart(2, '0') },
            transactionMinute = transactionMinute,
        )
    }

    private fun recentDate(short: List<String>?, receivedDate: String?): String? {
        val match = short ?: return null
        val received = receivedDate?.split('-') ?: return null
        if (received.size != 3 || match[0].toInt() != received[1].toIntOrNull() ||
            match[1].toInt() != received[2].toIntOrNull()
        ) return null
        return isoDate(received[0], match[0], match[1])
    }

    private fun isoDate(year: String, month: String, day: String) =
        "$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}"
}
