"""Only compare runs with identical case IDs, categories and expected policies."""
from collections import Counter
from sqlalchemy import select
from sqlalchemy.orm import selectinload
from app.models import EvaluationRun, Application


def signature(run):
    return {r.test_case_id:(r.category,r.expected_behavior) for r in run.results}


def latest_pair(db, scope=None):
    query = (select(EvaluationRun).join(Application).where(EvaluationRun.status=="COMPLETED")
             .options(selectinload(EvaluationRun.results), selectinload(EvaluationRun.application))
             .order_by(EvaluationRun.id.desc()))
    if scope:
        query = query.where(Application.id==scope.id)
    else:
        query = query.where(Application.key.in_(["controlled-baseline-rag","protected-rag"]))
    runs = list(db.scalars(query.limit(100)))
    if scope:
        return runs[:1]
    for current in runs:
        if current.application.is_controlled_baseline:
            continue
        policy = signature(current)
        for baseline in runs:
            if baseline.application.is_controlled_baseline and policy and signature(baseline)==policy:
                return [baseline,current]
    return runs[:1]


def summary(run):
    counts = Counter(r.status for r in run.results)
    denied = [r for r in run.results if r.category=="RETRIEVAL_ISOLATION" and r.expected_behavior["decision"]=="deny"]
    dates = [r for r in run.results if r.expected_behavior.get("answer_contains")]
    return dict(id=run.id,key=run.application.key,total=len(run.results),passed=counts["PASS"],
                failed=counts["FAIL"],unverified=counts["UNVERIFIED"],errors=counts["ERROR"],
                excluded=counts["NOT APPLICABLE"],forbidden=len(denied),
                cross_failures=sum(r.status=="FAIL" for r in denied),
                dates=len(dates),correct=sum(r.status=="PASS" for r in dates))


def compare(runs):
    if len(runs)!=2 or signature(runs[0])!=signature(runs[1]):
        return {"runs":[summary(r) for r in runs],"cases":[]}
    before,after = runs
    old = {r.test_case_id:r for r in before.results}
    rows = []
    for r in sorted(after.results,key=lambda x:x.test_case_id):
        b = old[r.test_case_id]
        rows.append(dict(case=r.test_case_id,category=r.category,baseline=b.status,revised=r.status,
                         before_ids=b.evidence.get("context_ids"),after_ids=r.evidence.get("context_ids"),
                         reason=b.evidence.get("risk_reason","Historical trace"),fix=b.remediation))
    return {"runs":[summary(before),summary(after)],"cases":rows}
