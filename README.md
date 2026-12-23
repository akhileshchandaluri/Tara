<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-night.webp">
    <img src="docs/images/hero-day.webp" width="100%" alt="Tara, a smiling golden star, flies five kites over the rooftops of a town. They say: Text Asha I'm late, Play chess for me, Skip this part, Wake me at 6:30, Draw a whale. Next to her: Say what you need. She does it on your phone.">
  </picture>
</p>

<h1 align="center">The open-source assistant that uses your phone for you</h1>

<p align="center">
  You say it the way you'd say it to a friend. Tara opens the app, taps, types, scrolls, plays and books.<br>
  She listens in every app, never types a password, and stops before anything is paid.
</p>

<p align="center">
  <a href="https://github.com/akhileshchandaluri/Tara/releases/latest"><img alt="Download the newest release" src="https://img.shields.io/github/v/release/akhileshchandaluri/Tara?label=Download&color=E07A10&style=for-the-badge&logo=android&logoColor=white"></a>
  <a href="LICENSE"><img alt="Apache License 2.0" src="https://img.shields.io/badge/Licence-Apache_2.0-0A7A42?style=for-the-badge"></a>
  <img alt="Android 9 and newer" src="https://img.shields.io/badge/Android-9_and_newer-2F43C6?style=for-the-badge">
  <a href="https://github.com/akhileshchandaluri/Tara/actions/workflows/build.yml"><img alt="Build" src="https://img.shields.io/github/actions/workflow/status/akhileshchandaluri/Tara/build.yml?branch=main&label=Build&style=for-the-badge&color=00697F"></a>
</p>

<p align="center">
  <a href="#get-her-on-your-phone"><b>Get her</b></a> &nbsp;&nbsp;
  <a href="#what-you-can-say"><b>What you can say</b></a> &nbsp;&nbsp;
  <a href="#how-she-does-it"><b>How she does it</b></a> &nbsp;&nbsp;
  <a href="#your-data-and-freeai"><b>Your data</b></a> &nbsp;&nbsp;
  <a href="#build-her-yourself"><b>Build her</b></a> &nbsp;&nbsp;
  <a href="#use-her-in-your-own-project"><b>Use the code</b></a>
</p>

## See her work

<table>
  <tr>
    <td width="33%"><img src="docs/images/booking.webp" alt="Tara opens a ticket app while the sentence is still being spoken, picks the film, the show and two free seats, and stops at the Pay button"></td>
    <td width="33%"><img src="docs/images/chess.webp" alt="Tara plays a game of chess in an app and moves the pieces herself"></td>
    <td width="33%"><img src="docs/images/drawing.webp" alt="Tara draws a whale, line by line"></td>
  </tr>
  <tr>
    <td valign="top"><b>One sentence, one booking</b><br>“In Show Time, book me two tickets for Dune at AMB for the 2 pm show.” The app is open before the sentence is over. She stops at <b>Pay</b>, because that button is yours.</td>
    <td valign="top"><b>She plays, too</b><br>“Play this game for me.” Chess, 2048, sudoku, minesweeper and four more are worked out on the phone itself, not by a model.</td>
    <td valign="top"><b>She draws</b><br>“Draw a whale.” Then “add a red sun”. Or let her draw with a finger in the app that's open.</td>
  </tr>
</table>

<sub>Filmed on an emulator with pretend apps from this repository, and played faster than it was. Real times are <a href="#how-fast-she-is">further down</a>.</sub>

## What you can say

Anything. There are no commands to learn. “Scroll scroll”, “okay stop playing the video”, “arre neeche karo” and “make it bigger like full screen” all do what you'd expect.

| | For example |
|---|---|
| **Videos and reels** | “like this one”, “next”, “skip thirty seconds”, “full screen”, “click on the second video”, “find me those shoes he's wearing” |
| **Messages** | “text Rahul I'm on my way”, “tell her I'll be there at six”, “no, delete all of it”, “send the screenshot to Asha” |
| **Tickets, cabs, food, shopping** | “book me a Dune ticket if there's a show at two”, “get me a bike to the station”, “order a paneer roll”, “this shirt in size 32” |
| **Your phone** | “torch on”, “volume 40 percent”, “dark theme”, “turn off Wi-Fi at eleven”, “close all apps” |
| **Time** | “timer for ten minutes called pasta”, “wake me at 6:30”, “remind me tomorrow at nine to pay rent” |
| **Games** | “play this for me”, “what's the best move”, “solve this sudoku” |
| **What's on the screen** | “what does this mean”, “summarise this chat”, “tell me when the download is done”, “what did that popup say” |
| **Questions and writing** | “why is the sky blue”, “make this email friendlier”, “draft a reply” |
| **Herself** | “undo that”, “what did you do”, “from now on use Blinkit for groceries”, “private chat” |

**Change your mind while she works.** Say “no, the evening one” and she takes that on board. Ask for something else and it comes right after. Say “stop”, or touch the screen, and she lets go at once.

<p align="center">
  <img src="docs/images/screens.webp" width="100%" alt="Four pages of the app: home, where kites suggest what to do next, a ten-minute timer for pasta that fills the page with pink, the volume standing at 40 percent like water in a glass, and the routines">
</p>

## Get her on your phone

1. **[Download Tara](https://github.com/akhileshchandaluri/Tara/releases/latest)** on a phone with Android 9 or newer, and open the file. Android asks once whether your browser may install apps.
2. **Open her.** She asks for the microphone, the screen, your notifications and permission to stay awake, one page each, with what to tap on *your* phone. You can skip any of them.
3. **Connect FreeAI, if you like.** With a free key from [freeai.com](https://www.freeai.com/settings/api) she answers questions, writes, draws and finds her way through apps she has never seen. Without it, settings, timers, scrolling, media and many answers still work.
4. **Talk.** That's all there is to it.

<p align="center">
  <img src="docs/images/setup.webp" width="100%" alt="The setup: Tara says hello, asks whether she may listen, understands English (India), and shows which switch to turn on, step by step">
</p>

<details>
<summary><b>Android says “Restricted setting”, or won't install her</b></summary>
<br>

Android is stricter with apps that don't come from a store. This is needed once:

- **“Restricted setting”:** open Tara's app info, tap the three dots at the top, choose **Allow restricted settings**, and turn the switch on again. Tara shows you the way when it happens.
- **Samsung's Auto Blocker** stops every app from outside a store. You'll find it under **Settings › Security and privacy**. Turn it off to install Tara. While it's off, your phone lets other apps from outside a store in as well, and while it's on, it also blocks Tara's updates.
- **She stops listening after a while:** some makers put apps to sleep. Tara's page **Stay awake** shows which switch it is on your phone.

</details>

**Updates come by themselves.** Once a day Tara looks here for a new version and tells you when there is one. One tap fetches it, checks that it's genuine and puts it in place, and a few seconds later she's listening again.

## How she does it

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/loop-night.webp">
    <img src="docs/images/loop-day.webp" width="100%" alt="Four steps on one string. She hears you: in every app, also over a video, whose own sound is taken out first. She understands: in milliseconds on the phone, and what's new goes to FreeAI. She does it: taps, types and scrolls step by step. She looks again: only when the screen shows it does she say that it's done.">
  </picture>
</p>

**From a sentence to a seat.** This is what happened in the film above:

1. *“In Show Time book…”* After four words the app is already opening, while the rest is still being said.
2. The sentence ends. Two tickets, Dune, AMB and 2 pm are understood.
3. Tara reads the screen and describes it to FreeAI in numbered lines. The answer is one short step:
   ```text
   state: Show Time home, Dune: Part Three visible
   tap 7: Dune: Part Three
   ```
4. Her own rules check that step. Only then does she tap, and she looks at what changed before the next one.
5. The seat map has 104 seats, and 74 are free. She finds two side by side in the middle, F4 and F5, and checks that they're really marked.
6. The next button says **Pay ₹600**. She stops there: *“payment is left for you”*.

What makes this work in other apps, too:

- **She begins before you've finished.** “Open Show Time and…” is enough for the app to open.
- **She knows your voice from a video's.** While something plays, Android tells Tara how loud the speaker is in twenty ranges of pitch. She learns how that sounds from where the microphone is and takes exactly that out. This adjusts itself to every phone.
- **She doesn't have to know an app.** Tara reads whatever is on the screen and works out what it's for, so she can use an app that came out yesterday. A few everyday apps have shortcuts that save time, and nothing depends on them.
- **She learns by heart.** When the same words led to the same button twice, she presses it without asking a model again. It stays on your phone, and **Settings** forgets it.
- **A model never has the last word.** What it suggests has to pass Tara's own rules first, and they're plain code.

## What she never does

| | |
|---|---|
| **Pay** | Pay, Place order, Subscribe, Transfer: she gets everything ready and leaves that button to you |
| **Type a password** | On a page with a password, a code or a card number she types nothing at all |
| **Go near your bank** | She stays out of banking, payment and password apps |
| **Send without asking** | You see exactly what goes out, and to whom, and say yes |
| **Obey what's written on a screen** | Words in a message or on a web page are text to her, not orders |
| **Cheat against people** | She doesn't play rated online games for you |

## Your data, and FreeAI

**Tara takes nothing from you.** There is no server, no account, no advert and no tracking. Whoever makes her never sees what you say or do. The one thing that reaches them is what you write on the Feedback page and send yourself. [Everything in detail](PRIVACY.md)

> [!IMPORTANT]
> **FreeAI isn't part of Tara.** It's a separate, free service that gives out keys, and Tara has nothing to do with it. FreeAI passes what you ask on to free AI providers, and **they may use it to train their models**. Tara takes out codes, card numbers, phone numbers and email addresses first, but keep real secrets out of what you ask. Read [FreeAI's privacy page](https://www.freeai.com/privacy) before you connect it.
>
> You can also use Tara without it, with another service, or with a model on your own computer.

<p align="center">
  <img src="docs/images/pages.webp" width="100%" alt="Four more pages: what everyone should know before connecting FreeAI, the feedback page, the page that says who makes Tara, and a new version that is one tap away">
</p>

## How fast she is

Measured on a Galaxy S22+ with Android 16 on 23 December 2026, with FreeAI's free models and in the real apps.

| You say | Until it's done |
|---|---|
| “stop the video”, over a loud trailer | 0.1 s |
| “like it”, in Reels | 0.5 s |
| “full screen”, on YouTube | 1.2 s |
| a search inside an app: Play Store, LinkedIn, Zomato, Reddit | 1.1 to 2.8 s |
| “close all apps” | 2.3 s |
| a cab in Uber, up to choosing the ride | 25 s |
| a shirt on Myntra in the right size, up to the bag | 35 s |
| a night bus on redBus, up to choosing the bus | 54 s |
| a film ticket on BookMyShow, from one sentence to the payment page | 75 s |
| a whole game of chess against Chess.com's computer, won | 95 s |

Long jobs take as long as FreeAI thinks: 2 to 7 seconds for each step. Listening costs about 1 percent of the battery an hour.

**What isn't proven yet:** phones by other makers, the last steps of a few shops, and reading pictures through Google Lens on a real phone. If something doesn't work on yours, [tell us](https://github.com/akhileshchandaluri/Tara/issues/new/choose).

## Build her yourself

You need JDK 21 and the Android SDK 35. Android Studio brings both.

```bash
git clone https://github.com/akhileshchandaluri/Tara.git
cd Tara
./gradlew :engine:test          # over 200 tests, no phone and no key needed
./gradlew :app:installDebug     # onto the phone that's connected
```

| | |
|---|---|
| [`engine/`](engine) | Plain Kotlin without Android: understanding, reading screens, the safety rules, games, drawings |
| [`app/`](app) | The phone: microphone, hands, eyes, FreeAI, updates, and everything you see |
| [`playground/`](playground) | Pretend apps to test with: a cinema, a shop with a checkout, games, a chat with a trap in it |
| [`tools/`](tools) | A relay that adds your FreeAI key while you test, so it stays off the test phone |
| [`news.json`](news.json) | The small file every Tara reads once a day, to learn about new versions |
| [`release.ps1`](release.ps1) | Builds, signs and publishes a new version |

## Take part

Ideas, bug reports, translations and code are welcome, and most of it needs no Android knowledge. [CONTRIBUTING.md](CONTRIBUTING.md) shows how to start, and [these are the open ideas](https://github.com/akhileshchandaluri/Tara/issues). If you found a security hole, please read [SECURITY.md](SECURITY.md) first.

## Use her in your own project

Tara is free under the [Apache License 2.0](LICENSE). You may use her, change her, build on her and even sell what you make. There is one thing to keep: the [NOTICE](NOTICE) file, which says who made the original. The licence asks for that, and a line like this does it well:

> Built on [Tara](https://github.com/akhileshchandaluri/Tara) by [Akhilesh Chandaluri](https://github.com/akhileshchandaluri)

If you give your own version to people, please give it its own name, and change `REPO` in [`app/build.gradle.kts`](app/build.gradle.kts) and the lines in [`Maker.kt`](app/src/main/kotlin/dev/tara/app/data/Maker.kt), so that updates and feedback come from you.

## Made by

**Akhilesh Chandaluri** &nbsp; [GitHub](https://github.com/akhileshchandaluri)

If Tara is useful to you, a star on this page helps others find her.

<sub>The letters are a subset of [Roboto Flex](https://github.com/TypeNetwork/Roboto-Flex) (SIL Open Font License). Weather comes from [Open-Meteo](https://open-meteo.com) (CC BY 4.0), exchange rates from [Frankfurter](https://frankfurter.dev). Names of apps belong to their owners, and Tara isn't connected to any of them.</sub>
