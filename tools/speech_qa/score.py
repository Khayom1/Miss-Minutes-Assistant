#!/usr/bin/env python3
"""Score local synthetic speech-transcript trials; never accesses audio or a network."""
import argparse
from collections import Counter
import json
import math
from pathlib import Path
import unicodedata

LOCALES = ("tg-TJ", "ru-RU", "en-US")
STATUSES = frozenset(("ok", "unsupported", "denied", "no_match", "unavailable",
                      "cancelled", "error"))
MAX_TEXT = 500


def normalize(value):
    # Keep Tajik/Russian letter distinctions, accents, and numbers. Ignore
    # presentation punctuation, capitalization and runs of whitespace.
    folded = unicodedata.normalize("NFC", value).casefold()
    return " ".join("".join(
        " " if unicodedata.category(char).startswith("P") else char
        for char in folded
    ).split())


def distance(reference, hypothesis):
    """Levenshtein insertions, substitutions and deletions."""
    prior = list(range(len(hypothesis) + 1))
    for i, left in enumerate(reference, 1):
        row = [i]
        for j, right in enumerate(hypothesis, 1):
            row.append(min(row[-1] + 1, prior[j] + 1,
                           prior[j - 1] + (left != right)))
        prior = row
    return prior[-1]


def read_corpus(rows):
    if not isinstance(rows, list) or not rows:
        raise ValueError("Corpus must be a nonempty array.")
    indexed = {}
    for row in rows:
        if not isinstance(row, dict):
            raise ValueError("Invalid corpus row.")
        key, locale, group, reference = (row.get(k) for k in
                                         ("id", "locale", "group", "reference"))
        if (not isinstance(key, str) or not key or key in indexed or
                locale not in LOCALES or not key.startswith(locale + "-") or
                not isinstance(group, str) or not group or
                not isinstance(reference, str) or len(reference) > MAX_TEXT or
                not normalize(reference)):
            raise ValueError("Invalid or duplicate corpus reference.")
        indexed[key] = row
    return indexed


def read_results(rows, corpus):
    if not isinstance(rows, list):
        raise ValueError("Results must be an array.")
    indexed = {}
    for row in rows:
        if not isinstance(row, dict):
            raise ValueError("Invalid result row.")
        key, status = row.get("id"), row.get("status")
        if (not isinstance(key, str) or key not in corpus or key in indexed or
                not isinstance(status, str) or status not in STATUSES):
            raise ValueError("Unknown/duplicate trial ID or invalid status.")
        transcript = row.get("transcript")
        if status == "ok":
            if (not isinstance(transcript, str) or len(transcript) > MAX_TEXT or
                    not normalize(transcript)):
                raise ValueError("Successful trial requires a nonempty final transcript.")
        elif transcript is not None:
            raise ValueError("Non-successful trials cannot contain a final transcript.")
        latency = row.get("start_to_final_ms")
        if latency is not None:
            if (status != "ok" or isinstance(latency, bool) or
                    not isinstance(latency, (int, float)) or latency < 0 or latency > 600_000 or
                    not math.isfinite(latency)):
                raise ValueError("Latency must be finite, between 0 and 600000 ms, and from a success.")
        indexed[key] = row
    return indexed


def ratio(numerator, denominator):
    return round(numerator / denominator, 4) if denominator else None


def percentile(values, p):
    if not values:
        return None
    ordered = sorted(values)
    return ordered[math.ceil(p * len(ordered)) - 1]


def summarize(keys, corpus, results):
    statuses = Counter()
    words = characters = word_errors = char_errors = raw_exact = normalized_exact = 0
    timings = []
    for key in keys:
        trial = results.get(key)
        status = trial["status"] if trial else "missing"
        statuses[status] += 1
        if status != "ok":
            continue
        reference = corpus[key]["reference"]
        transcript = trial["transcript"]
        ref, hyp = normalize(reference), normalize(transcript)
        raw_exact += reference == transcript
        normalized_exact += ref == hyp
        words += len(ref.split())
        characters += len(ref)
        word_errors += distance(ref.split(), hyp.split())
        char_errors += distance(ref, hyp)
        if trial.get("start_to_final_ms") is not None:
            timings.append(trial["start_to_final_ms"])
    expected = len(keys)
    return {
        "expected": expected,
        "attempted": expected - statuses["missing"],
        "successful": statuses["ok"],
        "coverage_all_expected": ratio(statuses["ok"], expected),
        "status_counts": {k: v for k, v in sorted(statuses.items()) if v},
        "raw_exact_all_expected": ratio(raw_exact, expected),
        "normalized_exact_all_expected": ratio(normalized_exact, expected),
        "successful_reference_words": words,
        "successful_word_errors": word_errors,
        "wer_successful_only": ratio(word_errors, words),
        "successful_reference_codepoints": characters,
        "successful_codepoint_errors": char_errors,
        "cer_successful_only": ratio(char_errors, characters),
        "start_to_final_latency_samples": len(timings),
        "start_to_final_p50_ms": percentile(timings, .5),
        "start_to_final_p95_ms": percentile(timings, .95),
    }


def score(corpus_rows, result_rows):
    corpus = read_corpus(corpus_rows)
    results = read_results(result_rows, corpus)
    by_locale = {}
    for locale in LOCALES:
        keys = [k for k, row in corpus.items() if row["locale"] == locale]
        if not keys:
            continue
        groups = sorted({corpus[k]["group"] for k in keys})
        by_locale[locale] = summarize(keys, corpus, results)
        by_locale[locale]["groups"] = {
            group: summarize([k for k in keys if corpus[k]["group"] == group],
                             corpus, results) for group in groups
        }
    return {
        "scoring_version": 1,
        "metric_scope": "Transcript comparison only; WER/CER on successful finals, "
                        "coverage and exact match across all expected trials. "
                        "Missing or unsupported trials are not correct results.",
        "by_locale": by_locale,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results", type=Path, help="Local JSON array of recorded trial results")
    parser.add_argument("--corpus", type=Path, default=Path(__file__).with_name("corpus.json"))
    args = parser.parse_args()
    try:
        report = score(json.loads(args.corpus.read_text(encoding="utf-8")),
                       json.loads(args.results.read_text(encoding="utf-8")))
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print(json.dumps(report, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
