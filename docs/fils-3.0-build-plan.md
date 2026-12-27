# Fils 3.0 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Know exactly which messages are stuck, read more of them correctly, close the leftover app items, and add the first-open tour.
**Architecture:** Change only tracking, reading and a few screens. Saved transactions are never rewritten except through the existing guard.
**Tech Stack:** Kotlin, shared multiplatform parser, Room, Compose, WorkManager, GitHub Actions.
**Spec:** `claude/Design - option B (tracking and message reading) and app tour, for approval 27 Dec.md`, approved 27 Dec. Section 4 (privacy, backup) is excluded by the owner. Section 5 is replaced by the 9 + 5 step tour.

## Global constraints
- A wrong amount or direction is worse than "Needs review". Never guess.
- No real message in the repo, tests or CI logs. Test data is invented.
- Phones on 2.9.1 must still accept the live rules file: no new limit is used until they have updated.
- Database changes are Room migrations, never destructive.
- Work on branch `release/3.0`. Nothing goes to `main` or Play without the owner's go.
- Tests run in GitHub (Build APK, Replay audit, Emulator smoke test). The workspace cannot run Gradle.
- versionName `3.0`; `SmsParser.ENGINE_VERSION` +1.

## Left out on purpose
Privacy wording/consent and backup changes. **Risk:** Tasks 1-3 send a new install-based message ID and a daily list. The in-app text and Play Data safety form will not mention it. Settle this before the Play upload.

## Review focus
1. A phone with thousands of stuck messages: the list splits into parts and does not use up the daily report cap.
2. Update from 2.9.1 with reports still queued: none lost, none sent twice.
3. App killed during a re-read: it re-reads on next start.
4. An amount or date that looks like card digits (`12.50`, `..2026`) is never read as a card.
5. Two real identical purchases are never merged.

Paths below: `APP = app/src/main/java/com/uaefinancial/tracker`, `SH = shared/src/commonMain/kotlin/com/uaefinancial/tracker`, `UT = app/src/test/java/com/uaefinancial/tracker`, `DT = app/src/androidTest/java/com/uaefinancial/tracker/data`.

Every task: write the test, push, see it fail, implement, see Build APK pass (and Emulator for `DT`), commit.

## Part A: Tracking

### Task 1: One ID per message
**Files:** create `APP/learn/MessageId.kt`; modify `APP/data/Prefs.kt`, `APP/learn/Learning.kt` (`extrasFor`, `queueCleared`); test `UT/learn/MessageIdTest.kt`.
**Produces:** `MessageId.of(installId: String, smsRowId: Long): String` (12 hex); `Prefs.installId: String` (random, created once). Every per-message report carries `mid=`.
```kotlin
assertEquals(MessageId.of("a", 7), MessageId.of("a", 7))
assertNotEquals(MessageId.of("a", 7), MessageId.of("b", 7))
assertTrue(MessageId.of("a", 7).matches(Regex("[0-9a-f]{12}")))
```
- [ ] Test → implement → pass → commit

### Task 2: Reports queued in the database
**Files:** modify `APP/data/Database.kt` (version 9, table `report_queue(hash PK, label, country, kind, shape, createdAt)`), `Migrations.kt`, `Learning.kt`; test `DT/MigrationEightToNineTest.kt`.
**Produces:** non-suspend DAO `enqueueReport(row)`, `queuedReports()`, `deleteReport(hash)`. The migration plus first start moves `prefs.shapeQueue` into the table. Every caller runs off the main thread.
- Assert: 3 queued prefs items appear as 3 rows, `shapeQueue` is empty, a failed post keeps the row, a successful one removes it, all old transactions unchanged.
- [ ] Test → implement → pass → commit

### Task 3: Daily full stuck list with exit reasons
**Files:** create `SH/core/StuckList.kt`, `APP/learn/StuckReporter.kt` (runs daily and after each re-read); test `UT/learn/StuckListTest.kt`.
**Produces:** `StuckList.parts(day: String, pv: Int, ids: List<String>, maxChars: Int = 1800): List<String>` and `StuckList.exits(previous: Set<String>, now: Set<String>, reasonOf: (String) -> Exit): Map<String, Exit>`; `enum class Exit { RULE, IGNORED, USER_FIXED, DELETED }`. Kind `stuck-list` is sent first.
```kotlin
assertEquals(listOf("stuck|d=20270101|pv=96|n=0|part=1/1|ids="), StuckList.parts("20270101", 96, emptyList()))
val p = StuckList.parts("20270101", 96, List(1000) { "%012x".format(it) })
assertTrue(p.all { it.length <= 1800 }); assertTrue(p.size <= 10)
assertEquals(mapOf("b" to Exit.RULE), StuckList.exits(setOf("a","b"), setOf("a")) { Exit.RULE })
```
- [ ] Send one 1,800-character test entry to the report form and check it arrives whole; lower `maxChars` if not
- [ ] Test → implement → pass → commit

### Task 4: Finish interrupted re-reads; report the number's form
**Files:** modify `APP/learn/RulesUpdater.kt` (`applyNew`), `APP/TrackerApp.kt`, `SH/core/ReportFields.kt`.
**Produces:** `Prefs.rereadDoneVersion`, set only after `reparseWithReport()` returns; start-up re-reads when it is below `packVersion`. `ReportFields.accountForm(body): String?` (digits become 9; `X * • . -` and spaces kept), sent as `af=`.
```kotlin
assertEquals("999-999***-999", ReportFields.accountForm("from 123-456***-789 AED 5"))
assertEquals("•• 9999", ReportFields.accountForm("card •• 1234 used"))
```
- [ ] Test (including: re-read throws, version not marked) → implement → pass → commit

## Part B: Reading

### Task 5: Card forms with bullets, dots, dashes, brackets
**Files:** modify `SH/parser/SmsParser.kt` (`{CARD}`), `SmartParser.kt` (`refPatterns`); test `UT/CardFormTest.kt`.
- Each of `1234`, `XX1234`, `*1234`, `**** 1234`, `•• 1234`, `••1234`, `··1234`, `..1234`, `-1234`, `(1234)` reads card `1234`.
- `ending with 45871234` reads `1234` (today the generic reader takes the first four).
- `AED 12.50`, `on 01..2026`, `OTP-1234` give no card.
- [ ] Test → implement → Replay audit: no change to any message read today → commit

### Task 6: Account number never read as amount; one account, one key
**Files:** modify `SmartParser.kt`, `SmsParser.kt` (`accountKey` and its caller); tests `UT/AmountNotAccountTest.kt`, `DT/AccountAliasDbTest.kt`.
- `ATM Withdrawal from 123456***-789 AED 250.00-` gives amount `250.00`, or nothing. Never `789`.
- Same bank: `6XXX789` then `789` ends as one card with both transactions. Two candidates ending 789: stays held.
- [ ] Test → implement → pass → commit

### Task 7: The code filter keeps real purchases
**Files:** modify `SH/parser/BankRules.kt` (`otpPreCheck`); test `UT/OtpKeepsPurchaseTest.kt`.
- `Purchase of AED 60.00 with card ending 1234 at STORE 123456. Never share your PIN` is a purchase.
- `123456 is your OTP for a purchase of AED 60.00` is still dropped and not stored.
- [ ] Test → implement → pass → commit

### Task 8: Rules file: skip a bad entry, higher limits, per-bank words
**Files:** modify `SH/parser/RulesPack.kt`; test `UT/RulesPackSkipTest.kt`.
**Produces:** `Outcome.Ok.skipped: List<String>` (section and index); `ext.bankWords: {bank: {debit:[], credit:[]}}`.
- One invalid regex among 3 rules: `Ok`, 2 rules, 1 skipped. Bad signature or version still rejects the file.
- A bank word applies to that bank only.
- The 2.9.1 parser accepts a file that contains `bankWords`.
- [ ] Test → implement → pass → commit

### Task 9: Repair wrong saved entries; count once
**Files:** modify `APP/data/Repository.kt` (`guardChanges`), `SH/core/Pairing.kt`; tests `DT/RepairDbTest.kt`, `DT/CountOnceDbTest.kt`.
**Produces:** rules entry flag `repair: true` on an ignore or correction.
- With the flag: an untouched wrong entry is removed or corrected. A user-edited or paired entry is held. Without the flag: held, as today.
- An updated notification gives one entry. Two purchases at different times give two. A statement line plus its SMS gives one.
- [ ] Test → implement → pass → commit

### Task 10: Wallet alert only completes a bank SMS (option B)
**Files:** modify `Repository.kt`; test `DT/WalletMergeDbTest.kt`.
- Alert alone, even with card digits: no transaction, listed under "Wallet only". (This replaces 2.9.1, which files it when the card is certain.)
- Alert then SMS, or SMS then alert: one transaction.
- [ ] Test → implement → pass → commit

## Part C: Leftovers from the notes (checked against the code 27 Dec)

### Task 11: More menu no longer freezes
**Files:** modify `APP/ui/MoreScreens.kt` (line 207 loads the app list on the main thread).
- Load in the background with "Loading apps…", cache it, move the list to its own "Choose bank apps" screen.
- [ ] Implement → Emulator: scroll, ticks stay → commit

### Task 12: Ask which bank an unknown app belongs to
**Files:** modify `APP/notify/BankNotificationService.kt`, `MoreScreens.kt`, `Prefs.kt`; test `DT/AppBankDbTest.kt`.
- Ticking an unknown app asks for the bank. Its notification and that bank's SMS give one entry, in either order.
- [ ] Test → implement → pass → commit

### Task 13: Clean up duplicates already saved
**Files:** create `SH/core/Duplicates.kt`; modify `Repository.kt`, `APP/ui/Screens.kt`; test `DT/DuplicatesDbTest.kt`.
**Produces:** `Duplicates.clearPairs(...)`: same bank, card, amount and currency, within 2 minutes, one SMS and one notification.
- Clear pairs merge once, with Undo. Anything else keeps only today's "possible duplicate" mark. Totals drop by exactly the merged amounts.
- [ ] Test → implement → pass → commit

### Task 14: Four unproven problems (reproduce first)
- DIB shop name picks up "available credit limit" words.
- Emirates Islamic rows held because the totals check rolled back (16 Dec).
- HSBC Global Money Account: reads in test, phones say no card.
- Sharjah Islamic card messages: read in test, reported unread (note of 27 Nov).
- [x] Tried on 27 Dec (`UnexplainedReadingsTest`, invented messages, shipped rules file v96):
  - DIB: the shop name stops before "Available Credit Limit" in five wordings. Not reproduced. `DIB-SMS` is in the rules file without `track`, so its messages are read only after the owner of the phone adds the sender.
  - Sharjah Islamic: both card wordings are read from all three known sender names. Not reproduced. Next: the sender name in the reports.
  - HSBC Global Money Account: the message names no account digits, so "no card" is right. Fils asks "Which account?" and does not guess.
  - Emirates Islamic: a hold after the totals check rolled back is what the guard is built to do (`KeyGuard291DbTest`). No wrong reading found. Next: the `held:` reason in the reports.

## Part D: Tour and release

### Task 15: First-open tour
**Files:** create `APP/ui/Tour.kt`; modify `MainActivity.kt`, `MoreScreens.kt` (beside "Run the setup again"), `Prefs.kt`; test `UT/TourStepsTest.kt`.
**Produces:** `tourCore: List<TourStep>` (9), `tourMore: List<TourStep>` (5), `Prefs.tourDone`.
- Core: welcome; Home; Activity tab; search; tap to correct; Add by hand; Cards; + button; add-card fields. More: Bank senders; Needs review; Fixed payments; Check a statement PDF; Export report.
- Shown once after setup on new installs, with Skip and Back; spotlight on the real control; sample amounts marked as examples; "Show tour again" in More. Existing users open it from More.
- [ ] Test → implement → Emulator walk through all 14 → commit

### Task 16: Release checks
- [ ] Build APK, Replay audit, Emulator, iPhone all green on one commit
- [ ] Upgrade test from a 2.9.1 database: no transaction changed or lost
- [ ] Separate reviewer over the whole branch
- [ ] Update the loop's instructions to read `mid`, `stuck-list` and `af`
- [ ] Signed bundle; owner uploads to a closed test first; list what was not tested on a phone

## Not in this plan
The 6 Dec note of 2,176 readings changed after a re-read on one 2.9 phone was never investigated and has no task.

iPhone receiving the signed rules (spec section 2) needs its own short plan: the iOS code has not been read for it, and it gives the iPhone app network access.
