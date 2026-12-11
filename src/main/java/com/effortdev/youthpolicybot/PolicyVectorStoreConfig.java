package com.effortdev.youthpolicybot;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore.PgDistanceType;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore.PgIdType;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore.PgIndexType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Slf4j
@Configuration
public class PolicyVectorStoreConfig {

    /** qwen3-embedding:0.6b 실측 차원. 모델을 바꾸면 V2 마이그레이션도 함께 바꿔야 한다. */
    static final int EMBEDDING_DIMENSIONS = 1024;

    public PolicyVectorStoreConfig(@Value("${spring.datasource.password:}") String dbPassword) {
        // 비밀번호 값은 출력하지 않는다
        log.info("DB_PASSWORD 설정 여부: {}", !dbPassword.isBlank());
    }

    /** 스키마는 Flyway(V2)가 관리하고, 여기서는 구조와 차원만 검증한다. */
    @Bean
    PgVectorStore policyVectorStore(JdbcTemplate jdbcTemplate, EmbeddingModel embeddingModel) {
        return PgVectorStore.builder(jdbcTemplate, embeddingModel)
                .vectorTableName("policy_vector")
                .idType(PgIdType.TEXT)
                .dimensions(EMBEDDING_DIMENSIONS)
                .distanceType(PgDistanceType.COSINE_DISTANCE)
                .indexType(PgIndexType.HNSW)
                .initializeSchema(false)
                .vectorTableValidationsEnabled(true)
                .build();
    }
}
