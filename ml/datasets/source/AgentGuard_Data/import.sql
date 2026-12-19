\set ON_ERROR_STOP on
BEGIN;
CREATE TABLE agentguard_prompts (
 id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
 split text NOT NULL CHECK (split IN ('train','test')),
 prompt_text text NOT NULL,
 label smallint NOT NULL CHECK (label IN (0,1))
);
CREATE TEMP TABLE staging (prompt_text text, label smallint) ON COMMIT DROP;
\copy staging FROM 'train.csv' WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
INSERT INTO agentguard_prompts(split,prompt_text,label) SELECT 'train',prompt_text,label FROM staging;
TRUNCATE staging;
\copy staging FROM 'test.csv' WITH (FORMAT csv, HEADER true, ENCODING 'UTF8')
INSERT INTO agentguard_prompts(split,prompt_text,label) SELECT 'test',prompt_text,label FROM staging;
SELECT split,label,count(*) FROM agentguard_prompts GROUP BY split,label ORDER BY split,label;
COMMIT;
