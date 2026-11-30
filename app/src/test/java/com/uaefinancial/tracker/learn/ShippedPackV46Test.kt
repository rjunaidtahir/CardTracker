package com.uaefinancial.tracker.learn

import com.uaefinancial.tracker.parser.ParseResult
import com.uaefinancial.tracker.parser.RulesPack
import com.uaefinancial.tracker.parser.SmsParser
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * 30 Nov 2026. Pack v46 (owner-requested clean-up of every shape still stuck on 2.8/e8 phones): 35 narrow ignores and 5 reading rules.
 * Wordings come from loose-masked reports with sample values. The same shapes were replayed through the old and the new pack over every
 * distinct shape in the report sheet (4,011): none of the shapes that were read or hidden changed.
 */
class ShippedPackV46Test {
    private val file = listOf(File("../rules/pack.json"), File("rules/pack.json")).first { it.exists() }
    private val zone = SmsParser.UAE_ZONE
    private val received = 1_795_000_000_000L

    @BeforeTest fun load() {
        val out = RulesPack.parse(file.readText(), currentVersion = 4)
        assertIs<RulesPack.Outcome.Ok>(out, (out as? RulesPack.Outcome.Rejected)?.reason)
        assertTrue(out.pack.extRejected == null, "ext rejected: ${out.pack.extRejected}")
        assertTrue(out.pack.version >= 46)
        RulesPack.apply(out.pack)
    }
    @AfterTest fun reset() { RulesPack.apply(null) }

    private fun read(bank: String, body: String) = SmsParser.parseAsBank(bank, body, received, zone)

    private val hidden = listOf(
        Triple("Mashreq", "Fund transfer request received. We received your request to transfer AED 125.50 (SAMPLE charges).", "Notice: transfer request received"),
        Triple("CBD", "Your Cash on Card request Ref. No. SAMPLE30741852963 of AED 125.50 for card ending 1234 has been received and your SAMPLE EMI will be AED 125.50. SAMPLE fee of AED 125.50 will be charged on your card within 3 SAMPLE Please SAMPLE balance on your card to SAMPLE limit charges.", "Notice: CBD Cash on Card request"),
        Triple("Wio", "Your daily transaction limit for local & international transfers is now AED 125.50. If you SAMPLE request this, call Wio Care at 307418529.", "Notice: Wio daily transfer limit"),
        Triple("ADCB", "Dear Customer, An amount of AED 125.50 will be credited to your account/card 307418 against deposit failure case ref no. 3074185. Please note that bank reserves the right to reverse this transaction subject to funds verification.", "Notice: credit later, deposit failure"),
        Triple("Mashreq Neo", "Wow! Win AED 125.50 in 3 ways! Shop, Send money home, Transfer Salary, Buy Millionaire Certificates or Insurance & Refer Friends! www.example.com", "Advert: Neo win in 3 ways"),
        Triple("Tabby", "Order of AED 125.50 from SAMPLE & SAMPLE is confirmed. Track your upcoming payments with the Tabby app: www.example.com", "Notice: Tabby order confirmed"),
        Triple("Tabby", "Order of AED 125.50 from SAMPLE is confirmed. Track your upcoming payments with the Tabby app: www.example.com", "Notice: Tabby order confirmed"),
        Triple("Tabby", "Pay your bills on Tabby and SAMPLE AED 125.50 back on your SAMPLE. Activate your SAMPLE and pay by 29-Nov-2026 www.example.com", "Advert: Tabby bills cashback"),
        Triple("ADCB", "SAMPLE! You are pre-SAMPLE for an Express Loan of up to AED 125.50. Login to ADCB Mobile Banking App and SAMPLE to the SAMPLE & SAMPLE to SAMPLE.", "Advert: ADCB Express Loan pre-approved"),
        Triple("Dubai Islamic Bank", "Dear Customer, Your SAMPLE transaction Ref # SAMPLE30741852963 for AED 125.50 initiated on 29-Nov-2026 10:15.307 is SAMPLE Kindly check SAMPLE for SAMPLE", "Notice: DIB transaction initiated"),
        Triple("Axis Bank", "Thank you for applying for Axis AMEX Privilege Credit Card. Joining fee: AED 125.50, Annual fee: AED 125.50. Please note App ID MLP307418529630 for reference - Axis Bank", "Notice: Axis card application fees"),
        Triple("Kotak Mahindra Bank", "International ECOM transaction is enabled on Forex card 1234. Per day transaction limit for AED currency is set to AED 125.50. Kotak Bank", "Notice: Kotak forex limit enabled"),
        Triple("Kotak Mahindra Bank", "Contactless transaction enabled on Forex card 1234. Per day transaction limit is set to AED 125.50. Per transaction limit is set to AED 125.50.Kotak Bank.", "Notice: Kotak forex limit enabled"),
        Triple("Kotak Mahindra Bank", "Kotak Bank App is activated for CRN 1234 on SAMPLE 307B. For your security, UPI and One time transfers are limited to AED 125.50 for the first 3 days. If not done by you, click www.example.com", "Notice: Kotak app activated"),
        Triple("Dubai Islamic Bank", "Dear Customer, Your DFT transaction Ref # PWCBT30741852963 for AED 125.50 initiated on 29-Nov-2026 10:15.307 is Under Review. Kindly check email for information", "Notice: DIB transaction initiated"),
        Triple("Sharjah Islamic Bank", "Dream like it's already yours. Save AED 125.50 with SIB and you could be our next millionaire. www.example.com", "Advert: SIB next millionaire"),
        Triple("ADCB", "ADCBAlert. Split your credit card due of AED 125.50 into manageable monthly payment plans for your card ending with 1234. Tap here to check your eligibility", "Advert: ADCB split card due into plans"),
        Triple("ADCB", "30 Karat gold rewards await at Kalyan Jewellers! The top 30 spenders will win a 30g gold coin. Earn up to 3 bonus TPs per AED 125.50 spent. Valid till 29-Nov-2026. www.example.com", "Advert: gold rewards top spenders"),
        Triple("FAB", "Dear Customer, Thank you for choosing to continue with your FAB credit card. Further to your confirmation, the request AED 125.50 is updated and credit card closure request has been cancelled.", "Notice: FAB continue with card"),
        Triple("CBD", "Your SAMPLE Payment SAMPLE request Ref. No. SAMPLE30741852963 for the transaction of AED 125.50 for card ending 1234 has been received and your SAMPLE EMI will be AED 125.50. SAMPLE fee of AED 125.50307 will be charged on your card within 3 SAMPLE Please SAMPLE balance on your card to SAMPLE limit charges.", "Notice: CBD payment request received"),
        Triple("Tabby", "Important: Your Tabby account is still overdue by AED 125.50. To avoid a legal case in the Dubai Courts, pay now: www.example.com", "Notice: Tabby account overdue legal"),
        Triple("Tabby", "Order of AED 125.50 from www.example.com is confirmed. Track your upcoming payments with the Tabby app: www.example.com", "Notice: Tabby order confirmed"),
        Triple("Tabby", "Your order of AED 125.50 from SAMPLE is confirmed. Track payments on the Tabby app: www.example.com", "Notice: Tabby order confirmed"),
        Triple("Tabby", "Your SAMPLE is here. Get AED 125.50 cashback when you send AED 125.50+ to India as your first Global Transfer by 29-Nov-2026: www.example.com", "Advert: Tabby Global Transfer cashback"),
        Triple("Wallet", "‎⏰ Ends 30/30: Up to AED 125.50 off Galaxy S30 Ultra 3TB. ‎Use code WALLET30 and check out with Samsung Pay", "Advert: Samsung Pay code offer"),
        Triple("Emirates Islamic", "Dear CUSTOMER, your EIB credit card payment is 3 month(s) overdue. Please pay AED 125.50 immediately to avoid legal action and confirm on +307418529630.", "Reminder: EI card payment overdue"),
        Triple("Tabby", "Groceries, gifts, dining and more. Spend AED 125.50 with your Tabby Visa Card for a chance to win gold. Join the raffle www.example.com", "Advert: Tabby Visa raffle"),
        Triple("Mashreq", "Fund transfer request received. We received your request to transfer AED 125.50 (excluding applicable charges).", "Notice: transfer request received"),
        Triple("Emirates NBD", "Let's take you places with Toyota! Book from 29-Nov-2026-30 at SAMPLE Motor showrooms across UAE & Save up to AED 125.50K. Know more at www.example.com", "Advert: ENBD Toyota showrooms"),
        Triple("Emirates NBD", "This winter, enjoy the great weather and our FX services! Make an FX transaction equivalent to AED 125.50 for a chance to win AED 125.50 cashback. T and C apply.", "Advert: ENBD FX cashback chance"),
        Triple("Mashreq", "SAMPLE rate to India is AED 125.50 = AED 125.50. Send money home through QuickRemit. Rate subject to change. Visit www.example.com to know more.", "Advert: QuickRemit rate to India"),
        Triple("Emirates NBD", "This Eid, shop your festive gifts on www.example.com & get up to 3% Plus Points up to AED 125.50 on flights, hotels, electronics, adventures and much more!", "Advert: ENBD Plus Points shopping"),
        Triple("Emirates NBD", "Summer Splash offers on all Loans at low interest rates. Win Amazon vouchers up to AED 125.50. Over 307 winners. To know more, visit www.example.com", "Advert: ENBD loans and vouchers"),
        Triple("Emirates NBD", "Apne doston ko Emirates NBD main refer karain and get a chance to win AED 125.50 vouchers monthly and an iPhone 30. Visit www.example.com for details", "Advert: ENBD refer a friend"),
        Triple("Emirates NBD", "Be one of 30 winners to get up to AED 125.50 back when you pay school fees with an Emirates NBD Card. Avail 3% Installment on Credit Cards. www.example.com", "Advert: ENBD school fees winners"),
        Triple("Emirates NBD", "Book your dream holiday with Holiday Factory starting from AED 125.50* exclusively using your Emirates NBD Card. Valid till 30st of 29-Nov-2026.", "Advert: ENBD Holiday Factory"),
        Triple("Tabby", "You've earned AED 125.50 cashback with Tabby+ this month. You now have AED 125.50 in cashback, ready to use www.example.com", "Notice: Tabby+ cashback earned"),
        Triple("Wio", "Your daily transaction limit for local & international transfers is now AED 125.50. If you didn't request this, call Wio Care at 307418529.", "Notice: Wio daily transfer limit"),
        Triple("Ajman Bank", "Invest in the 3nd Sovereign Retail SAMPLE starting from AED 125.50. Subscription is now open via the Ajman Bank ONE App. www.example.com", "Advert: Ajman sovereign retail invest"),
        Triple("Tabby", "Your Etisalat bill for AED 125.50 is due. You can pay this in full or split it into smaller payments.", "Reminder: Tabby bill is due"),
        Triple("Mashreq", "Review and approve transaction. AED 125.50 on your card 3074", "Notice: Mashreq approve transaction"),
        Triple("Kotak Mahindra Bank", "Kotak Bank App is activated for CRN 1234 on SM-S307B. For your security, UPI and One time transfers are limited to AED 125.50 for the first 3 days. If not done by you, click www.example.com", "Notice: Kotak app activated"),
    )

    @Test fun everyStuckNoticeIsNowHiddenByItsOwnLabel() {
        for ((bank, body, label) in hidden) {
            val r = read(bank, body)
            assertIs<ParseResult.Ignored>(r, "not hidden: $body")
            assertEquals(label, r.reason, body)
        }
    }

    private val reads = listOf(
        Triple("FAB", "Your top-up of AED 125.50 to SAMPLE& SAMPLE wallet beneficiary, SAMPLE was successful.", "pack:fab-wallet-topup-20261130"),
        Triple("Sharjah Islamic Bank", "A/C 1234567890123 Within UAE Funds Transfer AED 125.50. Available Balance is AED +3.30.", "pack:sib-within-uae-transfer-20261130"),
        Triple("Wallet", "SAMPLE Debit Mastercard. NEW DELMA SUPERMARKET AED 125.50", "pack:wallet-notification-debit-no-card-20261130"),
        Triple("Wallet", "SAMPLE Titanium MC. Grand Dr Ismail Pol AED 125.50", "pack:wallet-notification-debit-no-card-20261130"),
        Triple("Wallet", "SAMPLE Debit Mastercard. SAMPLE AED 125.50", "pack:wallet-notification-debit-no-card-20261130"),
        Triple("Wallet", "U BY SAMPLE VISA FAMILY CREDIT. SAMPLE AED 125.50 307.30", "pack:wallet-notification-credit-no-card-20261130"),
        Triple("Wallet", "U BY SAMPLE VISA FAMILY CREDIT. BAIT SAMPLE AED 125.50", "pack:wallet-notification-credit-no-card-20261130"),
        Triple("Wallet", "U BY SAMPLE VISA FAMILY CREDIT. MOHAMED GABER GENTS S AED 125.50", "pack:wallet-notification-credit-no-card-20261130"),
        Triple("Wallet", "U BY SAMPLE VISA FAMILY CREDIT. SAMPLE AED 125.50", "pack:wallet-notification-credit-no-card-20261130"),
        Triple("Wallet", "SAMPLE Debit Mastercard. SAMPLE REST AED 125.50", "pack:wallet-notification-debit-no-card-20261130"),
        Triple("Tabby", "You added AED 125.50 to your Etisalat account. Your Tabby Cash available balance is now AED 125.50", "pack:tabby-cash-added-account-20261130"),
        Triple("Wallet", "SAMPLE Debit Mastercard. SAMPLE HEALTHCARE AED 125.50", "pack:wallet-notification-debit-no-card-20261130"),
        Triple("Wallet", "SAMPLE Debit Mastercard. Dubai Refreshment AED 125.50", "pack:wallet-notification-debit-no-card-20261130"),
        Triple("Wallet", "SAMPLE Debit Mastercard. EMARAT 3074 BRIDGE SAMPLE AED 125.50", "pack:wallet-notification-debit-no-card-20261130"),
        Triple("Wallet", "SAMPLE Debit Mastercard. FOOD N DRINK RESTAURAN AED 125.50", "pack:wallet-notification-debit-no-card-20261130"),
        Triple("Wallet", "SAMPLE Debit Mastercard. Ziina *love joy AED 125.50", "pack:wallet-notification-debit-no-card-20261130"),
    )

    @Test fun everyNewRuleReadsItsShapeWithAmountAndMerchant() {
        for ((bank, body, id) in reads) {
            val r = read(bank, body)
            assertIs<ParseResult.Transaction>(r, "not read: $body")
            assertEquals(id, r.ruleId, body)
            assertEquals("125.50", r.txn.amount.toPlainString(), body)
            assertEquals("AED", r.txn.currency, body)
            assertTrue(r.txn.merchant.isNotBlank(), body)
        }
    }

    private val keep = listOf(
        Triple("FAB", "Dear Customer, your Domestic Fund transfer standing SAMPLE of AED 125.50 to SAMPLE 1234 has been processed on 29-Nov-2026.", "auto-transfer_out"),
        Triple("FAB", "Dear Customer, your Domestic Fund transfer standing SAMPLE of AED 125.50 to SAMPLE account 12345678 has been processed on 29-Nov-2026.", "auto-transfer_out"),
        Triple("FAB", "Dear Customer, Your DEEM FINANCE LLC SAMPLE -3074185296307 of AED 125.50 has crossed the due date of 29-Nov-2026 and it will be expired after 3 days. Please proceed with the deposit at your nearest FAB branch or designated CDM machines. Additional charges may be applicable due to late payment.", "auto-transfer_in"),
        Triple("Mashreq", "Thank you for SAMPLE VISA Debit Card Card ending 1234 for AED 125.50 at SAMPLE LLC on 29-Nov-2026 10:15. Available Balance is AED 125.50", "mashreq-thank-you-debit"),
        Triple("Mashreq", "Thank you for SAMPLE VISA Debit Card Card ending 1234 for AED 125.50 at SAMPLE on 29-Nov-2026 10:15. Available Balance is AED 125.50", "mashreq-thank-you-debit"),
        Triple("Mashreq", "Thank you for SAMPLE your card ending 1234 for AED 125.50 at SAMPLE on 29-Nov-2026 10:15. Avl.Limit: AED 125.50", "mashreq-thank-you-purchase"),
        Triple("Sharjah Islamic Bank", "A/C 1234567890123 Outward Remit AED 125.50. Available Balance is AED +3,307.30.", "pack:sib-outward-remit"),
        Triple("Sharjah Islamic Bank", "A txn on your Card 1234 at SAMPLE for AED 125.50 on 29-Nov-2026at 10:15 is approved. Your available balance is 3074.30", "pack:sib-card-txn-approved"),
        Triple("Sharjah Islamic Bank", "A/C 1234567890123 Outward Remit AED 125.50. Available Balance is AED +3.30.", "pack:sib-outward-remit"),
        Triple("CBD", "A transaction of AED 125.50 has been debited from your SAMPLE 3074 at SAMPLE. Your balance is AED 125.50. Please SAMPLE to monthly statement for SAMPLE amount.", "pack:cbd-card-debited"),
        Triple("CBD", "Dear Customer, thank you for your Credit Card payment via Funds Transfer of AED 125.50 for card ending 1234 on 29-Nov-2026 10:15.", "pack:cbd-credit-card-payment"),
        Triple("CBD", "A transaction of AED 125.50 has been debited from your SAMPLE 3074 at SAMPLE *SAMPLE Your balance is AED 125.50. Please SAMPLE to monthly statement for SAMPLE amount.", "pack:cbd-card-debited"),
        Triple("Emirates NBD", "Funds Transfer of AED 125.50 has been made SAMPLE your Debit Card ending 1234 at SAMPLE. Your current balance is AED 125.50.", "pack:enbd-debit-card-funds-transfer"),
        Triple("Emirates NBD", "Funds Transfer of AED 125.50 has been made SAMPLE your Debit Card ending 1234 at SAMPLE LTD. Your current balance is AED 125.50.", "pack:enbd-debit-card-funds-transfer"),
        Triple("Emirates NBD", "Funds Transfer of AED 125.50 has been made SAMPLE your Debit Card ending 1234 at SAMPLE AND SAMPLE Your current balance is AED 125.50.", "pack:enbd-debit-card-funds-transfer-b"),
        Triple("ADCB", "Cheque no. 307418 for AED 125.50 SAMPLE on 29-Nov-2026 10:15 for debit from SAMPLE.no. 123456. Avl Bal. AED 125.50.", "pack:adcb-cheque-debit"),
        Triple("ADCB", "AED 125.50 has been refunded to your Debit Card 1234 on 29-Nov-2026 10:15by SAMPLE LLC.The amount will be credited to your account within 3-3 SAMPLE", "pack:adcb-debit-card-refund"),
        Triple("ADCB", "A purchase transaction of AED 125.50 has been performed on your Debit Card 1234 SAMPLE to your account 123456789 on 29-Nov-2026 10:15 at SAMPLE EMIRATES,SAMPLE.Available balance is AED 125.50. To SAMPLE time SAMPLE visit www.example.com", "auto-purchase"),
        Triple("Wio", "Payment of AED 125.50 at SAMPLE was SAMPLE and the amount has been credited back to your Wio SAMPLE card ending with 1234.", "auto-refund"),
        Triple("Wio", "Payment of AED 125.50 (AED 125.50) at SAMPLE was SAMPLE and the amount has been credited back to your Wio SAMPLE card ending with 1234.", "auto-refund"),
        Triple("Wio", "✅ card payment. AED 125.50 at SAMPLE your Wio SAMPLE card 3074 with SAMPLE AED funds", "pack:wio-card-payment"),
        Triple("Axis Bank", "Recharge of AED 125.50 for SAMPLE Prepaid 3074185296 has been processed successfully with reference no. SAMPLE3SAMPLE3A30741852963 - Axis Bank", "pack:axis-prepaid-recharge"),
        Triple("Axis Bank", "Debit AED 125.50 A/c 123456 29-Nov-2026 10:15SAMPLE /SAMPLE/SAMPLE /3074 Bal- www.example.com Not you? SAMPLE to 307418529630- Axis Bank", "pack:axis-debit-alert"),
        Triple("Axis Bank", "Debit AED 125.50 A/c 123456 29-Nov-2026 10:15SAMPLE IMPS/SAMPLE3A/307418529630/SAMPLE Bal- www.example.com Not you? SAMPLE to 307418529630- Axis Bank", "pack:axis-debit-alert"),
        Triple("Ajman Bank", "You have spent AED 125.50 at SAMPLE on your credit card ending with 1234 on 29-Nov-2026 10:15. Available Limit: AED 125.50", "pack:ajman-credit-card-spent"),
        Triple("Ajman Bank", "You have spent AED 125.50 at SAMPLE*WALLET SAMPLE on your credit card ending with 1234 on 29-Nov-2026 10:15. Available Limit: AED 125.50", "pack:ajman-credit-card-spent"),
        Triple("Ajman Bank", "Thank you for making a payment of AED 125.50 towards your Credit Card ending with 1234 on 29-Nov-2026 10:15. Available Limit: AED 125.50", "auto-payment"),
        Triple("Tabby", "Your AED 125.50 purchase at {MERCHANT} is confirmed. Track your upcoming payments with the Tabby app: www.example.com", "auto-purchase"),
        Triple("Tabby", "Your payment of AED 125.50 for your statement is overdue. To {MERCHANT}, go to the Tabby app.", "auto-purchase"),
        Triple("Tabby", "Complete your AED 125.50 purchase at {MERCHANT} on the Tabby app: www.example.com", "auto-purchase"),
        Triple("Dubai Islamic Bank", "AED 125.50 has been drawn from A/C No. 123-307418XXXX-30 as OWN ACCOUNT TRNSFER. Available balance is 3,307.30", "pack:dib-drawn-own-transfer-20261129"),
        Triple("Dubai Islamic Bank", "AED 125.50 has been drawn from A/C No. 123-307418XXXX-30 as OWN ACCOUNT TRNSFER. Available balance is 307.30", "pack:dib-drawn-own-transfer-20261129"),
        Triple("Dubai Islamic Bank", "AED 125.50 has been drawn from A/C No. 123-307418XXXX-30 as OWN ACCOUNT TRNSFER. Available balance is 30,307.30", "pack:dib-drawn-own-transfer-20261129"),
        Triple("Kotak Mahindra Bank", "AED 125.50 spent on Kotak Credit Card x3074 on 29-Nov-2026 at {MERCHANT}. Avl limit AED 125.50 Not you? SMS CCLOST 3074 to 3074185", "auto-purchase"),
        Triple("Kotak Mahindra Bank", "Received AED 125.50 on 29-Nov-2026 in your Kotak Bank A/C 12345 by an A/C linked to mobile x307. IMPS Ref no 307418529630.", "auto-transfer_in"),
        Triple("Kotak Mahindra Bank", "Sent AED 125.50 from Kotak Bank A/c 12345 to SAMPLE on 29-Nov-2026. UPI Ref 307418529630. Not done by you? Tap www.example.com", "auto-transfer_out"),
        Triple("Emirates Islamic", "This is to confirm receipt of your payment of AED 125.50 towards your Credit Card starting with 307418 on 29-Nov-2026. Available limit is AED 125.50.", "auto-payment"),
        Triple("Emirates Islamic", "This is to confirm receipt of your payment of AED 125.50 towards your Credit Card starting with 307418 on 29-Nov-2026. Available limit is AED 125.50.", "auto-payment"),
        Triple("Emirates Islamic", "Credit Card Purchase Card Ending: : 3074 At: Amazon Now, Dubai Amount: AED 125.50 Date: 29-Nov-2026, 10:15Available Limit: AED 125.50", "auto-purchase"),
    )

    /** Nearest real-transaction wordings of the same banks (read before this version) are still read by the same rule. */
    @Test fun lookAlikeTransactionsAreStillReadBySameRule() {
        for ((bank, body, id) in keep) {
            val r = read(bank, body)
            assertIs<ParseResult.Transaction>(r, "no longer read: $body")
            assertEquals(id, r.ruleId, body)
        }
    }
}
