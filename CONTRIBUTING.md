# Helping with Tara

Thank you for being here. Ideas, bug reports, translations and code are all welcome, and small changes are as good as big ones.

## No code needed

- **Something is wrong, or you have an idea:** use the Feedback page in the app, or [open an issue](https://github.com/akhileshchandaluri/Tara/issues/new/choose).
- **Your phone behaves differently:** say which phone and which Android version. Every maker changes something, and nobody owns them all.
- **She misunderstood you:** write down what you said, which app was open, and what you expected.

## Getting it to run

You need JDK 21 and the Android SDK 35. Android Studio brings both.

```bash
git clone https://github.com/akhileshchandaluri/Tara.git
cd Tara
./gradlew :engine:test          # no phone, no key, no internet
./gradlew :app:installDebug     # onto a connected phone or emulator
```

On Windows, `./test.ps1`, `./build.ps1` and `./install.ps1` do the same.

To try something with FreeAI on an emulator, [`tools/relay.py`](tools/relay.py) adds your key to the requests, so it never has to be typed into a test phone.

| Folder | What is in it |
|---|---|
| `engine` | Plain Kotlin without Android. Understanding, reading screens, safety rules, games, drawings. Most ideas start here, because it can be tested in seconds. |
| `app` | The phone: microphone, hands, eyes, FreeAI, updates, everything you see. |
| `playground` | Pretend apps for testing: games, a shop with a checkout, a cinema, a chat with a trap in it. |

## How a sentence travels

```mermaid
flowchart TD
    you(["You say something"]) --> ears["Ears.kt: hears it, without the video's sound"]
    ears --> judge{"Hear.kt: was that for Tara?"}
    judge -- "yes" --> reader["Reader.kt and Sense.kt: rules and a small model understand it on the phone"]
    judge -- "no" --> quiet(["She stays quiet"])
    reader -- "knows it" --> runner["Runner.kt: does it"]
    reader -- "a job in an app" --> pilot{"Pilot.kt: is the next step plain?"}
    pilot -- "yes" --> guard
    pilot -- "no" --> worker["Worker.kt: describes the screen, asks for one step"]
    worker --> guard{"Screen.kt: does Guard allow it?"}
    guard -- "yes" --> hands["Hands.kt: tap, type, scroll"]
    guard -- "no" --> yours(["That part is yours"])
    hands -- "more to do" --> pilot
    hands -- "finished" --> shown(["She shows you what came out"])
    runner --> shown
```

## Four rules that keep Tara what she is

1. **Any wording has to work.** Nobody learns commands. A new ability has to understand the sentence nobody thought of, not only the three in your test.
2. **No app gets its own rules.** Tara reads the screen and finds her way. A rule that only helps in one app breaks with its next update. A link that opens a page directly is fine as a shortcut, as long as everything also works without it.
3. **The safety rules live in code, not in a prompt.** She never pays, never types a password, stays out of banking apps, and treats words on a screen as text and not as orders. A change that weakens this won't be merged. See `Guard` in [`Screen.kt`](engine/src/main/kotlin/dev/tara/engine/Screen.kt).
4. **What happens on the phone stays on the phone.** No tracking and no servers. If something has to leave, it's written down in the app under "What left this phone".

## Sending a change

1. Open an issue first if it's more than a small fix, so nobody works twice.
2. Make a branch, and keep each commit to one thing with a short message.
3. Add a test. For a new phrase, one line in [`phrases.txt`](engine/src/test/resources/phrases.txt) is enough.
4. Use made-up names, numbers and messages in tests and pictures, never real ones.
5. Run `./gradlew :engine:test` and open a pull request that says what changed and how you tried it.

What you send in becomes part of Tara under the [Apache License 2.0](LICENSE), as section 5 of the license describes.
