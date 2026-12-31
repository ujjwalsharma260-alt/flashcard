@file:OptIn(ExperimentalMaterial3Api::class)

package com.flashcards.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private val helpSections: List<Pair<String, String>> = listOf(
    "1. What is this app?" to
        "This app helps you remember things. It uses flashcards, like little paper cards.\n\n" +
        "One side has a question, for example: \"What is the capital of France?\". You think about it, then turn the card and see the answer: \"Paris\".\n\n" +
        "The clever part: the app remembers which cards were easy and which were hard. Hard cards come back soon. Easy cards come back much later. " +
        "So you spend your time on the things you do not know yet.",

    "2. Decks and cards" to
        "A DECK is a box of cards about one subject. Example: a deck called \"Physics Chapter 3\".\n\n" +
        "To make a deck: on the first screen tap + Create Deck, type a name, tap Create.\n" +
        "To study a deck: just tap it. To see its cards, long-press the deck (or tap the three dots on it) and choose Browse / edit cards. The same menu has Rename and Delete.\n" +
        "To add a card: open the deck and tap + Add card.\n" +
        "To change a card: tap it in the list. To delete a card: open it, tap the three dots, tap Delete card.\n" +
        "To rename or delete a whole deck: open the deck and use the three dots or the bin icon at the top.",

    "3. Faces (the sides of a card)" to
        "A normal paper card has 2 sides. Here a card can have up to 5 FACES.\n\n" +
        "Example card:\n" +
        "Face 1: What is force?\n" +
        "Face 2: Hint: think about Newton.\n" +
        "Face 3: Force = mass times acceleration\n" +
        "Face 4: A bigger push makes a heavier thing speed up more slowly.\n" +
        "Face 5: A recording of you explaining it.\n\n" +
        "When you study, you see Face 1 first. Tap the card (or the Show next face button) to see Face 2, and so on. " +
        "On the last face the four answer buttons appear.\n" +
        "You do not have to use all 5. Two faces is perfectly fine. Use + Face and Remove face in the editor.",

    "4. Writing text and maths formulas" to
        "In the card editor each face has little boxes. Tap + Text to add a box for normal words.\n\n" +
        "FORMULAS: you do not have to build formulas with buttons. Just PASTE them. " +
        "Copy a formula from anywhere (a website, ChatGPT, a PDF written in LaTeX) and paste it into a box. It turns into real maths.\n\n" +
        "These all work, with or without the little signs around them:\n" +
        "\\frac{1}{2}mv^2\n" +
        "\\(E = mc^2\\)\n" +
        "\$\$ x = \\frac{-b \\pm \\sqrt{b^2-4ac}}{2a} \$\$\n\n" +
        "Tip: tap + Formula to make a box that is only for a formula. Anything you paste there becomes maths. " +
        "You can see the result in the Preview under the boxes. You can also write words and a formula in the same Text box, " +
        "if the formula has the signs around it, for example: The energy is \\(E = mc^2\\).",

    "5. Pictures" to
        "Tap + Image to choose a picture from your gallery.\n\n" +
        "To use a screenshot: take the screenshot, copy it (most phones have a Copy button after a screenshot), open the card editor and tap Paste image.\n" +
        "If the phone does not allow it, the app tells you and you can use + Image instead.\n\n" +
        "Big pictures are made smaller automatically so your phone does not fill up. Text in pictures stays readable.\n" +
        "While studying, long press a picture to see it big. Use two fingers to zoom. Tap or swipe on a picture just like the rest of the card.\n" +
        "Long press text to open scroll mode for long cards.",

    "6. Your own voice" to
        "Tap + Audio in the editor. Then tap Record and talk. Tap Stop when you finish.\n" +
        "The first time, your phone asks if the app may use the microphone. Tap Allow. If you say no, everything else still works.\n\n" +
        "After recording you can Play it, Re-record it, or delete it with the bin. " +
        "You can put a recording on any face, for example as the answer. While studying, tap Play recording.",

    "7. Handwriting (pen cards)" to
        "If you have a stylus or just like writing with your finger:\n\n" +
        "In a deck tap Pen card. You get a card with two empty handwriting faces. Tap one to open the writing screen. It fills the whole screen.\n" +
        "Tools at the top: Pen, Eraser, 4 colours, 3 pen sizes, Undo, Redo, Clear. Tap the tick to keep your writing, the cross to throw it away.\n" +
        "The eraser rubs out just the part you touch.\n" +
        "Pen only: turn it on so your hand resting on the screen does not draw.\n\n" +
        "You can also add handwriting to any normal card with the Handwriting button.",

    "8. Studying: swipes" to
        "Tap a deck on the first screen and you start studying at once. You see the question on a black card.\n\n" +
        "TAP the card (or the little card icon at the bottom) to turn it and see the next face.\n" +
        "On the LAST face, swipe:\n" +
        "UP = Good. You knew it, so the card comes back later.\n" +
        "LEFT = Good too (same as up).\n" +
        "DOWN = Again. You missed it, so it joins your wrong cards and comes back in the review round after the set, and again in later sets until cleared.\n" +
        "RIGHT = go back to the card before. It does not change your answer.\n\n" +
        "If a card still has faces you have not seen, swiping up or down just turns the card first.\n" +
        "At the bottom you see how far you are (3 of 112), your accuracy (Correct: 100%) and your streak. " +
        "The bookmark and star icons mark the card you are looking at.\n\n" +
        "Is a card very long? Hold your finger on the card for a moment. A Done button appears, and you can drag the text up and down " +
        "like a web page. Example: a long definition that does not fit on the card. Tap Done when you have finished, and swiping works again.\n\n" +
        "Do you prefer four buttons? Tap the gear and choose How you answer: Buttons. Then Again, Hard, Good and Easy appear: " +
        "AGAIN = missed it, HARD = difficult, GOOD = normal, EASY = too easy.\n\n" +
        "Is the app adaptive? Yes. Every card has its own difficulty score. Missing a card lowers it, so the card comes back sooner. " +
        "Doing well keeps raising the waiting time.",

    "9. Study sets (for example 20 cards at a time)" to
        "A deck can have 100 cards. Studying all of them at once is tiring. So you choose Cards per study set on the deck page: 10, 20, 30, 50 or All.\n\n" +
        "Example: you pick 20. You study 20 cards. Say you press Again on 5 of them. The set still finishes at 20 cards.\n" +
        "After the first pass, those 5 cards come back in a separate review round (not part of the 20). Cards you press Again on in the review repeat until you answer them Good. " +
        "Only Good on the first attempt counts as a correct check; a Good after an Again in the same review does not add one.\n" +
        "When the review is done, tap Next set to get the next set. You can switch the review off in Settings: Review missed cards between sets.\n\n" +
        "If you leave in the middle, the app remembers. Next time it asks: Continue where you left off, or Start over. You can tick Remember my choice for this deck.",

    "10. Missed cards that keep coming back" to
        "In Settings you can turn on: Bring missed cards back in later sets.\n\n" +
        "Wrong cards appear at the back of later sets, after the new cards. Set 2 has 20 cards: the wrong cards take back slots (up to your chosen limit), and new cards fill the front. " +
        "The rest wait for the next set.\n\n" +
        "Wrong cards at end of set lets you choose All (default) or a maximum number of wrong cards per later set.\n\n" +
        "Wrong-card spacing controls how long a wrong card waits between correct checks, written with slashes (up to 4 numbers, 0-99), for example 0/0/0 (default) or 1/2/4. " +
        "Only Good on the first attempt in a set or in the between-set review counts. A card leaves the wrong pool after enough correct checks in a row " +
        "(one more than the number of spacing numbers; 4 for the default 0/0/0). Any Again resets the count to zero. Empty or invalid spacing falls back to 0/0/0.",

    "11. Correct again and again means less often" to
        "In Settings you can turn on: Reward correct streaks.\n\n" +
        "Example: you answer a card Good three times in a row. The app thinks: you know this well! " +
        "It makes the waiting time longer, for example 10 days becomes 15 days. So the card shows up less often.\n" +
        "If you press Again, the streak goes back to zero.\n" +
        "You can change how many in a row (2 to 5) and how much longer (x1.25, x1.5, x2), or turn it off. " +
        "The bonus is added only once when you reach the chosen number, and a card never waits more than 180 days.",

    "12. Bookmark, Favourite, Suspend: what is the difference?" to
        "BOOKMARK (the little flag, top of the card editor): use it for cards you want to practise quickly. Example: cards for tomorrow's test. " +
        "On the deck page tap Bookmarked to study only those.\n\n" +
        "FAVOURITE (the star): use it for your most important cards. Example: key formulas. Tap Favorites on the deck page to study only those.\n\n" +
        "SUSPEND (three dots in the editor): hides a card from studying without deleting it. Example: a card with a mistake you will fix later. " +
        "Un-suspend it any time. It keeps its history.\n\n" +
        "Other buttons on the deck page: Weak (cards you often get wrong) and Missed today (cards you pressed Again on today).\n" +
        "Note: even when you study cards outside their normal time (like Bookmarked), pressing Again still changes the schedule, so the card comes back sooner. Learning cards also keep moving forward.",

    "13. Searching and filters" to
        "Type in the search box. Plain words look inside all faces, formulas, tags and deck names.\n\n" +
        "Special words you can add:\n" +
        "tag:physics - cards with the tag #physics\n" +
        "deck:chemistry - cards in decks with chemistry in the name\n" +
        "favorite - starred cards\n" +
        "bookmarked - bookmarked cards\n" +
        "has:image, has:audio, has:ink - cards with a picture, recording or handwriting\n" +
        "due, overdue - cards waiting for you\n" +
        "state:new, state:learning, state:review - by progress\n" +
        "added:today, added:7d, added:30d - recently made cards\n\n" +
        "Mix them! Example: physics tag:electricity favorite\n" +
        "Under the box there are chips. Tap a chip to switch a filter on or off.",

    "14. Choosing many cards at once" to
        "Long-press (press and hold) a card. It is now selected. Tap other cards to select more, or tap All to select every card in the list.\n" +
        "Then tap the three dots at the top. You can: favourite, bookmark, suspend, add or remove a tag, move to another deck, duplicate, export, or delete.\n" +
        "Example: search electricity, tap All, Add tag, type class-12. All of them get the tag.\n" +
        "Before deleting, the app asks you to confirm.",

    "15. Making cards with AI (the fast way)" to
        "1. Ask any AI: \"Make 20 flashcards about photosynthesis. Give them as a TSV table with 2 columns separated by a Tab character: question, answer. No other text.\"\n" +
        "2. Copy the AI's answer.\n" +
        "3. Open this app and tap Import from Clipboard on the first screen.\n" +
        "4. You see a preview: how many cards were found, and the first few. Pick the deck (or make a new one) and tap Import.\n\n" +
        "More columns make more faces: 3 columns = 3 faces, up to 5. Formulas in the text stay exactly as they are and show as maths.\n" +
        "If some lines are broken, the app imports the good ones and tells you which rows were bad.\n" +
        "Tap Copy TSV template (first screen menu) to copy the column names to give to the AI.\n" +
        "To bring pictures and recordings with AI-made cards, see section 21: ZIP card packages accept the five-face table with one picture and one recording on each face.",

    "16. Backup: keep your cards safe" to
        "On the first screen tap the three dots, then Export backup. Choose where to save. If Google Drive or OneDrive is on your phone, you can pick it in the list. " +
        "Save a backup before updating the app or changing phones.\n\n" +
        "To get everything back: three dots, Import backup, choose the file. The decks are added as new decks, nothing is deleted.\n" +
        "A backup holds your cards, pictures, recordings, handwriting and progress.",

    "17. Settings" to
        "Open the three dots on the first screen, then Settings (or tap the gear while studying). Everything can be switched on or off:\n\n" +
        "Cards per study set - 10, 20, 30, 50 or All.\n" +
        "Review missed cards between sets - after a set, missed cards get a separate review round until you answer them Good; the set's card count does not grow.\n" +
        "Bring missed cards back in later sets - wrong cards appear at the back of later sets, after the new cards.\n" +
        "Wrong cards at end of set - All (default) or a maximum number of wrong cards at the back of a later set.\n" +
        "Wrong-card spacing - slash-separated waits after each correct check, e.g. 0/0/0 (default) or 1/2/4. Clears the card after one more check than the number of waits. Only Good on the first attempt in a set or review counts.\n" +
        "Reminders & notification sound - master switch, built-in reminder tune and vibration. Set a reminder on wrong cards from the deck page or the end-of-set screen; the bell icon on Home opens your Reminders list (due now first, then upcoming).\n" +
        "Card turn animation - smooth fade, 3D flip, or none.\n" +
        "Reset all settings - puts everything back as it was.\n" +
        "How you answer - swipe or buttons.\n" +
        "Theme - choose Dark or Light first, then a style: Plain, Colorful, Liquid, Clay or Neumorph. Neumorph looks best with Light and is the soft raised-button look.\n" +
        "Card border - a thin rounded line around the study card.\n" +
        "While studying, tap the gear in the top corner to change these without leaving.",

    "18. If something looks wrong" to
        "A formula shows as plain text: put it between the signs, for example \\(x^2\\), or use the + Formula box.\n" +
        "Paste image says there is no image: copy the screenshot again, or use + Image.\n" +
        "Cannot record: check the microphone is allowed in your phone settings for this app.\n" +
        "A card is missing from Study: it may be suspended, or not due yet. Search for it and check its label.\n" +
        "Before big changes, always do Export backup first.",

    "19. Cards you keep forgetting (leeches)" to
        "If you press Again on the same card 8 times, the app thinks: this one is really hard. " +
        "It puts the card to sleep (suspends it) and adds the tag #leech.\n\n" +
        "A sleeping card does not appear in normal study, but it is not deleted. Search for #leech to find it. " +
        "Make the card shorter or clearer, then un-suspend it with the three dots in the card editor.\n\n" +
        "Tip: a card you keep forgetting often needs to be split into two smaller cards.",

    "20. Quick read: all cards in order" to
        "There are two ways to study a deck.\n\n" +
        "STUDY = smart spaced repetition. It shows the cards that are due today, plus a few new cards. " +
        "Your answers change when each card comes back.\n\n" +
        "QUICK READ = shows ALL cards of the chapter in order, from the first to the last. " +
        "Nothing is scheduled, nothing comes back, and no card is counted right or wrong. " +
        "It is like reading the chapter once. Use it to revise quickly before a test.\n\n" +
        "Swipe UP or LEFT for the next card, swipe DOWN for the previous card, and tap the card to flip it. " +
        "If you use Buttons instead of swipes, Previous and Next appear at the bottom.\n\n" +
        "Tip: bookmark the cards you do not know while reading (the flag), then study only those with the Bookmarked button.",

    "21. Card packages: import and export with pictures and sound" to
        "A CARD PACKAGE is one .zip file that brings cards with pictures, recordings and handwriting into the app, or takes them out. " +
        "Inside the ZIP there is a file called cards.csv and a folder called media.\n\n" +
        "WHAT A PACKAGE HOLDS: card content and tags only — every face (up to 5), text, formulas, pictures, recordings and handwriting. " +
        "Study progress is not included; use a Backup for that.\n\n" +
        "EXPORT IS LOSSLESS: Export deck as ZIP (cards + media) — in a deck menu or in the deck's three-dot menu on the home page — " +
        "writes cards.csv as one row per item with the columns card, face, pos, type, data and tags. " +
        "Importing that ZIP gives back the same card: all faces and media in the same order, with its tags. " +
        "You can export a deck, all cards, selected cards or search results as a ZIP.\n\n" +
        "IMPORT ALSO ACCEPTS: the five-face table (columns face1_text, face1_image, face1_audio ... face5_text, face5_image, face5_audio; " +
        "2 to 5 faces filled in order with no gaps, one picture and one recording per face — good for cards made by an AI), " +
        "and the older two-face package (front, back, front_image, back_image, front_audio, back_audio). " +
        "Image and audio columns hold only a file name, for example aspirin.png, inside the media folder. " +
        "Pictures can be PNG, JPG, JPEG or WEBP. Sound can be MP3 or M4A. Text with commas or line breaks works when it is inside double quotes.\n\n" +
        "TO IMPORT: on the first screen tap the three dots, then Import ZIP (cards + media), and choose the .zip file. " +
        "Before anything is imported you see a preview: how many cards are ready, the faces with their text and counts, which cards or rows will be skipped, and any missing files. " +
        "Pick a deck or make a new one, then tap Import. Only the good cards are added. " +
        "The pictures and recordings are copied into the app, so the cards keep working after you delete the ZIP.\n\n" +
        "A card package is not a Backup. Use Export backup (three dots on the first screen) to save everything, including progress and all faces."
)

private fun highlight(text: String, q: String, bg: Color, fg: Color): AnnotatedString {
    if (q.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            val j = text.indexOf(q, i, ignoreCase = true)
            if (j < 0) { append(text.substring(i)); break }
            append(text.substring(i, j))
            withStyle(SpanStyle(background = bg, color = fg)) { append(text.substring(j, j + q.length)) }
            i = j + q.length
        }
    }
}

@Composable
fun HelpScreen(back: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var openIdx by rememberSaveable { mutableStateOf(0) }
    val q = query.trim()
    val shown = helpSections.withIndex().filter { q.isEmpty() || it.value.first.contains(q, true) || it.value.second.contains(q, true) }
    Scaffold(topBar = { TopAppBar(title = { Text("Help") }, navigationIcon = { BackIcon(back) }) }) { pad ->
        Column(Modifier.padding(pad).padding(horizontal = 14.dp).verticalScroll(rememberScrollState())) {
            OutlinedTextField(
                query, { query = it }, singleLine = true, label = { Text("Search the help (for example: swipe, formula, backup)") },
                shape = fieldShape(),
                colors = fieldColors(),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).neumorphField()
            )
            if (q.isEmpty()) {
                Text("Tap a title to open it. Tap it again to close it. New here? Read them in order.", modifier = Modifier.padding(vertical = 8.dp))
            } else if (shown.isEmpty()) {
                Text("Nothing found for \"$q\". Try another word.", modifier = Modifier.padding(vertical = 12.dp))
            }
            shown.forEach { iv ->
                val i = iv.index
                val title = iv.value.first
                val body = iv.value.second
                val open = q.isNotEmpty() || openIdx == i
                AppCard(Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable { openIdx = if (openIdx == i) -1 else i }) {
                    Column(Modifier.padding(14.dp)) {
                        Text(highlight(title, q, LocalTheme.current.highlight, LocalTheme.current.onHighlight), style = MaterialTheme.typography.titleMedium)
                        if (open) {
                            Spacer(Modifier.height(8.dp))
                            Text(highlight(body, q, LocalTheme.current.highlight, LocalTheme.current.onHighlight), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}
