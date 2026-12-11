-- Spring AI PgVectorStore 테이블 (id = plcy_no, qwen3-embedding:0.6b = 1024차원)
CREATE TABLE policy_vector (
    id         TEXT PRIMARY KEY,
    content    TEXT,
    metadata   JSON,
    embedding  VECTOR(1024)
);

CREATE INDEX policy_vector_embedding_hnsw ON policy_vector USING hnsw (embedding vector_cosine_ops);
