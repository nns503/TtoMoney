package com.ttomoney.imports

data class ParsedPayment(
    val amount: Long?,
    val date: String?,
    val merchant: String?,
    val eligibleForAutomaticEntry: Boolean,
)

object PaymentTextParser {
    private const val MAX_AMOUNT = 999_999_999_999L
    private val payment = Regex("결제|승인|이용금액")
    private val unrelated = Regex("인증번호|인증 코드|광고|이벤트")
    private val approval = Regex("승인|결제\\s*완료")
    private val adjustment = Regex("취소|환불|충전|이체|거절|실패|예정|요청|미승인|후불|해외|외화|USD|₩\\s*-")
    private val amount = Regex("(?<![0-9,.+\\-−])([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,12})\\s*원(?![가-힣])")
    private val cumulative = Regex("누적|합계|잔액|한도|적립|할인|청구금액")
    private val date = Regex("(?<![0-9/.-])(20[0-9]{2})[-/.]([0-9]{1,2})[-/.]([0-9]{1,2})(?![0-9])")
    private val monthDay = Regex("(?<![0-9/.-])([0-9]{1,2})/([0-9]{1,2})(?![0-9/])")
    private val merchant = Regex("^(?:가맹점|사용처|이용처)\\s*[:：]\\s*(.+)$")
    private val inlineMerchant = Regex("^([가-힣A-Za-z][가-힣A-Za-z0-9 ()&·]{0,59}?)\\s+[0-9,]+\\s*원\\s*(?:승인|결제(?:\\s*완료)?)\\s*$")

    fun parse(text: String, receivedDate: String? = null): ParsedPayment? {
        if (text.length > 4096 || !payment.containsMatchIn(text) || unrelated.containsMatchIn(text)) {
            return null
        }
        val normalized = text.replace('｜', '|')
        val amounts = normalized.split('\n', '·', '|').flatMap { segment ->
            val firstTotal = cumulative.find(segment)?.range?.first ?: segment.length
            amount.findAll(segment.substring(0, firstTotal)).mapNotNull {
                it.groupValues[1].replace(",", "").toLongOrNull()?.takeIf { value -> value in 1..MAX_AMOUNT }
            }.toList()
        }
        val explicitDates = date.findAll(normalized).map { isoDate(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }.toList()
        val transactionDate = if (explicitDates.isNotEmpty()) {
            explicitDates.distinct().singleOrNull()
        } else {
            val matches = monthDay.findAll(normalized).toList()
            val received = receivedDate?.split('-')
            val monthAndDay = matches.singleOrNull()
            if (received?.size == 3 && monthAndDay != null) {
                val month = monthAndDay.groupValues[1].toInt()
                val day = monthAndDay.groupValues[2].toInt()
                val year = received[0].toIntOrNull()
                if (year != null && month == received[1].toIntOrNull() && day == received[2].toIntOrNull()) {
                    isoDate(year.toString(), month.toString(), day.toString())
                } else null
            } else null
        }
        val lines = normalized.split('\n', '·', '|')
        val explicitMerchant = lines
            .mapNotNull { merchant.matchEntire(it.trim())?.groupValues?.get(1)?.trim()?.take(80) }
            .distinct().singleOrNull()?.takeIf { it.isNotBlank() }
        val inline = lines.mapNotNull { inlineMerchant.matchEntire(it.trim())?.groupValues?.get(1) }
            .distinct().singleOrNull()
        return ParsedPayment(
            amount = amounts.singleOrNull(),
            date = transactionDate,
            merchant = explicitMerchant ?: inline?.takeUnless { payment.containsMatchIn(it) },
            eligibleForAutomaticEntry = approval.containsMatchIn(normalized) && !adjustment.containsMatchIn(normalized),
        )
    }

    private fun isoDate(year: String, month: String, day: String): String {
        return "$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}"
    }
}
