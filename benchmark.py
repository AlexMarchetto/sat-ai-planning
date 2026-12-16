#!/usr/bin/env python3
"""
Compare the SAT planner with HSP (the A* planner of PDDL4J).

For each benchmark domain (blocksworld, depots, gripper, logistics) and each
problem, both planners are run and two metrics are recorded:

- the total runtime (the "total time" reported by PDDL4J: parsing + encoding +
  searching; the VAL validation of the SAT planner is not included),
- the makespan (the number of actions of the plan found).

Results are saved in ``results/results.csv``. The file is updated after each
run, so an interrupted benchmark can be resumed: runs already in the CSV are
skipped (use ``--force`` to run them again).

Then 8 figures are drawn (one per domain and per metric) in
``results/figures/``: problems on the X axis, ordered from the simplest to the
most difficult for HSP (by HSP runtime, problems not solved by HSP last), and
the results of both planners on the Y axis. All the figures are also gathered
in ``results/figures/all_figures.pdf``.

Usage examples::

    python3 benchmark.py                        # everything, timeout 300 s
    python3 benchmark.py -t 60                  # timeout 60 s per run
    python3 benchmark.py -d gripper -n 5        # 5 first gripper problems only
    python3 benchmark.py --plot-only            # redraw figures from the CSV
"""

import argparse
import csv
import re
import subprocess
import sys
import time
from pathlib import Path

import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt  # noqa: E402
from matplotlib.backends.backend_pdf import PdfPages  # noqa: E402

ROOT = Path(__file__).resolve().parent
BENCHMARKS = ROOT / "benchmarks"
DOMAINS = ["blocksworld", "depots", "gripper", "logistics"]

PLANNERS = {
    "SAT": "fr.uga.pddl4j.examples.sat.SAT",
    "HSP": "fr.uga.pddl4j.planners.statespace.HSP",
}
# Validated colour pair (blue / orange), distinguishable for colour-blind readers.
COLORS = {"SAT": "#2a78d6", "HSP": "#eb6834"}
MARKERS = {"SAT": "o", "HSP": "s"}

CSV_FIELDS = ["domain", "problem", "planner", "status", "runtime_s", "makespan", "valid", "wall_s"]

PLAN_LINE = re.compile(r"^\s*\d+:\s*\(", re.MULTILINE)
TOTAL_TIME = re.compile(r"([\d.,]+)\s+seconds total time")


# ---------------------------------------------------------------------------
# Running the planners
# ---------------------------------------------------------------------------

def compile_sources():
    """Compile the SAT planner (fast, and ensures the classes are up to date)."""
    sources = sorted(str(p) for p in (ROOT / "src").rglob("*.java"))
    cmd = ["javac", "-d", "classes", "-cp", "lib/*"] + sources
    res = subprocess.run(cmd, cwd=ROOT, capture_output=True, text=True)
    if res.returncode != 0:
        sys.exit("Compilation failed:\n" + res.stdout + res.stderr)


def run_planner(planner, domain_file, problem_file, timeout, jvm_opts):
    """Run one planner on one problem and return a result dict."""
    cmd = ["java"] + jvm_opts + ["-cp", "classes:lib/*", PLANNERS[planner],
                                 str(domain_file), str(problem_file), "-t", str(timeout)]
    start = time.monotonic()
    try:
        # Margin over the planner timeout for JVM start-up, parsing, VAL...
        res = subprocess.run(cmd, cwd=ROOT, capture_output=True, text=True, timeout=timeout + 60)
        output = res.stdout + res.stderr
    except subprocess.TimeoutExpired:
        return {"status": "timeout", "runtime_s": "", "makespan": "", "valid": "",
                "wall_s": f"{time.monotonic() - start:.2f}"}
    wall = time.monotonic() - start

    makespan = len(PLAN_LINE.findall(output))
    solved = "found plan" in output
    times = TOTAL_TIME.findall(output)
    runtime = float(times[-1].replace(",", ".")) if times else None

    if solved:
        status = "solved"
    elif "OutOfMemory" in output:
        status = "memory"
    elif "timeout" in output.lower():
        status = "timeout"
    else:
        status = "failed"

    if planner == "SAT" and solved:
        valid = "yes" if "plan is VALID" in output else ("no" if "plan is INVALID" in output else "")
    else:
        valid = ""

    return {
        "status": status,
        "runtime_s": f"{runtime:.3f}" if (solved and runtime is not None) else "",
        "makespan": makespan if solved else "",
        "valid": valid,
        "wall_s": f"{wall:.2f}",
    }


def load_results(csv_path):
    """Load the results already computed, keyed by (domain, problem, planner)."""
    results = {}
    if csv_path.exists():
        with open(csv_path, newline="") as f:
            for row in csv.DictReader(f):
                results[(row["domain"], row["problem"], row["planner"])] = row
    return results


def save_results(csv_path, results):
    csv_path.parent.mkdir(parents=True, exist_ok=True)
    with open(csv_path, "w", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=CSV_FIELDS)
        writer.writeheader()
        for key in sorted(results):
            writer.writerow(results[key])


def run_benchmarks(args, csv_path):
    compile_sources()
    results = load_results(csv_path)
    jvm_opts = args.jvm_opts.split() if args.jvm_opts else []

    for domain in args.domains:
        domain_file = BENCHMARKS / domain / "domain.pddl"
        problems = sorted(p for p in (BENCHMARKS / domain).glob("p*.pddl"))
        if args.problems:
            problems = problems[:args.problems]
        for problem_file in problems:
            for planner in args.planners:
                key = (domain, problem_file.stem, planner)
                if key in results and not args.force:
                    continue
                print(f"[{domain:11s}] {problem_file.stem} {planner} ... ", end="", flush=True)
                row = run_planner(planner, domain_file, problem_file, args.timeout, jvm_opts)
                row.update({"domain": domain, "problem": problem_file.stem, "planner": planner})
                results[key] = row
                save_results(csv_path, results)
                extra = f"{row['runtime_s']} s, {row['makespan']} actions" if row["status"] == "solved" else ""
                if row["valid"] == "no":
                    extra += "  /!\\ INVALID PLAN"
                print(row["status"], extra)
    return results


# ---------------------------------------------------------------------------
# Figures
# ---------------------------------------------------------------------------

def to_float(value):
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def problem_order(domain, results):
    """Problems ordered from the simplest to the hardest for HSP."""
    problems = sorted({p for (d, p, _) in results if d == domain})

    def key(p):
        row = results.get((domain, p, "HSP"))
        rt = to_float(row["runtime_s"]) if row and row["status"] == "solved" else None
        return (rt is None, rt if rt is not None else 0.0, p)

    return sorted(problems, key=key)


def plot_domain_metric(domain, metric, results, timeout):
    problems = problem_order(domain, results)
    x = list(range(len(problems)))
    fig, ax = plt.subplots(figsize=(max(7, 0.38 * len(problems) + 2), 4.5))

    for planner in PLANNERS:
        ys = []
        for p in problems:
            row = results.get((domain, p, planner))
            ys.append(to_float(row[metric]) if row and row["status"] == "solved" else None)
        if all(y is None for y in ys):
            continue
        # Lines are broken where the planner did not solve the problem.
        ax.plot(x, [y if y is not None else float("nan") for y in ys],
                color=COLORS[planner], marker=MARKERS[planner], markersize=6,
                linewidth=2, label=planner)
        # Unsolved problems: a cross on the X axis (runtime: at the timeout level).
        unsolved = [i for i, y in enumerate(ys) if y is None
                    and (domain, problems[i], planner) in results]
        if unsolved:
            y_fail = timeout if metric == "runtime_s" else 0
            ax.scatter(unsolved, [y_fail] * len(unsolved), marker="x", s=50,
                       color=COLORS[planner], linewidths=2, zorder=3,
                       label=f"{planner}: not solved")

    if metric == "runtime_s":
        ax.set_yscale("log")
        ax.set_ylabel("Total runtime (s, log scale)")
        ax.axhline(timeout, color="#9a9a96", linewidth=1, linestyle="--")
        title = "runtime"
    else:
        ax.set_ylabel("Makespan (number of actions)")
        ax.set_ylim(bottom=0)
        title = "makespan"

    ax.set_title(f"{domain} — {title}", loc="left", fontsize=12)
    ax.set_xlabel("Problems (from the simplest to the hardest for HSP)")
    ax.set_xticks(x)
    ax.set_xticklabels(problems, rotation=60, ha="right", fontsize=8)
    ax.grid(axis="y", color="#e4e4e0", linewidth=0.8)
    ax.set_axisbelow(True)
    for side in ("top", "right"):
        ax.spines[side].set_visible(False)
    ax.legend(frameon=False, fontsize=9)
    fig.tight_layout()
    return fig


def make_figures(results, fig_dir, timeout):
    fig_dir.mkdir(parents=True, exist_ok=True)
    domains = [d for d in DOMAINS if any(k[0] == d for k in results)]
    with PdfPages(fig_dir / "all_figures.pdf") as pdf:
        for domain in domains:
            for metric, name in (("runtime_s", "runtime"), ("makespan", "makespan")):
                fig = plot_domain_metric(domain, metric, results, timeout)
                fig.savefig(fig_dir / f"{domain}_{name}.png", dpi=150)
                fig.savefig(fig_dir / f"{domain}_{name}.pdf")
                pdf.savefig(fig)
                plt.close(fig)
    print(f"\nFigures written in {fig_dir}")


def print_summary(results):
    """Per domain: solved problems and averages on the problems solved by both."""
    print("\nSummary (averages on the problems solved by both planners)")
    print(f"{'domain':12s} {'planner':7s} {'solved':>8s} {'mean time (s)':>14s} {'mean makespan':>14s}")
    for domain in DOMAINS:
        problems = sorted({p for (d, p, _) in results if d == domain})
        if not problems:
            continue
        both = [p for p in problems if all(
            results.get((domain, p, pl), {}).get("status") == "solved" for pl in PLANNERS)]
        for planner in PLANNERS:
            solved = sum(results.get((domain, p, planner), {}).get("status") == "solved" for p in problems)
            rts = [float(results[(domain, p, planner)]["runtime_s"]) for p in both]
            mks = [float(results[(domain, p, planner)]["makespan"]) for p in both]
            mean_rt = f"{sum(rts) / len(rts):.2f}" if rts else "-"
            mean_mk = f"{sum(mks) / len(mks):.1f}" if mks else "-"
            print(f"{domain:12s} {planner:7s} {solved:>4d}/{len(problems):<3d} {mean_rt:>14s} {mean_mk:>14s}")
    invalid = [k for k, r in results.items() if r.get("valid") == "no"]
    if invalid:
        print("\n/!\\ Plans rejected by VAL:", ", ".join("/".join(k[:2]) for k in invalid))


# ---------------------------------------------------------------------------

def main():
    parser = argparse.ArgumentParser(description="Compare the SAT planner with HSP.")
    parser.add_argument("-t", "--timeout", type=int, default=300, help="timeout per run in seconds (default 300)")
    parser.add_argument("-d", "--domains", nargs="+", default=DOMAINS, choices=DOMAINS, help="domains to run")
    parser.add_argument("-n", "--problems", type=int, default=0, help="only the N first problems of each domain")
    parser.add_argument("-p", "--planners", nargs="+", default=list(PLANNERS), choices=list(PLANNERS))
    parser.add_argument("-o", "--output", default="results", help="output directory (default results/)")
    parser.add_argument("--jvm-opts", default="", help='options for the JVM, e.g. "-Xmx8g"')
    parser.add_argument("--force", action="store_true", help="re-run the runs already in the CSV")
    parser.add_argument("--plot-only", action="store_true", help="only draw the figures from the CSV")
    args = parser.parse_args()

    out = ROOT / args.output
    csv_path = out / "results.csv"
    results = load_results(csv_path) if args.plot_only else run_benchmarks(args, csv_path)
    if not results:
        sys.exit(f"No results in {csv_path}")
    make_figures(results, out / "figures", args.timeout)
    print_summary(results)


if __name__ == "__main__":
    main()
