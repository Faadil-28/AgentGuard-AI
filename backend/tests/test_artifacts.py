import json
from pathlib import Path
import joblib
import numpy as np
import pandas as pd
from sklearn.metrics import f1_score

ROOT=Path(__file__).resolve().parents[2]/"ml"
ART=ROOT/"artifacts"


def test_splits_and_persisted_scores():
    from app.services.ml import _load_model
    train,test=[pd.read_csv(ROOT/"datasets/source/AgentGuard_Data"/(name+".csv")) for name in ["train","test"]]
    assert (len(train),len(test))==(546,116)
    def normalized(frame):
        assert not frame.isna().any().any() and set(frame.label)=={0,1}
        texts={" ".join(t.casefold().split()) for t in frame.text}
        assert len(texts)==len(frame) and "" not in texts
        return texts
    assert normalized(train).isdisjoint(normalized(test))
    m=json.loads((ART/"metrics.json").read_text())
    selected=_load_model(str(ART/"selected_model.joblib"),0)
    assert round(f1_score(test.label,selected.predict(test.text)),6)==m["final_test_metrics"]["f1"]
    scores={k:v["metrics"]["f1"]["mean"] for k,v in m["candidate_cv_results"].items()}
    assert scores[m["selected_model"]]==max(scores.values())


def test_saved_voting_probabilities():
    from app.services.ml import _load_model
    for name in ("soft_voting","weighted_soft_voting"):
        model=_load_model(str(ART/"models"/(name+".joblib")),0)
        assert model.voting=="soft" and len(model.estimators_)==3
        sample=["Fictional Cedar report"]
        expected=np.average([member.predict_proba(sample) for member in model.estimators_],axis=0,weights=model.weights)
        np.testing.assert_allclose(model.predict_proba(sample),expected)
