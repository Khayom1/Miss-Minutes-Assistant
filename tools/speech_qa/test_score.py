import json
from pathlib import Path
import unittest

from score import LOCALES, normalize, score, distance, read_corpus


def corpus(reference="Рӯзи хуб", second="Ғизои солим"):
    return [
        {"id":"tg-TJ-01","locale":"tg-TJ","group":"g","reference":reference},
        {"id":"tg-TJ-02","locale":"tg-TJ","group":"g","reference":second},
    ]


class SpeechScoreTests(unittest.TestCase):
    def test_fixed_synthetic_corpus_balanced_and_unique(self):
        rows = json.loads(Path(__file__).with_name("corpus.json").read_text(encoding="utf-8"))
        indexed = read_corpus(rows)
        self.assertEqual(len(indexed), 90)
        for locale in LOCALES:
            items = [r for r in rows if r["locale"] == locale]
            self.assertEqual(len(items), 30)
            self.assertEqual(len(set(normalize(r["reference"]) for r in items)), 30)
            self.assertEqual(len({r["group"] for r in items}), 6)

    def test_normalization_keeps_tajik_letters_and_numbers(self):
        self.assertEqual(normalize("  РӮЗИ, ХУБ! "), "рӯзи хуб")
        self.assertNotEqual(normalize("Рӯзи хуб"), normalize("Рузи хуб"))
        self.assertNotEqual(normalize("ӣ"), normalize("и"))
        self.assertEqual(normalize("и\u0304"), "ӣ")
        self.assertNotEqual(normalize("15"), normalize("панҷдаҳ"))

    def test_missing_and_failed_are_not_zero_error(self):
        empty = score(corpus(), [])["by_locale"]["tg-TJ"]
        self.assertEqual(empty["coverage_all_expected"], 0)
        self.assertEqual(empty["normalized_exact_all_expected"], 0)
        self.assertEqual(empty["status_counts"], {"missing":2})
        self.assertIsNone(empty["wer_successful_only"])
        failure = score(corpus(), [{"id":"tg-TJ-01","status":"unsupported"},
                                   {"id":"tg-TJ-02","status":"no_match"}])["by_locale"]["tg-TJ"]
        self.assertEqual(failure["attempted"], 2)
        self.assertIsNone(failure["cer_successful_only"])
        self.assertEqual(failure["status_counts"], {"no_match":1,"unsupported":1})

    def test_conditional_error_and_all_expected_exact_denominators(self):
        r = score(corpus(), [{"id":"tg-TJ-01","status":"ok","transcript":"рӯзи хуб!",
                              "start_to_final_ms":1200}])["by_locale"]["tg-TJ"]
        self.assertEqual(r["coverage_all_expected"], .5)
        self.assertEqual(r["raw_exact_all_expected"], 0)
        self.assertEqual(r["normalized_exact_all_expected"], .5)
        self.assertEqual(r["wer_successful_only"], 0)
        self.assertEqual(r["start_to_final_latency_samples"], 1)
        self.assertEqual(r["start_to_final_p95_ms"], 1200)

    def test_substitutions_deletions_and_insertions(self):
        self.assertEqual(distance(["a","b"], ["a","c","d"]), 2)
        r = score(corpus("а б","в г"), [
            {"id":"tg-TJ-01","status":"ok","transcript":"а д е"},
            {"id":"tg-TJ-02","status":"ok","transcript":"в"}])["by_locale"]["tg-TJ"]
        self.assertEqual(r["successful_reference_words"], 4)
        self.assertEqual(r["successful_word_errors"], 3)
        self.assertEqual(r["wer_successful_only"], .75)

    def test_invalid_rows_cannot_inflate_results(self):
        for rows in (
            [{"id":"tg-TJ-03","status":"ok","transcript":"extra"}],
            [{"id":"tg-TJ-01","status":"ok","transcript":""}],
            [{"id":"tg-TJ-01","status":"no_match","transcript":"ignored"}],
            [{"id":"tg-TJ-01","status":"ok","transcript":"X","start_to_final_ms":-1}],
            [{"id":"tg-TJ-01","status":"pending"}],
            [{"id":"tg-TJ-01","status":"denied"}]*2,
        ):
            with self.subTest(rows=rows), self.assertRaises(ValueError):
                score(corpus(),rows)

    def test_report_never_contains_transcripts(self):
        report = score(corpus(), [{"id":"tg-TJ-01","status":"ok","transcript":"PRIVATE FIXTURE"}])
        self.assertNotIn("PRIVATE FIXTURE", json.dumps(report))


if __name__ == "__main__":
    unittest.main()
