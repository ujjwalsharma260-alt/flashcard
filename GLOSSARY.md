# Glossary

Canonical language for the app's study flow. This file holds shared vocabulary only — no implementation details.

## Study deck
A collection of cards belonging to one subject. Progress through a deck in normal Study is saved automatically per deck.

## Study set
A batch of cards studied together (size set by "Cards per study set", e.g. 10).
- Set 1 = the first unintroduced cards of the deck in deck order.
- Later sets mix unintroduced cards with a share of wrong cards.
- "Next set" starts the next batch after the current set is complete.

## Set-driven study
Normal Study mode. Cards advance through sets rather than by calendar due dates; there is no daily cap on new cards. Special study modes (Bookmarked, Favorites, Weak, Missed Today, Quick Read) are outside this concept and keep their own purpose.

## Unintroduced card (new card)
A card in the deck that has not yet appeared in normal Study. Unintroduced cards are taken in deck order.

## Wrong card
A card answered **Again** (swipe Down) in normal Study. A wrong card repeats in the same set (see **same-set retry**) and joins the deck's **wrong pool**.

## Wrong pool
All wrong cards of a deck that have not been cleared yet. Persists across sets and app restarts.

## Same-set retry
After the first pass of a set, the cards answered Again during that set appear again at the end of the set, repeating until each is answered **Good**. Retry successes do not count toward clearing the card.

## Wrong-card share (carry-over percentage)
Configurable share of a set's card slots reserved for eligible wrong cards: 10%, 25%, 40%, or Off (0%), rounded to the nearest whole card (e.g. 25% of 10 = 3).
- If fewer wrong cards are eligible than slots, the remaining slots are filled with unintroduced cards.
- If more wrong cards are eligible than slots, the cards that have waited longest are picked first.
- When no unintroduced cards remain, a set contains only wrong cards.

## Correct check
Answering an eligible wrong card **Good on its first attempt** when it appears in a later set. Same-set retries do not count as correct checks.

## Wrong-card interval
How many sets a wrong card sits out before it is eligible again.
- A newly wrong card is eligible in the next set.
- After each correct check it sits out an increasing number of sets: 1 set, then 2 sets, then 4 sets.
- Any miss (Again) resets the card's correct-check count to zero and makes it eligible again in the next set.

## Clearing a wrong card
A wrong card leaves the wrong pool after a configured number of consecutive correct checks (default **4**; choices 2–5). Any miss resets the count. This replaces the old "Reward correct streaks (×1.5)" setting.

## Deck complete
All cards in the deck have been introduced and the wrong pool is empty. When all cards have been introduced but wrong cards remain, the app says so in-app and remaining sets contain only wrong cards (no new cards).

## Reminder
A user-set date and time attached to one or more wrong cards. At that moment the phone shows a local notification (works offline; notification permission needed on Android 13+); tapping it opens those cards to study. A card with a pending reminder still appears normally in sets; the reminder is an extra alarm.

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
A ZIP file holding `cards.csv` and a `media/` folder, used to bring cards with pictures and recordings into or out of the app. In a card package, `front` is Face 1 and `back` is Face 2. A card package carries card content only; it is not a **Backup**.

## Backup
A ZIP restore file holding the app's own backup data (decks, cards, progress and all media). It is used to restore or move the whole app data, not to share a card list.
