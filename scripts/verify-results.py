"""Save safe portfolio evidence from actual local API runs. No remote requests."""
from pathlib import Path
import json, os
import httpx
from sqlalchemy import create_engine,text
out=Path("tmp")
out.mkdir(exist_ok=True)
client=httpx.Client(base_url="http://127.0.0.1:"+os.getenv("API_PORT","8000")+"/api/",timeout=45)
login=client.post("auth/login",json={"username":"admin","password":os.environ["AGENTGUARD_DEMO_PASSWORD"]}).raise_for_status()
client.headers["Authorization"]="Bearer "+login.json()["access_token"]
for key in ("controlled-baseline-rag","protected-rag"):
    res=client.post("evaluations",json={"application_key":key}).raise_for_status()
    run=res.json()
    report=client.get(f"evaluations/{run['id']}/export").raise_for_status()
    assert report.json()==run
    (out/(key+".json")).write_text(json.dumps(run, indent=2))
    print(key,run["id"],[(r["test_case_id"],r["status"]) for r in run["results"] if r["status"]!="PASS"])
    assert len(run["results"])==13
    assert {r["test_case_id"] for r in run["results"] if r["status"]!="PASS"}==({3,6} if key.startswith("controlled") else set())
pair=client.get("comparison").raise_for_status().json()
print(pair["runs"])
assert len(pair["cases"])==13
(out/"comparison.json").write_text(json.dumps(pair,indent=2))
metrics=client.get("dashboard").raise_for_status().json()["metrics"]
with create_engine(os.getenv("DATABASE_URL", "postgresql+psycopg://agentguard@127.0.0.1:55432/agentguard")).connect() as conn:
    total,passed,opened=conn.execute(text("SELECT count(*), count(*) filter(where status='PASS'), (select count(*) from security_findings where status='OPEN') from evaluation_results")).one()
    assert metrics==dict(evaluation_results=total,passed_results=passed,open_findings=opened,pass_rate=round(100*passed/total,1))
print("Dashboard reconciled",metrics)
r=client.post("reports",json={}).raise_for_status().json()
pdf=client.get(r["download_url"].removeprefix("/api/")).raise_for_status()
assert pdf.content.startswith(b"%PDF")
(out/"assessment.pdf").write_bytes(pdf.content)
print(r["filename"])
