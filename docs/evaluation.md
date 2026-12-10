# Translation evaluation

Translation quality is the main product requirement of this project, so it is measured instead of assumed. There are
two complementary layers:

1. **Deterministic checks** that run in CI without an API key (`EvaluationDatasetTest`, `TranslationPromptTest`, the
   provider tests and `scripts/evaluate_translation.py`).
2. **Human qualitative review** for meaning, naturalness, tone and cultural fit, which no string metric can establish.

The offline phrasebook must never be reported as equal to the LLM: it is a deterministic demo/resilience path, and every
offline response carries a `notice` and, when it replaces a failed LLM, `fallback: true`. It reproduces 96 of the 131
dataset items exactly and returns the English unchanged, with a notice, for the other 35 rather than guessing.

## Dataset

`backend/src/test/resources/evaluation/darija-evaluation-set.json` contains **131 items** in 14 categories:

| Category | What it tests | Items |
|---|---|---|
| `common_word` | single high-frequency words | 8 |
| `simple_sentence` | basic sentence structure and agreement | 12 |
| `expression` | fixed conversational formulas | 10 |
| `idiom` | meaning over literal words | 20 |
| `phrasal_verb` | verb + particle meaning | 12 |
| `informal` | contractions, casual register | 12 |
| `slang` | youth/social-media vocabulary | 10 |
| `figurative` | metaphor and imagery | 8 |
| `question` | question words and question intonation | 8 |
| `emotional` | warmth, apology, fear, pride | 8 |
| `sarcasm` | saying the opposite of the literal meaning | 6 |
| `ambiguous` | one context-dependent reading (no alternatives allowed) | 6 |
| `conversation` | multi-turn speaker labels | 6 |
| `paragraph` | coherence, pronouns and connectors across sentences | 5 |

`backend/src/test/resources/evaluation/darija-mission-set.json` is the mission-sized companion set: **40 items**
covering the ten everyday situations of the brief and the six reference sentences, guarded by `MissionDatasetTest`.

| Category | What it tests | Items |
|---|---|---|
| `conversation` | greetings, small talk, farewells | 6 |
| `question` | question words, price, time, reason | 5 |
| `request` | polite requests with عافاك | 4 |
| `travel` | station, airport, ticket, taxi | 4 |
| `shopping` | price, size, menu, bill | 4 |
| `professional` | meeting, e-mail, invoice, thanks | 4 |
| `complex` | concession, condition, relative clause | 3 |
| `idiom` | idioms that must be adapted, not literalised | 4 |
| `negative` | negation with ما...ش and عمر... ما | 3 |
| `grammar` | future, past progressive, perfect | 3 |

Items may carry an optional `vocab` field: a list of groups of accepted surface forms (synonyms or word orders). A
group counts as satisfied when any of its words appears in the translation, so "شحال هادشي؟" is not punished for
not being "بشحال هادشي؟". The scorer deliberately accepts synonyms, word-order variants and dialect spellings; it
rejects untranslated, echoed or Latin-only output.

Entry schema:

```json
{
  "id": "idiom-003",
  "category": "idiom",
  "english": "That exam was a piece of cake.",
  "darija": ["داك الامتحان كان ساهل ماهل."],
  "meaning": "The exam was very easy.",
  "keyConcepts": ["ساهل"],
  "offline": true
}
```

* `darija[0]` is the canonical reference. Additional entries are other acceptable Moroccan variants. Darija has no
  single standard orthography, so the comparison normalises Arabic letters (alef/ya/ta-marbuta variants), diacritics,
  tatweel and punctuation before matching.
* `meaning` is mandatory for `idiom`, `figurative`, `sarcasm`, `ambiguous` and `phrasal_verb`. It explains the intended
  meaning so a reviewer can judge the translation even when they would phrase it differently.
* `keyConcepts` are Arabic content words that any correct translation is expected to contain. They provide a robust
  "did it understand the point?" signal without demanding one exact wording.
* `offline: true` marks items the deterministic phrasebook reproduces (96 of 131). `EvaluationDatasetTest` asserts
  that coverage, so the phrasebook cannot silently drift away from the published dataset. The remaining items exist
  specifically to show where a phrasebook stops and an LLM is required.

## Deterministic metrics

`scripts/evaluate_translation.py` sends each English item to the running service over the same authenticated REST API
that clients use, then computes:

| Metric | Definition | What it catches |
|---|---|---|
| **Normalized exact match** | translation equals one of the accepted references after Arabic normalization | wrong meaning, MSA instead of Darija, word-by-word output |
| **Key-concept recall** | fraction of `keyConcepts` present in the translation | meaning loss in idioms and figurative language |
| **Arabic-script ratio** | Arabic letters / all letters | transliteration, Arabizi, untranslated English |
| **Source echo** | normalized translation equals or contains the English source | echoed prompts / passthrough bugs; for the offline phrasebook it also marks an honest "no reliable translation" |
| **Fallback rate** | share of `fallback: true` responses | quota exhaustion or provider outages being hidden |
| **Latency** | server-reported `latencyMs` | regressions in prompt size or retry storms |

Exact match is intentionally strict: a good translation that uses a synonym is reported as a mismatch and must be
reviewed by a human, not treated as a failure of the translator. That is why the gate combines exact match, concept
recall, Arabic ratio and echo rate instead of relying on one number.

Run it against a warm local server:

```bash
# offline demo mode: validates plumbing + phrasebook coverage, not LLM quality
export GEMINI_API_KEY=""
cd backend && mvn -q package && java -jar target/darija-translator-service-1.0.0-all.jar &

python scripts/evaluate_translation.py --json evaluation-offline.json --md evaluation-offline.md
```

With a real key:

```bash
export GEMINI_API_KEY="..."          # never put the key in the extension or any client
cd backend && mvn -q package && java -jar target/darija-translator-service-1.0.0-all.jar &

python scripts/evaluate_translation.py --user darija --password darija123 \
  --min-exact 0.60 --min-concepts 0.80 \
  --json evaluation-gemini.json --md evaluation-gemini.md
```

Focus on the hard categories first; they expose word-by-word behaviour fastest:

```bash
python scripts/evaluate_translation.py --category idiom --category sarcasm --category ambiguous --category paragraph
```

The script separates three outcomes per item: **exact match**, **reference mismatch** (review it, the wording may be a
valid variant) and **returned unchanged** (the provider refused or had no phrase). The Arabic-script and echo gates are
applied only when an LLM provider answered; an all-offline run prints an explicit warning that it does not measure LLM
quality.

Exit codes: `0` thresholds met, `2` thresholds missed, `1` configuration/connection error. The script uses only the
Python standard library, so it runs in CI without extra dependencies.

### Suggested gates

| Provider | Exact | Concepts | Arabic | Echo |
|---|---|---|---|---|
| Offline phrasebook (demo only) | >= 0.55 (marked subset) | >= 0.80 | >= 0.90 | <= 0.02 |
| Gemini 2.5 Flash | >= 0.60 | >= 0.80 | >= 0.95 | <= 0.01 |
| Any hosted OpenAI-compatible model | >= 0.55 | >= 0.75 | >= 0.95 | <= 0.02 |

These are regression gates, not proof of quality. A model can score well and still sound foreign; that is what the
human rubric below is for.

## Human qualitative rubric

Sample at least 30 items, stratified so that idioms, slang, sarcasm, ambiguity, conversation and paragraphs are all
represented. Rate blind to the provider, independently, and then reconcile differences.

| Dimension | 1 (fail) | 3 (acceptable) | 5 (excellent) |
|---|---|---|---|
| **Semantic accuracy** | meaning changed or a fact invented | main idea preserved, a detail softened | exactly the intended meaning, including implication |
| **Naturalness** | word-by-word / MSA phrasing no one says | understandable but slightly bookish | sounds like a native Moroccan speaker of the same age and register |
| **Context and tone** | sarcasm lost, politeness or anger flattened | tone roughly right | tone, emotion and social relationship preserved |
| **Grammar and orthography** | broken agreement, mixed scripts | minor errors that do not block reading | consistent Darija grammar and Arabic script |
| **Cultural fit** | literal foreign idiom | understandable equivalent | idiomatic Moroccan expression a local would actually use |

Report per dimension: mean score, number of items scoring <= 2, and the three worst examples with the reference and a
short comment. A release is blocked if semantic accuracy has any item <= 2 in the idiom, sarcasm or ambiguity
categories.

### Review procedure

1. Start from `evaluation-<provider>.json` produced by the script.
2. Blind the provider name (replace it with `system A`/`system B`) when comparing models.
3. Read the English, the reference and the `meaning` first, then the candidate translation.
4. Score all five dimensions before looking at another item.
5. Keep disagreements instead of averaging them away; they often reveal a legitimate alternative Darija variant that
   should be added to `darija[]`.

## Results template

| Date | Provider / model | Prompt | Items | Exact | Concepts | Arabic | Human semantic (mean) | Human naturalness (mean) | Notes |
|---|---|---|---|---|---|---|---|---|---|
| 2026-__-__ | gemini-2.5-flash | darija-prompt-v3 | 131 |  |  |  |  |  |  |
| 2026-__-__ | offline-demo / phrasebook-v2 | n/a | 96 |  |  |  |  |  | demo only, not comparable |

## Threats to validity

* The references are idiomatic Moroccan Darija from one team; other regions and generations phrase things differently.
  Add accepted variants instead of declaring a synonym wrong.
* Exact match favours the reference wording. Use concept recall and human review to interpret it.
* Arabic normalization can merge distinct words (for example ta-marbuta and ha). This is acceptable for a coarse
  regression signal but not for linguistic analysis.
* An LLM judge is convenient but biased toward its own style; use it only as a pre-filter, never as the only rater.
* Free-tier quotas change. Record the provider, model and date with every result, and never compare runs across
  different prompts or prompt versions (`promptVersion` is returned by `/api/translator/info` and `/health`).
