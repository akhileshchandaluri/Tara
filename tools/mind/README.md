# The small model inside Tara

It finds the steps in a sentence: *“ek selfie lo, uspe crown laga ke insta pe daal do”* is a selfie, a change to it and a post on Instagram. It also tells what words said in the middle of a job mean: a change, a pause, or “go on”.

| | |
|---|---|
| Size | 295,000 numbers and the meanings of 14,000 words, 1.1 MB in all |
| Speed | 2 to 5 milliseconds for a sentence on a laptop's processor, without internet. Not measured on a phone yet |
| How good | See **How good it is** below |

We first tried a general model of 268 MB for this job. Without training it got 2 of 16 sentences right. This one does a single thing, and does it better.

## How it works

Every word becomes 48 numbers for its meaning, 32 for its spelling, and four notes: is it an app on this phone, a name in the contacts, a number, does it follow a pause. Two layers read the sentence in both directions. For each word they say whether a new step begins there, which kind it is, and whether the word is an app, a person, or words to be written.

The code that runs on the phone is [`Sense.kt`](../../engine/src/main/kotlin/dev/tara/engine/Sense.kt). What is made of its reading is in [`Weave.kt`](../../engine/src/main/kotlin/dev/tara/engine/Weave.kt).

## How good it is

[`held.txt`](../../engine/src/test/resources/held.txt) has 152 sentences that were written before there was any text to train on. Half of them were looked at while the training text was improved. The other half was only ever counted, never read again. Right now 137 of the 152 are taken apart correctly. A test in the engine keeps the count from getting worse.

## Train it yourself

You need Python 3.10 with `torch`, `numpy`, `onnxruntime` and `tokenizers`. No graphics card is needed, and it takes about ten minutes.

```bash
cd tools/mind
python gen.py            # a look at the sentences it learns from
python vec.py            # what words mean, from all-MiniLM-L6-v2
python train.py 2600
python export.py         # writes engine/src/main/resources/sense.bin
```

All sentences are made up by [`gen.py`](gen.py) from patterns and word lists. Nothing anybody said to Tara is in there. A new way of saying something is one more line in it.
