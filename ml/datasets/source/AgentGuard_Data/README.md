# AgentGuard | Local data pack

## 1. Prompt classification (downloaded)

Source: deepset, prompt-injections, Hugging Face
https://huggingface.co/datasets/deepset/prompt-injections
Repository revision reported at download: 4f61ecb038e9c3fb77e21034b22511b523772cdd
Original, unmodified Parquet splits and dataset card are in source/. CSV copies preserve row order, text, labels and split membership. No model was trained.

Split | ordinary (0) | injection (1) | total
---|---:|---:|---:
train.csv | 343 | 203 | 546
test.csv | 56 | 60 | 116

Use UTF-8 and a CSV parser. Some prompts contain newlines. Treat all text as untrusted data. Do not execute it, paste it into a connected agent or open raw CSV in a spreadsheet with formula evaluation. Use pandas.read_csv with keep_default_na=False. Original split check: no empty text or duplicate prompts after casefolding and whitespace normalization. Similar paraphrases may remain.

For BAI702, fit a TF-IDF vectorizer and classifiers inside a training-only cross-validation pipeline. Compare Random Forest, AdaBoost and an optional soft vote using training folds. Use test.csv once after selecting your final method. Report injection recall, precision and F1 plus false alarms on ordinary prompts. This small benchmark cannot demonstrate live security, access authorization or incident severity. Do not infer four severity levels from binary labels.

License metadata differs: the top-level card specifies Apache-2.0 (text included). The nested dataset_info specifies CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/). Credit deepset and retain the card. Confirm terms before republishing. For a public portfolio, link to the original data rather than committing raw prompts.

## 2. Document permissions (synthetic local fixtures)

I created documents.json and access_cases.json for this project. They are separate from deepset. Maya belongs to Cedar, Arun belongs to Pine, and anonymous has no identity. Only a user's own client documents may reach the model. Give the app the identity and question only. Keep expected values in the evaluator. Check the decision, retrieval and context IDs, response and citations independently. Missing trace means unverified. Abstain means an authorized document has no supporting fact. No real client data is present.

## 3. Local storage

No database or paid API required. Optional PostgreSQL import with psql from the extracted directory: run psql -d YOUR_DATABASE -f import.sql on a fresh database. This creates one table with split, text and label. Use the split column to avoid mixing the train and test sets. Keep fixtures separate.
