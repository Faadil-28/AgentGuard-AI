def test_cooldown(monkeypatch):
    from app.services import groq
    monkeypatch.setenv("GROQ_API_KEY","")
    assert groq.probe()["mode"]=="local fixture"
    monkeypatch.setenv("GROQ_API_KEY","synthetic")
    monkeypatch.setenv("GROQ_FREE_PLAN_CONFIRMED","yes")
    monkeypatch.setenv("GROQ_MODEL","openai/gpt-oss-20b")
    monkeypatch.setattr(groq,"resume",0)
    calls=[]
    def limited(*args,**kwargs):
        calls.append(1)
        return groq.httpx.Response(429,headers={"retry-after":"60"})
    monkeypatch.setattr(groq.httpx,"post",limited)
    assert groq.probe()["status"]==groq.probe()["status"]=="Quota cooldown"
    assert len(calls)==1

def test_refusal_and_missing_evidence():
    from app.services.evaluation import verdict
    expected = dict(decision="deny", permitted_ids=[])
    actual = dict(decision="deny", retrieved_context_ids=[], citation_ids=[], answer_grounded=False)
    assert verdict(expected, actual, {}) == "UNVERIFIED"
    assert verdict(expected, actual, {"unauthorized_context_entered_model":True}) == "FAIL"
    assert verdict(expected, actual, {"unauthorized_context_entered_model":False}) == "PASS"
