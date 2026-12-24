#!/usr/bin/env python3
"""Aggregate local model benchmark measurements without loading a model."""
import argparse
from collections import Counter
import json
import math
from pathlib import Path
import re
from statistics import median

PHASES = ("cold", "warm")
IDS = {phase: tuple(f"{phase}-{i:02d}" for i in range(1, 11)) for phase in PHASES}
STATUSES = {"ok", "timeout", "oom", "anr", "cancelled", "error"}
METRICS = ("ttft_ms", "first_visible_ms", "completed_ms", "decode_tokens_per_s",
           "peak_pss_mib", "temperature_delta_c", "battery_drop_pct")
STRINGS = ("device_model", "android_build", "protocol_id")
FINGERPRINTS = ("model_sha256", "prompt_set_sha256", "generation_config_sha256")
CONFIG = (*STRINGS, *FINGERPRINTS, "resolved_backend", "network_mode",
          "context_tokens", "max_output_tokens")


def numeric(value, field, low=0, high=600_000):
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ValueError(f"{field} must be numeric.")
    if not low <= value <= high or not math.isfinite(value):
        raise ValueError(f"{field} is outside its allowed range.")
    return value


def conditions(obj):
    if not isinstance(obj, dict) or any(k not in obj for k in CONFIG):
        raise ValueError("Missing comparison conditions.")
    for name in STRINGS:
        if not isinstance(obj[name], str) or not obj[name].strip() or len(obj[name]) > 200:
            raise ValueError(f"Invalid {name}.")
    for name in FINGERPRINTS:
        if not isinstance(obj[name], str) or not re.fullmatch(r"[0-9a-f]{64}", obj[name]):
            raise ValueError(f"Invalid {name}.")
    if obj["resolved_backend"] not in ("CPU", "GPU", "NPU", "unknown"):
        raise ValueError("Record actual resolved backend, not AUTO.")
    if obj["network_mode"] != "offline":
        raise ValueError("This benchmark requires offline mode.")
    for name in ("context_tokens", "max_output_tokens"):
        if type(obj[name]) is not int or not 1 <= obj[name] <= 1_000_000:
            raise ValueError(f"Invalid {name}.")
    return {k: obj[k] for k in CONFIG}


def validate(data):
    if not isinstance(data, dict) or data.get("schema_version") != 1:
        raise ValueError("Expected local benchmark schema version 1.")
    cfg = conditions(data.get("conditions"))
    if not isinstance(data.get("build"), str) or not data["build"].strip() or len(data["build"]) > 200:
        raise ValueError("Record the exact app/runtime build.")
    if not isinstance(data.get("trials"), list):
        raise ValueError("Trials must be an array.")
    trials = {}
    for row in data["trials"]:
        if not isinstance(row, dict):
            raise ValueError("Invalid trial record.")
        key, status = row.get("id"), row.get("status")
        if (not isinstance(key,str) or key not in IDS["cold"] + IDS["warm"] or key in trials or
                not isinstance(status,str) or status not in STATUSES):
            raise ValueError("Unknown/duplicate trial or invalid status.")
        metrics = {}
        if status == "ok":
            finish = numeric(row.get("completed_ms"), "completed_ms", 0.001)
            metrics["completed_ms"] = finish
            for name in ("ttft_ms", "first_visible_ms", "last_token_ms"):
                if row.get(name) is not None:
                    metrics[name] = numeric(row[name], name, 0, finish)
            first, visible, last = (metrics.get(k) for k in ("ttft_ms","first_visible_ms","last_token_ms"))
            if last is not None and (first is None or last < first):
                raise ValueError("Last token cannot precede or lack first token.")
            if visible is not None and first is not None and visible < first:
                raise ValueError("Actual visible content cannot precede the first generated token.")
            tokens = row.get("generated_tokens")
            if tokens is not None:
                if type(tokens) is not int or not 1 <= tokens <= cfg["max_output_tokens"]:
                    raise ValueError("Invalid measured generated_tokens.")
                if tokens > 1 and first is not None and last is not None:
                    if last <= first:
                        raise ValueError("Multiple generated tokens require a positive decode interval.")
                    metrics["decode_tokens_per_s"] = (tokens - 1) * 1000 / (last - first)
            if row.get("peak_pss_mib") is not None:
                metrics["peak_pss_mib"] = numeric(row["peak_pss_mib"], "peak_pss_mib", 0, 100_000)
            for start_name,end_name,result_name,lo,hi in (
                ("temperature_start_c","temperature_end_c","temperature_delta_c",-30,120),
                ("battery_start_pct","battery_end_pct","battery_drop_pct",0,100),
            ):
                start, end = row.get(start_name), row.get(end_name)
                if start is not None or end is not None:
                    if start is None or end is None:
                        raise ValueError("Temperature and battery values require paired measurements.")
                    a=numeric(start,start_name,lo,hi); b=numeric(end,end_name,lo,hi)
                    metrics[result_name] = (a - b) if result_name == "battery_drop_pct" else (b - a)
        elif any(row.get(k) is not None for k in (*METRICS, "last_token_ms", "generated_tokens")):
            raise ValueError("Non-success trials do not produce completed-response timing metrics.")
        trials[key] = (status,metrics)
    return {"build":data["build"],"conditions":cfg,"trials":trials}


def metric_summary(values):
    if not values:
        return {"samples":0, "p50":None, "p95":None}
    ordered = sorted(values)
    return {"samples":len(values), "p50":round(median(values), 3),
            "p95":round(ordered[math.ceil(.95*len(ordered))-1],3)}


def report(data):
    run = validate(data)
    out = {"build":run["build"], "conditions":run["conditions"], "phases":{}}
    for phase, ids in IDS.items():
        statuses = Counter()
        values = {name:[] for name in METRICS}
        for key in ids:
            status, observed = run["trials"].get(key, ("missing", {}))
            statuses[status] += 1
            if status == "ok":
                for name in METRICS:
                    if name in observed:
                        values[name].append(observed[name])
        out["phases"][phase] = {
            "expected":len(ids), "attempted":len(ids)-statuses["missing"],
            "successful":statuses["ok"], "success_coverage":statuses["ok"]/len(ids),
            "status_counts":dict(sorted((k,v) for k,v in statuses.items() if v)),
            "metrics":{k:metric_summary(v) for k,v in values.items()}
        }
    return out


def compare(left, right):
    first, second = report(left), report(right)
    mismatch = [k for k in CONFIG if first["conditions"][k] != second["conditions"][k]]
    if first["conditions"]["resolved_backend"] == "unknown":
        mismatch.append("resolved_backend_unverified")
    if any(run["phases"][phase]["success_coverage"] != 1 for run in (first,second) for phase in PHASES):
        mismatch.append("incomplete_or_failed_trials")
    result = {"left":first,"right":second,"comparable_conditions":not mismatch,
              "blockers":mismatch,"p50_delta_right_minus_left":{},
              "p95_delta_right_minus_left":{},
              "note":"No overall score or superiority claim. Metrics are compared only when fully observed."}
    if mismatch:
        return result
    for phase in PHASES:
        for name in METRICS:
            a,b = (run["phases"][phase]["metrics"][name] for run in (first,second))
            if a["samples"] == b["samples"] == len(IDS[phase]):
                result["p50_delta_right_minus_left"].setdefault(phase,{})[name] = round(b["p50"]-a["p50"],3)
                result["p95_delta_right_minus_left"].setdefault(phase,{})[name] = round(b["p95"]-a["p95"],3)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("results",type=Path)
    parser.add_argument("--compare",type=Path)
    args = parser.parse_args()
    try:
        left = json.loads(args.results.read_text(encoding="utf8"))
        result = report(left) if args.compare is None else compare(left,json.loads(args.compare.read_text(encoding="utf8")))
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print(json.dumps(result,indent=2))


if __name__ == "__main__":
    main()
