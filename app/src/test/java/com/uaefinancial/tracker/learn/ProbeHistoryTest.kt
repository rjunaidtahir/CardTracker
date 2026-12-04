package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.Test

/** Throwaway probe, never merged. Made-up values only. */
class ProbeHistoryTest {
    @Test fun p00() = run(0, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p01() = run(1, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p02() = run(2, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p03() = run(3, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,TESTSHOP على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p04() = run(4, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p05() = run(5, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p06() = run(6, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p07() = run(7, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p08() = run(8, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p09() = run(9, "Emirates NBD", "Paid AED 25.00 at SHOP ONE. Available balance is AED 25.00")
    @Test fun p10() = run(10, "Citibank", "Reminder: min payment on your Citi Card ending in XX4321 is AED 25.00 & total is AED 25.00 due on 01/12/2026. Ignore if already paid.")
    @Test fun p11() = run(11, "Emirates NBD", "AED 25.00 has been transferred to your account 101XXX99XXX01. The available balance is AED 25.00.")
    @Test fun p12() = run(12, "Emirates NBD", "Dear Customer, as promised please deposit the overdue payment of AED 25.00 for your Credit Card ending with by 01/12/2026. Please call 432156789 for assistance. To view your statement online, login to example.ae. Thank you.")
    @Test fun p13() = run(13, "Sharjah Islamic Bank", "A txn on your Card XX4321 at SHOP ONE for AED 25.00 on 01/12/2026at 10:00  is approved. Your available balance is 4321.43")
    @Test fun p14() = run(14, "Other", "Dear Customer, Amount of AED 25.00 from TESTSHOP has been credited to your card ending XX4321. Available Limit is AED 25.00.")
    @Test fun p15() = run(15, "Other", "Dear Customer, Amount of AED 25.00 from example.ae has been credited to your card ending XX4321. Available Limit is AED 25.00.")
    @Test fun p16() = run(16, "Other", "Credit Card Purchase Card Ending: 4321 At: TESTSHOP 4 432, ALAIN Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p17() = run(17, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, 432156789 Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p18() = run(18, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, Abu Dhabi Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p19() = run(19, "CBD", "A transaction of AED 25.00 debited from your CC 4321 at SHOP ONE. Your balance is AED 25.00. Please refer to monthly statement for exact amount.")
    @Test fun p20() = run(20, "CBD", "A transaction of AED 25.00 has been debited from your CC 4321 at SHOP ONE. Your balance is AED 25.00. Please refer to monthly statement for exact amount.")
    @Test fun p21() = run(21, "CBD", "A transaction of AED 25.00 has been debited from your CC 4321 at SHOP ONE. Your balance is AED 25.00. Please refer to monthly statement for exact amount.")
    @Test fun p22() = run(22, "CBD", "A transaction of AED 25.00 has been debited from your CC 4321 at SHOP ONE. Your balance is AED 25.00. Please refer to monthly statement for exact amount.")
    @Test fun p23() = run(23, "HDFC Bank", "Amt Sent AED 25.00 From HDFC Bank A/C *4321 To TESTSHOP On 43-43 Ref 432156789012 Not You? Call 43215678901/SMS BLOCK UPI to 4321567890")
    @Test fun p24() = run(24, "ADIB", "Dear Customer, AED 25.00 was credited to your account XX4321. Your available account balance is AED 25.00")
    @Test fun p25() = run(25, "ADIB", "Dear Customer, AED 25.00 was debited from your account XX4321. Your available account balance is AED 25.00")
    @Test fun p26() = run(26, "ADIB", "Transaction of AED 25.00 debited from your a/c XX4321 at SHOP ONE. Avl Bal is AED 25.00")
    @Test fun p27() = run(27, "ADIB", "Transaction of AED 25.00 debited from your a/c XX4321 at SHOP ONE. Avl Bal is AED 25.00")
    @Test fun p28() = run(28, "ADIB", "Transaction of AED 25.00 debited from your a/c XX4321 at SHOP ONE. Avl Bal is AED 25.00")
    @Test fun p29() = run(29, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,Dubai على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p30() = run(30, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p31() = run(31, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p32() = run(32, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p33() = run(33, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p34() = run(34, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p35() = run(35, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,Dubai على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p36() = run(36, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p37() = run(37, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p38() = run(38, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p39() = run(39, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,DUBAI على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p40() = run(40, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE على البطاقة 4321 الائتمان المتوفر AED 25.00راجع كشف الحساب")
    @Test fun p41() = run(41, "Emirates NBD", "تمت عملية شراء في AED 25.00 SHOP ONE,Dubai على البطاقة 4321 الائتمان المتوفر AED 25.00")
    @Test fun p42() = run(42, "Other", "Credit Card Purchase Card Ending: 4321 At: example.ae, Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p43() = run(43, "Other", "Credit Card Purchase Card Ending: 4321 At: TESTSHOP 432, ABUDHABI Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p44() = run(44, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p45() = run(45, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p46() = run(46, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, ABUDHABI Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p47() = run(47, "Other", "Credit Card Purchase Card Ending: 4321 At: example.ae, Luxembourg Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00 Please refer to the card statement for exact transaction amount.")
    @Test fun p48() = run(48, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, DUBAI Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p49() = run(49, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00 Please refer to the card statement for exact transaction amount.")
    @Test fun p50() = run(50, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p51() = run(51, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p52() = run(52, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, ABU DHABI Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p53() = run(53, "Other", "Dear Customer, Amount of AED 25.00 from TESTSHOP has been credited to your card ending XX4321. Available Limit is AED 25.00.")
    @Test fun p54() = run(54, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p55() = run(55, "Other", "Credit Card Purchase Card Ending: 4321 At: TESTSHOP , Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p56() = run(56, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, DUBAI Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p57() = run(57, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, Dubai Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p58() = run(58, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE, DUBAI Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00")
    @Test fun p59() = run(59, "Other", "Credit Card Purchase Card Ending: 4321 At: SHOP ONE Amount: AED 25.00 Date: 01/12/2026, 10:00 Available Limit: AED 25.00 Please refer to the card statement for exact transaction amount.")
    @Test fun p60() = run(60, "CBD", "A transaction of AED 25.00 has been debited from your CC 4321 at SHOP ONE. Your balance is AED 25.00. Please refer to monthly statement for exact amount.")
    @Test fun p61() = run(61, "CBD", "A transaction of AED 25.00 has been debited from your CC 4321 at SHOP ONE. Your balance is AED 25.00. Please refer to monthly statement for exact amount.")
    @Test fun p62() = run(62, "CBD", "A transaction of AED 25.00 has been debited from your CC 4321 at SHOP ONE. Your balance is AED 25.00. Please refer to monthly statement for exact amount.")

    private fun sig(bank: String, body: String): String = when (val r = SmsParser.parseAsBank(bank, body, 1796300000000L)) {
        is ParseResult.Transaction -> r.txn.let { "${it.type.name.take(5)},${it.cardType.name.take(1)},${it.cardLast4?:"-"},${it.bank.take(8)},${it.merchant.take(14)},${if (it.amount.toString().startsWith("25")) "" else it.amount.toString()}${if (it.dateFromSms) "d" else ""}" }
        is ParseResult.Statement -> "S,${r.statement.bank},${r.statement.cardLast4}"
        is ParseResult.Ignored -> "IGNORED"
        is ParseResult.Failed -> "UNREAD"
        else -> "NOTBANK"
    }

    private fun run(i: Int, bank: String, body: String) {
        val out = StringBuilder("H$i")
        RulesPack.apply(null)
        var last = sig(bank, body)
        out.append("~0=").append(last)
        for (v in intArrayOf(36,37,38,39,40,41,42,43,44,45,46,47,48,49,50,51,52,53,54,55,56,57,58)) {
            val file = listOf(File("src/test/resources/probe/pack$v.json"), File("app/src/test/resources/probe/pack$v.json")).first { it.exists() }
            val o = RulesPack.parse(file.readText(), currentVersion = 0) as? RulesPack.Outcome.Ok ?: continue
            RulesPack.apply(o.pack)
            val s = sig(bank, body)
            if (s != last) { out.append("~").append(v).append("=").append(s); last = s }
        }
        RulesPack.apply(null)
        kotlin.test.fail(out.toString())
    }
}
