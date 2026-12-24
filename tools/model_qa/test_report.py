import copy
import unittest
from report import report, compare, IDS


def fixture():
    return {"schema_version":1,"build":"synthetic-only","conditions":{
        "device_model":"fixture","android_build":"fixture","protocol_id":"fixture-v1",
        "model_sha256":"a"*64,"prompt_set_sha256":"b"*64,"generation_config_sha256":"c"*64,
        "resolved_backend":"CPU","network_mode":"offline","context_tokens":512,
        "max_output_tokens":128
    },"trials":[]}


def sample(key):
    return {"id":key,"status":"ok","completed_ms":1000,"ttft_ms":100,
            "first_visible_ms":500,"last_token_ms":900,"generated_tokens":9,"peak_pss_mib":250}


def complete():
    r=fixture()
    r["trials"]=[sample(k) for phase in IDS.values() for k in phase]
    return r


class ModelReportTests(unittest.TestCase):
    def test_no_trials_is_not_fast(self):
        warm=report(fixture())["phases"]["warm"]
        self.assertEqual(warm["status_counts"],{"missing":10})
        self.assertEqual(warm["success_coverage"],0)
        self.assertIsNone(warm["metrics"]["ttft_ms"]["p95"])

    def test_distinct_ttft_visible_and_decode_rate(self):
        r=fixture();r["trials"]=[sample("warm-01")]
        warm=report(r)["phases"]["warm"]
        self.assertEqual(warm["metrics"]["ttft_ms"]["p50"],100)
        self.assertEqual(warm["metrics"]["first_visible_ms"]["p50"],500)
        self.assertEqual(warm["metrics"]["decode_tokens_per_s"]["p50"],10)
        self.assertEqual(warm["success_coverage"],.1)

    def test_failures_not_zero_latency_and_missing_telemetry_explicit(self):
        r=fixture();r["trials"]=[{"id":"cold-01","status":"oom"},
                                  {"id":"cold-02","status":"anr"},
                                  {"id":"cold-03","status":"ok","completed_ms":1000}]
        cold=report(r)["phases"]["cold"]
        self.assertEqual(cold["status_counts"],{"anr":1,"missing":7,"ok":1,"oom":1})
        self.assertIsNone(cold["metrics"]["ttft_ms"]["p50"])
        self.assertEqual(cold["metrics"]["completed_ms"]["samples"],1)

    def test_only_equal_complete_conditions_compared(self):
        before=complete(); after=copy.deepcopy(before)
        after["build"]="other-fixture"
        after["trials"][0]["first_visible_ms"]=400
        r=compare(before,after)
        self.assertTrue(r["comparable_conditions"])
        self.assertIn("first_visible_ms",r["p95_delta_right_minus_left"]["cold"])
        self.assertNotIn("temperature_delta_c",r["p50_delta_right_minus_left"]["cold"])
        after["conditions"]["model_sha256"]="d"*64
        r=compare(before,after)
        self.assertFalse(r["comparable_conditions"])
        self.assertIn("model_sha256",r["blockers"])
        self.assertEqual(r["p50_delta_right_minus_left"],{})

    def test_unknown_actual_backend_or_incomplete_trial_blocks_comparison(self):
        a=complete();b=complete()
        a["conditions"]["resolved_backend"]=b["conditions"]["resolved_backend"]="unknown"
        self.assertIn("resolved_backend_unverified",compare(a,b)["blockers"])
        b["trials"].pop()
        self.assertIn("incomplete_or_failed_trials",compare(a,b)["blockers"])

    def test_invalid_time_token_and_duplicate_rejected(self):
        for update in [{"first_visible_ms":1},{"last_token_ms":50},{"generated_tokens":129},
                       {"last_token_ms":100}]:
            r=fixture();r["trials"]=[dict(sample("cold-01"),**update)]
            with self.subTest(update=update), self.assertRaises(ValueError):
                report(r)
        r=fixture();r["trials"]=[sample("warm-01")]*2
        with self.assertRaises(ValueError): report(r)

    def test_thermal_and_battery_pair_measurements(self):
        r=fixture(); r["trials"]=[dict(sample("warm-01"),temperature_start_c=31,
            temperature_end_c=35,battery_start_pct=80,battery_end_pct=78)]
        values=report(r)["phases"]["warm"]["metrics"]
        self.assertEqual(values["temperature_delta_c"]["p50"],4)
        self.assertEqual(values["battery_drop_pct"]["p50"],2)


if __name__ == "__main__":
    unittest.main()
