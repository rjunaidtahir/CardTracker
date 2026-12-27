# Fils handoff (27 Dec 2026, 20:20 Dubai)

This branch is `main` (0210297, rules v96) plus this file and `docs/fils-3.0-build-plan.md`. It contains no new app code.

This repository is public: never add real bank messages, sheet links or keys.

## Where things stand
| Item | State |
|---|---|
| Play app | 2.9.1 live (owner, 7 Dec). `versionName` on main is 2.9.1 |
| Rules file | v96 live (checked at publish, 27 Dec 14:00) |
| CI on 0210297 | Build APK, Emulator smoke test and Publish signed rules passed. Replay audit and Build APK passed on `release/rules-v96-hsbc` |
| iPhone | `ios/project.yml` says 1.0. No iPhone work today |

## Finished
- Rules v96: three HSBC account rules also accept `123-456***-789` and `123 456***-789` (invented digits).
- Loop group decision rules: consistent patterns may be accepted with zero contradictions (section 4b, in the claude.ai Project).
- Stuck tracker split into "Messages" (needs work) and "Parked - not counted". At the split: 211 and 1,605 rows.
- Option B design and longer in-app tour: approved by the owner on 27 Dec.
- 3.0 build plan written: `docs/fils-3.0-build-plan.md`. The owner has not approved the plan.

## Half done
- **HSBC v96:** no phone has confirmed it yet (reports not checked since publishing). The dash form is inferred from the masked shape.
- **Stuck messages:** not all cleared. The tracker is the list. The 27 Dec 11:23 run added rows without rebuilding it.
- **`release/2.9.2-r8`:** draft that turns on R8 for release builds. Not merged, not tested.
- **3.0:** plan only. No `release/3.0` branch, no code.

## Still to do
In suggested order:
1. Owner: approve or change the 3.0 plan.
2. Check that phones report HSBC cleared on v96.
3. Rebuild the stuck tracker, then work through the "Messages" tab, biggest groups first.
4. Owner: decide whether to publish bullet card forms for Wallet alerts. It would turn stored alerts into purchases without a bank SMS to prove them.
5. Build 3.0 on `release/3.0`, following `docs/fils-3.0-build-plan.md` (16 tasks).
6. Plan the iPhone work, including signed rules.
7. Owner: review consent text, privacy policy and Play Data safety form before uploading.
8. Release checks, closed test, then Play.

## Known bugs
Seen in the code (by reading or by an earlier test), not fixed:
1. Card forms with bullets (`•• 1234`) are not accepted by `{CARD}`. Wallet rules read `*1234` and `XX1234` but not bullets. Probably why many wallet alerts stay unread; not proven on a phone.
2. The generic reader can take an account suffix as the amount (`ATM Withdrawal from 123456***-789 AED 250.00-`, invented wording; none reported).
3. One HSBC account can appear twice: keys `6XXX789` and `789`.
4. `ending with 45871234`: the generic reader takes the first four digits, pack statement rules take the last four.
5. The one-time-code filter can drop a purchase that mentions PIN or OTP next to a 6 to 8 digit number (from the regex, not tested).
6. Stuck and cleared reports cannot be matched one to one (id is a hash of the message shape). Cleared and unchanged counts cannot be derived from them.
7. The report queue lives in preferences; an interrupted re-read after a rules update is not retried.
8. One bad entry rejects the whole rules file.
9. More menu freezes: the installed-app list loads on the main thread (`MoreScreens.kt`, about line 207).
10. A notification from an app the rules don't know is filed under the app's name, so one payment can be counted twice.
11. Duplicates already saved are only flagged, not merged.
12. HSBC UK "debited as per your request" is read as a purchase by the generic auto-purchase rule.

## Unexplained (reproduce first)
- HSBC Global Money Account: reads in tests, phones report no card (36 rows).
- DIB shop name picks up "available credit limit" words.
- Emirates Islamic rows held because the totals check rolled back.
- Sharjah Islamic messages read in tests but reported unread.
- One 2.9 phone reported 2,176 readings changed after a re-read.

## Asked for and not started
- **The 3.0 app build:** tracking (one id per message, daily full stuck list, exit reasons), reading fixes, Wallet alerts used only to complete a bank SMS, leftover items, and the first-open tour.
- **First-open tour:** 9 core steps (welcome, Home, Activity, search, correct a payment, add by hand, Cards, add-card button, add-card fields), 5 optional (Bank senders, Needs review, Fixed payments, Statement check, Export). Spotlight style, Skip and Back, replay from More.
- **App redesign** (asked in a separate chat, not seen in this one): new look, Lavender default, Home first, screens reviewed as a clickable mockup. He then asked for that work and the other code work to go into one beta, tested before launch. No redesign branch is on GitHub.
- **iPhone parity:** he expects Android changes mirrored on iOS. The 3.0 plan has no iOS tasks, including signed rules for iPhone.

## Excluded by the owner from the 3.0 plan
Privacy and backup. The plan's new message id and daily list are new data sent from the phone, so the in-app consent text, privacy policy and Play Data safety form need his review before any upload. Backup changes are also left out.

## Before changing anything
- Read "MANDATORY RULES" and "GROUP DECISION RULES" in the claude.ai Project "Financial tracker build"; the design doc and tracker ruling are there too.
- Nothing merged to `main`, published to Play or published as rules without the owner's go (standing exceptions are listed in the rules). A push to `main` touching `rules/**` publishes rules.
- Never create a new signing key; phones accept only the existing `PACK_SIGNING_KEY`.
- A scheduled accuracy loop still runs at 11:23 and 23:23 Dubai and can push category words or tested rules to `main`. Fetch before you work.
- Pushes to `engine-*` branches publish a public beta APK pre-release (`build.yml`). This branch's commit uses `[skip ci]` to avoid that.
