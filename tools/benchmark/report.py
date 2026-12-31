"""Summarize complete Carrier benchmark runs. No player data or external packages."""
import argparse
import csv
import math
import re
import statistics
import sys
from pathlib import Path

def read_run(folder, warmup=10):
    text = (folder / "stdout.log").read_text(encoding="utf-8", errors="replace")
    if "FRBENCH complete" not in text:
        raise ValueError(f"{folder.name} has not completed")
    pauses = [(int(a), int(b)) for a, b in re.findall(r"^FRBENCH suspended (\d+) (\d+)", text, re.M)]
    with (folder / "cpu.csv").open() as f:
        cpu = list(csv.DictReader(f))
    lines = [row for row in text.splitlines() if row.startswith("dp,timeNs,") or re.match(r"^\d+,\d{9,},", row)]
    groups = {}
    for row in csv.DictReader(lines):
        groups.setdefault(int(row["dp"]), []).append(row)
    if not groups:
        raise ValueError("No combat frames")
    declared = [int(float(value)) for value in re.findall(r"^FRBENCH dp=([0-9.]+)", text, re.M)]
    if list(groups) != declared:
        raise ValueError("Incomplete stage data")
    for dp, rows in groups.items():
        frames = [row for row in rows if float(row["seconds"]) >= warmup]
        if not frames or any(int(row["carriers"])*10 != dp or int(row["wings"])*5 != dp or
                             float(row["visibleWidth"]) != 8000 or not row["xcore"].startswith("on:")
                             for row in frames):
            raise ValueError(f"Invalid {dp} DP workload")
        durations = sorted(int(row["frameNs"]) / 1e6 for row in frames)
        t0 = int(frames[0]["timeNs"]) - int(frames[0]["frameNs"])
        t1 = int(frames[-1]["timeNs"])
        samples = [s for s in cpu if t0 <= int(s["timeNs"]) <= t1]
        if len(samples)<2 or any(int(s["renderNs"]) < 0 for s in samples):
            raise ValueError("Missing render thread")
        spans = [(a, b) for a, b in zip(samples, samples[1:])
                 if not any(int(a["timeNs"]) < stop and int(b["timeNs"]) > start for start, stop in pauses)]
        if not spans:
            raise ValueError("Missing active CPU samples")
        def diff(name):
            return sum(int(b[name]) - int(a[name]) for a, b in spans)
        mean = statistics.mean(durations)
        fighters = statistics.mean(int(row["fighters"]) for row in frames)
        yield dict(run=folder.name, dp=dp, frames=len(frames), fighters=round(fighters,1),
                   fps=round(1000/mean,2), median_ms=round(statistics.median(durations),2),
                   p95_ms=round(durations[math.ceil(.95*len(frames))-1],2),
                   worst_ms=round(max(durations),2),
                   render_cpu_ms_per_frame=round(mean * diff("renderNs")/diff("timeNs"),2),
                   main_cpu_ms_per_frame=round(mean * diff("mainNs")/diff("timeNs"),2))

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("folders", nargs="+", type=Path)
    parser.add_argument("--warmup", type=float, default=10)
    args = parser.parse_args()
    results = [row for path in args.folders for row in read_run(path, args.warmup)]
    writer = csv.DictWriter(sys.stdout, fieldnames=results[0], lineterminator="\n")
    writer.writeheader()
    writer.writerows(results)
