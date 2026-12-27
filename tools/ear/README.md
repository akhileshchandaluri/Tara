# Tara's own ear

She understands speech inside the app, on every phone in the same way, without internet. No sound ever leaves the phone.

| Part | What it does | Size |
|---|---|---|
| `ear.onnx` | Turns sound into meaning, 1.3 seconds at a time, while someone is still talking. It is the encoder of the English community model of [Kroko ASR](https://huggingface.co/Banafo/Kroko-ASR), and the build fetches it once | 70 MB |
| `ear.bin` | The two small parts of the same model. They run in plain Kotlin, for every reading of a sentence that is being followed: [`Joint.kt`](../../engine/src/main/kotlin/dev/tara/engine/Joint.kt) | 1 MB |
| `usual.bin` | 100,000 ways people put things to a phone, learned from the same made-up sentences as [Sense](../mind) | 0.5 MB |
| `india.txt` | Some 600 names of places, dishes, films, singers and brands in India | 12 KB |

## Why not only Android's recogniser

It knows nothing of what is on the screen, it often misses names from India, and on many phones the pack for Indian English isn't even there until an app asks for it. Tara does ask for it, and then both ears listen together: what one of them isn't sure about is checked against what the other one heard.

## How she finds the words

1. [`Mel.kt`](../../engine/src/main/kotlin/dev/tara/engine/Mel.kt) draws a picture of the sound.
2. The model says for every moment which bit of a word may come next.
3. [`Spell.kt`](../../engine/src/main/kotlin/dev/tara/engine/Spell.kt) follows eight readings at once. Names on the screen, of apps and of people count for more, and they count by their firm sounds: *Karthik*, *Kartik* and *Carthick* are the same name, and it is written the way it is written on the phone.
4. [`Turn.kt`](../../engine/src/main/kotlin/dev/tara/engine/Turn.kt) decides from the words whether somebody is done. *"Turn on the torch"* is over at once, *"remind me to"* gets time.
5. [`Slips.kt`](../../engine/src/main/kotlin/dev/tara/engine/Slips.kt) learns from *"no, I said Bhavana"*.
6. [`Mend.kt`](../../engine/src/main/kotlin/dev/tara/engine/Mend.kt) notices when a wish is said again. The sound of the last sentence stays in memory for half a minute, so she can find out where the new word belongs.

## Measured

`says.txt` holds 116 commands. `say.py` speaks each of them twice with a strong Indian accent, `enc.py` runs the model over them, and `Listen` in the engine's tests finds the words.

| | Words wrong, quiet room | Words wrong, noisy room |
|---|---|---|
| The model alone | 15.8% | 26.3% |
| with everything above | 9.9% | 17.2% |

On a second set of 127 sentences with a milder accent it is 7.4% and 10.4%. The settings were chosen with the help of both sets, so these numbers flatter her a little.

These voices are made by a computer, and their accent is laid on thick. They show what helps, not how well she hears you.

## When she got it wrong

Whoever says a word a second time wasn't understood. She takes the last sentence and tries the word in every place. The better it sounds, the more usual the sentence becomes and the more sense it makes, the likelier it is that this is what was meant. How much each of these counts was learned from sentences her ear had really heard ([`mend.py`](mend.py)), each with one word of it spoken again in the same voice. If she isn't at least half certain, she asks.

| One word of the sentence said again | Cases | Put right | Something wrong | Taken for something new |
|---|---|---|---|---|
| She had heard it well, but what she did was a guess | 270 | 219 | 4 | 47 |
| She had misheard that very word | 231 | 34 | 82 | 115 |
| A word that has nothing to do with it | 663 | | 36 | 627 |

The voices have a very strong accent, and a single word is the hardest thing to hear: in two out of three cases she misheard it the second time as well. "No, I said chess" or half of the sentence says more than the word alone. We also tried to let her hear the word in its place in the sentence, and to look for a known word that fits both hearings. Neither helped enough to be worth the time it takes.

If she had heard every word and still did the wrong thing, [`Meanings.kt`](../../engine/src/main/kotlin/dev/tara/engine/Meanings.kt) looks for what else the sentence could mean, and never tries the same thing twice.

## Making the files again

```
python export.py FOLDER_OF_THE_UNPACKED_MODEL
python usual.py 240000
```

The speech model is by [Banafo](https://kroko.ai) and stands under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/), and so does `ear.bin`, which was made from it.
