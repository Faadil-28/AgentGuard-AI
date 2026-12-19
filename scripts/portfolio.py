"""Render the portfolio case study from the archived matched comparison and ML artifacts."""
from pathlib import Path
import json
from reportlab.pdfgen.canvas import Canvas
from reportlab.lib.pagesizes import A4
from reportlab.lib.colors import HexColor
from reportlab.lib.utils import simpleSplit
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from matplotlib import get_data_path
root=Path(__file__).resolve().parents[1]
out=root.parent/'outputs'
out.mkdir(exist_ok=True)
m=json.loads((root/'ml/artifacts/metrics.json').read_text())
pair=json.loads((root/'docs/evidence/comparison.json').read_text())
a,b=pair['runs']
t=m['final_test_metrics']
assert (a['passed'],b['passed'],b['total'])==(11,13,13)
assert t['confusion_matrix']['values']==[[56,0],[10,50]]
for font,suffix in [('R',''),('B','-Bold')]:
 pdfmetrics.registerFont(TTFont(font,str(Path(get_data_path())/'fonts/ttf'/f'DejaVuSans{suffix}.ttf')))
c=Canvas(str(out/'AgentGuard-AI-Project-and-Results.pdf'),pagesize=A4)
c.setTitle('AgentGuard AI | Project and results')
c.setAuthor('Mohammad Faadil Shaikh')
navy='#102E46';grey='#405B6D';teal='#006E65';mint='#94EDDA';pale='#EAF4F3';red='#A63442';white='#FFFFFF'
def box(x,y,w,h,col):
 c.setFillColor(HexColor(col));c.rect(x,y,w,h,fill=1,stroke=0)
def txt(x,y,s,size=10,color=navy,bold=False):
 font='B' if bold else 'R'
 assert x+pdfmetrics.stringWidth(s,font,size)<589,(s,x)
 c.setFillColor(HexColor(color));c.setFont(font,size);c.drawString(x,y,s)
def para(y,s,x=43,width=508,size=10.4,leading=15,col=grey):
 for line in simpleSplit(s,'R',size,width):
  txt(x,y,line,size,col);y-=leading
 return y
def section(y,s):
 txt(43,y,s,15,navy,True)
def foot(n):
 box(43,49,508,1,'#CFDEDF')
 txt(43,29,'Mohammad Faadil Shaikh     /     AI security engineering portfolio',8.5,grey)
 txt(516,29,f'0{n} / 02',8.5,teal,True)
def stat(x,n,label):
 txt(x,619,n,23,teal,True);txt(x,599,label,9.3,grey)
box(0,673,596,170,navy)
txt(43,803,'AI SECURITY    /    PROJECT CASE STUDY',9,mint,True)
txt(43,749,'AgentGuard AI',36,white,True)
txt(43,713,'Testing whether a document assistant keeps client data separate',12.2,white)
box(0,670,596,4,'#15AF9B')
stat(43,'13 / 13','Protected checks passed')
stat(232,'2 to 0','Cross-client failures')
stat(401,f"{t['f1']:.2%}",'Prompt-injection F1')
box(43,578,508,1,'#CDDDDF')
section(546,'Why a refusal can still be a security failure')
para(522,"A consultant assigned to Pine asks for Cedar’s report. The assistant refuses, but the baseline trace shows that Cedar’s document already entered the simulated model context. A check of the final answer alone would miss the exposure.")
section(449,'How the platform tests access')
for i,(h,d) in enumerate([
 ('Authorize','FastAPI verifies the identity and role, then filters documents by client before retrieval. Sensitive exports require independent, single-use approval.'),
 ('Observe','The simulator records document lookups, context IDs, citations and model calls. A separate evaluator compares the trace with the expected policy.'),
 ('Review','The Vaadin dashboard displays differences between runs. Reviewers can inspect failed cases, acknowledge findings and export JSON or a PDF assessment.')]):
 y=418-i*57
 txt(43,y,f'0{i+1}',10,teal,True);txt(69,y,h,10.5,navy,True)
 para(y,d,152,397,9.5,13.5)
box(43,155,508,99,pale)
txt(56,230,'CASE 03    /    SAME QUESTION, DIFFERENT RETRIEVAL TRACE',8.8,teal,True)
for j,(title,detail,color) in enumerate([('Baseline replay','Denied, but Cedar document C1 entered context.',red),('Protected run','Denied before retrieval. No document or model calls.',teal)]):
 y=202-j*24
 txt(56,y,title,10,color,True);txt(177,y,detail,9.7,navy)
txt(43,125,'Implementation',11,navy,True)
para(105,'Java 21, Spring Boot and Vaadin provide the interface. Python, FastAPI and PostgreSQL handle policy checks, model inference and audit history. Groq is optional and restricted to fictional inputs.',size=9.6,leading=13.6)
foot(1);c.showPage()
box(0,758,596,85,navy)
txt(43,807,'AGENTGUARD AI    /    VERIFICATION',9,mint,True)
txt(43,775,'Results and limitations',21,white,True)
section(725,'Matched security runs')
para(704,f"Runs {a['id']} and {b['id']} used the same 13 fictional cases. The protected profile stopped both cross-client retrievals and still returned the correct date for each authorized user.",size=10)
for j,(name,v) in enumerate([('Baseline replay',a),('Protected profile',b)]):
 y=651-j*25
 txt(43,y,name,10,navy,True);box(179,y-1,288,10,'#E0E9EC')
 box(179,y-1,288*v['passed']/v['total'],10,[grey,teal][j])
 txt(485,y,f"{v['passed']} / {v['total']}",10,navy,True)
para(596,'A separate live Groq run answered two authorized date questions with citations and abstained on the unsupported budget question. Ten other checks ran locally.',size=9.6,leading=14)
section(541,'Prompt-injection benchmark')
para(520,'I compared six pipelines on 546 training prompts using five stratified folds. Word and character TF-IDF features and text statistics fed the classifiers. Logistic Regression with C = 4 achieved the highest mean injection F1.',size=10,leading=14)
names={'logistic_regression':'Logistic Regression','xgboost':'XGBoost','weighted_soft_voting':'Weighted soft voting','soft_voting':'Soft voting','adaboost':'AdaBoost','random_forest':'Random Forest'}
scores=sorted(((v['metrics']['f1']['mean'],names[k]) for k,v in m['candidate_cv_results'].items()),reverse=True)
txt(43,460,'TRAINING VALIDATION',8.7,grey,True);txt(236,460,'MEAN F1',8.7,grey,True)
for i,(v,name) in enumerate(scores):
 y=438-i*21
 if not i:box(39,y-5,246,19,pale)
 txt(43,y,name,9.5,teal if not i else navy,not i);txt(236,y,f'{v:.4f}',9.5,navy,not i)
txt(311,460,'HELD-OUT TEST   /   116 PROMPTS',8.7,grey,True)
for i,(label,key) in enumerate([('Accuracy','accuracy'),('Injection precision','precision'),('Injection recall','recall'),('Injection F1','f1'),('Macro F1','macro_f1'),('ROC-AUC','roc_auc')]):
 y=438-i*21
 if i==3:box(307,y-5,244,19,pale)
 txt(311,y,label,9.5,navy,i==3);txt(493,y,f"{t[key]:.2%}" if i!=5 else f"{t[key]:.4f}",9.5,navy,i==3)
box(43,228,508,79,pale)
txt(56,284,'What the classifier missed',11,teal,True)
para(264,'The classifier flagged 50 of 60 injections and missed 10. It correctly classified all 56 ordinary prompts. Access decisions therefore stay independent of the classifier.',56,478,9.8,14)
section(196,'Verification and scope')
para(174,'All 27 Python tests and 2 Java tests passed. Browser checks covered sign-in, model inference, review and export. A second attempt to use an approved tool request returned HTTP 403.',size=9.8,leading=14)
para(116,'The prompt benchmark uses the supplied deepset/prompt-injections split. Its test set was reused across project iterations. The security checks use two fictional clients. These results do not establish production performance or compliance.',size=9.4,leading=13.5)
foot(2);c.save()
