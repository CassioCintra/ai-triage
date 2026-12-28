CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE failure (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    service VARCHAR(100) NOT NULL,
    version VARCHAR(100) NOT NULL,
    probable_cause TEXT NOT NULL,
    evidence TEXT NOT NULL,
    certainty VARCHAR(20) NOT NULL,
    build_url VARCHAR(600),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    embedding VECTOR(1024) NOT NULL
);
