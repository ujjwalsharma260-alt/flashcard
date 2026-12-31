# Glossary

Canonical language for the app's study flow. This file holds shared vocabulary only — no implementation details.

## Study deck
A collection of cards belonging to one subject. Progress through a deck in normal Study is saved automatically per deck.

## Study set
A batch of cards studied together (size set by "Cards per study set", e.g. 10).
- Set 1 = the first unintroduced cards of the deck in deck order.
- Later sets place unintroduced cards first, then eligible wrong cards at the back (see **Wrong cards at end of set**). The set size does not grow when mistakes are made.
- "Next set" starts the next batch after the current set (and its review round, if any) is complete.
- A wrong card from the set is reviewed in the separate **Between-set review** before the next set begins.

## Set-driven study
Normal Study mode. Cards advance through sets rather than by calendar due dates; there is no daily cap on new cards. Special study modes (Bookmarked, Favorites, Weak, Missed Today, Quick Read) are outside this concept and keep their own purpose.

## Unintroduced card (new card)
A card in the deck that has not yet appeared in normal Study. Unintroduced cards are taken in deck order.

## Wrong card
A card answered **Again** (swipe Down) in normal Study. A wrong card repeats in the between-set review (see **between-set review**) and joins the deck's **wrong pool**.

## Wrong pool
All wrong cards of a deck that have not been cleared yet. Persists across sets and app restarts.

## Between-set review
A separate review round shown automatically after the first pass of a study set and before the next set (when "Review missed cards between sets" is ON). It contains only the cards answered **Again** during that set's first pass and is not part of the set's card count (the set stays at its configured size, e.g. 10).
- Cards answered **Again** during the review repeat within the review until answered **Good**.
- Only **Good on the first attempt in the review** counts as a **Correct check**; a Good after an Again in the same review adds no check.
- When all review cards have been answered Good, the Set complete screen appears with "Next set". If no cards were missed (or the setting is OFF), Set complete appears directly.

## Wrong cards at end of set
A setting controlling how many eligible wrong cards may take the back slots of a set: **All** (default) or a maximum number.
- Unintroduced cards are always placed first.
- Eligible wrong cards fill the remaining slots at the back, up to the setting and the set size.
- If more wrong cards are eligible than fit, the ones that have waited longest are picked first; the rest wait for the next set.
- When no unintroduced cards remain, a set contains only wrong cards. With "Bring missed cards back in later sets" OFF, wrong cards wait until all new cards have been introduced.

## Correct check
Answering an eligible wrong card **Good on its first attempt** in a later set or in the between-set review. A later Good after answering Again in the same review does not count.

## Wrong-card spacing
How many sets a wrong card sits out before it is eligible again, set by the editable **Wrong-card spacing** field.
- The field is slash-separated numbers (1–4 waits, each 0–99), e.g. `0/0/0` (default), `1/2/4`, `1/3/9`, or `1/2/3/5`.
- Each number is how many sets to skip after that correct check. Default `0/0/0` means checks 1–3 wait 0 sets (the card appears in every consecutive set) and check 4 clears it. `1/2/4` means after check 1 wait 1 set, after check 2 wait 2 sets, after check 3 wait 4 sets, and check 4 clears it.
- Empty or invalid input falls back to `0/0/0`.
- A newly wrong card is eligible in the next set. Any miss (Again) resets the correct-check count to zero and makes the card eligible again in the next set.

## Clearing a wrong card
A wrong card leaves the wrong pool after completing the configured number of consecutive correct checks (the number of spacing waits + 1; default 4). Any miss resets the count. Only a **Correct check** counts. The editable **Wrong-card spacing** field replaces the old "Clear wrong cards after" (2–5) choice.

## Deck complete
All cards in the deck have been introduced and the wrong pool is empty. When all cards have been introduced but wrong cards remain, the app says so in-app and remaining sets contain only wrong cards (no new cards).

## Reminder
A user-set date and time attached to one or more wrong cards. At that moment the phone shows a local notification in the pull-down shade (works offline; notification permission needed on Android 13+ and requested when setting a reminder); tapping it opens those cards to study. Reminders also appear inside the app on Home and in the Reminders screen (Due now first, then Upcoming), where tapping a reminder opens its cards early. While a reminder is due/active, Home shows a persistent in-app reminder banner, and the launcher icon shows a notification dot while the reminder notification is active. An active reminder stays until all its cards are studied or it is dismissed (which also cancels its notification/dot). A card with a pending reminder still appears normally in sets; the reminder is an extra alarm. Pending alarms are restored after reboot.

## Reminder sound (notification tune)
One global built-in tune (same on every phone) chosen in the app's notification settings, with a preview button and a vibration toggle. Applies to all reminders.

## Special study modes
Bookmarked, Favorites, Weak, Missed Today and Quick Read — focused modes that keep their own purpose and are not part of the set/wrong-pool flow.

## Face
One side of a card. A card has 1–5 faces, shown in order during Study. A face can hold text, formulas, handwriting, pictures and recordings. Face 1 is shown first; the last face is the answer side where the card is rated.

## Handwriting (ink)
Writing drawn by hand with a pen, stylus or finger on a face. It is face content like text or a picture.

## Show next face
The control on a face before the last that turns the card to its next face without rating it. The last face is where the card is rated.

## Browse mode
An optional auto-advancing study mode: each face of a card is shown for a chosen number of seconds, any recording on that face plays automatically, and the next card starts after the last face.

## Card package (ZIP)
A ZIP file holding `cards.csv` and a `media/` folder, used to bring cards with pictures, recordings and handwriting into or out of the app. A card package carries card content and tags only — every face (up to 5), text, formulas, pictures, recordings and handwriting — never study progress. Exported packages are lossless: the app can import any package it exported. A **simple card table** and the older two-face (front/back) table are accepted on import. A card package is not a **Backup**.

## Simple card table
The five-face form of `cards.csv` accepted for AI-made cards: one row per card, Face 1 to Face 5 filled from Face 1 with no gaps, each face holding text or a formula plus at most one picture and one recording. It cannot carry handwriting or more than one picture on a face; only a lossless **Card package (ZIP)** can.

## Backup
A ZIP restore file holding the app's own backup data (decks, cards, progress and all media). It is used to restore or move the whole app data, not to share a card list.
