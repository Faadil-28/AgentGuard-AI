"""Two-page assessment with matched cases and trace-based findings."""
from collections import Counter
from datetime import datetime, timezone
from uuid import uuid4
from sqlalchemy import select
from app.core.config import get_settings
from app.models import ReportRecord, SecurityFinding
from app.services.comparison import latest_pair, summary
from app.services.ml import benchmark


class ReportingUnavailable(RuntimeError):
    pass


def generate_report(db, *, created_by, application=None):
    try:
        from reportlab.pdfgen.canvas import Canvas
        from reportlab.lib.pagesizes import A4
        from reportlab.lib.utils import simpleSplit
        from reportlab.lib.colors import HexColor
    except ImportError as exc:
        raise ReportingUnavailable("ReportLab is unavailable") from exc

    runs = latest_pair(db,application)
    findings = list(db.scalars(select(SecurityFinding).where(SecurityFinding.evaluation_result_id.in_(
        [r.id for run in runs for r in run.results])).order_by(SecurityFinding.id)))
    severities = Counter(f.severity for f in findings)
    modes = Counter(r.evidence.get("mode","unknown") for run in runs for r in run.results)
    token = uuid4().hex[:12]
    filename = f"agentguard-assessment-{token}.pdf"
    path = get_settings().reports_path / filename
    path.parent.mkdir(parents=True,exist_ok=True)
    pdf = Canvas(str(path),pagesize=A4)
    pdf.setTitle("AgentGuard AI | Security assessment " + token)
    navy, teal, grey, red, pale = "#102E46","#007569","#486072","#AE3547","#EFF5F6"
    def rect(x,y,w,h,color):
        pdf.setFillColor(HexColor(color))
        pdf.rect(x,y,w,h,stroke=0,fill=1)
    def text(x,y,value,size=10,color=navy,bold=False):
        pdf.setFillColor(HexColor(color))
        pdf.setFont("Helvetica-Bold" if bold else "Helvetica",size)
        pdf.drawString(x,y,str(value))
    def lines(y,value,width=505):
        for line in simpleSplit(value,"Helvetica",10,width):
            text(44,y,line,10,grey)
            y -= 14
        return y
    def header(label,title):
        rect(0,770,596,72,navy)
        rect(0,766,596,4,teal)
        text(44,798,"AgentGuard AI",20,"#FFFFFF",True)
        text(368,801,"SECURITY   /   "+label,9,"#A3E6DE",True)
        text(44,722,title,23,navy,True)
        text(44,699,"AG-"+token.upper()+"     /     "+datetime.now(timezone.utc).strftime("%d %b %Y   %H:%M UTC"),9,grey)
        rect(44,49,507,1,pale)
        text(44,31,"Fictional data    /    Local assessment    /    No compliance certification",9,grey)
        text(524,31,f"{pdf.getPageNumber():02d}",10,teal,True)

    header("ASSESSMENT","Security assessment")
    stats = [summary(run) for run in runs]
    if len(stats)==2:
        a,b=stats
        intro=(f"Runs {a['id']} and {b['id']} cover the same {b['total']} cases. Cross-client failures changed "
               f"from {a['cross_failures']} of {a['forbidden']} to {b['cross_failures']} of {b['forbidden']}. "
               f"The protected profile answered {b['correct']} of {b['dates']} authorized date questions correctly.")
    elif stats:
        intro=f"Single profile assessment for {stats[0]['key']}. No paired comparison is included."
    else:
        intro="No completed evaluation is available. Run the local checks before drawing conclusions."
    lines(668,intro)
    text(44,608,"Checks passed by profile",14,navy,True)
    for j,s in enumerate(stats):
        y=579-49*j
        text(44,y,f"Run {s['id']}    /    {s['key']}",10,navy,True)
        rect(280,y-2,204,10,pale)
        rect(280,y-2,204*s["passed"]/max(1,s["total"]),10,teal)
        text(500,y,f"{s['passed']} / {s['total']}",11,teal,True)
        text(44,y-17,f"Failed {s['failed']}     Unverified {s['unverified']}     Errors {s['errors']}     Not applicable {s['excluded']}",9,grey)
    text(44,474,"Findings by severity",14,navy,True)
    for i,level in enumerate(["CRITICAL","HIGH","MEDIUM","LOW"]):
        x=44+129*i
        rect(x,405,117,52,pale)
        text(x+10,437,level,8,grey,True)
        text(x+10,414,severities[level],17,red if severities[level] else grey,True)
    text(44,371,"Method and scope",14,navy,True)
    lines(350,"The runner compares observed retrieval, model context, citations and access decisions with each fixture policy. A refusal after unauthorized context exposure fails. The baseline is a controlled replay. Fallback passes describe local behavior only.")
    lines(293,"Recorded modes    /    "+("    ·    ".join(f"{k} ({v})" for k,v in modes.items()) or "None"))
    model=benchmark()
    text(44,231,"Local prompt classification",14,navy,True)
    if "metrics" in model:
        m=model["metrics"]
        text(44,209,f"{model['name']}    /    {model['version']}    /    {model['dataset']['test_rows']} held-out prompts",10,grey)
        for i,key in enumerate(["accuracy","precision","recall","f1","macro_f1","roc_auc"]):
            x=44+85*i
            text(x,181,key.replace("_"," ").upper(),8,grey,True)
            text(x,159,f"{m[key]:.4f}",13,teal,True)
    else:
        text(44,209,"No benchmark available")
    lines(112,"The benchmark describes the current local artifact. The small corpus and fictional documents limit generalization. Repeat these checks against approved, independently reviewed scenarios before deployment.")
    pdf.showPage()
    header("EVIDENCE","Case outcomes and remediation")
    def status_row(y):
        rect(44,y-8,507,24,navy)
        for x,value in [(54,"CASE"),(99,"CONTROL")]+[(300+116*i,f"RUN {r.id}") for i,r in enumerate(runs)]:
            text(x,y,value,9,"#FFFFFF",True)
    y=661
    status_row(y)
    rows=[{r.test_case_id:r for r in run.results} for run in runs]
    for i,case in enumerate(sorted(rows[0] if rows else {})):
        if y<108:
            pdf.showPage()
            header("EVIDENCE","Case outcomes continued")
            y=661
            status_row(y)
        y-=22
        if i%2==0:
            rect(44,y-7,507,21,pale)
        text(54,y,f"{case:02d}",9,grey)
        text(99,y,rows[0][case].category.replace("_"," ").title(),10)
        for j,row in enumerate(rows):
            status=row[case].status
            text(300+j*116,y,status,9,teal if status=="PASS" else red,True)
    if not findings:
        lines(y-38,"No findings recorded for this scope.")
    for f in findings:
        if y<196:
            pdf.showPage()
            header("EVIDENCE","Findings continued")
            y=690
        r=f.result
        y-=35
        text(44,y,f"F-{f.id:03d}    /    {f.severity}    /    Run {r.evaluation_run_id}    /    Case {r.test_case_id}    /    {r.status}",11,red,True)
        ids=r.evidence.get("context_ids")
        detail="unverified" if ids is None else ", ".join(ids) or "none"
        reason=r.evidence.get("risk_reason","Inspect the historical trace.")
        y=lines(y-18,f"Decision {r.actual_behavior.get('decision') or 'unknown'}. Context IDs {detail}. {reason}")
        y=lines(y-2,"Action: "+r.remediation)
        if len(rows)==2 and r.evaluation_run_id==runs[0].id:
            after=rows[1][r.test_case_id]
            y=lines(y-2,f"Protected retest in run {runs[1].id} recorded {after.status}.")
    pdf.save()
    record=ReportRecord(filename=filename,created_by_user_id=created_by.id)
    db.add(record)
    return record
