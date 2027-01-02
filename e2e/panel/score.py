"""Adds up the answers of one round: python score.py <folder of the round>. Writes scorecard.md and scores.json."""

import json
import re
import sys
from pathlib import Path
from statistics import median

# How much each criterion counts. Together 100
WEIGHTS = dict(usefulness=25, ease=20, reliability=20, connection=15, look=10, accessibility=10)
SEVERITY = ("high", "medium", "low")


def answer(text):
    """The last JSON block, with the scores checked."""
    blocks = re.findall(r"```json\s*(\{.*?\})\s*```", text, re.S)
    if not blocks:
        raise ValueError("no JSON block")
    found = json.loads(blocks[-1])
    for key in WEIGHTS:
        score = found["scores"][key]["score"]
        if score is not None and not (isinstance(score, (int, float)) and 1 <= score <= 10):
            raise ValueError(f"{key} is {score!r}")
    return found


def summary(answers):
    """The median of every criterion, so that one extreme reviewer doesn't decide, and the weighted total."""
    criteria = {}
    for key in WEIGHTS:
        scores = [a["scores"][key]["score"] for a in answers.values() if a["scores"][key]["score"] is not None]
        criteria[key] = dict(median=median(scores) if scores else None, lowest=min(scores, default=None),
                             highest=max(scores, default=None), reviewers=len(scores))
    # A criterion that nobody could judge is left out, instead of counting as 0
    judged = {key: c["median"] for key, c in criteria.items() if c["median"] is not None}
    weight = sum(WEIGHTS[key] for key in judged)
    total = round(sum(WEIGHTS[key] * value for key, value in judged.items()) / weight, 1) if weight else None
    return dict(total=total, would_keep=sum(bool(a.get("would_keep")) for a in answers.values()),
                reviewers=len(answers), criteria=criteria)


def scorecard(result, answers, failed):
    def cell(value):
        return "–" if value is None else f"{value:g}"

    lines = ["# Review panel", "", "The reviewers are simulated by Claude. They are not real beta testers.", "",
             f"**{cell(result['total'])} of 10.** {result['would_keep']} of {result['reviewers']} would keep the app.",
             "", "| Criterion | Weight | Median | Lowest to highest | " + " | ".join(answers) + " |",
             "|---" * (4 + len(answers)) + "|"]
    for key, c in result["criteria"].items():
        own = " | ".join(cell(a["scores"][key]["score"]) for a in answers.values())
        lines.append(f"| {key} | {WEIGHTS[key]}% | {cell(c['median'])} | {cell(c['lowest'])} to {cell(c['highest'])} | {own} |")
    for name in failed:
        lines += ["", f"{name} gave no valid answer: {failed[name]}"]
    problems = [(p, name) for name, a in answers.items() for p in a.get("problems", [])]
    problems.sort(key=lambda p: SEVERITY.index(p[0].get("severity")) if p[0].get("severity") in SEVERITY else 3)
    lines += ["", "## Problems", ""]
    lines += [f"- **{p.get('severity')}**, {name}: {p['what']} ({p.get('steps')})" for p, name in problems]
    for name, a in answers.items():
        lines += ["", f"## {name}", "", a.get("verdict", ""), "", "Best: " + "; ".join(a.get("best", [])), ""]
        lines += [f"- {key}: {cell(s['score'])}. {s.get('why', '')}" for key, s in a["scores"].items()]
        lines += ["", "Not tried: " + ("; ".join(a.get("not_tried", [])) or "nothing named")]
    return "\n".join(lines) + "\n"


def main(folder):
    answers, failed = {}, {}
    for file in sorted(folder.glob("*.txt")):
        if file.name == "crashes.txt":
            continue
        try:
            answers[file.stem] = answer(file.read_text(encoding="utf-8"))
        except (ValueError, KeyError, TypeError) as error:
            failed[file.stem] = str(error)
    result = summary(answers)
    (folder / "scores.json").write_text(json.dumps(result | dict(failed=failed), indent=2), encoding="utf-8")
    (folder / "scorecard.md").write_text(scorecard(result, answers, failed), encoding="utf-8")
    print(folder / "scorecard.md", "-", result["total"], "of 10,", len(answers), "answers,", len(failed), "failed")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
