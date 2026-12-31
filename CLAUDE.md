# Working rules for Fils (CardTracker)

Read this before changing anything. It was rebuilt from working notes on 30 Dec 2026, so the project no longer
depends on any one computer. If the owner says something different, the owner wins.

## This repository is public
- Never add real bank messages, card digits, account numbers, amounts, sheet links or keys. Test data must be invented.
- Never commit the `design/` folder. The redesign is already in the code: follow the screens in
  `app/src/main/java/com/uaefinancial/tracker/ui`. If a task truly needs the original designs, ask the owner.

## Branches
- App work happens on `engine-redesign` (Fils Beta 3.0).
- Never push to `main`: it publishes a release. The public version must not change.
- Handoff changes are on `engine-handoff`, with `HANDOFF.md`. If that branch is missing, stop and say so.
- Never turn on auto-merge.
- Work from GitHub. Do not look for folders on the owner's laptop or external drive.

## Limits
- Never create or change signing keys.
- Do not change the database without asking first.
- Keep every existing feature.
- A wrong amount or direction is worse than "Needs review". Never guess.

## Building and testing
- Builds and tests run in GitHub Actions: "Build APK" and "Emulator smoke test" (jobs `smoke`, `screens`, `database`, `update`).
- A change to how a stored message is read or filed must raise `ENGINE_VERSION` (`SmsParser.kt`). Without it phones do not
  re-read old messages after the update, and old "On hold" cards stay.
- After each stage run the tests, push, and confirm the Fils Beta build passed.
- Every push to an `engine-*` branch publishes a new beta. For a change to documents only, put `[skip ci]` in the commit message.
- A newer push cancels emulator checks that are still running.
- Emulator screenshots are on the branches `ci-screens` and `ci-screens-demo`.
- Before sending a beta, check that release `beta-N` says "Test build from engine-redesign @ <commit>" with the right commit.
  Link: `https://github.com/rjunaidtahir/CardTracker/releases/download/beta-N/Fils-Beta-v3.0-buildN.apk`
- Fils Beta has its own app id and data, and installs next to the public app.

## Working with the owner
- Use plain, short words. The owner is usually on a phone.
- Ask instead of assuming.
- Show a picture of a design change before building it.
- Say promptly when a beta is ready, with the link and real screenshots. Report long waits.
- Do not use subagents unless asked.
- Keep the owner's email out of commits and outside requests.
