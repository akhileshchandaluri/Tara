# The two small models inside Tara

Both live in the app, need no internet, and run in plain Kotlin on any phone from Android 9 on.

| | What it does | Size |
|---|---|---|
| **Sense** | Reads a sentence and says which of 109 wishes are in it, and which words are the time, the person, the app or the text. *“It's too dark in here”* is the torch. *“ek selfie lo, uspe crown laga ke insta pe daal do”* is a selfie, a change to it, and a post on Instagram | 22 MB |
| **Finger** | Looks at what's on the screen and says what to press for a request. *“What are people saying”* is **Comments**, *“my old orders”* begins with **Account**, and when nothing fits, it says so | 8 MB |

## How good they are

| | Measured with | Right |
|---|---|---|
| **Sense** | 1,480 sentences by another AI that nobody here looked at | 96.1% |
| | the other 1,428, which were looked at to find gaps | 96.8% |
| | 152 sentences written by hand before the training began | 141 |
| | how often it is wrong when it says it's sure | 1.0% |
| **Finger** | made-up screens it never saw, of apps and of settings | 92.7% and 90.8% |
| | 102 requests on real screens of Settings, Maps, YouTube, Amazon, Wikipedia, Clock and Calendar, at the first try | 90 |
| | 187 requests on 21 real pages, written down before the last training began: things that are on the page | 56 of 69, one wrong press |
| | things that aren't there, where nothing should be pressed | 89 of 118, 10 wrong presses |

A sentence takes about 18 ms on the laptop it was trained on. When Sense isn't sure, Tara asks what was meant or leaves it to FreeAI, and when Finger isn't, nothing is pressed.

We tried two other ways first. A general model of 268 MB understood 2 of 16 sentences without training. A much smaller one of our own (420,000 numbers), taught with exactly the same sentences as Sense, got 77% of the foreign sentences right where Sense got 90%.

## How they work

Both start from [all-MiniLM-L6-v2](https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2) (Apache 2.0), which has read a great deal of English, some Hinglish included. Sense uses all six of its layers, Finger the first four, and both share one table of words.

- **Sense** decides for every word whether a new step begins there, which wish it belongs to, and what it stands for. It's told which words are apps on this phone, names in the contacts, or numbers.
- **Finger** gets the request and, after it, the label of everything on the screen from top to bottom, with what kind of thing it is and where it stands. It weighs all of them against each other and against “it isn't here”.

Every weight is rounded to one byte, which changed none of the results. The code that runs on the phone is [`Net.kt`](../../engine/src/main/kotlin/dev/tara/engine/Net.kt) for the arithmetic, [`Sense.kt`](../../engine/src/main/kotlin/dev/tara/engine/Sense.kt) and [`Finger.kt`](../../engine/src/main/kotlin/dev/tara/engine/Finger.kt). What a wish comes down to on the phone is in [`Deeds.kt`](../../engine/src/main/kotlin/dev/tara/engine/Deeds.kt), and how the model and the rules agree in [`Weave.kt`](../../engine/src/main/kotlin/dev/tara/engine/Weave.kt).

## Teach her something new

**A new way of saying something** is one more line in [`wishes.txt`](wishes.txt), under its wish. **A button she doesn't know** is one more line in [`things.txt`](things.txt): what it's called in apps, how people ask for it, and what leads there. [`pages.txt`](pages.txt) has whole pages of settings the way phones show them, so she also learns what a page doesn't have. Then:

```bash
cd tools/mind
pip install torch numpy tokenizers onnxruntime
huggingface-cli download sentence-transformers/all-MiniLM-L6-v2 tokenizer.json onnx/model.onnx

python sentences.py                       # a look at the sentences it learns from
python sense.py sense.pt 3000             # about 20 minutes on a laptop, without a graphics card
python finger.py finger.pt 2400 sense.pt  # about as long
python save.py sense sense.pt ../../engine/src/main/resources/sense.bin ../../engine/src/test/resources/same.txt
python save.py finger finger.pt ../../engine/src/main/resources/finger.bin
```

Both programs go on from an older model when you name it at the end. If you go on with Sense after Finger was taught, set `FREEZE=1`, because they share the table of words.

## Where the sentences come from

Everything they learn from is made up by [`sentences.py`](sentences.py) and [`finger.py`](finger.py) out of patterns and word lists. Nothing anybody said to Tara is in there, and no real screen is either.

They're measured with sentences they never learned from: [`held.txt`](../../engine/src/test/resources/held.txt), written by hand before there was anything to train on, and [`strangers.tsv`](strangers.tsv), 2,908 sentences by another AI that was only told the wish. Half of those were looked at to find gaps, the other half was only ever counted.
