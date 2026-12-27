# Fils 3.0 redesign plan (branch engine-redesign)

Follows `docs/fils-3.0-build-plan.md` (handoff tasks) and the redesign spec, which is kept out of this repository.

**Rulings**
- No database change. Task 2 is not built.
- Nothing new is sent from phones until the privacy wording is reviewed. Tasks 1, 3 and the `af=` part of Task 4 are not built.
- Tour (Task 15): story cards once after setup, plus "Practise Fils" in More. No guided tour.
- Task 10 is built: a wallet alert alone never counts.
- Themes: every 2.9.1 theme stays. Lavender is the default only for people who never picked a theme.
- iPhone screens are not redesigned here; shared changes must keep the iPhone build green.
- Nothing is pushed to `main`.

**Stages**
0. Branch, checks, version 3.0
1. Reading: Tasks 5, 6, 7
2. Rules file and re-reads: Task 8, Task 4 (re-read half)
3. Count once: Tasks 9, 10, 12, 13
4. Leftovers: Tasks 11, 14
5. Base: Lavender and Month Sun, fonts, bottom bar with Add
6. Home
7. Activity and the transaction page
8. Add, add a card
9. Cards and card profile
10. Insights and Plan
11. Statement check, Needs review, Bank senders
12. More and settings screens
13. Setup, story cards, Practise Fils; upgrade test; whole-branch review

Every stage: tests first, every 2.9.1 feature still reachable, push, Build APK and Fils Beta confirmed.
